# Spring Coding Agent

[![Java 17](https://img.shields.io/badge/Java-17-orange.svg)](https://adoptium.net/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.0-6DB33F.svg)](https://spring.io/projects/spring-boot)
[![LangChain4j](https://img.shields.io/badge/LangChain4j-0.36-blue.svg)](https://docs.langchain4j.dev/)
[![CI](https://github.com/jeanrsantos/spring-coding-agent/actions/workflows/ci.yml/badge.svg)](https://github.com/jeanrsantos/spring-coding-agent/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](./LICENSE)

An autonomous, sandboxed **Java 17 + Spring Boot + LangChain4j** software engineering agent designed with **deterministic security guardrails**, **FinOps cost governance**, **automated 3-stage phased execution (`Plan → Approve → Code → Test`)**, **real-time SSE observability**, and a minimalist **Antigravity-inspired web UI**.

---

## Why This Project Exists

Most LLM coding-agent demos rely on prompt-only rules ("please don't edit outside this folder"), dump unbounded build logs into context, and expose raw shell commands. **Spring Coding Agent** demonstrates how to engineer an autonomous coding agent with production-grade Enterprise Java discipline:

- **Deterministic Sandbox in Code (`WorkspaceSandboxGuard`):** Canonical path normalization (`toAbsolutePath().normalize()` + `toRealPath()` anti-symlink escape), directory whitelist, sensitive file blocklist (`.env`, `.git`, private keys), and strict `sessionId` validation (`^[a-zA-Z0-9_-]{1,64}$`).
- **Automated 3-Stage Pipeline with Least Privilege:**
  - **Stage 1 (`PLAN`):** Strictly **read-only** bean — write, build, and shell tools are never bound to the LLM. Produces a plan + `Recommended maxToolCalls` and pauses for 1-click Human-in-the-Loop approval.
  - **Stage 2 (`CODE`):** Isolated memory (`<id>_code`) and fresh budget — implements production code and validates with `runMavenCompile`.
  - **Stage 3 (`TEST`):** Isolated memory (`<id>_test`) and fresh budget — writes/updates JUnit tests and validates with `runMavenTests`.
- **FinOps Guardrails (`ExecutionBudgetGuard` + `MemoryWindowSizer`):** Selective truncation (tail-retention for build logs, full source-file preservation up to 50k safety cap), split `Reads` vs. `Actions` budgets, interactive HITL continuation modal, and workspace-aware dynamic memory sizing (`clamp(files + 35, 40, 90)`).
- **Typed Cross-Platform Tools over Raw Shell:** Dedicated Java tools (`readFileRange`, `listClassMethods` via `JavaParser` AST, `searchExactText`, local RAG embeddings, `runMavenCompile`, `runMavenTests` with host `mvnw` fallback and `JAVA_HOME/bin` injection).
- **Real-Time Observability UI:** Light/Dark theme, collapsible `Worked for` activity tree with `+added / -removed` diff counters, expandable terminal boxes, sandboxed clickable file preview (`GET /api/agent/file`), live `[PROGRESS]` & cumulative `[METRICS]` telemetry, and Web Speech API voice dictation.

---

## Architecture Overview

```mermaid
flowchart TD
    UI["Web UI (index.html)<br/>Activity Tree · File Preview · HITL Modals · Voice"]
    API["AgentController (REST + SSE)<br/>POST /api/agent/execute · GET /stream/{id} · GET /file"]

    subgraph Pipeline["Automated 3-Stage Orchestration (AiConfig)"]
        PLAN["Stage 1: PLAN Bean<br/>Read-Only Tools Only"]
        CODE["Stage 2: CODE Bean<br/>Write + Compile"]
        TEST["Stage 3: TEST Bean<br/>Tests + Verify"]
    end

    subgraph Guardrails["Deterministic Guardrails & FinOps"]
        SB["WorkspaceSandboxGuard<br/>Canonical Path + Symlink + Blocklist"]
        BG["ExecutionBudgetGuard<br/>Split Read/Action Budgets + Selective Truncation"]
        MW["MemoryWindowSizer<br/>Dynamic Window: clamp(files + 35, 40, 90)"]
        PC["PromptComposer<br/>core-agent.md + java-spring.md / general-dev.md"]
    end

    subgraph Tools["SRP Typed Tools"]
        FS["FileSystemTools / ReadOnlyFileTools"]
        NAV["CodeNavigationTools<br/>JavaParser AST + Local AllMiniLmL6V2 RAG"]
        BLD["BuildTools<br/>Maven Compile/Tests + Controlled Terminal"]
    end

    UI <-->|HTTP / SSE| API
    API --> PLAN
    PLAN -->|1-Click HITL Approval| CODE
    CODE --> TEST
    Pipeline --> PC
    Pipeline --> MW
    Pipeline --> Tools
    Tools --> SB
    Tools --> BG
```

---

## Architectural Decision Records (ADRs)

Every major engineering trade-off is documented as an ADR in `docs/adr/`:

| ADR | Topic | Key Outcome |
| :--- | :--- | :--- |
| [ADR-001](./docs/adr/001-finops-selective-truncation.md) | Selective FinOps Truncation & Circuit Breaker | Tail-truncate noisy Maven/terminal logs (`8,000` chars) while preserving full source files (`50,000` chars ceiling) to avoid partial-class hallucinations. |
| [ADR-002](./docs/adr/002-hitl-budget-telemetry-and-runtime-isolation.md) | HITL Budget Control, Cumulative Telemetry & Dynamic Memory | Per-task override, split `Reads` (`40`) vs. `Actions` (`25`) budgets, `MemoryWindowSizer`, live `[PROGRESS]` + cumulative `[METRICS]`. |
| [ADR-003](./docs/adr/003-typed-tools-over-raw-shell.md) | Typed Cross-Platform Tools over Raw Shell | Added `readFileRange` and `runMavenTests` with anti-injection validation and host `mvnw` fallback, replacing fragile OS-specific shell pipes. |
| [ADR-004](./docs/adr/004-phased-agent-modes-and-least-privilege.md) | Automated 3-Stage Pipeline & Least-Privilege Binding | `Plan (Read-Only) → Approve → Code → Test` with isolated stage memory (`_plan`, `_code`, `_test`) and non-existent write tools during planning. |

---

## Verified Benchmarks & Eval Results

Full report: [docs/evals/mini-eval-report.md](./docs/evals/mini-eval-report.md)

| Metric | Result |
| :--- | :--- |
| **Automated Test Suite (`./mvnw clean test`)** | **38 / 38 passing** (9 suites: Sandbox Adversarial, Mini-Eval, FinOps Budget, Metrics, Memory Sizer, Prompts, FS/AST/Build Tools) |
| **Reproducible Mini-Eval (`AgentMiniEvalSuiteTest`)** | **5 / 5 passing** with real `javac` compilation (discovery/AST, surgical refactor, DDD record creation, self-healing error repair, adversarial blocks) |
| **FinOps Cost Reduction (`deepseek-flash`)** | Unbounded Week 1 session: **$0.68** (`334.8 KB`) → Hardened multi-turn CRUD + 43/43 tests + live HTTP smoke test: **$0.011–$0.021** (**~96% runaway-cost reduction**) |

---

## Quick Start

### Prerequisites
- **Java 17+** (or **Docker** / Docker Compose)
- Any **OpenAI-compatible LLM API key** (DeepSeek, OpenAI, Groq, OpenRouter) or **local Ollama** (`http://localhost:11434/v1`)

### Option 1: Run Locally
```bash
git clone https://github.com/jeanrsantos/spring-coding-agent.git
cd spring-coding-agent

cp .env.example .env
# Edit .env and set LLM_API_KEY (and optional LLM_BASE_URL / LLM_MODEL)

./mvnw spring-boot:run
```
*(On Windows PowerShell, use `.\mvnw.cmd spring-boot:run`.)*

Open **`http://localhost:8080`**, verify the target directory (`workspace`), and run your first task in **Pipeline** mode.

### Option 2: Run with Docker Compose
```bash
cp .env.example .env
# Edit .env with your LLM_API_KEY

docker compose up --build
```

### Run Tests & Mini-Eval (No API Key Required)
```bash
./mvnw clean test
```

---

## Configuration (`.env` / `application.yml`)

| Variable | Default | Description |
| :--- | :--- | :--- |
| `LLM_API_KEY` | *(required)* | API key for the OpenAI-compatible provider (or `ollama` for local) |
| `LLM_BASE_URL` | `https://api.deepseek.com` | OpenAI-compatible endpoint (`https://api.openai.com/v1`, `http://localhost:11434/v1`, etc.) |
| `LLM_MODEL` | `deepseek-flash` | Model identifier supporting tool calling |
| `AGENT_PROFILE` | `java-spring` | Prompt profile in `src/main/resources/prompts/profiles/` (`java-spring` or `general-dev`) |
| `AGENT_ALLOWED_PATHS` | `workspace` | Comma-separated sandbox whitelist of directories |
| `AGENT_MAX_TOOL_CALLS` | `25` | Per-stage write/build/terminal action budget (overridable in UI `1–100`) |
| `AGENT_MAX_READ_CALLS` | `40` | Dedicated per-stage read/search budget |
| `AGENT_DYNAMIC_MEMORY_WINDOW` | `true` | Automatically sizes memory window via `clamp(files + 35, 40, 90)` |

---

## Known Limitations & Roadmap

- **Large Enterprise Codebases (500+ files):** Parallel full-project reads work well for small/medium repositories, and local `InMemoryEmbeddingStore` indexes `.java` files on boot. Scaling to 500+ file codebases with incremental indexing and hybrid lexical + vector retrieval (`pgvector` + BM25 + RRF) is being built next in **Project 2 (Python + LangGraph + MCP)**.
- **Multi-Tenant Shell Isolation:** `WorkspaceSandboxGuard` enforces filesystem boundaries deterministically, while `runTerminalCommand` runs under the host OS user for local developer convenience. Multi-tenant production deployments should isolate shell execution inside ephemeral, network-restricted containers.
- **Stateful Graph Orchestration:** The 3-stage pipeline (`Plan → Approve → Code → Test`) is intentionally lightweight in Spring Boot; full stateful multi-agent graphs with PostgreSQL checkpoints and native `interrupt/resume` are planned for Project 2.

---

## Versioning & License

- Follows [Semantic Versioning 2.0.0](./VERSIONING.md) (`v0.1.0` → `v0.2.0` → `v1.0.0`).
- Licensed under the [MIT License](./LICENSE).
