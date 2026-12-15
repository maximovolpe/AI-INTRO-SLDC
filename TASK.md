# TASK — Car Repair Station

## 1. Application description

A web application for managing the day-to-day operations of a car service station: customers, vehicles, work orders, services, spare parts and payments. It replaces Excel sheets and paper logs with a single system that keeps a full history per vehicle and gives every work order a transparent, enforced lifecycle.

Scope of this repository phase: skeleton, requirements and plan only. Implementation happens in later phases, increment by increment.

## 2. User roles

| Role | Capabilities |
|------|--------------|
| **ADMIN** (administrator / service advisor) | Full CRUD on customers, vehicles, services, parts, employees. Opens work orders, assigns mechanics, records payments, performs status rollbacks, views audit log. |
| **MECHANIC** | Sees only work orders assigned to them. Records completed jobs (line items), parts consumed, diagnostic notes, photos and time stamps. Can move an order along the work-phase transitions (`InProgress`, `OnHold`, `Ready`). Cannot touch payments, prices or customers. |
| **CUSTOMER** | Vehicle owner. Read-only access to their own vehicles and to the work orders placed under their own name (status, line items, total, payments). A customer never sees orders of a vehicle's previous owner. |

## 3. Domain model

- **Customer** — full name, phone, email, soft-delete flag; has many vehicles and a visit history.
- **Vehicle** — make, model, year, VIN (unique), license plate, mileage, color, photo; belongs to one customer (1 customer → N vehicles); the owner can be changed (ownership transfer), while existing work orders keep the customer they were placed under; soft-delete.
- **WorkOrder (Visit)** — intake date, vehicle, customer complaint, line items, total, status, responsible service advisor, assigned mechanic, diagnostic notes, attached photos.
- **LineItem** — either a Service or a Part reference, quantity, unit price (snapshotted at the time of adding), performer (employee).
- **Service** (price list) — code (unique), name, standard hours (informational only), price (flat price per job, not per hour).
- **Part** — SKU (unique), name, purchase price, sale price.
- **Payment** — amount, date, work order reference.
- **Employee** — role, hourly rate, specialization; linked to a login account.
- **AuditLogEntry** — actor, timestamp, entity type/id, action, old value, new value, reason (for status and amount changes and rollbacks).

## 4. Work order lifecycle (state machine)

Main chain (forward only):

```
Appointment -> WorkOrder -> InProgress -> Ready -> Paid -> Closed
```

Side states:

- **Cancelled** — reachable from `Appointment` or `WorkOrder` only (any stage before `InProgress`); a non-empty reason is mandatory.
- **OnHold (WaitingForParts)** — reachable from `InProgress`; returns to `InProgress`.

Transition rules:

1. Forward moves follow the main chain only; no skipping states.
2. Rollbacks are allowed only for ADMIN and always write an audit log entry with a reason.
3. `Ready -> Paid` is rejected while the outstanding balance (total minus sum of payments) is not zero.
4. `Closed` and `Cancelled` are terminal; no further transitions.
5. All guards live in one state machine service, with one documented rule per edge (no scattered `if`s in controllers or entities).
6. Line items and prices are editable only before `Ready`; after that the total is frozen except through an audited rollback.

## 5. Functional requirements

### Backend (REST, JSON)
- CRUD with validation for Customer, Vehicle, Service, Part, Employee, WorkOrder (and its line items), Payment.
- State machine service as described in section 4.
- Order total calculation: sum of (quantity × unit price) over services and parts, computed server-side; monetary values use `BigDecimal` with 2 decimals.
- Authentication with JWT and role-based authorization (RBAC) per section 2.
- Audit log of who changed the status or the amount, and when; readable by ADMIN.
- Search by customer full name, phone, license plate and VIN.
- Consistent error responses (RFC 7807 problem details), pagination on list endpoints.
- Health endpoint and structured logging.

### Database
- Relational schema managed by migrations.
- Indexes on VIN, license plate and phone.
- Soft-delete for customers and vehicles; historical work orders must remain intact and readable.

### Frontend (web)
- Customer list and customer card with vehicles and visit timeline.
- Vehicle card with full job history, mileage and photos.
- Work order table filterable by status, date range, mechanic and vehicle.
- Work order form: add services from the price list and parts, live total.
- Global search (full name, phone, license plate, VIN).
- Login screen; UI adapts to the role.

## 6. Main user flows

1. **Intake:** advisor finds or creates the customer and vehicle, creates an Appointment, then opens a WorkOrder with the customer's complaint and an assigned mechanic.
2. **Repair:** mechanic starts the order (`InProgress`), records diagnostics, adds services and parts, optionally puts it `OnHold` while waiting for parts, then marks it `Ready`.
3. **Settlement:** advisor registers payments until the balance is zero, moves the order to `Paid`, then `Closed`.
4. **Cancellation:** advisor cancels an order before work starts, giving a reason.
5. **Correction:** administrator rolls an order back one state with a reason; the audit log records it.
6. **Lookup:** staff search by name, phone, plate or VIN and open the vehicle history; a customer logs in and sees only their own orders.

## 7. Technology constraints

- Backend: Java 21, Spring Boot 4.x (current stable line), Maven, Spring Web, Spring Data JPA, Spring Security (JWT), Bean Validation.
- Database: PostgreSQL in all non-test environments (Docker Compose for local development); H2 or Testcontainers for tests; schema managed with Flyway.
- Frontend: React with TypeScript (Vite), in a `frontend/` folder, consuming the REST API.
- Layered architecture with one-way dependencies; domain/business logic must be testable without a container or database.
- Testing: JUnit 5, Mockito/AssertJ for unit tests; integration tests for repositories and REST layer.
- API documented with OpenAPI (springdoc).
- The backend must build with `mvn clean verify` from a clean checkout; the frontend is built and verified separately with `npm run verify` in `frontend/` (Maven does not run Node by default).

## 8. Acceptance criteria

1. `mvn clean verify` passes (backend; `npm run verify` passes for the frontend) and the application starts and answers on the health endpoint.
2. Every transition in section 4 is covered by a unit test, including every rejected transition (skipping states, moving to `Paid` with non-zero balance, leaving a terminal state, non-admin rollback, cancellation without reason).
3. The work order total always equals the sum of its line items, verified by tests with mixed services and parts and decimal prices.
4. Role rules are enforced: a mechanic cannot read another mechanic's orders or create payments; a customer sees only their own data; unauthenticated calls get 401 and forbidden calls 403.
5. Every status change and amount change produces an audit entry with actor, timestamp, old and new value.
6. Soft-deleting a customer or vehicle hides it from default lists and search but keeps its work orders retrievable.
7. VIN and license plate searches use indexes (present in the migrations) and return correct results.
8. The frontend supports the full intake-to-closed flow for an admin user with no manual database work.
9. All list endpoints are paginated and all inputs are validated, with RFC 7807 error bodies.

## 9. Out of scope

- Online payments / payment gateways, real invoice PDF generation and tax rules (a payment is just a recorded amount).
- Inventory and stock management, purchasing from suppliers (parts only carry prices).
- Online customer self-booking, SMS/email notifications.
- Multi-branch / multi-tenant support, internationalization, mobile apps.
- Scheduling optimization and mechanic calendar management.
- Integrations with external VIN decoders or accounting systems.
- Photo storage in cloud services (local file storage is enough).
