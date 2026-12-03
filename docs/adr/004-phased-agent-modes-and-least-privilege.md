# ADR-004: Phased Agent Execution Modes & Least-Privilege Tool Binding

- **Status:** Accepted
- **Date:** 2026-12-03
- **Related:** [ADR-002](./002-hitl-budget-telemetry-and-runtime-isolation.md), [ADR-003](./003-typed-tools-over-raw-shell.md)

---

## Context

Combining repository exploration, production code generation, unit test authoring, and runtime verification inside a single monolithic agent turn causes context saturation and frequent circuit-breaker pauses. Additionally, relying purely on system prompts to prevent writes during a planning phase is probabilistic rather than deterministic.

---

## Decision

Introduce explicit **Phased Execution Modes (`AgentMode`: `AUTO`, `PLAN`, `CODE`, `TEST`)** with **Least-Privilege Tool Binding** in `AiConfig`:

1. **`PLAN` (Strict Read-Only):**
   - Binds **only** `ReadOnlyFileTools` (`listProjectStructure`, `readFile`, `readFileRange`) and `CodeNavigationTools` (`searchCodeByIntent`, `searchExactText`, `listClassMethods`).
   - Write, build, and shell tools are **not registered** on the `PLAN` `CodeAgent` bean, making unintended file mutations or command execution structurally impossible.
   - Outputs a concise implementation plan with target files and `Recommended maxToolCalls: N`.
2. **`CODE` (Production Implementation):**
   - Focuses on implementing production code and verifying compilation via `runMavenCompile`, deferring test authoring to the `TEST` phase.
3. **`TEST` (Verification):**
   - Focuses on writing/updating JUnit tests and validating them with `runMavenTests`.
4. **`AUTO` (Full Autonomous Default):**
   - Preserves backward-compatible end-to-end execution when the user wants a single-pass workflow.

---

## Evolution Roadmap (Project 2 — Python + LangGraph)

In `spring-coding-agent`, phased execution is intentionally lightweight and human-switched via the UI mode selector (`Plan → Code → Test`). In **Project 2 (Python + LangGraph + MCP)**, this pattern will evolve into a fully **stateful multi-agent graph** (`Planner → Coder → Reviewer/Tester`) with persistent PostgreSQL checkpoints, automated handoff between isolated agent contexts, and Human-in-the-Loop (`interrupt/resume`) approval gates.
