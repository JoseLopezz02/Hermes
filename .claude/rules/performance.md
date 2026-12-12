# Performance rules

José's goal (2026-12-12): the gateway handles **500,000 to 1,000,000 requests a day with low latency**, without overengineering. Check every design, query and review against it.

## What the goal means

| | Value | Where it comes from |
|---|---|---|
| Average | 6 to 12 requests a second | 500,000 and 1,000,000 divided by 86,400 seconds |
| Peak to design for | 120 requests a second | assumption: 10 times the average |
| Latency at the peak | p95 under 100 ms, p99 under 250 ms | proposed by Claude, not measured; the first load test confirms or corrects it |

Latency is the time spent inside the gateway. Report the wait for the acquirer separately: the gateway doesn't control it.

This is a moderate load. One application instance and one PostgreSQL should be enough (an inference until the load test). What breaks first is a connection or a thread held too long, or a query that slows down as the table grows.

## Rules for every change

- **No outside call inside a transaction** (also in `architecture.md`). HikariCP's default pool is 10 connections: with a 2-second acquirer call inside the transaction, the whole gateway does 5 payments a second, less than the average load.
- **Every outside call has a connect timeout and a read timeout.** At 120 requests a second, a 2-second acquirer keeps 240 requests waiting, and Tomcat's default is 200 threads. Decide with the first acquirer (step 4) whether to turn on virtual threads (`spring.threads.virtual.enabled`, `false` by default).
- **A fixed number of queries per request,** and an index for each query that runs on every request. Check it with `EXPLAIN ANALYZE` on a table with about a million rows: with ten rows, every plan is fast.
- **No index without a query that uses it.** Each one makes every insert slower. A primary key or a `UNIQUE` constraint already has its index (PostgreSQL 18 docs, 11.6).
- **Lists are always paginated by key** (`WHERE (created_at, id) < (...) ORDER BY ... LIMIT`), never with `OFFSET` and never without a limit.
- **Correctness wins over speed.** Never drop a lock, a constraint, an idempotency check or an event row to save time, and never decide about money from a cache.
- **The rate limiter protects this goal:** one merchant must not use the capacity of the others (`security.md`).

## Not overengineering

Measure first, then change the one thing the measurement points to. Without a load-test result that shows the need, don't add: a cache, Redis, Kafka, a second instance, read replicas, table partitioning, reactive code or a bigger pool. If José asks for one, say what measurement would justify it.

In a review, name a performance problem only with its scenario: the load, the row count and what runs out.

## Proof

- A short load test at the end of milestone 2, as the baseline; the full one in milestone 6. The tool isn't chosen (ask first, `collaboration.md`).
- Send the peak load for several minutes, to a database that already holds about a million payments, and with at least 10 merchants: a single one would only measure its own rate limit.
- Report p50, p95, p99, requests a second, the error rate, and the machine it ran on. Never report only an average: it hides the slow requests.
- Never write a performance number in the README, the docs or the CV that a saved test run doesn't show.

Checked 2026-12-12 in this project's jars: `DEFAULT_POOL_SIZE = 10` (HikariCP 7.1.0), `server.tomcat.threads.max` 200 and `spring.threads.virtual.enabled` false (Spring Boot 4.2.0).
