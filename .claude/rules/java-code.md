---
paths:
  - "src/main/java/**/*.java"
---

# Java production code

Root package `com.epam.carrepair`. `context/PLAN.md` (Architecture Notes) holds the full dependency table; `ArchitectureTest` enforces it.

## Layers

- `domain` is pure Java: no Spring, no JPA, no other project package. It holds `Role`, `WorkOrderStatus`, `WorkOrderStateMachine`, `Money`, `OrderTotalCalculator`.
- `entity` -> `domain`. `repository` -> `entity`, `domain`. `service` -> `repository`, `entity`, `domain`, `problem`.
- `security` and `web` sit on top of `service`; `service` never depends on `web` or `security`, and `security` never depends on `web`.
- Request/response DTOs live in `service/dto` (services build them; open-in-view is off). Only auth-only DTOs live in `web/dto`.
- Controllers never reach `entity` or `repository`. Nothing depends on `config`.

## Business rules

- All work-order transition guards live in `WorkOrderStateMachine`, one documented rule per edge. No transition `if`s in controllers, services or entities; services pass facts (balance, mechanic assigned, payments recorded) and the machine decides.
- Order totals are computed server-side by `OrderTotalCalculator`; a client-sent total is never trusted.
- Money is `BigDecimal` with scale 2, `RoundingMode.HALF_UP`. Never `double` or `float`.
- Any mutation of an order or its children (line items, payments, transitions) loads the order via `WorkOrderRepository.findByIdForUpdate` inside the transaction.
- Every status change and amount change calls `AuditService.record(...)` in the same transaction. Audit entries are insert-only.
- Customers and vehicles are soft-deleted through an explicit `deleted` flag and explicit repository methods; no global `@SQLRestriction`. The Service price-list entity is named `RepairService`.

## Web and security

- Controllers are thin: map the request, call one service method, return the DTO. Validate with Bean Validation on request DTOs.
- Authorization: `@PreAuthorize` per endpoint plus `WorkOrderAccessPolicy` for object-level rules. Customer visibility keys on `work_order.customer_id`, never on the vehicle's current owner. Read the caller through `CurrentActor`.
- Unauthenticated -> 401, forbidden -> 403, unknown id -> 404. Errors are RFC 7807 `application/problem+json` from the single `@RestControllerAdvice`; do not hand-build error bodies elsewhere.
- Every collection endpoint returns `PageResponse<T>` with capped page size and whitelisted sort fields.
- Never log passwords, tokens or the JWT secret. Use SLF4J parameterised logging; no string concatenation in log calls and no `System.out`.

## Style

- Constructor injection only (Lombok `@RequiredArgsConstructor` is fine). No field injection.
- Prefer records for DTOs and immutable value types. Inject `Clock` instead of calling `Instant.now()` or `LocalDate.now()`.
- Entities do not leak out of the service layer and are never returned from controllers.
- No wildcard imports, no commented-out code, no TODOs without an increment reference.
