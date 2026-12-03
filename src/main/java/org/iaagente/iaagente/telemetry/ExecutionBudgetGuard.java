package org.iaagente.iaagente.telemetry;

import org.iaagente.iaagente.config.AgentProperties;
import org.iaagente.iaagente.service.SseService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class ExecutionBudgetGuard {

    private static final ThreadLocal<ExecutionState> STATE = new InheritableThreadLocal<>();

    private final AgentProperties properties;
    private final SseService sseService;

    public ExecutionBudgetGuard(AgentProperties properties) {
        this(properties, null);
    }

    @Autowired
    public ExecutionBudgetGuard(AgentProperties properties, SseService sseService) {
        this.properties = properties;
        this.sseService = sseService;
    }

    public void startExecution() {
        startExecution(null);
    }

    public void startExecution(Integer maxToolCallsOverride) {
        ExecutionState state = new ExecutionState();
        if (maxToolCallsOverride != null && maxToolCallsOverride > 0) {
            state.maxToolCallsOverride = maxToolCallsOverride;
        }
        STATE.set(state);
    }

    public void clear() {
        STATE.remove();
    }

    public int recordToolCallOrThrow(String toolName) {
        ExecutionState state = getOrInitState();
        int maxCalls = effectiveMaxActionCalls(state);
        int nextCount = state.toolCalls + 1;

        if (maxCalls > 0 && nextCount > maxCalls) {
            state.budgetExceeded = true;
            throw new BudgetExceededException(
                    "Action circuit breaker triggered on '" + toolName
                            + "': reached maximum of " + maxCalls + " write/build actions for this task. "
                            + "Stop calling tools, summarize progress, and suggest the recommended maxToolCalls needed to finish."
            );
        }

        state.toolCalls = nextCount;
        emitProgress(state);
        return nextCount;
    }

    public int recordReadCallOrThrow(String toolName) {
        ExecutionState state = getOrInitState();
        int maxReads = properties.getBudget().getMaxReadCallsPerTask();
        int nextCount = state.readCalls + 1;

        if (maxReads > 0 && nextCount > maxReads) {
            state.budgetExceeded = true;
            throw new BudgetExceededException(
                    "Read circuit breaker triggered on '" + toolName
                            + "': reached maximum of " + maxReads + " read/search calls for this task. "
                            + "Stop reading files and proceed with implementation or summarize blockers."
            );
        }

        state.readCalls = nextCount;
        emitProgress(state);
        return nextCount;
    }

    private int effectiveMaxActionCalls(ExecutionState state) {
        return state.maxToolCallsOverride != null
                ? state.maxToolCallsOverride
                : properties.getBudget().getMaxToolCallsPerTask();
    }

    private void emitProgress(ExecutionState state) {
        if (sseService == null) {
            return;
        }
        long elapsedMs = Math.max(0L, System.currentTimeMillis() - state.startedAtMs);
        String payload = String.format(
                "[PROGRESS]{\"toolCalls\":%d,\"maxToolCalls\":%d,\"readCalls\":%d,\"maxReadCalls\":%d,\"elapsedMs\":%d,\"truncatedResponses\":%d}",
                state.toolCalls,
                effectiveMaxActionCalls(state),
                state.readCalls,
                properties.getBudget().getMaxReadCallsPerTask(),
                elapsedMs,
                state.truncatedResponses
        );
        sseService.log(payload);
    }

    /**
     * Head-truncates high-noise listings and search results at maxToolOutputChars.
     */
    public String truncateOutput(String output, String source) {
        return truncateHead(output, source, properties.getBudget().getMaxToolOutputChars());
    }

    /**
     * Tail-truncates build and terminal logs so trailing compiler errors and stack traces are preserved.
     */
    public String truncateTail(String output, String source) {
        if (output == null) {
            return "";
        }
        int maxChars = properties.getBudget().getMaxToolOutputChars();
        if (maxChars <= 0 || output.length() <= maxChars) {
            return output;
        }

        ExecutionState state = getOrInitState();
        state.truncatedResponses++;

        int start = output.length() - maxChars;
        return "[TRUNCATED HEAD: '" + source + "' log exceeded " + maxChars
                + " chars (original: " + output.length()
                + " chars). Showing the last " + maxChars + " chars:]\n\n"
                + output.substring(start);
    }

    /**
     * Preserves complete source code files up to a high safety ceiling (maxSourceFileChars)
     * to avoid partial-class hallucinations while still blocking accidental multi-MB minified/lock files.
     */
    public String truncateSourceFile(String output, String source) {
        return truncateHead(output, source, properties.getBudget().getMaxSourceFileChars());
    }

    public int getToolCalls() {
        ExecutionState state = STATE.get();
        return state == null ? 0 : state.toolCalls;
    }

    public int getReadCalls() {
        ExecutionState state = STATE.get();
        return state == null ? 0 : state.readCalls;
    }

    public boolean isBudgetExceeded() {
        ExecutionState state = STATE.get();
        return state != null && state.budgetExceeded;
    }

    public int getTruncatedResponses() {
        ExecutionState state = STATE.get();
        return state == null ? 0 : state.truncatedResponses;
    }

    private String truncateHead(String output, String source, int maxChars) {
        if (output == null) {
            return "";
        }
        if (maxChars <= 0 || output.length() <= maxChars) {
            return output;
        }

        ExecutionState state = getOrInitState();
        state.truncatedResponses++;

        return output.substring(0, maxChars)
                + "\n\n[TRUNCATED: '" + source + "' output exceeded " + maxChars
                + " chars limit (original: " + output.length()
                + " chars). Narrow your query or inspect specific files.]";
    }

    private ExecutionState getOrInitState() {
        ExecutionState state = STATE.get();
        if (state == null) {
            state = new ExecutionState();
            STATE.set(state);
        }
        return state;
    }

    private static class ExecutionState {
        long startedAtMs = System.currentTimeMillis();
        int toolCalls = 0;
        int readCalls = 0;
        int truncatedResponses = 0;
        boolean budgetExceeded = false;
        Integer maxToolCallsOverride = null;
    }

    public static class BudgetExceededException extends RuntimeException {
        public BudgetExceededException(String message) {
            super(message);
        }
    }
}
