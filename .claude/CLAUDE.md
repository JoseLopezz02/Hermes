# Payment Gateway (learning project)

A simulated payment gateway built from scratch to learn how payment infrastructure works inside: the payment lifecycle, acquirer routing, idempotency, ledgers, reconciliation and webhooks. Everything is simulated: no real money, no real card data, no real banks. It is not a commercial product.

The detailed rules are in `.claude/rules/` and load automatically. The most important one is in `collaboration.md`: José writes the core code; you review and explain it.

## Two goals in every change

José set both on 2026-12-12. Keep them in mind in every design, answer and review, without overengineering:
1. **Solid at 500,000 to 1,000,000 requests a day, with low latency.** What that means in numbers, the rules and the proof: `rules/performance.md`.
2. **A thread-safe rate limit per merchant on every API request,** so that no merchant can overload the gateway with unnecessary calls. The design: `rules/security.md`. Built by José on 2026-12-12; only its API test is missing (step 1b below).

## Where the project is

Last updated 2026-12-13. Update this section when a step is finished or a decision is made.

**Done**
- Stack chosen and project generated (see Stack).
- Base configuration (2026-12-09): two `SecurityFilterChain`s (`/api/v1/**` stateless and 401 until the API key filter exists; everything else refused except `/actuator/health`), a UTC `Clock` bean, `ArchitectureTest` (ArchUnit), Testcontainers on `postgres:18.7` and `redis:7` (the same images as compose). On 2026-12-11: all 7 tests pass.
- Claude's reference design for the payment state machine (2026-12-09) is in `.claude/reference/payment-state-machine.md`, for reviewing only (read the rules at its top). José's own design is step 3 below.
- First commits made (2026-12-09 and 2026-12-10).
- Decided 2026-12-11: every URL starts with `/api`; the merchant API is `/api/v1/**`.
- Decided 2026-12-11: no base `application.yaml`, only `application-dev.yaml` and `application-prod.yaml`. `dev` comes from the Maven plugin for `./mvnw spring-boot:run`, from `@ActiveProfiles("dev")` in each `@SpringBootTest` class, and from `withAdditionalProfiles("dev")` in `TestPaymentGatewayApplication`; an IntelliJ run configuration needs `dev` set by hand. A jar started without a profile fails at startup. Shared settings (Flyway naming check, default-user exclusion, `app.domain`) exist only in `application-dev.yaml`, so `prod` cannot start yet (there is no prod).
- Fixed 2026-12-11: `docker-compose-dev.yaml` (volume declared, mounted at `/var/lib/postgresql`, healthcheck with `pg_isready`; `backend` and `frontend` behind the compose profile `app`, so Spring Boot starts only `postgres`, `redis` and `kafka`), its path in `application-dev.yaml`, constructor injection in `SecurityConfig` and `EnvironmentUtil` (the CORS origins are now trimmed).
- Decided 2026-12-11, after José questioned it: the domain stays plain Java, as `architecture.md` says. Reasons agreed: the money rules get plain tests that run without Spring, Docker or properties; one set of rules serves every trigger (API, acquirer answer, shopper, scheduled job), with HTTP statuses chosen in the web layer; no proxies (`@Transactional`, `@Cacheable`) next to the money. `SystemLogService` and `LogReason` moved out of `payment/domain` to a `logging` package.
- Fixed 2026-12-11: tests start a Redis Testcontainer (`GenericContainer` with `@ServiceConnection(name = "redis")`, no new dependency), so the Redis health check is UP and `healthCheckIsPublic` no longer depends on a dev Redis container.
- Decided 2026-12-11, after José questioned the plan: design only what the next piece of code needs (rule in `collaboration.md`). The error contract no longer comes before the domain; it is decided with the first endpoint (step 1). The error contract worksheet was deleted at José's request.
- Decided 2026-12-11: tests are the proof that code works, each written together with the code it checks (see `rules/testing.md`). Fake payments go through the API by hand with `curl` from step 1, and in bulk in the load test (milestone 6). No merchant panel before milestone 2; after it, optionally a read-only list of payments and their status history.
- Decided 2026-12-11, in a grilling session: José makes a Base44 mockup of a full merchant panel, only to see how the data will look on screen. Nothing is built from it yet: screens get built once their endpoints exist; what the frontend builds (today `rules/frontend.md`: no charts, no ops console) is decided after reviewing the mockup, and José chooses the frontend tech later. The prompts, the 16 decisions and the sample data that waits for his design are in `frontend/design/base44-prompt-pack.md`. Visual direction: #2563eb (LiftSync's blue) as the only brand colour, IBM Plex Sans, Mono and Sans Condensed, light theme, English. The mockup uses his draft `PaymentOrderStatus` plus one sample DECLINED status; step 3 replaces them.
- Decided 2026-12-11: José moves on to the merchant API now and learns the state machine by building; he asks when a doubt comes up. His step-1 answers (statuses: his `PaymentOrderStatus` enum plus VOID; while waiting for the acquirer: PENDING; after a timeout: FAILED; refunds as payment statuses such as REFUNDING) were reviewed; the open points are listed under step 3.
- Done 2026-12-11, written by Claude at José's request: merchant authentication.
  - **Header and lookup.** The key travels in `Authorization: Bearer <key>`; the value is the API key itself, not a JWT.
    - `merchant/MerchantAuthService` reads the header. The scheme name ignores case (RFC 9110 §11.1), and one or more spaces separate it from the key (RFC 6750 §2.1).
    - It hashes the key with `hashApiKey`: SHA-256, lowercase hex, the value stored in `api_key_hash`.
    - `MerchantRepository.findActiveIdByApiKeyHash` finds the merchant in one query. Only status `'ACTIVE'` authenticates; that value is Claude's assumption, because there is no list of merchant statuses yet.
  - **The filter.** `config/security/ApiKeyAuthenticationFilter` (José's rename of a copy of LiftSync's `JwtAuthenticationFilter`) is not a `@Component`: the Spring Security 7.2.0 docs say a filter bean "may cause the filter to be invoked twice". `merchantApi` creates it with `new` and adds it with `addFilterBefore(..., UsernamePasswordAuthenticationFilter.class)`.
    - The principal is `config/security/AuthenticatedMerchant(UUID id)`, set with `UsernamePasswordAuthenticationToken.authenticated(merchant, null, List.of())` in a new context made by `createEmptyContext()`.
    - A missing, malformed, unknown or inactive key sets nothing, and the entry point answers 401.
    - Exceptions are not caught, so a database outage doesn't become a 401.
  - **Controllers** read the principal with `@AuthenticationPrincipal(errorOnInvalidType = true)`; `PaymentOrderController` already does.
  - **The error page.** `everythingElse` now permits the ERROR dispatch. A real-server probe (Boot 4.2.0, Security 7.2.0) showed that denying it turned every server error and every `sendError` into an empty 403. A filter exception now gives 500 instead of 403, and LiftSync's `sendError(401)` gives 401 instead of 403. A direct request to `/error` still gets 403.
  - **V1 migration.** `payment_order.merchant_id` is now `NOT NULL`, with no default. A null foreign key escapes the constraint (PostgreSQL 18 docs, 5.5.5). V1 was committed on 2026-12-12 (`649b2ba`), so it no longer changes.
  - **Tests.** `ApiKeyAuthenticationFilterTest` (5 unit tests) and `ArchitectureTest` pass. The three new key cases in `SecurityConfigTest` and `DatabaseDownDuringAuthenticationTest` (RANDOM_PORT, expects 500) first ran with Docker on 2026-12-12, and pass.
  - **Checked on the way,** with scratch tests against Spring Security 7.2.0:
    - A record token's `toString()` prints every principal field and the raw credentials, and `AnonymousAuthenticationFilter` logs it at TRACE.
    - The two-argument `UsernamePasswordAuthenticationToken` isn't authenticated, and the request gets 403.
    - `@AuthenticationPrincipal` with a mismatched type gives `null` unless `errorOnInvalidType = true`.
  - **Not added:** a second check in an interceptor. LiftSync's `TokenInterceptor` repeats its filter's check and lookup on every request.
- Decided 2026-12-11, after José proposed a helper that builds every `PreparedStatement`: `util/DatabaseUtil` is deleted (its method was empty and nothing called it). Each repository injects `JdbcClient` and writes its query as one chain with named parameters; repeated row mapping becomes a private `RowMapper` inside that repository. Reasons agreed: `JdbcClient` already creates, binds and closes the `PreparedStatement`, translates `SQLException` into an unchecked `DataAccessException`, and joins the current transaction through `DataSourceUtils.getConnection` (checked in the `spring-jdbc` 7.1.0 sources); positional binds in a `List` hide swapped parameters; one helper method can't return a row, an optional row, a list and a row count with types. Also explained: `MerchantRepository` can't `extend JdbcClient` (inject it); "not found" is `.optional()`, not a caught `EmptyResultDataAccessException`; catch only a specific exception that is a business case (for example `DuplicateKeyException` on `uq_api_key_hash`).

- Done 2026-12-12, written by Claude at José's request (core code): saving a payment and its first event.
  - `PaymentOrderRepository.savePaymentOrder` is one `INSERT ... RETURNING`, mapped with `.query(PaymentOrderModel.class)`: a record with a `UUID`, an enum and an `Instant` needs no `RowMapper`. `savePaymentEvent` adds one row to `payment_event`. `PaymentOrderService.createPaymentOrder` calls both in one `@Transactional` method.
  - Decided by José: the status history starts when the payment is created, not in step 3. `payment_order.status` is the current status; each `payment_event` row is a status the payment reached. Every later status change adds its event in the same transaction.
  - Both `status` columns and `CHECK (amount > 0)` are in V1, committed the same day in `649b2ba`.
  - `CreatePaymentTest` (3 tests): payment plus event, rollback when the event can't be saved, amount 0. It fails without `@Transactional` and without the event. All 19 backend tests passed.
  - Decided by José the same day: the accepted currencies are the enum `payment/domain/PaymentCurrency` (EUR, USD, GBP, JPY, CHF), not a public API. `PaymentCurrency.validCurrency(code)` takes only the exact code; the service answers 400 for anything else. Covered by `PaymentCurrencyTest` (plain) and `CreatePaymentTest`; 22 tests pass. The list moves to a table only if it ever differs per acquirer or merchant.
  - José's choices: `POST /api/v1/payment`; a broken rule gives 400 through `BadRequestException`, with its text in `messages*.properties`; the service uses the repository class directly, with no interface in `payment/domain`.
- Done 2026-12-12, built by José (commit `649b2ba`): the rate limit per merchant, in the `ratelimiter` package. `RateLimitInterceptor` runs on `/api/v1/**` with the merchant id as its key, the limit is 30 requests per second (`app.rate-limit` in `application-dev.yaml`), and `RateLimitConfig` calls `evictIdle` every 60 seconds. His exercise's 815 tests came with it; all 837 backend tests pass. Checked by Claude on a scratch copy: of 45 requests in 113 ms, 30 were saved and 15 got a 429 with `Retry-After: 1`, while another merchant still got its 201.
- Done 2026-12-12, written by Claude at José's request (the three types in `acquirer/application` are core code): the simulated bank.
  - `Acquirer.authorize(AuthorizationRequest)` returns a sealed `AcquirerAnswer`: `Approved(acquirerReference)`, `Declined(reason)` or `NoAnswer`. A timeout is an answer, not an exception, so a `switch` that forgets it doesn't compile.
  - `acquirer/adapter/simulated/SimulatedAcquirer` answers by test card number: 4242424242424242 approves, 4000000000000002 and 4000000000009995 decline (as in Stripe's test mode), 4000000000050007 approves after `slow-answer` (3s), 4000000000090003 never answers and waits for the `timeout` (5s). The last two numbers are ours.
  - The bank is chosen by `app.acquirer.provider`. The simulated one exists only with the value `simulated`, so no environment gets it by accident.
  - `SimulatedAcquirerTest` (8 tests); 845 backend tests passed on a scratch copy with the last committed controller, because José's `authorize` endpoint was half-written. With a throwaway `authorize`, each card gave its expected history over HTTP.
- Decided by José 2026-12-12: the project will include a real payment flow against a bank's test environment (Redsys, or another bank he finds), not only the simulated one. It is milestone 7 below: a second `Acquirer` adapter with its own `provider` name. `payments-domain.md` allows it.
- Done 2026-12-13, written by Claude at José's request: the Postman collection of the whole workflow, in `postman/`. 66 requests in 11 folders; each folder is one story that creates its own payment and checks the status after every call. With it: the `dev` environment, and `dev-merchants.sql` (shops A and B active, C inactive; development keys).
  - Format: Postman v12's own YAML (collection v3), one file per request, in `postman/collections/Payment Gateway/` and `postman/environments/`. José opens the project root as a folder in Postman, and that view shows only this format: the first version, a v2.1 JSON file, appeared there as an empty folder. Newman can't run v3 files; the Postman CLI can.
  - Steps that aren't built are red. With the code of 2026-12-13 (plus the missing `return` in `AuthorizeResponse.from`), 25 of its 67 checks pass.
  - What it assumes about open decisions is in the collection description: the paths of capture, void and refund, `{"cardNumber": ..}` for authorize, a `status` field in every answer, and the HTTP statuses that count as refused, declined and unknown. When José decides one of these, update the tests in the same change.
  - Checked against Postman's official v3 schema, and (converted back to v2.1) with Newman 6.2.3 on scratch copies: all 67 pass against a throwaway implementation, and each of nine planted bugs fails in the folder that covers it. Not opened in the Postman app.
- Done 2026-12-13, written by Claude at José's request (core code): `Idempotency-Key` on create (step 2). José wrote V2, the header in the controller, the first `INSERT` and the two branches.
  - `createPaymentOrder` saves the key first (`INSERT ... ON CONFLICT DO NOTHING`), then the payment, its event and the key's `payment_id`, all in one transaction (`TransactionTemplate`). When the key was already used, the key and the payment are read after that transaction ends, because José plans a cache in front of the payment read (see The cache under Open decisions).
  - Answers: same amount and currency, 201 with the first payment as it is now (after a status change, a retry shows the new status, not a stored copy of the first answer); another amount or currency, 422; a key that is missing, empty or longer than 255 characters, 400. A payment refused by the amount or currency check doesn't use up its key; Stripe does the same. Of two requests at the same time, the second waits and gets the first one's payment: no 409, because create makes no outside call.
  - `request_hash` is `HashUtil.sha256(amount + "|" + currency)`, never a hash of the key: with that, a reused key with another amount got a 201 and the first payment (scratch copy). `MerchantAuthService.hashApiKey` uses the same helper. For authorize, keep the card number out of a plain SHA-256 (see Card vault).
  - Why the `INSERT` comes first (two threads, scratch copies): with `SELECT` then `INSERT`, two payments every time without the unique constraint; with it, one payment, but the second request fails with `DuplicateKeyException` (a 500).
  - Tests: `CreatePaymentTest` (12) and `IdempotencyKeyTest` (2); each of ten planted bugs fails at least one. The project doesn't compile until `AuthorizeResponse.from` has its `return`; on a copy with that line, 854 of 855 tests pass, and the failure is `SystemLogModel` (see The cache).
  - Nothing deletes old keys yet. For comparison: Stripe keeps a key at least 24 hours (255 characters), Adyen 7 to 14 days (64 characters).

**Next steps, in order.** Roadmap proposed by Claude on 2026-12-12 at José's request. José confirmed the same day that payments (step 1) come next; he hasn't commented on the order of the rest. Later that day he asked whether 3D Secure or fraud comes next. The answer was step 2: both need a card and an authorize call, and neither exists yet. Each step is a thin slice through every layer (domain, use case, database, controller) and ends with its tests and a `curl` with a test merchant inserted by hand. José writes the core parts (see `collaboration.md`); you explain and review.

The recipe every state-changing call follows, given to José as his mental map: (1) the filter says which merchant is calling (done), and the rate limiter whether that merchant may go on (step 1b); (2) idempotency: a merchant plus key seen before replays the stored answer and does nothing again; it comes before the status check, so a retried capture that already succeeded gets its success again, not "already captured"; (3) the domain decides whether the move is allowed from the current status (plain Java); (4) save the intent and commit, call the acquirer outside any transaction, save the result in a new transaction with `WHERE status = :expected`; (5) later, the ledger entries (milestone 4) and the outbox row (milestone 5) go in the same transaction as the result.

1. **Create a payment**, with no card and no acquirer (the vault recommendation under Open decisions also says the first create endpoint takes no card).
   - Decide first: the request (amount in minor units plus an ISO 4217 currency), the first status, the response, and the error contract (see Open decisions).
   - Build: the money rules in `payment/domain`, the use case, `payment_order` with a `status` column, the controller. You write the web side of errors when asked: Spring MVC's own errors stop being 500s, domain errors map to the chosen format, and Spring Security's 401 and 403 use it too (today `HttpStatusEntryPoint` sends a 401 with an empty body, from a filter that runs before `GlobalExceptionHandler` can see it).
   - Proof: plain unit tests for the money rules, and an API test per endpoint and per error.
   - Still open on 2026-12-12, after the payment is saved: `19.99` is saved as 19; unreadable JSON gives a 500; the amount rule (`amount <= 0`) is still in the service, proved by the API test and not by a plain unit test.
   - Recommended, not answered yet: Problem Details plus a `code`, with 422 when a rule refuses the payment (Adyen's split; Stripe's error page has no 422); `payment_order` without `ON DELETE CASCADE` (now that every payment has an event, deleting its merchant already fails on `fk_payment_event_payment`); a `GET` for one payment in step 4, because the roadmap has no read endpoint.
   - Checked 2026-12-12 with scratch tests (Boot 4.2.0, Jackson 3.1.8, JDK 25):
     - `19.99` read into a `long` silently becomes 19. `spring.jackson.deserialization.accept-float-as-int: false` makes it a 400.
     - A missing `long` is a 400, but a missing `Long` or `String` arrives as null, and `Set.of(..).contains(null)` throws `NullPointerException`.
     - `Currency.getInstance` accepts `XXX`, `XAU` and `DEM`, so the gateway needs its own list of currencies.
     - A `@RestControllerAdvice` that extends `ResponseEntityExceptionHandler` gives Spring MVC's own errors their real status as Problem Details; `setProperty("code", ..)` comes out as a top-level field.

   **1b. The rate limit per merchant** (José's goal of 2026-12-12). Built, see Done. Still missing: the API test under Proof.
   - Proof: its concurrency tests, plus an API test that gets a 429 with `Retry-After` and finds no payment saved.

2. **`Idempotency-Key` on create.** Built, see Done. Still missing: its line in the README's failure catalogue (there is no README yet).
3. **The state machine.** Paused on 2026-12-11. Open points from the review of José's answers, by impact (his enum on 2026-12-12: CREATED, CAPTURED, CAPTURING, AUTHORIZED, AUTHORIZING, CANCELLED, REFUNDED, REFUNDING, REFUND_FAILED, FAILED, VOID):
   - (a) timeout → FAILED loses money: a timeout after sending is an unknown outcome (`payments-domain.md`; Stripe's error-handling page says the same to its own API users), so the status after a timeout must not be final. Settle it before the first acquirer call (step 4).
   - (b) refunds as payment statuses work for one full refund only, while Stripe and Adyen both allow several partial refunds, each with its own status (checked 2026-12-11). Decide it by step 5.
   - (c) overlaps and gaps: CANCELLED vs VOID (both providers call it "cancel"); whether FAILED means a decline, a technical failure or both; no waiting status for a void. PENDING and PAYED are no longer in the enum (2026-12-12).
   - (d) the moves (FROM → TO, with their trigger) and the final statuses are not written yet.
   - Build: the statuses and allowed moves in one place in `payment/domain`, each move with its plain JUnit test, plus tests for rejected moves (a plain Java error with no HTTP status); transitions as conditional updates (0 rows updated means another request moved first). Then remove `allowEmptyShould(true)` from the domain rule in `ArchitectureTest`, and José writes his decisions in `docs/payment-state-machine.md`.
   - Proof: two threads try the same move, and exactly one wins.
   - The other design questions wait for the milestone that needs them (unknown outcomes: milestone 3; 3D Secure and fraud: after milestone 6).
4. **The first simulated acquirer: authorize.** Started on 2026-12-12, before steps 2 and 3: the bank is built (see Done), and José is writing the endpoint and the use case.
   - Decide first: one call or two. Checked 2026-12-12: at Stripe, creating a PaymentIntent doesn't charge ("Upon confirmation, the PaymentIntent attempts to initiate a payment", payment-intents page); at Adyen, one `POST /payments` returns the result in `resultCode` (`Authorised`, `Refused`) for a direct flow (API reference, read through a summary). Also: how the card arrives (public test numbers only; the vault under Open decisions), what a merchant gets for a decline (error contract), and point (a).
   - Build: save the intent, commit, call the bank, save the result. `acquirerReference` needs a column (V2 or later), because capture, void and refund send it back to the bank. The request record with the card number needs its own `toString()`: at DEBUG, Spring MVC logs the body it read, full number included (checked 2026-12-12). OpenTelemetry tracing starts with this first call (Scope).
5. **Capture, void and refund:** the same recipe three times.
   - Decide first: partial captures, and point (b).
   - Proof: the rejected moves (capture twice, refund before capture, void after capture) and a double refund from two threads. This ends milestone 2; then the milestones below, from 3.

Merchants, after milestone 2 unless a step needs them sooner:
- creating a merchant and its key from the app: a long random key from `SecureRandom`, stored as `hashApiKey`, shown once;
- `merchant_account` (José added it to V1 by 2026-12-12) is the dashboard login, with its own chain (`security.md`). Its passwords need a slow salted hash such as Spring Security's `BCryptPasswordEncoder` (`spring-security-crypto` 7.2.0), never the SHA-256 of `hashApiKey`.

Tables: V1 (committed 2026-12-12 in `649b2ba`) holds `merchant`, `payment_order` and `payment_event`, all in use, plus two that came early: `outbox_event` (milestone 5; its columns depend on the retry design) and `merchant_account` (the dashboard). It can't change any more: each step adds its own migration. V2 is step 2's `idempotency_key` (not committed yet on 2026-12-13). A migration already applied to the dev database (named volume `postgres`) can't change: Spring Boot 4.2 runs Flyway with `validate-on-migrate` true by default, and Flyway 12.11.0 reports `CHECKSUM_MISMATCH`.

Steps 1 to 5 finish milestones 1 and 2 of seven:
1. Design: states, API, tables.
2. Happy path end to end: authorize, capture, void, refund against one simulated acquirer, with idempotency keys.
3. Failures: timeouts, duplicate answers, declines, no answer; resolving unknown outcomes; a second acquirer with failover.
4. Ledger and reconciliation.
5. Webhooks: outbox, retries with backoff, signatures, dead-letter.
6. Proof: load test against the targets in `rules/performance.md`, tracing, the README's failure catalogue.
7. A real bank (added 2026-12-12): one whole payment through a bank's test environment, with the 3D Secure step it needs. Test cards only. What Redsys asks for is under Open decisions.

Only after 6: milestone 7, fraud rules with Redis, Kafka, ISO 8583. Done means a public repo, 10 or more catalogued failures each with a test, load-test numbers, 4 or 5 short design notes, and José can explain the whole system in 30 minutes without notes. The whole map (diagram, difficulty per area, one payment's path, and since 2026-12-12 a section "The guide" with the recipe and steps 1 to 5 above, 1b included; when Next steps changes, update that section too): https://claude.ai/artifact/K2DfFsmwLNba3qKxZnuepL

**Open decisions**
- Design drift to settle before core code: Redis, Kafka and cache dependencies plus Redis and Kafka containers (the plan puts them after milestone 6; Spring Boot starts both on every local run, and the tests start a Redis container only to keep the health check UP; José wants to discuss Redis later; recommended: remove them until the fraud rules need Redis; the rate limiter doesn't need it with one instance); CORS on the merchant chain (a server-to-server API with secret keys; `security.md` gives the dashboard its own chain later); `ErrorResponse` lives in `payment/adapter/web` but the global handler uses it for every area; the `LocaleChangeInterceptor` bean is never registered, so `?lang=` does nothing.
- The cache (José is building it, 2026-12-13), for the payment that a retry gets back. Recommended: don't cache that read. With a million payments, it takes about 0.2 ms from PostgreSQL and the same from Redis (median, local containers). Checked on a scratch copy with his `CacheConfig` finished and `@Cacheable` on `PaymentOrderRepository.findPaymentOrder`:
  - It works, but after a status change a retry still gets the old status (CREATED, with AUTHORIZED in the database) until the entry is removed or expires (10 minutes).
  - With Redis paused and 12 retries from one shop: without `spring.data.redis.timeout`, each retry waits 60 s. `SystemLogService.error` and `SystemLogWriter.write` both open a `REQUIRES_NEW` transaction, so each failed cache call needs two connections at once, and another shop's payment took up to 29.5 s. With only the writer's transaction, 17 ms.
  - `SystemLogRepository.save` passes its two enums without `.name()`, so PostgreSQL refuses every row and `system_log` stays empty.
  - `SystemLogModel` is in `payment/domain` but uses `logging`, so `ArchitectureTest` fails. It belongs in `logging`.
- Error contract: decided with the first endpoint (step 1), and for declines and timeouts with the acquirers (step 4, milestone 3). Nothing before step 1 waits for it, because a domain error is plain Java with no HTTP status. Checked 2026-12-11: Stripe's errors page answers a declined card with a 4xx error of type `card_error` (the page names no exact status); Adyen answers a refusal with HTTP 200 and `resultCode: Refused` plus a `refusalReason`. `architecture.md` says RFC 9457 Problem Details with a stable code. Commit `3b11b01` copied LiftSync's `ErrorDTO(message)` instead (no code; the text follows `Accept-Language`) and removed `spring.mvc.problemdetails.enabled`. A standalone MockMvc probe (2026-12-10) showed that malformed JSON, a missing `Idempotency-Key`, a wrong method and an unknown path all return 500, because the `@ExceptionHandler(Exception.class)` catch-all also catches Spring MVC's own exceptions (a missing header is a 400 since 2026-12-13; the rest still are 500s). `ApiException` holds an `HttpStatus`, so a domain error can't extend it without failing `ArchitectureTest`. Recommended: keep the rule (plain-Java domain errors, mapped to `ProblemDetail` plus a `code` in the web layer; English text). Public source: the IETF Idempotency-Key draft (-09) uses Problem Details, with 400 for a missing key, 409 while the first request is still running, and 422 for a key reused with a different body.
- Other LiftSync code from `3b11b01` that cannot run here: `QueryUtil` (José fixed its package name on 2026-12-11, but it is fed by a Hibernate `StatementInspector` and the project has no Hibernate ORM, so it records nothing), `Debug` (since `78a8976` a `DebugConfigurer` turns it on in dev, where `dd` puts whole objects into HTTP responses: a card-number leak once the vault exists), `IpAddressUtil.messageResolver` (static, never set), `EmailMessageValidationException`, `TransactionalGatewayManager` (its catch block swallows every failure), the Makefile's `restart` (calls a missing `up` target). Recommended: delete them; git keeps them. `QueryUtil` is José's N+1 tool: bring it back for milestone 6 (tracing) with a JDBC-level hook instead of Hibernate's.
- `ArchitectureTest`'s domain rule accepts any package named `domain`, so Spring Data's `Sort` or `Pageable` (on the classpath through `spring-boot-starter-data-redis`) would pass it (scratch probe, 2026-12-11). Recommended: allow only `com.github.joselopezz02.gateway..domain..`, a test-only change; José hasn't answered yet. The rule also rejects `javax.crypto` (relevant to webhook signing, milestone 5, and to the vault's encryption), and it can't catch `Instant.now()` or I/O done with `java..` classes; review has to.
- Card vault (José asked 2026-12-11 whether card data needs its own database). Recommended: a `vault` area in the same database. Not a second database: inside one process it adds a pool, migrations and test setup, no transaction can span two databases, and it gives little protection. Not a separate service: out of scope. The protection comes from four things:
  - the card number is encrypted in Java with a key the database never sees;
  - payments keep only a token, the brand and the last 4 digits, with no foreign key to the vault;
  - only the acquirer area may call the vault's decrypt method, enforced by an ArchUnit rule (`callMethod` and `onlyBeAccessed` exist in 1.5.1);
  - fingerprints are an HMAC, never a plain SHA-256 like `hashApiKey`. A scratch test rebuilt the test card 4242…4242 from its plain SHA-256 plus its first 6 and last 4 digits in about 50 ms.

  Also recommended: the first create endpoint takes no card at all.
  - Checked: Stripe's security page (isolated CDE, AES-256, keys on separate machines, no shared credentials); Adyen's tokenization page; Hyperswitch's card vault (its own deployable and `locker` database, JWS + JWE, a master key locked by two custodian keys); PCI SSC FAQs (keyed hashes are requirement 3.5.1.1, required since 31 March 2025; a hash and a truncated number of the same card need controls against correlation).
  - Also checked on 2026-12-12: HashiCorp Vault's Transit engine keeps only the keys ("The caller is responsible for storing the encrypted ciphertext"), so the card row stays in our own table either way. Its tokenization feature (Transform) needs Vault Enterprise. Hyperswitch is Juspay's payments platform: it routes payments to Stripe, Adyen and others, and Stripe does not use it.
  - Not verified: PCI DSS's own scope section (its PDF answers 403).

  José hasn't answered yet.
- Which bank's test environment milestone 7 uses. Recommended: Redsys. Its place after milestone 6 is Claude's proposal: a Redsys payment needs the 3D Secure step, and the failures we need first (no answer, duplicates) come from the simulated bank. A bank whose test environment works without 3D Secure could come right after milestone 3. Checked 2026-12-12 on pagosonline.redsys.es and the Stripe and Adyen testing pages:
  - Redsys has a public test merchant that needs no registration, test cards, and a REST operation for each of our moves: preauthorization (1), confirmation (2), refund (3), cancellation (9). A CVV of 999 declines.
  - Its REST request needs the expiry date, and the CVV depending on the merchant's configuration; `AuthorizationRequest` has neither yet. Its order number has at most 12 characters, so our UUID doesn't fit: the adapter needs its own reference, saved before the call.
  - Stripe recommends `pm_card_visa` instead of card numbers in server code, even in test mode. Adyen takes test card numbers with the prefix `test_`, and needs a test account.
  - Redsys ignores a request to skip authentication (`DS_MERCHANT_DIRECTPAYMENT: true`) for a card under PSD2, in its test environment too; the exemptions (`DS_MERCHANT_EXCEP_SCA`) must be activated by the bank (its parameter table).
  - Not verified: which Redsys test cards count as under PSD2, and what the public merchant has activated (nothing was sent to it).
- A second rate limit, per IP, for requests with a missing or unknown key: the limit per merchant can't see them (`rules/security.md`). Recommended: decide it after the first load test. If it is built, `IpAddressUtil` already reads the client's IP.
- The project name, and whether the GitHub repo is public from day one (recommended: yes).

## Stack

| Layer | Choice |
|---|---|
| Backend | Java 25, Spring Boot 4.2, Maven (`backend/`) |
| Database | PostgreSQL, accessed only with Spring `JdbcClient`; migrations with Flyway |
| Frontend | React 19, TypeScript, Vite, oxlint (`frontend/`) |
| Local infrastructure | Docker Compose (`../docker-compose-dev.yaml`), started by Spring Boot's Docker Compose support |
| Tests | JUnit 6 (Jupiter), Testcontainers (real PostgreSQL), ArchUnit; WireMock later |
| Later, when a feature needs them | Redis (fraud counters; the rate limiter only with a second instance), OpenTelemetry, Prometheus, Grafana, Kafka (only after the outbox works) |

Exact versions, the packages that moved in Spring Boot 4, Security 7, Jackson 3 and Testcontainers 2, and the local services: `rules/tech-stack.md`. Frontend versions and TypeScript settings: `rules/frontend.md`.

## Layout

- `backend/`: the Spring Boot app, base package `com.github.joselopezz02.gateway`
- `frontend/`: the React app
- `docs/`: short design notes in English, one decision per file (created with the first note)
- `postman/`: the Postman collection of the whole workflow, its dev environment, and the SQL for its three test shops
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

From the start, not as a final phase: failure-injection tests, short design notes in `docs/`, OpenTelemetry tracing once the first acquirer call exists, and a load test with real numbers once the payment API works (a baseline after milestone 2, the full one in milestone 6: `rules/performance.md`).

Out of scope: microservices, machine learning, a detailed card-network or issuer simulation, anything commercial. If a change pushes toward these, say so before doing it. The first idea for this project included all four; they were dropped on purpose to keep the core deep.

## Sources to learn from

Public sources only (see `rules/payments-domain.md`). These are also the sources Claude checks facts against (see "Checking facts" in `rules/collaboration.md`).

- Specifications: IETF (datatracker.ietf.org): RFC 9110 (HTTP status codes), RFC 9457 (Problem Details), the Idempotency-Key header draft. ISO 4217 (currency codes and their minor units). EMVCo (3D Secure). PCI DSS from the PCI Security Standards Council (card data).
- Payment lifecycle and provider behaviour: Stripe (docs.stripe.com) and Adyen (docs.adyen.com) public documentation: authorization, capture, cancel or void, refund, reversal, notifications, settlement reports. Compare both.
- Card networks: Visa's and Mastercard's public rule books (for example, how long an authorization lasts, reversals).
- Idempotency: Stripe's engineering post on idempotency keys; Brandur Leach, "Implementing Stripe-like Idempotency Keys in Postgres" (brandur.org/idempotency-keys).
- Ledgers: Stripe's engineering post on its Ledger; Modern Treasury's "Accounting for Developers".
- Webhooks: Stripe's and Adyen's webhook documentation (signatures, retries); the Standard Webhooks specification (standardwebhooks.com).
- Libraries, in the versions used here: Spring Boot 4.2 and Spring Framework 7.1 (docs.spring.io), PostgreSQL 18 (postgresql.org/docs), ArchUnit 1.5.1 (archunit.org), Testcontainers. The jars in `~/.m2` are the final word for this project's versions.
- Open-source code to compare with: Hyperswitch (Rust), Kill Bill (Java), jPOS (ISO 8583 in Java).
