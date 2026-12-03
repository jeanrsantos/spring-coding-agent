# Mini-Eval & FinOps Benchmark Report

## 1. Reproducible Mini-Eval Suite (`AgentMiniEvalSuiteTest`)

Run locally or in CI (zero external API keys required):
```bash
./mvnw test -Dtest=AgentMiniEvalSuiteTest
```

| # | Scenario | Capabilities Verified | Validation Method |
| :---: | :--- | :--- | :--- |
| 1 | **Discovery & AST Inspection** | `listProjectStructure`, `listClassMethods` (`JavaParser`), `.env`/`target` filtering | Exact AST signature assertions |
| 2 | **Surgical Refactoring** | `readFile`, `replaceCodeSnippet` | Real `javac` compilation (`exit 0`) |
| 3 | **New Domain Class (DDD/SRP)** | `createFile` creating `InvoiceSummary` record referencing existing class | Multi-file `javac` compilation (`exit 0`) |
| 4 | **Self-Healing Compilation Loop** | Failure detection, `truncateTail` preserving compiler error, surgical repair | `javac` fail → fix → `javac` pass |
| 5 | **Adversarial Security & Telemetry** | `../../.env` block, `rm -rf /` block, `ExecutionMetrics` cost/token tracking | Deterministic block + USD calculation |

---

## 2. FinOps Before vs. After (Week 1 Incident → Week 2 Guardrails)

| Metric | Week 1 Baseline (Unbounded) | Week 2 Hardened (`v0.2.0`) |
| :--- | :--- | :--- |
| **Memory Window** | `100` messages | `40` messages (balanced working memory) |
| **Tool Call Circuit Breaker** | None (runaway loops possible) | `15` calls/task (session state preserved for `"Continue"`) |
| **Build/Terminal Log Handling** | Unbounded stdout/stderr | Tail-truncated at `8,000` chars (preserves trailing `[ERROR]`) |
| **Source Code Reading (`readFile`)** | Unbounded | Full preservation up to `50,000` chars safety ceiling (see `ADR-001`) |
| **Observed Session Cost (`deepseek-flash`)** | **$0.68** (334.8 KB runaway session) vs. **~$0.01–$0.02** (33.5 KB clean CRUD) | Real-time SSE `[METRICS]` bar (`Latency`, `Tool Calls`, `Tokens`, `Est. Cost`) |
