---
paths:
  - "pom.xml"
  - "compose.yaml"
  - "src/main/resources/**"
  - "src/test/resources/**"
---

# Configuration, build and database migrations

## Maven

- Java 21, Spring Boot parent 4.2.0. Dependency versions come from the Boot BOM; add an explicit version only when the BOM does not manage the artifact, and record why in `context/PROGRESS.md`.
- Keep the Lombok annotation-processor configuration as it is.
- The build must pass `./mvnw clean verify` from a clean checkout with no running database or Docker. Maven never runs Node by default.
- Surefire runs `*Test`, failsafe runs `*IT`; JaCoCo's report is bound to `verify`.

## Profiles and properties

- `application.properties` holds common settings only: `spring.jpa.open-in-view=false`, `spring.jpa.hibernate.ddl-auto=validate`, actuator exposure limited to `health`, graceful shutdown, structured logging.
- `application-dev.properties` points at the local PostgreSQL from `compose.yaml`. `application-test.properties` (test resources) uses H2 in PostgreSQL mode with Flyway enabled.
- Secrets (JWT signing key of at least 32 bytes, database password, bootstrap admin password) are read from properties bound to environment variables. No secret default outside `dev` and `test`; startup fails fast when a required secret is missing or too short. Never log them.
- Custom settings use the `app.*` prefix and a `@ConfigurationProperties` record with validation, not scattered `@Value`.

## Flyway migrations

- Location `src/main/resources/db/migration`, named `V<n>__<snake_case_description>.sql`. A migration that has been merged is immutable: fix mistakes with a new version, never by editing an old one.
- Portable SQL only (it must run on PostgreSQL and on H2 in PostgreSQL mode): no PostgreSQL-only types or functions, no `CREATE INDEX CONCURRENTLY`.
- Exception: collation-specific indexes (for example `varchar_pattern_ops` for prefix search) may live in `db/vendor/postgresql/`, paired with a same-version file in `db/vendor/h2/` (empty if H2 needs nothing) so both databases keep the same migration history.
- Money columns are `NUMERIC(12,2)`. Foreign keys, `NOT NULL`, `UNIQUE` and `CHECK` constraints are declared in SQL, not left to the application.
- Required indexes: VIN, license plate and phone (see `TASK.md` §5). VIN is unique including soft-deleted rows.
- Every migration is covered by a migration test that runs it against the test database and asserts the objects it creates.
- Schema and entities must agree; `ddl-auto=validate` is the safety net, not a substitute for review.

## Docker Compose

- `compose.yaml` provides PostgreSQL 16 with a named volume and environment defaults for local development only. Credentials in it are development values, never production ones.
