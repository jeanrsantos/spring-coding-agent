# ADR-001: Selective FinOps Truncation & Anti-Loop Circuit Breaker

- **Status:** Accepted
- **Date:** 2026-12-03
- **Context:** Real-world session telemetry during Week 1 testing on `deepseek-flash`

---

## Context

In an autonomous coding agent with multi-step tool calling, each LLM turn re-sends the accumulated conversation history. During Week 1 verification:
- A clean 3-file CRUD task produced **33.5 KB** of session history and cost **~$0.01–$0.02 USD**.
- A longer session with `maxMemoryMessages=100` and unbounded tool outputs inflated to **334.8 KB** and cost **$0.68 USD** due to quadratic ($O(N^2)$) token replay across repeated tool calls.

A naive fix — aggressively truncating *all* tool outputs at 8,000 characters — introduces a **false economy** for source code: truncating a 500-line Java class causes the LLM to hallucinate missing methods, fail surgical `replaceCodeSnippet` edits, break Maven compilation, and enter costly self-healing retry loops.

---

## Decision

Separate tool outputs by **signal-to-noise ratio** in `ExecutionBudgetGuard`:

1. **Tail-truncation for build & terminal logs (`runMavenCompile`, `runTerminalCommand`) at `maxToolOutputChars` (default `8,000` chars):**
   - Build logs are top-heavy with `[INFO]` noise while actionable `[ERROR]` compiler diagnostics appear at the end. Retaining the tail maximizes diagnostic accuracy while eliminating log bloat.
2. **Head-truncation for directory listings & broad searches (`listProjectStructure`, `searchExactText`, `searchCodeByIntent`) at `maxToolOutputChars` (default `8,000` chars):**
   - Prevents dumping hundreds of irrelevant file paths into context; instructs the agent to narrow its query.
3. **Full source-file preservation (`readFile`) with a high safety ceiling (`maxSourceFileChars`, default `50,000` chars / ~1,500 lines):**
   - Normal and large classes (e.g., 500+ lines) are delivered intact so surgical edits succeed on the first pass. The 50,000-char ceiling only guards against accidentally reading multi-MB minified bundles or lockfiles.
4. **Per-task tool-call circuit breaker (`maxToolCallsPerTask`, default `15`) + balanced memory window (`maxMemoryMessages`, default `40`):**
   - Stops runaway loops deterministically without destroying session state (the user can reply `"Continue"` in the same session to reset the step counter while keeping context).
   - `40` messages (~15–18 tool calls) avoids mid-task amnesia caused by overly small windows (e.g., `20`) while preventing unbounded 100-message context growth.

---

## Consequences

- **Positive:** Eliminates silent $O(N^2)$ runaway token bills without degrading code-editing accuracy on real-world Java classes.
- **Trade-off:** Files above 50,000 characters still require targeted line-range reading or refactoring; future iterations can add `readFileRange(path, startLine, endLine)` and token-based memory compaction.
