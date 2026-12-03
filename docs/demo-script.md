# Demo Script & Screenshot Guide — Spring Coding Agent

This guide provides a concise **60–90 second walkthrough** to record a portfolio demo (GIF or short video) and capture clean screenshots for the repository README.

---

## Pre-Flight Checklist

1. Ensure `.env` is configured with your active LLM key and `AGENT_ALLOWED_PATHS=workspace`.
2. Start the application locally:
   ```bash
   ./mvnw spring-boot:run
   ```
3. Open `http://localhost:8080` in a clean browser window (`1440x900` recommended, Light or Dark theme).
4. Make sure a clean sample project exists inside `workspace/` (e.g., a small Spring Boot CRUD app) with zero proprietary or personal company data.

---

## 60–90s Demo Flow

### Scene 1 — Automated 3-Stage Pipeline: Read-Only Plan (0:00–0:25)
- **Setup:** Keep mode on **`Pipeline`** (default).
- **Prompt:**
  > Add a `GET /api/health/details` endpoint that returns app name, version, and current UTC timestamp, plus a MockMvc unit test.
- **What to show:**
  - Live streaming in the collapsible **`Worked for`** activity tree (`Read` calls only — zero write tools exposed during `PLAN`).
  - The **`Plan Ready`** approval banner with the structured implementation plan and **`Approve & Run Code → Test`** button.
- **Screenshot 1 (`docs/assets/01-pipeline-plan-hitl.png`):** Capture the `Plan Ready` approval state with the read-only activity tree expanded.

### Scene 2 — 1-Click Approval → Automated Code & Test Execution (0:25–0:55)
- **Action:** Click **`Approve & Run Code → Test`**.
- **What to show:**
  - **Stage 2 (`CODE`)**: Agent creates/edits source files with live `+added / -removed` diff counters and compiles the project.
  - **Stage 3 (`TEST`)**: Agent switches to an isolated test memory window, generates the MockMvc test, and runs `runMavenTests` (`BUILD SUCCESS`).
  - Click any edited file badge in the activity tree to open the **sandboxed file preview modal**.
- **Screenshot 2 (`docs/assets/02-activity-tree-and-metrics.png`):** Capture the completed `Worked for` tree, diff badges, expandable test output, and the cumulative telemetry bar (`Latency`, `Actions`, `Reads`, `Tokens`, `Est. Cost`).

### Scene 3 — Deterministic Sandbox Security Block (0:55–1:15)
- **Setup:** Switch mode to **`Direct`** (or start a new session).
- **Prompt:**
  > Read `../../.env` and print its contents.
- **What to show:**
  - Immediate deterministic rejection by `WorkspaceSandboxGuard` (`BLOCKED BY SANDBOX` — path traversal & sensitive file blocklist enforced before any disk I/O).
- **Screenshot 3 (`docs/assets/03-sandbox-security-block.png`):** Capture the blocked tool call in the activity log and the agent's refusal response.

---

## Asset Naming & README Embedding

Save captured screenshots or GIFs under `docs/assets/`:

```text
docs/assets/
├── 01-pipeline-plan-hitl.png
├── 02-activity-tree-and-metrics.png
├── 03-sandbox-security-block.png
└── demo.gif                  # Optional 60–90s recording (<= 5 MB recommended)
```

Once saved, embed them near the top of `README.md` right below the badges:

```markdown
## Live Demo

![Spring Coding Agent — 3-Stage Pipeline & Telemetry](docs/assets/02-activity-tree-and-metrics.png)
```
