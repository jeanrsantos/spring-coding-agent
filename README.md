# Spring Coding Agent

[![Java 17](https://img.shields.io/badge/Java-17-orange.svg)](https://adoptium.net/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.0-6DB33F.svg)](https://spring.io/projects/spring-boot)
[![LangChain4j](https://img.shields.io/badge/LangChain4j-0.36-blue.svg)](https://docs.langchain4j.dev/)
[![CI](https://github.com/jeanrsantos/spring-coding-agent/actions/workflows/ci.yml/badge.svg)](https://github.com/jeanrsantos/spring-coding-agent/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](./LICENSE)

A local, sandboxed AI coding agent built with **Java 17, Spring Boot, and LangChain4j**.  
Give it a task on a codebase inside `workspace/`, review its plan, and watch it implement, compile, and test changes in real time.

---

## How It Works

The agent runs an automated **3-stage pipeline** with a human checkpoint before any file is modified:

1. **Plan (Read-Only):** Explores the project using read-only tools only — write and build tools are physically disabled. Proposes an implementation plan and pauses for your approval.
2. **Code (1-Click Approve):** Creates/edits source files in an isolated memory window and verifies compilation (`mvn compile`).
3. **Test (Automated):** Switches to a fresh memory window, writes or updates unit tests, and runs `mvn test`.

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

## Key Capabilities

- **Deterministic Sandbox:** Path-traversal protection, symlink resolution, and a sensitive-file blocklist (`.env`, `.git`, keys) enforced in Java — not just in prompts.
- **FinOps Cost Controls:** Separate budgets for `Reads` and `Actions`, selective log truncation (preserves full source files, trims noisy build logs), dynamic memory sizing, and an interactive continuation modal if a budget is hit.
- **Typed Code Tools:** AST method inspection (`JavaParser`), line-range reads, exact search, local vector search (`AllMiniLmL6V2`), and cross-platform Maven compile/test runners.
- **Live Observability UI:** Light/Dark web interface with SSE streaming, collapsible activity tree (`+added / -removed` diffs), clickable file preview, live token/cost telemetry, and voice input.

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
| **Cost Control** | **~96% reduction** | Unbounded run: **$0.68** → Hardened CRUD + tests: **$0.011–$0.021** (`deepseek-flash`) |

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
