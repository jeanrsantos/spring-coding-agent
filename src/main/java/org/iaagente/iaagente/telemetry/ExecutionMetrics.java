package org.iaagente.iaagente.telemetry;

import dev.langchain4j.model.output.FinishReason;
import dev.langchain4j.model.output.TokenUsage;
import org.iaagente.iaagente.config.AgentProperties;

public record ExecutionMetrics(
        long durationMs,
        int toolCalls,
        int readCalls,
        int truncatedResponses,
        int inputTokens,
        int outputTokens,
        int totalTokens,
        double estimatedCostUsd,
        boolean budgetExceeded,
        String finishReason
) {

    public static ExecutionMetrics from(
            long durationMs,
            ExecutionBudgetGuard budgetGuard,
            TokenUsage tokenUsage,
            FinishReason finishReason,
            AgentProperties.Budget budgetConfig
    ) {
        int inTokens = tokenUsage != null && tokenUsage.inputTokenCount() != null ? tokenUsage.inputTokenCount() : 0;
        int outTokens = tokenUsage != null && tokenUsage.outputTokenCount() != null ? tokenUsage.outputTokenCount() : 0;
        int totTokens = tokenUsage != null && tokenUsage.totalTokenCount() != null
                ? tokenUsage.totalTokenCount()
                : (inTokens + outTokens);

        double rawCost = (inTokens / 1_000_000.0) * budgetConfig.getInputCostPerMillionUsd()
                + (outTokens / 1_000_000.0) * budgetConfig.getOutputCostPerMillionUsd();
        double roundedCost = Math.round(rawCost * 1_000_000.0) / 1_000_000.0;

        return new ExecutionMetrics(
                Math.max(0L, durationMs),
                budgetGuard.getToolCalls(),
                budgetGuard.getReadCalls(),
                budgetGuard.getTruncatedResponses(),
                inTokens,
                outTokens,
                totTokens,
                roundedCost,
                budgetGuard.isBudgetExceeded(),
                finishReason != null ? finishReason.name() : "UNKNOWN"
        );
    }
}
