package org.iaagente.iaagente.controller;

import org.iaagente.iaagente.agent.CodeAgent;
import org.iaagente.iaagente.security.WorkspaceSandboxGuard;
import org.iaagente.iaagente.service.SseService;
import org.iaagente.iaagente.telemetry.ExecutionBudgetGuard;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@RequestMapping("/api/agent")
public class AgentController {

    private final CodeAgent codeAgent;
    private final SseService sseService;
    private final WorkspaceSandboxGuard sandboxGuard;
    private final ExecutionBudgetGuard budgetGuard;

    private final Map<String, Thread> activeThreads = new ConcurrentHashMap<>();

    public AgentController(
            CodeAgent codeAgent,
            SseService sseService,
            WorkspaceSandboxGuard sandboxGuard,
            ExecutionBudgetGuard budgetGuard
    ) {
        this.codeAgent = codeAgent;
        this.sseService = sseService;
        this.sandboxGuard = sandboxGuard;
        this.budgetGuard = budgetGuard;
    }

    @GetMapping(value = "/stream/{id}", produces = "text/event-stream")
    public SseEmitter streamLogs(@PathVariable String id) {
        String safeId = validateSessionOrThrow(id);
        return sseService.subscribe(safeId);
    }

    @PostMapping("/execute")
    public ResponseEntity<Map<String, String>> executeTask(@RequestBody Map<String, String> request) {
        String prompt = request.get("prompt");
        if (prompt == null || prompt.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Field 'prompt' is required."));
        }

        String requestedId = request.get("executionId");
        String executionId;
        try {
            executionId = (requestedId == null || requestedId.isBlank())
                    ? UUID.randomUUID().toString()
                    : sandboxGuard.validateSessionId(requestedId);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }

        Thread workerThread = new Thread(() -> {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }

            activeThreads.put(executionId, Thread.currentThread());
            SseService.setContextId(executionId);
            budgetGuard.startExecution();

            try {
                sseService.log("Starting agent reasoning...");
                String response = codeAgent.executeTask(executionId, prompt);
                sseService.log("[DONE]" + response);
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

    @PostMapping("/stop")
    public ResponseEntity<Void> stopExecution(@RequestParam String sessionId) {
        String safeId = validateSessionOrThrow(sessionId);
        Thread workerThread = activeThreads.get(safeId);
        if (workerThread != null && workerThread.isAlive()) {
            workerThread.interrupt();
        }
        return ResponseEntity.noContent().build();
    }

    private String validateSessionOrThrow(String sessionId) {
        try {
            return sandboxGuard.validateSessionId(sessionId);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
        }
    }
}
