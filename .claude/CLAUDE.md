# Car Repair Station

Web application for a car service station: customers, vehicles, work orders with an enforced lifecycle, services, parts, payments and an audit log. Backend: Java 21, Spring Boot 4.x, Maven, PostgreSQL, Flyway. Frontend (later increments): React + TypeScript + Vite in `frontend/`.

## Source of truth

| File | Role | Who may edit |
|------|------|--------------|
| `TASK.md` | Requirements and acceptance criteria | Nobody. Report ambiguities instead of changing it |
| `context/PLAN.md` | Ordered increments, completion criteria, architecture notes and assumptions | `planner` agent; the `implementation` agent only flips an increment's `Status` |
| `context/PROGRESS.md` | What was actually built and tested, per increment | `implementation` agent and `planner` |
| `.claude/rules/*.md` | Path-scoped coding rules (code, tests, configuration, frontend) | Humans, on request |

If code, plan and task disagree, `TASK.md` wins, then `context/PLAN.md`. Surface the conflict; do not resolve it silently.

## Build and test commands

Run from the repository root. On Windows PowerShell use `.\mvnw.cmd` instead of `./mvnw`.

```bash
./mvnw clean verify                       # full backend gate: unit + integration tests + JaCoCo report
./mvnw test                               # unit tests only (*Test, surefire) - fast feedback
./mvnw test -Dtest=WorkOrderStateMachineTest              # one unit test class
./mvnw verify -Dit.test=HealthEndpointIT                  # one integration test class (unit tests also run)
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev     # run against local PostgreSQL (docker compose up -d)
# Frontend, from frontend/ (Maven does not run Node)
npm run verify                            # lint + typecheck + test + build
```

Coverage report: `target/site/jacoco/index.html`. Health check: `GET /actuator/health`.

## Working agreement

- **Work one increment at a time.** An increment is done only when every completion criterion in `context/PLAN.md` is verified and recorded in `context/PROGRESS.md`. Never start the next one.
- **Understand intent first.** A precise small change beats an impressive large one that misses the point.
- **Minimise blast radius.** Smallest change that satisfies the requirement; no refactoring of surrounding code unless asked.
- **Respect existing conventions.** Match the style, naming and structure of the file or module you touch.
- **Make changes traceable.** State trade-offs and surface assumptions. Record plan deviations in `context/PROGRESS.md`.
- **Validate before suggesting.** Check nulls, edge cases, error paths and concurrent access before presenting a solution.
- **Tests accompany changes.** Every behavioural change ships with a new or updated test, or an explicit justification in `context/PROGRESS.md`.
- **Spring Boot 4 is not Boot 3.** Modular starters, `@MockitoBean`, Jackson 3 (`tools.jackson`). Verify imports and starter names against the 4.2.0 BOM instead of copying Boot 3 snippets.

## Constraints

- Do not commit, push or open PRs unless asked. Never use `--no-verify`.
- Never commit secrets: JWT secrets, passwords and database credentials come from configuration or environment variables, never from source.
- Do not add dependencies beyond what the current increment needs; name each new dependency and why in `context/PROGRESS.md`.
- Out of scope per `TASK.md` §9: payment gateways, invoice PDFs, inventory, notifications, multi-tenancy, i18n, calendar scheduling, external integrations.
- A failing test is never "fine": fix it, or stop and report the blocker. The only permitted skip is a Docker-dependent Testcontainers IT, and the skip must be recorded in `context/PROGRESS.md`.

## Architecture principles

- Clearly defined, loosely coupled layers with dependencies in one direction only. The allowed-dependency table lives in `context/PLAN.md` (Architecture Notes) and is enforced by `ArchitectureTest`.
- Domain logic is free of infrastructure and testable without a container or database.
- Cross-cutting concerns (logging, security, validation, transactions) are declarative and uniform, not ad hoc inside business logic.
- Explicit over implicit: dependencies, contracts, error states, data transformations.
- Operability from day one: structured logging, health checks, graceful degradation.

## Quality standards

| Dimension | Expectation |
|-----------|-------------|
| **Correctness** | Edge cases, error paths and boundaries are handled and tested |
| **Readability** | Intent is clear from names; comments explain *why*, never *what* |
| **Testability** | Every unit of business logic can be tested in isolation |
| **Safety** | No unvalidated external input reaches business logic or persistence; no sensitive data logged or exposed |
| **Resilience** | Downstream failures are handled gracefully and do not cascade |
| **Performance** | Memory, threads, connections and I/O are bounded; list endpoints are paginated |

## Path-scoped rules

Detailed rules load automatically when you work on matching files: `.claude/rules/java-code.md`, `java-tests.md`, `configuration.md`, `frontend.md`. They add to this file and never repeat it.
