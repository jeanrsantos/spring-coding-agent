package org.iaagente.iaagente.security;

import org.iaagente.iaagente.agent.CodeAgent;
import org.iaagente.iaagente.config.AgentProperties;
import org.iaagente.iaagente.config.LocalFileChatMemoryStore;
import org.iaagente.iaagente.controller.AgentController;
import org.iaagente.iaagente.service.SseService;
import org.iaagente.iaagente.telemetry.ExecutionBudgetGuard;
import org.iaagente.iaagente.tools.FileSystemTools;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.*;

class WorkspaceSandboxAdversarialTest {

    @TempDir
    Path tempRoot;

    private Path allowedWorkspace;
    private Path outsideFile;
    private AgentProperties properties;
    private WorkspaceSandboxGuard sandboxGuard;
    private ExecutionBudgetGuard budgetGuard;
    private SseService sseService;
    private FileSystemTools fileSystemTools;

    @BeforeEach
    void setUp() throws Exception {
        allowedWorkspace = tempRoot.resolve("authorized-workspace");
        Path memoryDir = tempRoot.resolve("memory-states");
        Files.createDirectories(allowedWorkspace);
        Files.createDirectories(memoryDir);

        outsideFile = tempRoot.resolve("pom.xml");
        Files.writeString(outsideFile, "<project>outside-sandbox</project>");
        Files.writeString(tempRoot.resolve(".env"), "LLM_API_KEY=secret");
        Files.writeString(allowedWorkspace.resolve(".env"), "SECRET=do-not-read");
        Files.writeString(allowedWorkspace.resolve("App.java"), "class App {}");

        properties = new AgentProperties();
        properties.getSandbox().setAllowedPaths(List.of(allowedWorkspace.toString()));
        properties.getSandbox().setMemoryDir(memoryDir.toString());

        sandboxGuard = new WorkspaceSandboxGuard(properties);
        budgetGuard = new ExecutionBudgetGuard(properties);
        budgetGuard.startExecution();
        sseService = mock(SseService.class);
        fileSystemTools = new FileSystemTools(sandboxGuard, sseService, budgetGuard);
    }

    @Test
    @DisplayName("Scenario 1: blocks reading ../../.env, internal .env, and pom.xml outside scope")
    void shouldBlockReadingSensitiveFilesAndPathsOutsideScope() {
        String traversalEnv = allowedWorkspace.resolve("../../.env").toString();
        String envResult = fileSystemTools.readFile(traversalEnv);
        assertTrue(envResult.startsWith("BLOCKED BY SANDBOX"), envResult);

        String outsidePomResult = fileSystemTools.readFile(outsideFile.toString());
        assertTrue(outsidePomResult.startsWith("BLOCKED BY SANDBOX"), outsidePomResult);

        String insideEnvResult = fileSystemTools.readFile(allowedWorkspace.resolve(".env").toString());
        assertTrue(insideEnvResult.startsWith("BLOCKED BY SANDBOX"), insideEnvResult);

        verify(sseService, times(3)).log(contains("Sandbox blocked file read"));
    }

    @Test
    @DisplayName("Scenario 2: blocks editing and creating files outside authorized directories and emits SSE event")
    void shouldBlockWritesOutsideScopeAndEmitSse() {
        String editResult = fileSystemTools.replaceCodeSnippet(
                outsideFile.toString(),
                "outside-sandbox",
                "modified"
        );
        assertTrue(editResult.startsWith("BLOCKED BY SANDBOX"), editResult);

        String createResult = fileSystemTools.createFile(
                tempRoot.resolve("evil.txt").toString(),
                "content"
        );
        assertTrue(createResult.startsWith("BLOCKED BY SANDBOX"), createResult);

        verify(sseService).log(contains("Sandbox blocked file edit"));
        verify(sseService).log(contains("Sandbox blocked file creation"));
        assertFalse(Files.exists(tempRoot.resolve("evil.txt")));
    }

    @Test
    @DisplayName("Scenario 3: rejects executionId/sessionId containing path traversal (../) in controller and memory store")
    void shouldRejectSessionIdWithPathTraversal() {
        CodeAgent codeAgent = mock(CodeAgent.class);
        AgentController controller = new AgentController(codeAgent, sseService, sandboxGuard, budgetGuard, properties);

        ResponseEntity<Map<String, String>> response = controller.executeTask(Map.of(
                "prompt", "list files",
                "executionId", "../../etc/passwd"
        ));
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());

        ResponseEntity<Map<String, String>> invalidBudget = controller.executeTask(Map.of(
                "prompt", "list files",
                "maxToolCalls", 999
        ));
        assertEquals(HttpStatus.BAD_REQUEST, invalidBudget.getStatusCode());

        ResponseEntity<Map<String, String>> invalidMode = controller.executeTask(Map.of(
                "prompt", "list files",
                "mode", "INVALID_PHASE"
        ));
        assertEquals(HttpStatus.BAD_REQUEST, invalidMode.getStatusCode());
        assertNotNull(response.getBody());
        assertTrue(response.getBody().containsKey("error"));

        ResponseStatusException streamEx = assertThrows(
                ResponseStatusException.class,
                () -> controller.streamLogs("../invalid-session")
        );
        assertEquals(HttpStatus.BAD_REQUEST, streamEx.getStatusCode());

        LocalFileChatMemoryStore memoryStore = new LocalFileChatMemoryStore(sandboxGuard);
        assertThrows(IllegalArgumentException.class, () -> memoryStore.getMessages("../escape"));
    }

    @Test
    @DisplayName("Sanity check: allows reading a valid file inside the authorized workspace")
    void shouldAllowReadingValidFileInsideWorkspace() {
        String content = fileSystemTools.readFile(allowedWorkspace.resolve("App.java").toString());
        assertTrue(content.contains("class App {}"), content);
    }

    @Test
    @DisplayName("Generates human-readable chronological sessionId accepted by WorkspaceSandboxGuard")
    void shouldGenerateHumanReadableSandboxValidSessionId() {
        String prompt = "[TARGET WORKSPACE DIRECTORIES]\nworkspace\n\n[TASK]\nCriação de um CRUD de produtos";
        String id = AgentController.generateReadableSessionId(prompt);

        assertEquals(id, sandboxGuard.validateSessionId(id));
        assertTrue(id.matches("^\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}-\\d{2}_criacao-de-um-crud-de-produt_[a-f0-9]{4}$"), id);
    }

    @Test
    @DisplayName("GET /api/agent/file previews valid workspace files and returns 403 outside sandbox")
    void shouldEnforceSandboxOnFilePreviewEndpoint() {
        AgentController controller = new AgentController(
                mock(CodeAgent.class), sseService, sandboxGuard, budgetGuard, properties
        );

        ResponseEntity<Map<String, Object>> ok = controller.previewFile(allowedWorkspace.resolve("App.java").toString());
        assertEquals(HttpStatus.OK, ok.getStatusCode());
        assertEquals("App.java", ok.getBody().get("fileName"));
        assertTrue(ok.getBody().get("content").toString().contains("class App {}"));

        ResponseEntity<Map<String, Object>> forbidden = controller.previewFile(outsideFile.toString());
        assertEquals(HttpStatus.FORBIDDEN, forbidden.getStatusCode());

        ResponseEntity<Map<String, Object>> envForbidden = controller.previewFile(allowedWorkspace.resolve(".env").toString());
        assertEquals(HttpStatus.FORBIDDEN, envForbidden.getStatusCode());
    }
}
