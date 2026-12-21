# Testing rules

- JUnit 6 (Jupiter 6.1.3, same `org.junit.jupiter.api` packages as JUnit 5). Integration tests use a real PostgreSQL through Testcontainers (`TestcontainersConfiguration`). No H2 or other in-memory database.
- Domain tests are plain unit tests, without a Spring context.
- Every failure the system handles has a test that proves it, and a line in the README's failure catalogue: the failure, how the system handles it, and the test's name.
- Money paths get concurrency tests: two or more threads doing the same thing at the same time (double refund, double capture, the same idempotency key twice). The rate limiter gets them too (`security.md`).
- The load test and its targets are in `performance.md`.
- Failure tests use a small fake `Acquirer` in the test code (the app has no simulated bank since 2026-12-16): timeout after sending, slow answer, duplicate answer, decline, unknown outcome.
- `ArchitectureTest` (ArchUnit) keeps `domain/` free of Spring.
- Every SQL statement in the tests lives in `com.gateway.TestRepository` (a bean from `TestcontainersConfiguration`): the rows a test starts from, and the reads that check what the app saved. Those reads use their own SQL, never the app's repositories, so a bug in the code under test can't hide itself. Statuses are plain strings there, so a test can plant a value the enum doesn't have. To read a column that can be NULL, read the row into a record: `JdbcClient`'s `single()` refuses a lone NULL value.
- WireMock for acquirer calls once acquirers talk HTTP.
- Before saying something works, run `./mvnw test` and report the result as it is.
