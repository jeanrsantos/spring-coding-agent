# ADR-004: Automated Phased Agent Pipeline & Least-Privilege Tool Binding

- **Status:** Accepted
- **Date:** 2026-12-03
- **Related:** [ADR-002](./002-hitl-budget-telemetry-and-runtime-isolation.md), [ADR-003](./003-typed-tools-over-raw-shell.md)

---

## Context

Combining repository exploration, production code generation, unit test authoring, and runtime verification inside a single monolithic agent turn causes context saturation and frequent circuit-breaker pauses. Additionally, asking the user to manually toggle between `Plan`, `Code`, and `Test` modes creates unnecessary friction, while relying purely on system prompts to prevent writes during planning is probabilistic rather than deterministic.

---

## Decision

Implement an **Automated 3-Stage Pipeline (`Pipeline` mode, default in UI)** backed by **Least-Privilege Tool Binding** and **isolated per-stage memory & budgets**:

1. **Stage 1 — `PLAN` (Strict Read-Only, memory `<sessionId>_plan`):**
   - Binds **only** `ReadOnlyFileTools` (`listProjectStructure`, `readFile`, `readFileRange`) and `CodeNavigationTools` (`searchCodeByIntent`, `searchExactText`, `listClassMethods`).
   - Write, build, and shell tools are **not registered** on the `PLAN` bean, making unintended mutations structurally impossible.
   - Outputs a concise implementation plan + `Recommended maxToolCalls: N`, emits `[PLAN_READY]`, and pauses for a **1-click Human-in-the-Loop approval** (`Approve & Run Code → Test`).
2. **Stage 2 — `CODE` (Isolated memory `<sessionId>_code`, fresh budget):**
   - Automatically starts upon approval, receives only the original task + approved plan (zero stale exploration bloat), implements production code, and verifies compilation with `runMavenCompile`.
3. **Stage 3 — `TEST` (Isolated memory `<sessionId>_test`, fresh budget):**
   - Automatically chains right after Stage 2, receives the original task + Stage 2 summary, writes/updates unit tests, and validates them via `runMavenTests`, reporting combined pipeline telemetry (`[METRICS]`).
4. **`Direct` (`AUTO`) Mode:**
   - Remains available as a single-pass toggle for quick questions or minor 1-file edits.

---

## Evolution Roadmap (Project 2 — Python + LangGraph)

In `spring-coding-agent`, the automated 3-stage pipeline is intentionally lightweight in Spring Boot + LangChain4j. In **Project 2 (Python + LangGraph + MCP)**, this architecture will evolve into a fully **stateful multi-agent graph** (`Planner → Coder → Reviewer/Tester`) with persistent PostgreSQL checkpoints, branching/retry edges, and native LangGraph `interrupt/resume` HITL gates.
