# Payment Gateway (learning project)

A simulated payment gateway built from scratch to learn how payment infrastructure works inside: the payment lifecycle, acquirer routing, idempotency, ledgers, reconciliation and webhooks. Everything is simulated: no real money, no real card data, no real banks. It is not a commercial product.

The detailed rules are in `.claude/rules/` and load automatically. The most important one is in `collaboration.md`: José writes the core code; you review and explain it.

## Where the project is

Last updated 2026-12-10. Update this section when a step is finished or a decision is made.

**Done**
- Stack chosen and project generated (see Stack).
- Base configuration (2026-12-09): two `SecurityFilterChain`s (`/v1/**` stateless and 401 until the API key filter exists; everything else refused except `/actuator/health`), a UTC `Clock` bean, `ArchitectureTest` (ArchUnit), Testcontainers on `postgres:18.7`. 7 tests passed on 2026-12-09. After commit `3b11b01` the code compiles and `ArchitectureTest` passes; the 5 tests that need Docker have no Maven run recorded since then (Docker was off on 2026-12-10).
- Payment state machine designed. Claude's reference design is in `.claude/reference/payment-state-machine.md`, for reviewing only (read the rules at its top).
- First commits made (2026-12-09 and 2026-12-10). Compose: Spring Boot's Compose support stays, pointed at the root file (`spring.docker.compose.file: ../docker-compose.yaml`). The file still has errors (see Open decisions).

**Next steps, in order.** José writes the core parts (see `collaboration.md`); you explain and review.
1. Fill in `docs/payment-state-machine.md`: the diagram and short answers to its 9 questions, in his own words. Still blank.
2. `payment/domain/`: the statuses and allowed transitions in one place, with plain JUnit tests for all 21 transitions and for the rejected moves. Then remove `allowEmptyShould(true)` from the domain rule in `ArchitectureTest`.
3. First Flyway migration (the `payments` table) and its `JdbcClient` repository: transitions as conditional updates, plus a concurrency test (two threads try the same transition, exactly one wins).
4. Merchants and API keys (hashed keys, the filter in the `/v1` chain), then the payment API (create, capture, void) with `Idempotency-Key`.
5. Then continue the "Build deep" list under Scope, from item 2 (simulated acquirers and the router).

Steps 1 to 4 are milestones 1 and 2 of six:
1. Design: states, API, tables.
2. Happy path end to end: authorize, capture, void, refund against one simulated acquirer, with idempotency keys.
3. Failures: timeouts, duplicate answers, declines, no answer; resolving unknown outcomes; a second acquirer with failover.
4. Ledger and reconciliation.
5. Webhooks: outbox, retries with backoff, signatures, dead-letter.
6. Proof: load test, tracing, the README's failure catalogue.

Only after 6: the 3D Secure step, fraud rules with Redis, Kafka, ISO 8583. Done means a public repo, 10 or more catalogued failures each with a test, load-test numbers, 4 or 5 short design notes, and José can explain the whole system in 30 minutes without notes. The whole map (diagram, difficulty per area, one payment's path): https://claude.ai/artifact/K2DfFsmwLNba3qKxZnuepL

**Open decisions**
- Error contract: decide it before steps 1 and 2 (the worksheet's "Error returned" column and the domain's invalid-transition error depend on it). `architecture.md` says RFC 9457 Problem Details with a stable code. Commit `3b11b01` copied LiftSync's `ErrorDTO(message)` instead (no code; the text follows `Accept-Language`) and removed `spring.mvc.problemdetails.enabled`. A standalone MockMvc probe (2026-12-10) showed that malformed JSON, a missing `Idempotency-Key`, a wrong method and an unknown path all return 500, because the `@ExceptionHandler(Exception.class)` catch-all also catches Spring MVC's own exceptions. `ApiException` holds an `HttpStatus`, so a domain error can't extend it without failing `ArchitectureTest`. Recommended: keep the rule (plain-Java domain errors, mapped to `ProblemDetail` plus a `code` in the web layer; English text). Public source: the IETF Idempotency-Key draft (-09) uses Problem Details, with 400 for a missing key, 409 while the first request is still running, and 422 for a key reused with a different body.
- Compose file, still broken: the named volume `postgres` is not declared (`docker compose config` fails), it is mounted at `/var/lib/postgres` (18+ uses `/var/lib/postgresql`), and the healthcheck runs `postgresql ping`, which doesn't exist (PostgreSQL has `pg_isready`), so `docker compose up --wait` (what Spring Boot runs) fails. The `backend` service is an empty JDK image that Spring Boot would also start. In the Makefile, `restart` calls a missing `up` target.
- Other LiftSync code from `3b11b01` that cannot run here: `QueryUtil` (looks for `com.liftsync` frames and is fed by a Hibernate inspector), the `Debug`/`QueryUtil` on-switches (set by a `DebugConfigurer` that doesn't exist), `IpAddressUtil.messageResolver` (static, never set), `SystemLogService` (commented out, inside the `payment` business package), `EmailMessageValidationException`. Recommended: delete them; git keeps them. `QueryUtil` is José's N+1 tool: bring it back for milestone 6 (tracing) with a JDBC-level hook instead of Hibernate's.
- The project name, and whether the GitHub repo is public from day one (recommended: yes).

## Stack

| Layer | Choice |
|---|---|
| Backend | Java 25, Spring Boot 4.2, Maven (`backend/`) |
| Database | PostgreSQL, accessed only with Spring `JdbcClient`; migrations with Flyway |
| Frontend | React 19, TypeScript, Vite, oxlint (`frontend/`) |
| Local infrastructure | Docker Compose (`../docker-compose-dev.yaml`), started by Spring Boot's Docker Compose support |
| Tests | JUnit 5, Testcontainers (real PostgreSQL), ArchUnit; WireMock later |
| Later, when a feature needs them | Redis (fraud counters, rate limits), OpenTelemetry, Prometheus, Grafana, Kafka (only after the outbox works) |

## Layout

- `backend/`: the Spring Boot app, base package `com.github.joselopezz02.gateway`
- `frontend/`: the React app
- `docs/`: short design notes in English, one decision per file (created with the first note)
- `README.md`: overview and the failure catalogue (see `rules/testing.md`)

## Commands

Docker must be running for the app and for the tests. Maven needs JDK 25: in a terminal, `export JAVA_HOME=$(/usr/libexec/java_home -v 25)` first (the machine default is 21).

| What | Command |
|---|---|
| Run the backend (starts PostgreSQL through compose) | `cd backend && ./mvnw spring-boot:run` |
| Backend tests | `cd backend && ./mvnw test` |
| Frontend dev server | `cd frontend && npm run dev` |
| Frontend build (includes the type check) | `cd frontend && npm run build` |
| Frontend lint | `cd frontend && npm run lint` |

## Scope

First scenario: a Spanish online shop requests a €100 Visa payment. The gateway checks fraud rules, optionally asks for 3D Secure, routes the payment to a simulated acquirer, gets the issuer's decision, and later captures it.

Build deep (the core):
1. Payment API and state machine: authorize, capture, void, refund, with idempotency keys.
2. Simulated acquirers that misbehave (timeouts, slow or duplicate answers, declines, unknown outcomes), and a router with failover between two acquirers.
3. A double-entry ledger, plus reconciliation against a simulated settlement file.
4. Webhooks to merchants: outbox, retries with backoff, signatures, dead-letter.

Keep small: 3D Secure (a "requires action" step only, not the full specification), fraud (rules and velocity counters, no machine learning), tokenization (a minimal vault), ISO 8583 (optional, later).

From the start, not as a final phase: failure-injection tests, short design notes in `docs/`, OpenTelemetry tracing once the first acquirer call exists, and a load test with real numbers once the payment API works.

Out of scope: microservices, machine learning, a detailed card-network or issuer simulation, anything commercial. If a change pushes toward these, say so before doing it. The first idea for this project included all four; they were dropped on purpose to keep the core deep.

## Sources to learn from

Public sources only (see `rules/payments-domain.md`).

- Payment lifecycle: Stripe's and Adyen's public API documentation (authorization, capture, cancel or void, refund, reversal).
- Idempotency and ledgers: Stripe's engineering posts on idempotency keys and on its Ledger; Modern Treasury's "Accounting for Developers".
- Open-source code to compare with: Hyperswitch (Rust), Kill Bill (Java), jPOS (ISO 8583 in Java).
