# Testing rules

- JUnit 5. Integration tests use a real PostgreSQL through Testcontainers (`TestcontainersConfiguration`). No H2 or other in-memory database.
- Domain tests are plain unit tests, without a Spring context.
- Every failure the system handles has a test that proves it, and a line in the README's failure catalogue: the failure, how the system handles it, and the test's name.
- Money paths get concurrency tests: two or more threads doing the same thing at the same time (double refund, double capture, the same idempotency key twice).
- Failure tests use the simulated acquirers' failure modes: timeout after sending, slow answer, duplicate answer, decline, unknown outcome.
- `ArchitectureTest` (ArchUnit) keeps `domain/` free of Spring.
- WireMock for acquirer calls once acquirers talk HTTP.
- Before saying something works, run `./mvnw test` and report the result as it is.
