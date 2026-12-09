# Backend architecture

- One Spring Boot application (a modular monolith) in `backend/`. No microservices.
- Base package `com.github.joselopezz02.gateway`. Packages by business area: `payment` and `acquirer` first; later `ledger`, `webhook`, `fraud`, `vault`. Create a package when its first class is written, not before.

Inside each area:

| Package | Contains | Spring allowed |
|---|---|---|
| `domain/` | Entities, value objects, the state machine, business rules, repository interfaces | No |
| `application/` | Use cases and their transaction boundaries | Yes (`@Transactional`, `TransactionTemplate`) |
| `adapter/web/` | Controllers, request and response records | Yes |
| `adapter/db/` | `JdbcClient` implementations of the repository interfaces | Yes |

## Rules

- `domain/` is plain Java: no Spring, no JDBC, no Jackson, no validation annotations. An ArchUnit test (`ArchitectureTest`) enforces it.
- An area uses another area only through that area's `application/` classes. It never reads another area's tables.
- Use Java 25 features where they make the domain clearer: records, sealed interfaces, pattern matching, exhaustive `switch`.
- Constructor injection only. No field injection. No Lombok.
- Errors leave the API as RFC 9457 Problem Details (`ProblemDetail`), with a stable error code.
- Database transactions are explicit and short. Never call an acquirer or send a webhook inside a database transaction: save the intent, commit, call out, then save the result in a new transaction.
