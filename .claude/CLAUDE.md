# Payment Gateway (learning project)

A simulated payment gateway built from scratch to learn how payment infrastructure works inside: the payment lifecycle, acquirer routing, idempotency, ledgers, reconciliation and webhooks. Everything is simulated: no real money, no real card data, no real banks. It is not a commercial product.

The detailed rules are in `.claude/rules/` and load automatically. The most important one is in `collaboration.md`: José writes the core code; you review and explain it.

## Stack

| Layer | Choice |
|---|---|
| Backend | Java 25, Spring Boot 4.2, Maven (`backend/`) |
| Database | PostgreSQL, accessed only with Spring `JdbcClient`; migrations with Flyway |
| Frontend | React 19, TypeScript, Vite, oxlint (`frontend/`) |
| Local infrastructure | Docker Compose (`../docker-compose.yaml`), started by Spring Boot's Docker Compose support |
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

Out of scope: microservices, machine learning, a detailed card-network or issuer simulation, anything commercial. If a change pushes toward these, say so before doing it.
