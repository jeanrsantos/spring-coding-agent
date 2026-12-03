package org.iaagente.iaagente.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.service.Result;
import org.iaagente.iaagente.agent.AgentMode;
import org.iaagente.iaagente.agent.CodeAgent;
import org.iaagente.iaagente.config.AgentProperties;
import org.iaagente.iaagente.security.WorkspaceSandboxGuard;
import org.iaagente.iaagente.service.SseService;
import org.iaagente.iaagente.telemetry.ExecutionBudgetGuard;
import org.iaagente.iaagente.telemetry.ExecutionMetrics;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@RequestMapping("/api/agent")
public class AgentController {

    private static final DateTimeFormatter SESSION_TS_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
    private static final int MAX_SLUG_LENGTH = 28;

    private final CodeAgent defaultCodeAgent;
    private final Map<AgentMode, CodeAgent> agentsByMode;
    private final SseService sseService;
    private final WorkspaceSandboxGuard sandboxGuard;
    private final ExecutionBudgetGuard budgetGuard;
    private final AgentProperties properties;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private final Map<String, Thread> activeThreads = new ConcurrentHashMap<>();

    public AgentController(
            CodeAgent codeAgent,
            SseService sseService,
            WorkspaceSandboxGuard sandboxGuard,
            ExecutionBudgetGuard budgetGuard,
            AgentProperties properties
    ) {
        this(codeAgent, Map.of(AgentMode.AUTO, codeAgent), sseService, sandboxGuard, budgetGuard, properties);
    }

    @Autowired
    public AgentController(
            CodeAgent defaultCodeAgent,
            Map<AgentMode, CodeAgent> agentsByMode,
            SseService sseService,
            WorkspaceSandboxGuard sandboxGuard,
            ExecutionBudgetGuard budgetGuard,
            AgentProperties properties
    ) {
        this.defaultCodeAgent = defaultCodeAgent;
        this.agentsByMode = agentsByMode;
        this.sseService = sseService;
        this.sandboxGuard = sandboxGuard;
        this.budgetGuard = budgetGuard;
        this.properties = properties;
    }

    @GetMapping(value = "/stream/{id}", produces = "text/event-stream")
    public SseEmitter streamLogs(@PathVariable String id) {
        String safeId = validateSessionOrThrow(id);
        return sseService.subscribe(safeId);
    }

    @PostMapping("/execute")
    public ResponseEntity<Map<String, String>> executeTask(@RequestBody Map<String, Object> request) {
        Object promptObj = request.get("prompt");
        String prompt = promptObj == null ? null : promptObj.toString();
        if (prompt == null || prompt.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Field 'prompt' is required."));
        }

        Object requestedIdObj = request.get("executionId");
        String requestedId = requestedIdObj == null ? null : requestedIdObj.toString();
        String executionId;
        try {
            executionId = (requestedId == null || requestedId.isBlank())
                    ? generateReadableSessionId(prompt)
                    : sandboxGuard.validateSessionId(requestedId);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }

        Integer maxToolCallsOverride = null;
        Object maxCallsObj = request.get("maxToolCalls");
        if (maxCallsObj != null && !maxCallsObj.toString().isBlank()) {
            try {
                int parsed = Integer.parseInt(maxCallsObj.toString().trim());
                if (parsed < 1 || parsed > 100) {
                    return ResponseEntity.badRequest().body(Map.of("error", "Field 'maxToolCalls' must be between 1 and 100."));
                }
                maxToolCallsOverride = parsed;
            } catch (NumberFormatException e) {
                return ResponseEntity.badRequest().body(Map.of("error", "Field 'maxToolCalls' must be a valid integer."));
            }
        }

        AgentMode mode;
        try {
            Object modeObj = request.get("mode");
            mode = AgentMode.parseOrDefault(modeObj == null ? null : modeObj.toString());
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }

        final AgentMode selectedMode = mode;
        final CodeAgent activeAgent = agentsByMode.getOrDefault(selectedMode, defaultCodeAgent);
        final Integer effectiveMaxToolCalls = maxToolCallsOverride;
        Thread workerThread = new Thread(() -> {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }

            activeThreads.put(executionId, Thread.currentThread());
            SseService.setContextId(executionId);
            budgetGuard.startExecution(effectiveMaxToolCalls);
            long startedAt = System.currentTimeMillis();

            try {
                sseService.log("Starting agent reasoning [mode=" + selectedMode.name() + "]...");
                Result<String> result = activeAgent.executeTask(executionId, prompt);
                long durationMs = System.currentTimeMillis() - startedAt;

                ExecutionMetrics metrics = ExecutionMetrics.from(
                        durationMs,
                        budgetGuard,
                        result != null ? result.tokenUsage() : null,
                        result != null ? result.finishReason() : null,
                        properties.getBudget()
                );

                String metricsJson = objectMapper.writeValueAsString(metrics);
                System.out.println("[TELEMETRY][" + executionId + "] " + metricsJson);
                sseService.log("[METRICS]" + metricsJson);
                sseService.log("[DONE]" + (result != null && result.content() != null ? result.content() : ""));
            } catch (Exception e) {
                if (Thread.currentThread().isInterrupted() || e.getCause() instanceof InterruptedException) {
                    sseService.log("[ERROR] Execution cancelled by user.");
                } else {
                    sseService.log("[ERROR]" + e.getMessage());
                }
            } finally {
                activeThreads.remove(executionId);
                sseService.complete(executionId);
                SseService.clearContext();
                budgetGuard.clear();
            }
        });

        workerThread.start();
        return ResponseEntity.ok(Map.of("executionId", executionId));
    }

    @GetMapping("/file")
    public ResponseEntity<Map<String, Object>> previewFile(@RequestParam String path) {
        try {
            Path validated = sandboxGuard.validatePath(path);
            if (!Files.exists(validated) || !Files.isRegularFile(validated)) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("error", "File not found: " + validated));
            }
            String content = Files.readString(validated);
            int maxChars = properties.getBudget().getMaxSourceFileChars();
            boolean truncated = false;
            if (maxChars > 0 && content.length() > maxChars) {
                content = content.substring(0, maxChars) + "\n\n// [Preview truncated at " + maxChars + " chars]";
                truncated = true;
            }
            String fileName = validated.getFileName().toString();
            int dot = fileName.lastIndexOf('.');
            String extension = dot >= 0 ? fileName.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
            int lineCount = content.isEmpty() ? 0 : content.replace("\r\n", "\n").split("\n", -1).length;

            return ResponseEntity.ok(Map.of(
                    "fileName", fileName,
                    "path", validated.toString(),
                    "extension", extension,
                    "lineCount", lineCount,
                    "truncated", truncated,
                    "content", content
            ));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", e.getMessage()));
        } catch (IOException e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", "Failed to read file: " + e.getMessage()));
        }
    }

    @PostMapping("/stop")
    public ResponseEntity<Void> stopExecution(@RequestParam String sessionId) {
        String safeId = validateSessionOrThrow(sessionId);
        Thread workerThread = activeThreads.get(safeId);
        if (workerThread != null && workerThread.isAlive()) {
            workerThread.interrupt();
        }
        return ResponseEntity.noContent().build();
    }

    public static String generateReadableSessionId(String prompt) {
        String timestamp = LocalDateTime.now().format(SESSION_TS_FORMATTER);
        String slug = extractPromptSlug(prompt);
        String shortHash = UUID.randomUUID().toString().substring(0, 4);
        return timestamp + "_" + slug + "_" + shortHash;
    }

    private static String extractPromptSlug(String prompt) {
        if (prompt == null || prompt.isBlank()) {
            return "task";
        }
        String taskPart = prompt;
        int taskMarker = prompt.indexOf("[TASK]");
        if (taskMarker >= 0) {
            taskPart = prompt.substring(taskMarker + "[TASK]".length()).trim();
        }
        String normalized = Normalizer.normalize(taskPart, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");

        if (normalized.isBlank()) {
            return "task";
        }
        if (normalized.length() > MAX_SLUG_LENGTH) {
            normalized = normalized.substring(0, MAX_SLUG_LENGTH).replaceAll("-+$", "");
        }
        return normalized.isBlank() ? "task" : normalized;
    }

    private String validateSessionOrThrow(String sessionId) {
        try {
            return sandboxGuard.validateSessionId(sessionId);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
        }
    }
}
