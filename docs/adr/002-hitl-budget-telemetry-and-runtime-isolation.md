# ADR-002: Interactive HITL Budget Control, Cumulative Telemetry & Runtime Execution Lessons

- **Status:** Accepted
- **Date:** 2026-12-03
- **Related:** [ADR-001: Selective FinOps Truncation & Anti-Loop Circuit Breaker](./001-finops-selective-truncation.md)

---

## Context

After deploying the FinOps circuit breaker (`ADR-001`), real end-to-end tests on full Spring Boot scaffolding and test verification revealed three operational friction points:

1. **Static step limits created unnecessary interruptions:** A fixed 15-call cap was ideal for small edits but paused mid-task during full greenfield project scaffolds (which legitimately require 18–25 calls).
2. **Lack of live & cumulative visibility:** Users saw token/cost metrics only for the final turn, without live progress during execution or cumulative totals across multi-turn continuations in the same session.
3. **Host toolchain friction & log discoverability:** Freshly scaffolded workspaces lacked a local `mvnw.cmd` wrapper and failed when global `mvn`/`java` was absent from `PATH`, while UUID-based state files (`1e293468-...json`) made post-mortem trace audits slow.

---

## Decision

1. **Per-Task Budget Override + Interactive HITL Continuation Modal:**
   - Default `maxToolCallsPerTask` raised to `25`, overridable per request (`1–100`) via API (`maxToolCalls`) and UI.
   - When the circuit breaker pauses a turn, session memory is preserved intact and the UI automatically opens a **Human-in-the-Loop (HITL) approval modal** displaying turn + cumulative session metrics (`Calls`, `Latency`, `Tokens`, `Est. Cost`), the agent's recommended continuation budget, and quick presets (`5 / 10 / 15 / 20 / 50`).
2. **Real-Time SSE Progress & Cumulative Session Telemetry:**
   - `ExecutionBudgetGuard` emits `[PROGRESS]` events on every tool call (`toolCalls`, `maxToolCalls`, `elapsedMs`, `truncatedResponses`), driving a live UI progress bar and timer.
   - Upon completion, `[METRICS]` reports exact `TokenUsage` and estimated USD cost; the UI accumulates totals across all turns in the active session until reset.
3. **Human-Readable Chronological Session Logs:**
   - Session IDs follow `yyyy-MM-dd_HH-mm-ss_<task-slug>_<4-hex>` (strictly compliant with `WorkspaceSandboxGuard`'s `^[a-zA-Z0-9_-]{1,64}$`), enabling instant chronological lookup in `agent_workspace_states/`.
4. **Zero-Setup Toolchain Fallback in `BuildTools`:**
   - Both `runMavenCompile` and `runTerminalCommand` (`mvn ...` / `./mvnw ...`) automatically fall back to the host repository's absolute Maven wrapper and inject `JAVA_HOME/bin` into `PATH`, enforcing UTF-8 (`chcp 65001`) on Windows.
5. **Split Read vs. Action Budgets (`maxReadCallsPerTask` vs. `maxToolCallsPerTask`):**
   - Parallel tool calling allows an LLM to read 10–16 files in a **single API round-trip** (~1x input token cost vs. ~8x for sequential reads). Counting those reads against the same budget as state-mutating/build actions prematurely triggered the circuit breaker before implementation even began.
   - Read/navigation tools (`readFile`, `readFileRange`, `listProjectStructure`, `searchCodeByIntent`, `searchExactText`, `listClassMethods`) now use a dedicated read budget (default `40`), preserving the main action budget (`25`) for writes, builds, tests, and terminal commands.
6. **Dynamic Workspace-Aware Memory Window (`MemoryWindowSizer`):**
   - Fixed small windows (`40` messages) caused mid-task context eviction during large multi-file features, forcing the agent to re-read files it had already inspected earlier in the same task.
   - `MemoryWindowSizer` dynamically sizes `MessageWindowChatMemory` per session using `clamp(workspaceFileCount + 35, 40, 90)` (ignoring build artifacts and sensitive files via `WorkspaceSandboxGuard`, and short-circuiting traversal at the ceiling for O(1) bounded overhead). Small workspaces stay lean (`40`), medium projects (~25–30 files) retain initial reads through test verification (`~60–65`), and large repos are safely capped at `90` until Hybrid RAG + memory compaction is introduced in Project 2.

---

## Empirical Validation & Known Limitations

- **Verified End-to-End Result:** In a live multi-turn verification on `deepseek-flash`, the agent compiled a full Spring Boot CRUD project, diagnosed a ByteBuddy/JDK compatibility issue, passed **43/43 tests**, ran a live HTTP smoke test on port `8081`, and shut down the test process cleanly — at a total turn cost of **$0.021 USD** (down ~96% from the $0.68 unbounded Week 1 incident).
- **Known Limitation — Large Codebase Scaling (Planned for Project 2 in Python):** Parallel full-project reads work well for small repositories (~15–25 files), but do **not** scale to enterprise codebases with 500+ files. In **Project 2 (Python + PostgreSQL `pgvector` + BM25 + RRF Hybrid Codebase RAG)**, discovery will transition to progressive hybrid retrieval with incremental re-indexing so the agent retrieves only the exact relevant code chunks rather than reading whole repositories.
- **Known Limitation — Runtime Isolation for Multi-Tenant Production:** While `WorkspaceSandboxGuard` deterministically enforces filesystem boundaries and `BuildTools` blocks destructive command fragments, `runTerminalCommand` executes in the host OS user context (allowing local dev workflows like spawning a test server). For multi-tenant production deployments, terminal execution should be isolated inside ephemeral, network-restricted containers.
