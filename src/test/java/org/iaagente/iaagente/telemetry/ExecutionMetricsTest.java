package org.iaagente.iaagente.telemetry;

import dev.langchain4j.model.output.FinishReason;
import dev.langchain4j.model.output.TokenUsage;
import org.iaagente.iaagente.config.AgentProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ExecutionMetricsTest {

    private ExecutionBudgetGuard budgetGuard;

    @AfterEach
    void tearDown() {
        if (budgetGuard != null) {
            budgetGuard.clear();
        }
    }

    @Test
    @DisplayName("computes token counts, tool calls, and estimated USD cost accurately")
    void shouldComputeMetricsAndEstimatedCost() {
        AgentProperties properties = new AgentProperties();
        properties.getBudget().setInputCostPerMillionUsd(0.15);
        properties.getBudget().setOutputCostPerMillionUsd(0.60);
        properties.getBudget().setMaxToolOutputChars(10);

        budgetGuard = new ExecutionBudgetGuard(properties);
        budgetGuard.startExecution();
        budgetGuard.recordToolCallOrThrow("readFile");
        budgetGuard.recordToolCallOrThrow("runMavenCompile");
        budgetGuard.truncateTail("01234567890123456789", "runMavenCompile");

        TokenUsage usage = new TokenUsage(10_000, 2_000);
        ExecutionMetrics metrics = ExecutionMetrics.from(
                2_450L,
                budgetGuard,
                usage,
                FinishReason.STOP,
                properties.getBudget()
        );

        assertEquals(2_450L, metrics.durationMs());
        assertEquals(2, metrics.toolCalls());
        assertEquals(1, metrics.truncatedResponses());
        assertEquals(10_000, metrics.inputTokens());
        assertEquals(2_000, metrics.outputTokens());
        assertEquals(12_000, metrics.totalTokens());
        // (10,000 / 1M * 0.15) + (2,000 / 1M * 0.60) = 0.0015 + 0.0012 = 0.0027
        assertEquals(0.0027, metrics.estimatedCostUsd(), 0.000001);
        assertFalse(metrics.budgetExceeded());
        assertEquals("STOP", metrics.finishReason());
    }

    @Test
    @DisplayName("handles null TokenUsage and null FinishReason safely")
    void shouldHandleNullTokenUsageGracefully() {
        AgentProperties properties = new AgentProperties();
        budgetGuard = new ExecutionBudgetGuard(properties);
        budgetGuard.startExecution();

        ExecutionMetrics metrics = ExecutionMetrics.from(500L, budgetGuard, null, null, properties.getBudget());

        assertEquals(0, metrics.inputTokens());
        assertEquals(0, metrics.outputTokens());
        assertEquals(0, metrics.totalTokens());
        assertEquals(0.0, metrics.estimatedCostUsd());
        assertEquals("UNKNOWN", metrics.finishReason());
    }
}
