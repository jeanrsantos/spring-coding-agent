# ADR-003: Typed Cross-Platform Tools Over Raw Shell Commands

- **Status:** Accepted
- **Date:** 2026-12-03
- **Related:** [ADR-001](./001-finops-selective-truncation.md), [ADR-002](./002-hitl-budget-telemetry-and-runtime-isolation.md)

---

## Context

Live activity traces revealed that relying on prompt rules alone to restrict shell usage is probabilistic and fragile. When the agent lacked dedicated tools for common developer actions, it fell back to `runTerminalCommand` and wasted tool calls on OS-specific or blocked shell patterns:
- `mvn -o -Dtest=... test 2>&1 | tail -40` failed on Windows `cmd.exe` (`exit code 255`) because `tail` is a Unix utility.
- `type target\smoke-run.log` and `node -e "readFileSync(...)"` were used to inspect log slices instead of sandboxed file reading.
- `curl` triggered sandbox blocks, causing the agent to write ad-hoc `.bat` / `.mjs` wrapper scripts.

---

## Decision

Adopt the **Typed Tools over Raw Shell** pattern (matching production coding agents and MCP tool design):

1. **Replace fragile shell patterns with deterministic, cross-platform Java tools:**
   - `FileSystemTools.readFileRange(filePath, startLine, endLine)` — replaces `head`, `tail`, `cat`, and `type` while enforcing `WorkspaceSandboxGuard`.
   - `BuildTools.runMavenTests(directory, testFilter)` — replaces raw `mvn test | tail` with automatic host Maven wrapper fallback, `JAVA_HOME/bin` injection, strict regex validation of `testFilter` (`^[a-zA-Z0-9_.*#,-]+$`) against command injection, and `truncateTail` diagnostics.
   - `CodeNavigationTools.searchExactText(query)` — replaces `grep` / `findstr` while ignoring `target/`, `node_modules/`, and `.env`.
2. **Treat `runTerminalCommand` as a last resort** and instruct the agent in `core-agent.md` to prefer typed tools and avoid unsolicited smoke-test scripts once `runMavenCompile` / `runMavenTests` pass.

---

## Consequences

- **Positive:** Cross-platform reliability across Windows, Linux, and Docker containers; deterministic sandbox and injection protection; ~50–60% fewer wasted tool calls and significantly lower latency.
- **Trade-off:** Adding new specialized workflows (e.g., local HTTP endpoint checks) requires adding a small typed tool (such as a localhost-only `httpLocalCheck`) rather than relying on arbitrary shell utilities.
