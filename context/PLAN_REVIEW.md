# Plan Review

> Reviewed 2026-12-15 — plan revision: 2026-12-14 by planner mode 4 (review findings F1-F15)

Previous round (`context/PLAN_REVIEW_1.md`): REVISE BEFORE IMPLEMENTATION (3 blockers, 7 majors, 5 minors). Finding IDs below restart at F1 and refer to this round only.

## Verdict: READY WITH MINOR CHANGES

All three earlier blockers are resolved in the increments, not only in the revision log, and the revision introduced no renumbering errors or stale cross-references. One major remains (prefix search may not use the planned b-tree indexes on PostgreSQL), and it is a local edit to Increments 5/8/25 that does not change the increment structure. The other findings are minor clarifications.

## Verification of the previous round

| Previous finding | Landed in the increments? |
|------------------|---------------------------|
| F1 layering | Yes. Package dependency table in Architecture Notes; DTOs and `PageResponse` in `service/dto`; `CurrentActor` interface in `service`; new leaf package `problem`; the Increment 1 ArchUnit test enforces it. No `service -> web` or `security -> web` edge remains in any file table. |
| F2 stranded payments | Yes. `hasPayments` in Inc 3 and 9; E6/E7 guard and tests in Inc 3; payment update/delete rules in Assumption 10 and Inc 22; refund path tested in Inc 23. |
| F3 no way to create mechanics, catalog, customer logins | Yes. Inc 13 and 14 expose account endpoints, new Inc 32 adds the screens, Inc 37 starts from a fresh database. |
| F4 locking | Yes. `findByIdForUpdate` is `@Lock(PESSIMISTIC_WRITE)` (Inc 9, `WorkOrderLockIT`); required in 19, 21, 22, 23; two-thread ITs in 21, 22, 23. Inc 24 is the one mutation path that does not mention it (F2 below). |
| F5-F8 (TASK decisions) | Yes, consistent with the updated `TASK.md` (flat per-job price, no invoices, separate frontend verify command, ownership transfer keyed on `work_order.customer_id`). |
| F9 pagination | Yes (20, 22, 24; one documented unpaged endpoint, `allowed-transitions`). |
| F10 dependencies | Yes. Every frontend increment now declares backend dependencies; `ClockConfig` is in Inc 1. |
| F11-F15 | Yes, with the partial items described honestly in the revision log. |

Mechanical checks:
- Traceability table versus the "Covers" line of every increment: 61 in-scope rows and 7 out-of-scope rows, no mismatch.
- Dependencies: every "Depends on" points to a lower number; no cycles.
- Increment numbers: all cross-references use the new 1-37 numbering (checked Overview, Architecture Notes, Assumptions 3, 20, 21, Risks, Success Criteria, all "Out:" and "Expected outputs" sentences).
- State machine: 9 forward/side edges plus 4 rollbacks give 13 distinct (from, to) pairs, matching the "13 allowed pairs" in Inc 4.

## Findings

| ID | Severity | Dimension | Location | Issue | Suggested fix |
|----|----------|-----------|----------|-------|---------------|
| F1 | major | Testability | Assumption 18; Inc 5, 8, 25; `TASK.md` §8 AC-7 | Search matches VIN, plate and phone by prefix (`LIKE 'AB%'`) on plain b-tree indexes. On PostgreSQL with a non-C collation (the default for the official image and most installs) a plain b-tree index is not used for `LIKE 'prefix%'`; it needs `text_pattern_ops` / `varchar_pattern_ops` or a `"C"` collation. Migrations are meant to be portable SQL that also runs on H2, which cannot express that. `PostgresIndexUsageIT` sets `enable_seqscan=off`, so it can pass with a full index scan that has a filter, and AC-7 would be reported as met while real queries scan the table. | Decide one of: (a) a PostgreSQL-only index migration (Flyway vendor location) using pattern ops, with the H2 test profile skipping it; (b) rewrite prefix matching as a range predicate and assert it; (c) make VIN/plate lookups exact-match and keep prefix for phone only. In all cases make the Inc 25 test assert an `Index Cond` on the column (not just an index name or a `Filter`), and say so in Assumption 18. |
| F2 | minor | Consistency | Inc 24; Architecture Notes (Persistence) | Architecture Notes say every mutation of an order loads it through `findByIdForUpdate`, but Inc 24 (`DiagnosticsService`, photo service) does not mention it. Criteria test notes rejected in `Closed`/`Cancelled` only, while the scope says "not after `Paid`" and Assumption 12 says "before `Paid`". | Add the lock to Inc 24's tasks and add `Paid` (and `Ready` allowed) to the notes test. |
| F3 | minor | Assumptions | Assumptions 4, 5, 9, 10; Inc 3, 21, 22; `TASK.md` §4 | Business rules the planner added that `TASK.md` does not state: whole-number service quantity, ADMIN-only unit price override, cancellation rejected while payments exist, payments only while `Ready`, `blockedReason` on `allowed-transitions`. None contradicts `TASK.md`, but the cancel rule changes the state machine that AC-2 tests. | Owner to confirm. If kept, add the cancel-with-payments rule to `TASK.md` §4 so it has a source; drop whichever extras you do not want before implementation. |
| F4 | minor | Assumptions | Assumptions 16, 22 | Two decisions are still open from the revision: a soft-deleted vehicle keeps its VIN reserved and cannot be restored (a wrongly deleted car needs manual database work), and tokens stay valid up to 60 minutes after an account is disabled or its customer is soft-deleted, so a deleted customer can still read orders until expiry. | Owner decision; either accept and keep the notes, or plan a restore endpoint and a short TTL or token check on `enabled`. |
| F5 | minor | Consistency | Inc 19, 22; Inc 34 | Inc 19 says `PUT /api/work-orders/{id}` is allowed "until `Ready`" but the test says "after `Ready` rejected": unclear whether `Ready` itself is editable. Inc 22 gives `DELETE ...payments/{pid}?reason=` a reason parameter but never says it is mandatory or tests it, while Inc 34 expects a reason dialog. | State the exact statuses for PUT; say whether the delete reason is required and test it (400 when blank). |
| F6 | minor | Assumptions | Inc 13, 14, 15 | Not specified: soft-deleting a customer or vehicle that still has open (non-terminal) orders, and deactivating or deleting a mechanic who has assigned open orders. Both are likely implementation questions. | One sentence each in the assumptions: allowed or 409, and what happens to the open orders. |
| F7 | minor | Scope | Inc 21, 32, 33, 37; `PROGRESS.md` | Inc 32 (price list, parts, employees, customer logins) and Inc 37 (four Playwright scenarios, Maven profile, README) are each several sittings; 21 and 33 are already size L. Separately, `PROGRESS.md` still says to start Increment 1 "with the `implementation` agent", and only `planner.md` exists under `.claude/agents/`. | Split 32 into catalog screens and employee/customer-account screens if it runs long; fix the `PROGRESS.md` wording or add the agent. |

## Coverage matrix

| Requirement | Covered by | Status (covered / partial / missing) |
|-------------|------------|--------------------------------------|
| ROLE-1, ROLE-2, ROLE-3 | 11, 13-26, 32-36 | covered |
| DM-1 to DM-9 | 5-9, 13-24 | covered |
| SM-1 to SM-3, TR-1 to TR-6, BE-2 | 3, 4, 21, 22, 23 | covered (cancel-with-payments guard is an assumption, F3) |
| BE-1, BE-3, BE-4, BE-5, BE-7, BE-8 | 1, 10, 11, 13-26 | covered |
| BE-6 | 25 | covered |
| DB-1, DB-3 | 5, 6, 8, 14, 15, 19, 20, 26 | covered |
| DB-2, AC-7 | 5, 8, 25 | partial: prefix search may not use the indexes (F1) |
| FE-1 to FE-6 | 20, 25, 27-36 | covered |
| UF-1 to UF-6 | 14, 15, 19-25, 28-37 | covered |
| TC-1 to TC-7 | 1, 2, 3, 5, 8, 11, 12, 26, 27, 37 | covered |
| AC-1 to AC-6, AC-8, AC-9 | see plan table | covered |
| OOS-1 to OOS-7 | not planned | none planned (checked) |

## Assumptions

- **Accept:** 1-3, 6-8, 11-15, 17, 20, 21, 23.
- **Accept, owner to confirm:** 4, 5, 9, 10 (F3), 16, 22 (F4).
- **Clarify:** 18 (F1), 12 and 19 (minor wording, see F2).

## Scope and size

- Nothing from the out-of-scope list is planned.
- 37 increments is heavy for a learning project, but each is bounded and every increment declares its dependencies.
- Planner additions beyond `TASK.md` are small and listed in F3.

## Strengths

- State machine and money logic come first as pure code with an exhaustive 8x8 transition test and a 13-edge catalogue.
- Package rules are enforced by a test (`ArchitectureTest`), not just described.
- The concurrency story is concrete: pessimistic lock, two-thread tests, and the explicit rule that payment changes lock the order.
- Cancel/refund and ownership-transfer paths have tests at service, IT, RBAC-matrix and end-to-end level.
- The end-to-end increment starts from a fresh database with only the bootstrap admin, which is what AC-8 asks for.
- The revision log is honest about partial fixes (F13, F15) and about what could not be verified.

## Not verified

- The build was not run for this review; no code exists beyond the skeleton.
- The OAuth2 resource-server starter artifact id for Boot 4.2.0 and a Boot 4-compatible springdoc version are left for the implementer to confirm (Inc 11 and 12 say so).
