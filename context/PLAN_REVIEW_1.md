# Plan Review

> Reviewed 2026-12-14 (AI-assisted) — plan revision: 2026-12-14 by planner mode 1

## Verdict: REVISE BEFORE IMPLEMENTATION

The plan is detailed and well ordered, but it has three blockers: a layering contradiction, a state-machine path that strands money on cancelled orders, and a frontend that cannot complete the required end-to-end flow. All three can be fixed with a revision (Mode 4). A full re-plan is not needed.

## Decisions needed before revision

The planner may not edit `TASK.md`, so settle these first.

| Question | Recommendation |
|----------|----------------|
| Is a service price per job or per hour? (F5) | Per job; standard hours are informational |
| Does "issues invoices" stay in `TASK.md` §2? (F8) | Remove it |
| Must `mvn clean verify` build the frontend? (F7) | No; reword `TASK.md` §7 (`npm run verify` for the frontend) |
| Can a vehicle change owner? (F6) | Yes; customers see only orders placed under their own name |

> **Resolved 2026-12-14:** all four recommendations accepted and applied to `TASK.md` (§2, §3, §7, §8).

## Findings

| ID | Severity | Dimension | Location | Issue | Suggested fix |
|----|----------|-----------|----------|-------|---------------|
| F1 | blocker | Consistency | Architecture Notes; Inc 1, 9, 19, 21 | DTOs live in `web` and dependencies run `web -> service` only. But Inc 9 puts DTO mapping in services, and `service/workorder/WorkOrderMapper` builds `web/dto/WorkOrder*`. That is `service -> web`: `ArchitectureTest` fails or gets weakened. | Put DTOs or service-level result records under `service`. Also check `security` <-> `web` for a cycle (`AuthController` uses `JwtService`; the 401/403 handlers may reuse `web/error/ProblemTypes`). |
| F2 | blocker | Coverage | Assumptions 9-10; Inc 4, 22, 23; `TASK.md` §4, §6.4 | Pay in `Ready`, roll back to `InProgress`, roll back to `WorkOrder`, cancel: every step is allowed. The result is a terminal `Cancelled` order holding payments that can never be changed, since payments are editable only in `Ready`. Related: removing lines after a rollback can leave an order overpaid, which the plan does not define; "amount <= outstanding" would reject lowering a payment. | Guard E6/E7 with "no payments recorded" (new fact in `TransitionRequest`). Accept any update that lowers a payment; otherwise require amount <= total minus other payments. Test both paths in Inc 23. |
| F3 | blocker | Coverage | Inc 27-36; AC 8 | A fresh database has only the bootstrap admin. No frontend increment creates mechanics, services, parts or customer logins, and no seed data is planned. Inc 36 needs "assign mechanic" and "add service and part" with no manual database work. | Add a frontend increment before 32 for price list, employees and customer accounts. Dev seed data is the cheaper fallback. |
| F4 | major | Consistency | Inc 9, 22, 23; rule §4.3 | `@Version` helps only when the `work_order` row changes. A payment insert or delete does not change it, and Inc 22 never says to lock the order. Parallel payments can overpay; a delete racing `Ready -> Paid` can leave a `Paid` order with a balance. | Define `findByIdForUpdate` as a pessimistic write lock (or force a version increment), require it in Inc 21-23, add a two-thread IT. |
| F5 | major | Assumptions | Assumptions 4-5; Inc 5, 17, 21 | Assumption 4 treats service quantity as hours, which makes `price` an hourly rate. `TASK.md` §3 lists "standard hours, price", and `standard_hours` is stored but never used in pricing. A 50.00 job entered as 1.5 h bills 75.00. The plan also never says part lines snapshot `sale_price`. | Decide in `TASK.md`, then state the rule and test it in Inc 21. |
| F6 | major | Assumptions | Inc 15, 20; Assumption 16; AC 4 | Owner change on `PUT /api/vehicles/{id}` is undefined. If allowed, nothing says the vehicle history endpoint filters by the order's customer, so a new owner may see the previous owner's orders. If not allowed, a sold or wrongly deleted car can never be registered again (unique VIN, no restore). | Allow transfer and filter customer history by `work_order.customer_id`, with tests in Inc 20 and 26. |
| F7 | major | Assumptions | Assumption 21; Inc 36; `TASK.md` §7 | `TASK.md` says everything builds with `mvn clean verify`; the plan leaves the frontend out by default. The planner flagged this for review. | Reword `TASK.md`, or activate the `frontend` profile by default. |
| F8 | major | Coverage | `TASK.md` §2; ROLE-1 | ADMIN "issues invoices" has no increment and no assumption. Only invoice PDFs are out of scope. | Remove it from §2, or add a read-only invoice view. |
| F9 | major | Consistency | Inc 22, 24 vs 26; AC 9 | The payment and photo lists do not mention pagination, but Inc 26 requires `PageResponse` from every collection GET. This surfaces late as rework. | Paginate in 22 and 24; say so for the history endpoints in 20. |
| F10 | major | Ordering | Inc 28-35; Inc 18 | Frontend increments declare no backend dependencies (31 needs the API from 20 but depends on 27 only). Inc 18 uses the `Clock` bean that Inc 15 creates. An implementer cannot trust "Depends on". | Add: 28←14; 29←20; 30←15, 16, 20; 31←20; 32←17, 19, 21; 33←23; 34←25; 35←24. Move `ClockConfig` to Inc 1. |
| F11 | minor | Testability | Inc 1 | "No generated-password warning" cannot be met with only a `SecurityFilterChain`; Spring Boot keeps its default user until a `UserDetailsService`, `AuthenticationProvider` or `AuthenticationManager` bean exists. | Add an empty `InMemoryUserDetailsManager` bean until Inc 11. |
| F12 | minor | Consistency | Inc 10, 19 | The catch-all 500 handler will also catch `AccessDeniedException` from method security and `WorkOrderAccessPolicy`, returning 500 instead of 403. | Map it to 403 explicitly and test it. |
| F13 | minor | Testability | Inc 1, 18, 23, 25 | Transaction behaviour (`MANDATORY`, rollback) is assigned to unit tests, which cannot prove it. Structured logging and request ID have no completion criterion. The index test skips silently without Docker. | Move transaction checks to ITs; add a logging criterion; record that the index test actually ran. |
| F14 | minor | Coverage | Traceability table | 23 of 61 in-scope rows disagree with the increments' "Covers" lines (ROLE-1, BE-1, TR-1, UF-2 to UF-5, among others). | Regenerate the table from the "Covers" lines. |
| F15 | minor | Consistency | Various | (a) No rule or endpoint for disabling accounts; a soft-deleted customer can still log in (13, 14). (b) Inc 36 offers running on H2, which Inc 1 moves to test scope. (c) Inc 11 names a deprecated starter; use `spring-boot-starter-security-oauth2-resource-server`. (d) Inc 12 allows deferring OpenAPI, which `TASK.md` §7 requires. (e) Search is admin-only while §6.6 says "staff". (f) Phone prefix search misses numbers stored with a country code when the local number is typed. | Small local edits. |

## Coverage matrix

| Requirement | Covered by | Status (covered / partial / missing) |
|-------------|------------|--------------------------------------|
| ROLE-1 | 13-25, 33 | partial: invoices missing (F8) |
| SM-2 | 3, 23 | partial: F2 |
| TR-3 | 4, 22, 23 | partial: F4 |
| DM-5 | 5, 7, 17 | partial: F5 |
| BE-8 | 1 | partial: F13 |
| UF-6 | 25, 34, 35 | partial: customer logins only via API (F3) |
| TC-7 | 1, 26, 36 | partial: F7 |
| AC-4 | 11, 13-26 | partial: F6 |
| AC-7 | 5, 8, 25 | partial: index use checked only with Docker (F13) |
| AC-8 | 32, 33, 36 | partial: F3 |
| AC-9 | 10, 26 | partial: F9 |
| Other 50 in-scope rows | see plan table | covered |

## Assumptions

- **Accept:** 1-3, 6-8, 11-15, 17, 20, 22.
- **Change:** 4 and 5 (F5), 9 and 10 (F2), 16 (F6), 21 (F7).
- **Clarify:** 18 and 19 (F15).

## Scope and size

- Nothing from the out-of-scope list is planned.
- 36 increments is heavy for a learning project, though each is well bounded. Inc 35 combines two role UIs and could be split.

## Strengths

- State machine and money logic come early, as pure code, with an exhaustive 8x8 transition test.
- No increment depends on a later one, and there are no cycles in the declared dependencies.
- Completion criteria mostly name concrete tests and observable results.
- Assumptions and risks are written down, including the doubtful ones.
- Object-level authorization has one policy class and a dedicated RBAC matrix test.

## Not verified

The build was not re-run for this review (Maven Central was unreachable). The surefire report in the archive shows 1 test run, 0 failures.

## References

- Spring Boot 4.2.0, Spring Security: https://docs.spring.io/spring-boot/4.2.0/reference/web/spring-security.html
- Deprecated starter: https://central.sonatype.com/artifact/org.springframework.boot/spring-boot-starter-oauth2-resource-server/4.2.0

## Revision Response

> Planner mode 4, 2026-12-14. Full detail in the "Revision log" at the end of `context/PLAN.md`. Plan now has 37 increments (new Increment 32; former 32-36 are 33-37).

| Finding | Decision | What changed or why not |
|---------|----------|-------------------------|
| F1 | accepted | DTOs and `PageResponse` moved to `service/dto`; `CurrentActor` interface in `service`; `problem` leaf package for RFC 7807 building blocks; explicit allowed-dependency table enforced by `ArchitectureTest` (Inc 1); no `security -> web` edge. |
| F2 | accepted | E6/E7 require no recorded payments (`TransitionRequest.hasPayments`, Inc 3, 9, 23); payment update/delete rules in Assumption 10 and Inc 22; both paths tested in Inc 22 and 23. |
| F3 | accepted | New Increment 32 (price list, employees with logins, customer logins); account enable/disable endpoints added to Inc 13 and 14; Inc 37 e2e starts from a fresh database. |
| F4 | accepted | `findByIdForUpdate` is `@Lock(PESSIMISTIC_WRITE)` (Inc 9), mandatory in Inc 19, 21, 22, 23; two-thread ITs added in 9, 21, 22, 23. |
| F5 | accepted | Assumptions 4 and 5 rewritten (flat price per job, whole-number service quantity, parts snapshot `sale_price`); explicit tests in Inc 21 and 33. |
| F6 | accepted | Ownership transfer in Inc 15; immutable `work_order.customer_id`; customer-keyed history in Inc 20; scenarios in Inc 26, 30, 37. Owner-change auditing not added (not required by TASK.md). |
| F7 | accepted | Backend `mvn clean verify`, frontend `npm run verify`; Maven profile optional (Inc 37, Assumption 21). |
| F8 | accepted | No invoice work; ROLE-1 wording and Assumption 23. |
| F9 | accepted | Payments (22), photos (24), histories (20) paginated; `allowed-transitions` is the single documented unpaged exception in the Inc 26 contract test. |
| F10 | accepted | Dependency lines corrected for 26-37; `ClockConfig` moved to Inc 1. |
| F11 | accepted | Empty `InMemoryUserDetailsManager` in Inc 1, replaced in Inc 11. |
| F12 | accepted | `AccessDeniedException` -> 403 and `AuthenticationException` -> 401 in Inc 10, with IT. |
| F13 | partial | Transaction checks moved to ITs (`AuditServiceIT`, `TransitionAtomicityIT`); logging criterion added (`RequestLoggingIT`). The index test still skips without Docker, so Inc 25 requires one recorded run and Inc 26 is not complete without it. |
| F14 | accepted | Traceability regenerated from the final "Covers" lines. |
| F15 | partial | (a), (b), (d), (e) applied; (c) applied but the starter artifact id could not be verified against the 4.2.0 BOM, so Inc 11 asks the implementer to confirm; (f) mitigated (plain and `+` forms searched) with the national-number-only limitation documented rather than removed. |
