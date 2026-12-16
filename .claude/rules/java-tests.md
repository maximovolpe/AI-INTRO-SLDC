---
paths:
  - "src/test/**"
---

# Java tests

## Conventions

- `*Test` is a plain JUnit 5 + Mockito + AssertJ test, run by surefire (`./mvnw test`). It starts no Spring context and touches no database.
- `*IT` is a Spring slice or full-context test (`@DataJpaTest`, `@WebMvcTest`, `@SpringBootTest`), run by failsafe during `verify`.
- Tests run with the `test` profile: H2 in PostgreSQL mode, schema created by the real Flyway migrations. Do not use `ddl-auto=create`.
- Mock beans with `@MockitoBean` (Spring Boot 4), not `@MockBean`.
- Test class name = class under test + `Test` / `IT`, in the same package as the class under test.
- Test method names state behaviour and condition: `rejectsPaidTransitionWhileBalanceIsNotZero`. Arrange / act / assert, one behaviour per test. Use AssertJ assertions only.

## What must be tested for real

- Domain logic (state machine, money, total calculation) with plain unit tests and no mocks of project classes. The state machine has an exhaustive status x status x role matrix; every allowed edge and every rejected pair is asserted.
- Transaction behaviour (audit rolls back with a failed change, payment and total consistency, pessimistic locking) with integration tests against a real database, never with mocked repositories. Concurrency tests are non-transactional `@SpringBootTest` classes using two threads.
- Security rules (401, 403, mechanic isolation, customer isolation, including after an ownership transfer) through MockMvc with real filter chain and method security, not by calling services directly.
- Decimal money with mixed services and parts and prices such as `19.99`, `0.01`, `0.005` rounding cases. Never compare `BigDecimal` with `equals`; use `isEqualByComparingTo` or assert the scale explicitly.

## Hygiene

- Tests are independent and order-agnostic; no shared mutable static state, no `Thread.sleep` (use `Clock` or awaiting helpers).
- Time comes from an injected fixed `Clock`, never from the wall clock.
- No `@Disabled`, no empty tests, no assertion-free tests. A test that needs Docker (Testcontainers) skips itself with an explicit assumption and says why in the skip message.
- Fixtures: small builders or factory methods per test class; no large shared SQL dumps.
- When fixing a bug, add the failing test first, then the fix.
