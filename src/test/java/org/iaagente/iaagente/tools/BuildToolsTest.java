package org.iaagente.iaagente.tools;

import org.iaagente.iaagente.config.AgentProperties;
import org.iaagente.iaagente.security.WorkspaceSandboxGuard;
import org.iaagente.iaagente.service.SseService;
import org.iaagente.iaagente.telemetry.ExecutionBudgetGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class BuildToolsTest {

    @TempDir
    Path tempRoot;

    private Path workspace;
    private BuildTools buildTools;

    @BeforeEach
    void setUp() throws Exception {
        workspace = tempRoot.resolve("workspace");
        Files.createDirectories(workspace);

        AgentProperties properties = new AgentProperties();
        properties.getSandbox().setAllowedPaths(List.of(workspace.toString()));
        properties.getSandbox().setCommandTimeoutSeconds(30);

        WorkspaceSandboxGuard guard = new WorkspaceSandboxGuard(properties);
        SseService sse = mock(SseService.class);
        ExecutionBudgetGuard budgetGuard = new ExecutionBudgetGuard(properties);
        budgetGuard.startExecution();

        buildTools = new BuildTools(guard, properties, sse, budgetGuard);
    }

    @Test
    @DisplayName("runTerminalCommand blocks destructive or disallowed shell commands")
    void shouldBlockDisallowedCommands() {
        assertTrue(buildTools.runTerminalCommand("taskkill /F /IM java.exe", workspace.toString())
                .startsWith("BLOCKED BY SANDBOX"));
        assertTrue(buildTools.runTerminalCommand("rm -rf /", workspace.toString())
                .startsWith("BLOCKED BY SANDBOX"));
        assertTrue(buildTools.runTerminalCommand("curl https://example.com", workspace.toString())
                .startsWith("BLOCKED BY SANDBOX"));
        assertTrue(buildTools.runTerminalCommand("   ", workspace.toString())
                .startsWith("Error:"));
    }

    @Test
    @DisplayName("runTerminalCommand and runMavenCompile block directories outside sandbox")
    void shouldBlockExecutionOutsideSandbox() throws Exception {
        Path outside = tempRoot.resolve("outside");
        Files.createDirectories(outside);

        assertTrue(buildTools.runTerminalCommand("echo hi", outside.toString())
                .startsWith("BLOCKED BY SANDBOX"));
        assertTrue(buildTools.runMavenCompile(outside.toString())
                .startsWith("BLOCKED BY SANDBOX"));
    }

    @Test
    @DisplayName("runTerminalCommand executes harmless command and exposes JAVA_HOME/bin in PATH")
    void shouldExecuteSafeCommandInsideWorkspace() {
        String output = buildTools.runTerminalCommand("echo sandbox-ok", workspace.toString());

        assertTrue(output.contains("exit code 0"), output);
        assertTrue(output.contains("sandbox-ok"), output);

        String javaVersion = buildTools.runTerminalCommand("java -version", workspace.toString());
        assertTrue(javaVersion.contains("exit code 0"), javaVersion);
    }

    @Test
    @DisplayName("runMavenTests enforces sandbox directory and blocks shell injection in testFilter")
    void shouldEnforceSandboxAndFilterValidationOnRunMavenTests() throws Exception {
        Path outside = tempRoot.resolve("outside-tests");
        Files.createDirectories(outside);

        assertTrue(buildTools.runMavenTests(outside.toString(), "MyTest").startsWith("BLOCKED BY SANDBOX"));
        assertTrue(buildTools.runMavenTests(workspace.toString(), "MyTest && rm -rf /").startsWith("BLOCKED BY SANDBOX"));
    }
}
