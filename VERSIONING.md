# Versioning & Release Guidelines

This repository follows **[Semantic Versioning 2.0.0 (SemVer)](https://semver.org/)** combined with **[Conventional Commits](https://www.conventionalcommits.org/)**.

---

## 1. Version Format (`vMAJOR.MINOR.PATCH`)

- **MAJOR (`X.0.0`):** Incompatible API, configuration, or sandbox contract changes.
- **MINOR (`0.X.0`):** Backward-compatible new features or architectural milestones (e.g., telemetry, FinOps guardrails, mini-eval suite).
- **PATCH (`0.0.X`):** Backward-compatible bug fixes, security hardening, refactoring, or documentation updates.

### Pre-1.0 Convention (`0.x.y`)
While the project is under active milestone development (Weeks 1–3):
- `v0.1.0` — Clean architecture, externalized prompts, SRP tools, deterministic workspace sandbox, Docker setup, and voice input.
- `v0.2.0` — Unit test coverage, FinOps guardrails (truncation + circuit breaker), SSE execution telemetry, and reproducible mini-evals.
- `v1.0.0` — First public production-ready portfolio release (architectural README, demo, verified eval metrics).

---

## 2. Conventional Commits → Version Bump

| Commit Prefix | Impact | SemVer Bump |
| :--- | :--- | :---: |
| `fix:`, `perf:`, `refactor:`, `security:` | Bug fixes, optimizations, internal cleanup | **PATCH** |
| `feat:` | New capability or endpoint | **MINOR** |
| `feat!:` / `BREAKING CHANGE:` | Breaking API, config, or prompt contract change | **MAJOR** |
| `docs:`, `test:`, `chore:`, `ci:` | Non-runtime changes (no standalone release required) | — |

---

## 3. Release Checklist

Before tagging a new version on `main`:
1. Ensure the working tree is clean (`git status`) and all tests pass (`./mvnw clean test`).
2. Confirm no secrets (`.env`) or sensitive paths are tracked (`git ls-files .env`).
3. Update `<version>` in `pom.xml` to match `X.Y.Z` (without `-SNAPSHOT`).
4. Commit the version bump:
   ```bash
   git commit -m "chore(release): prepare vX.Y.Z"
   ```
5. Create an **annotated Git tag**:
   ```bash
   git tag -a vX.Y.Z -m "Release vX.Y.Z - <short milestone summary>"
   ```
6. Push `main` and the tag to `origin`:
   ```bash
   git push origin main
   git push origin vX.Y.Z
   ```

---

## 4. Tag & Branch Rules

- Always use **annotated tags** (`git tag -a`) rather than lightweight tags so author, date, and release notes are recorded in Git history.
- Never move or rewrite a published tag; if a release has a defect, ship a new **PATCH** version (`vX.Y.(Z+1)`).
- Keep `main` always releasable (compiles cleanly and passes the full test suite).
