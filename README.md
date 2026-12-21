# Car Repair Station

Web application for a car service station: customers, vehicles, work orders with an enforced lifecycle, a price list of
services and parts, payments and an audit log. Requirements: [`TASK.md`](TASK.md). Plan and progress:
[`context/PLAN.md`](context/PLAN.md), [`context/PROGRESS.md`](context/PROGRESS.md).

- **Backend:** Java 21, Spring Boot 4.2, Maven, PostgreSQL (Flyway migrations), JWT authentication, OpenAPI (springdoc).
- **Frontend:** React + TypeScript + Vite in [`frontend/`](frontend), verified separately from Maven.

## Prerequisites

| Tool | Version | Needed for |
|------|---------|------------|
| JDK | 21 | backend build and run (the Maven wrapper downloads Maven) |
| Node.js / npm | Node >= 22.22.2 (developed with 26.15) | frontend |
| Docker with Compose | any recent | local PostgreSQL; optional for the backend tests (see below) |

On Windows use `.\mvnw.cmd` (PowerShell) or `./mvnw.cmd` (Git Bash) wherever `./mvnw` appears.

## Verify everything

```bash
./mvnw clean verify            # backend gate: unit tests, integration tests, JaCoCo report and coverage check
cd frontend
npm ci                         # once, or after package-lock.json changes
npm run verify                 # frontend gate: lint, typecheck, unit tests, production build
```

`./mvnw clean verify` needs no database and no Docker: tests run against H2 in PostgreSQL mode. The one test that needs
Docker (`PostgresIndexUsageIT`, Testcontainers) is skipped when Docker is not available. Coverage report:
`target/site/jacoco/index.html`.

Optional: `./mvnw -Pfrontend clean verify` also downloads Node into `target/node` and runs `npm ci` and
`npm run verify` in `frontend/`. It is a convenience only; Maven never runs Node by default.

## Run locally

1. Start PostgreSQL (development credentials only, see `compose.yaml`):

   ```bash
   docker compose up -d
   ```

   If port 5432 is taken, choose another one: `POSTGRES_PORT=55432 docker compose up -d`, and give the backend
   `DB_URL=jdbc:postgresql://localhost:55432/carrepair`.

2. Start the backend with the `dev` profile:

   ```bash
   ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
   ```

   It listens on `http://localhost:8080` (`SERVER_PORT=18080` moves it). Health: `GET /actuator/health` returns
   `{"status":"UP"}`. API description: `http://localhost:8080/swagger-ui/index.html` (dev profile).

3. Start the frontend:

   ```bash
   cd frontend
   npm run dev                    # http://localhost:5173, proxies /api to http://localhost:8080
   ```

   When the backend is not on 8080: `BACKEND_URL=http://localhost:18080 npm run dev`.

4. Sign in as the **bootstrap administrator**: `admin` / `dev-admin-password`. The dev profile creates this account
   only while the database holds no login at all; `BOOTSTRAP_ADMIN_USERNAME` and `BOOTSTRAP_ADMIN_PASSWORD` change it.
   Everything else (mechanics and their logins, services, parts, customers, vehicles, customer logins) is created in
   the UI; no manual database work is needed.

Outside the `dev` and `test` profiles there are no defaults for secrets. Set `JWT_SECRET` (at least 32 bytes), the
datasource (`SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`), `STORAGE_ROOT`
(upload directory) and, for the first start, `BOOTSTRAP_ADMIN_USERNAME` / `BOOTSTRAP_ADMIN_PASSWORD`.

## End-to-end test (Playwright)

`frontend/e2e/intake-to-closed.spec.ts` drives the real application in Chromium: intake to Closed as admin with the
mechanic's work, payments and audit log, the customer portal, cancellation (also blocked while a payment exists),
rollback with reason and a vehicle ownership transfer.

```bash
docker compose up -d                       # PostgreSQL must be running
cd frontend
npm run e2e:install                        # once: downloads the Chromium build Playwright uses
npm run e2e
```

Playwright starts the backend (`./mvnw spring-boot:run` with the `dev` profile) and the Vite dev server itself, or
reuses them when they already answer. The tests only need the bootstrap administrator and create all other data with
unique names, so they also run on a database with earlier data. For a run from a fresh database use an empty one, for
example:

```bash
docker exec car-repair-postgres psql -U carrepair -d carrepair -c "CREATE DATABASE carrepair_e2e"
DB_URL=jdbc:postgresql://localhost:5432/carrepair_e2e npm run e2e
docker exec car-repair-postgres psql -U carrepair -d carrepair -c "DROP DATABASE carrepair_e2e"   # backend stopped
```

Ports: `E2E_BACKEND_PORT` (default 8080) and `E2E_FRONTEND_PORT` (default 5173). Admin credentials:
`E2E_ADMIN_USERNAME` / `E2E_ADMIN_PASSWORD` (default: the dev bootstrap admin). Traces and screenshots of failures land
in `frontend/test-results/`.

## Test conventions

- **Backend:** `*Test` classes are plain JUnit 5 / Mockito / AssertJ unit tests run by Surefire (`./mvnw test`);
  `*IT` classes are Spring slice or full-context integration tests run by Failsafe during `verify`
  (`./mvnw verify -Dit.test=HealthEndpointIT`). Integration tests use the `test` profile (H2 in PostgreSQL mode with
  the real Flyway migrations). `ArchitectureTest` enforces the one-way layer dependencies. The coverage gate requires
  80 % line coverage overall and 95 % in `domain`; for targeted runs add `-Djacoco.skip=true`.
- **Frontend:** Vitest + React Testing Library + MSW (`npm run test`), behaviour tested through roles, labels and
  text; every request needs a handler. Playwright end-to-end tests live in `frontend/e2e/` and are not part of
  `npm run verify` because they need the running backend and database.

## Project layout

```
src/main/java/com/epam/carrepair   domain, problem, entity, repository, service, security, web, config
src/main/resources/db/migration    Flyway migrations (vendor-specific ones in db/vendor/)
frontend/src                       api, auth, layout, features/<feature>, test
frontend/e2e                       Playwright end-to-end tests
compose.yaml                       local PostgreSQL 16
```
