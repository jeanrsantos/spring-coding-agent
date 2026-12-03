# Spring Coding Agent

[![Java 17](https://img.shields.io/badge/Java-17-orange.svg)](https://adoptium.net/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.0-6DB33F.svg)](https://spring.io/projects/spring-boot)
[![LangChain4j](https://img.shields.io/badge/LangChain4j-0.36-blue.svg)](https://docs.langchain4j.dev/)
[![CI](https://github.com/jeanrsantos/spring-coding-agent/actions/workflows/ci.yml/badge.svg)](https://github.com/jeanrsantos/spring-coding-agent/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](./LICENSE)

A local, sandboxed AI coding agent built with **Java 17, Spring Boot, and LangChain4j**.  
Give it a task on a codebase inside `workspace/`, review its plan, and watch it implement, compile, and self-heal tests in real time — with strict security and FinOps cost controls.

![Completed Full Products CRUD with Live FinOps Telemetry](docs/assets/04-completed-finops-summary.jpg)

---

## FinOps & Real-World Cost Performance

Autonomous coding agents can burn dollars quickly when build logs flood context or loops run unchecked. **Spring Coding Agent** keeps execution fast and inexpensive by design:

> **Real End-to-End Benchmark (`deepseek-flash`):**  
> Building a **complete Spring Boot Hexagonal Products CRUD from scratch** (domain, JPA persistence, REST API, global exception handling, unit + MockMvc slice + integration tests, and self-healing test fixes) took **~5–7 minutes** across 4 turns (**71 tool calls**, **2.15M tokens**) for **$0.35 USD total**. Incremental feature runs cost **$0.01–$0.02**.

**How costs stay low and predictable:**
- **Selective Log Truncation:** Trims noisy Maven/terminal logs to the tail (`8,000` chars) while preserving full source files — preventing context bloat without causing partial-file hallucinations.
- **Split Budgets (`Reads` vs. `Actions`) + HITL Pause:** Caps write/build actions (`25` default, adjustable in UI) separately from reads (`40`), pausing with a continuation modal instead of looping indefinitely.
- **Dynamic Memory Sizing & Stage Isolation:** Sizes chat history to the workspace (`clamp(files + 35, 40, 90)`) and isolates memory between `Plan`, `Code`, and `Test`.
- **Live Cost Telemetry:** Every turn displays real-time latency, tool counts, token usage, and cumulative USD cost directly in the UI.

---

## In Action

| 1. Workspace & Controls | 2. Parallel Code Scaffolding |
| :---: | :---: |
| ![Workspace UI](docs/assets/01-workspace-ui.png) | ![Code Generation](docs/assets/02-code-generation.png) |
| **3. Self-Healing Test Loop (`red → fix → green`)** | **4. Completed Run & Cumulative Telemetry** |
| ![Self-Healing Tests](docs/assets/03-self-healing-tests.png) | ![FinOps Summary](docs/assets/04-completed-finops-summary.jpg) |

---

## How It Works

The agent runs an automated **3-stage pipeline** with a human checkpoint before any file is modified:

1. **Plan (Read-Only):** Explores the project using read-only tools only — write and build tools are physically disabled. Proposes an implementation plan and pauses for your approval.
2. **Code (1-Click Approve):** Creates/edits source files in an isolated memory window and verifies compilation (`mvn compile`).
3. **Test (Automated):** Switches to a fresh memory window, writes or updates unit tests, and runs `mvn test` with self-healing fixes.

*(A **Direct** mode is also available for quick single-turn edits or questions.)*

---

## Quick Start

**Prerequisites:** Java 17+ (or Docker) and any OpenAI-compatible API key (DeepSeek, OpenAI, Groq, OpenRouter, or local Ollama).

```bash
git clone https://github.com/jeanrsantos/spring-coding-agent.git
cd spring-coding-agent
cp .env.example .env   # Add your LLM_API_KEY
./mvnw spring-boot:run # Windows: .\mvnw.cmd spring-boot:run
```

Open **`http://localhost:8080`**, place a project inside `workspace/`, and run your first task.

**With Docker:**
```bash
cp .env.example .env && docker compose up --build
```

**Run tests (no API key required):**
```bash
./mvnw clean test
```

---

## Architecture

```mermaid
flowchart TD
    User["<b>Web UI</b><br/>Prompt · Live Logs · Approval"]
    API["<b>Spring Boot API</b><br/>REST + SSE Stream"]

    subgraph Pipeline["3-Stage Agent Pipeline"]
        direction LR
        P1["<b>1. Plan</b><br/>Read-Only"] -->|Approve| P2["<b>2. Code</b><br/>Edit + Compile"] --> P3["<b>3. Test</b><br/>Run JUnit"]
    end

    Guard["<b>Guardrails</b><br/>Sandbox · Read/Action Budgets · Dynamic Memory"]
    Tools["<b>Workspace & Tools</b><br/>Files · AST/RAG · Maven"]

    User <--> API
    API --> Pipeline
    Pipeline --> Guard
    Guard --> Tools
```

---

## Benchmarks & Engineering Decisions

| Check | Result | Details |
| :--- | :--- | :--- |
| **Test Suite** | **38 / 38 passing** | Sandbox adversarial tests, FinOps guards, tools, and prompts |
| **Mini-Eval** | **5 / 5 passing** | Real `javac` compilation & self-healing repair ([report](./docs/evals/mini-eval-report.md)) |
| **Full CRUD (From Scratch)** | **$0.35 · ~5–7 min** | Hexagonal Spring Boot CRUD + unit/slice/integration tests (71 calls, 2.15M tokens) |
| **Incremental Feature Cost** | **$0.01–$0.02** | Down from **$0.68** in unbounded runs (**~96% runaway-cost reduction**) |

Architecture Decision Records:
- [ADR-001](./docs/adr/001-finops-selective-truncation.md) — Selective FinOps truncation & circuit breaker
- [ADR-002](./docs/adr/002-hitl-budget-telemetry-and-runtime-isolation.md) — HITL budgets, telemetry & dynamic memory sizing
- [ADR-003](./docs/adr/003-typed-tools-over-raw-shell.md) — Typed cross-platform tools over raw shell commands
- [ADR-004](./docs/adr/004-phased-agent-modes-and-least-privilege.md) — 3-stage pipeline & least-privilege tool binding

---

## Configuration

Essential `.env` variables (see [`.env.example`](./.env.example) for the full list):

| Variable | Default | Purpose |
| :--- | :--- | :--- |
| `LLM_API_KEY` | *(required)* | API key for any OpenAI-compatible provider (or `ollama`) |
| `LLM_BASE_URL` | `https://api.deepseek.com` | Provider endpoint (`api.openai.com/v1`, `localhost:11434/v1`, etc.) |
| `LLM_MODEL` | `deepseek-flash` | Tool-calling model name |
| `AGENT_ALLOWED_PATHS` | `workspace` | Allowed workspace directories (comma-separated) |
| `AGENT_MAX_TOOL_CALLS` | `25` | Write/build action limit per stage (adjustable in UI) |
| `AGENT_MAX_READ_CALLS` | `40` | Read/search limit per stage |

---

## Known Limitations

- **Large Codebases (500+ files):** Uses local in-memory embeddings; incremental indexing and hybrid lexical + vector retrieval (`pgvector` + BM25) are planned for the next Python/LangGraph project.
- **Local Shell Execution:** Filesystem access is strictly sandboxed, while optional shell commands run as the local user; multi-tenant deployments should run inside ephemeral containers.

---

**Demo Guide:** [docs/demo-script.md](./docs/demo-script.md) · **Versioning:** [VERSIONING.md](./VERSIONING.md) · **License:** [MIT](./LICENSE)
