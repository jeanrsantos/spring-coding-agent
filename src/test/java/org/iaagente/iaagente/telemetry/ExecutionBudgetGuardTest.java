package org.iaagente.iaagente.telemetry;

import org.iaagente.iaagente.config.AgentProperties;
import org.iaagente.iaagente.security.WorkspaceSandboxGuard;
import org.iaagente.iaagente.service.SseService;
import org.iaagente.iaagente.tools.FileSystemTools;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ExecutionBudgetGuardTest {

    @TempDir
    Path tempRoot;

    private ExecutionBudgetGuard budgetGuard;

    @AfterEach
    void tearDown() {
        if (budgetGuard != null) {
            budgetGuard.clear();
        }
    }

    @Test
    @DisplayName("truncateOutput head-truncates noisy outputs while preserving short outputs")
    void shouldHeadTruncateNoisyOutput() {
        AgentProperties properties = new AgentProperties();
        properties.getBudget().setMaxToolOutputChars(100);
        budgetGuard = new ExecutionBudgetGuard(properties);
        budgetGuard.startExecution();

        assertEquals("short text", budgetGuard.truncateOutput("short text", "searchExactText"));
        assertEquals(0, budgetGuard.getTruncatedResponses());

        String large = "A".repeat(250);
        String truncated = budgetGuard.truncateOutput(large, "searchExactText");

        assertTrue(truncated.startsWith("A".repeat(100)));
        assertTrue(truncated.contains("[TRUNCATED: 'searchExactText' output exceeded 100 chars limit"));
        assertEquals(1, budgetGuard.getTruncatedResponses());
    }

    @Test
    @DisplayName("truncateTail preserves trailing compiler errors in build logs")
    void shouldTailTruncateBuildLogsPreservingErrors() {
        AgentProperties properties = new AgentProperties();
        properties.getBudget().setMaxToolOutputChars(120);
        budgetGuard = new ExecutionBudgetGuard(properties);
        budgetGuard.startExecution();

        String noisyLog = "[INFO] Downloading...\n".repeat(30) + "[ERROR] cannot find symbol: FooService";
        String truncated = budgetGuard.truncateTail(noisyLog, "runMavenCompile");

        assertTrue(truncated.startsWith("[TRUNCATED HEAD: 'runMavenCompile'"));
        assertTrue(truncated.endsWith("[ERROR] cannot find symbol: FooService"), truncated);
        assertEquals(1, budgetGuard.getTruncatedResponses());
    }

    @Test
    @DisplayName("readFile preserves full source code of large classes below maxSourceFileChars")
    void shouldPreserveFullSourceFileBelowSafetyCeiling() throws Exception {
        Path workspace = tempRoot.resolve("workspace");
        Files.createDirectories(workspace);
        Path classFile = workspace.resolve("BigService.java");
        String source = "public class BigService {\n"
                + "    public void m() {}\n".repeat(450)
                + "    public void lastMethod() {}\n}\n";
        Files.writeString(classFile, source);

        AgentProperties properties = new AgentProperties();
        properties.getSandbox().setAllowedPaths(List.of(workspace.toString()));
        properties.getBudget().setMaxToolOutputChars(8000);
        properties.getBudget().setMaxSourceFileChars(50000);

        budgetGuard = new ExecutionBudgetGuard(properties);
        budgetGuard.startExecution();

        FileSystemTools tools = new FileSystemTools(new WorkspaceSandboxGuard(properties), mock(SseService.class), budgetGuard);
        String result = tools.readFile(classFile.toString());

        assertFalse(result.contains("[TRUNCATED"), "Source file below 50k safety ceiling must not be truncated");
        assertTrue(result.contains("public void lastMethod() {}"));
        assertEquals(0, budgetGuard.getTruncatedResponses());
    }

    @Test
    @DisplayName("circuit breaker enforces split read and action budgets independently")
    void shouldTriggerCircuitBreakerInToolsWhenLimitExceeded() throws Exception {
        Path workspace = tempRoot.resolve("workspace");
        Files.createDirectories(workspace);
        Path file = workspace.resolve("Sample.java");
        Files.writeString(file, "class Sample {}");

        AgentProperties properties = new AgentProperties();
        properties.getSandbox().setAllowedPaths(List.of(workspace.toString()));
        properties.getBudget().setMaxToolCallsPerTask(2);
        properties.getBudget().setMaxReadCallsPerTask(2);

        budgetGuard = new ExecutionBudgetGuard(properties);
        budgetGuard.startExecution();

        SseService sse = mock(SseService.class);
        FileSystemTools tools = new FileSystemTools(new WorkspaceSandboxGuard(properties), sse, budgetGuard);

        // Reads consume read budget without touching action budget
        tools.readFile(file.toString());
        tools.listProjectStructure(workspace.toString());
        assertEquals(2, budgetGuard.getReadCalls());
        assertEquals(0, budgetGuard.getToolCalls());
        assertFalse(budgetGuard.isBudgetExceeded());

        // 3rd read triggers read circuit breaker
        String read3 = tools.readFile(file.toString());
        assertTrue(read3.startsWith("BUDGET LIMIT REACHED:"), read3);
        assertTrue(budgetGuard.isBudgetExceeded());
        verify(sse).log(contains("FinOps circuit breaker"));
    }

    @Test
    @DisplayName("startExecution accepts a per-task maxToolCalls override")
    void shouldHonorPerTaskMaxToolCallsOverride() {
        AgentProperties properties = new AgentProperties();
        properties.getBudget().setMaxToolCallsPerTask(25);

        budgetGuard = new ExecutionBudgetGuard(properties);
        budgetGuard.startExecution(1);

        assertEquals(1, budgetGuard.recordToolCallOrThrow("listProjectStructure"));
        assertThrows(
                ExecutionBudgetGuard.BudgetExceededException.class,
                () -> budgetGuard.recordToolCallOrThrow("readFile")
        );
        assertTrue(budgetGuard.isBudgetExceeded());
    }
}
