# Payment Gateway (learning project)

A simulated payment gateway built from scratch to learn how payment infrastructure works inside: the payment lifecycle, acquirer routing, idempotency, ledgers, reconciliation and webhooks. No real money and no real card data: the acquirer is Redsys's public test environment (since 2026-12-16), and everything else is simulated. It is not a commercial product.

The detailed rules are in `.claude/rules/` and load automatically. The most important one is in `collaboration.md`: José writes the core code; you review and explain it.

## Two goals in every change

José set both on 2026-12-12. Keep them in mind in every design, answer and review, without overengineering:
1. **Solid at 500,000 to 1,000,000 requests a day, with low latency.** What that means in numbers, the rules and the proof: `rules/performance.md`.
2. **A thread-safe rate limit per merchant on every API request,** so that no merchant can overload the gateway with unnecessary calls. The design: `rules/security.md`. Built by José on 2026-12-12; only its API test is missing (step 1b below).

## Where the project is

Last updated 2026-12-19. Update this section when a step is finished or a decision is made.

**Done**
- Stack chosen and project generated (see Stack).
- Base configuration (2026-12-09): two `SecurityFilterChain`s (`/api/v1/**` stateless and 401 until the API key filter exists; everything else refused except `/actuator/health`), a UTC `Clock` bean, `ArchitectureTest` (ArchUnit), Testcontainers on `postgres:18.7` and `redis:7` (the same images as compose). On 2026-12-11: all 7 tests pass.
- Claude's reference design for the payment state machine (2026-12-09) is in `.claude/reference/payment-state-machine.md`, for reviewing only (read the rules at its top). José's own design is step 3 below.
- First commits made (2026-12-09 and 2026-12-10).
- Decided 2026-12-11: every URL starts with `/api`; the merchant API is `/api/v1/**`.
- Decided 2026-12-11: no base `application.yaml`, only `application-dev.yaml` and `application-prod.yaml`. `dev` comes from the Maven plugin for `./mvnw spring-boot:run`, from `@ActiveProfiles("dev")` in each `@SpringBootTest` class, and from `withAdditionalProfiles("dev")` in `TestPaymentGatewayApplication`; an IntelliJ run configuration needs `dev` set by hand. A jar started without a profile fails at startup. Shared settings (Flyway naming check, default-user exclusion, `app.domain`) exist only in `application-dev.yaml`, so `prod` cannot start yet (there is no prod).
- Fixed 2026-12-11: `docker-compose-dev.yaml` (volume declared, mounted at `/var/lib/postgresql`, healthcheck with `pg_isready`; since 2026-12-14 `backend` and `frontend` have their own Dockerfile and no compose profile, and a list in `application-dev.yaml` makes Spring Boot start only `postgres`, `redis` and `kafka`), its path in `application-dev.yaml`, constructor injection in `SecurityConfig` and `EnvironmentUtil` (the CORS origins are now trimmed).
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
- Done 2026-12-12, written by Claude at José's request (core code): the three types in `acquirer/application`.
  - `Acquirer.authorize(AuthorizationRequest)` returns a sealed `AcquirerAnswer`: `Approved(acquirerReference)`, `Declined(reason)`, `NoAnswer` or, since 2026-12-16, `Rejected(code)` (the bank refused the request itself and never asked the issuer, so no money is held). A timeout is an answer, not an exception, so a `switch` that forgets it doesn't compile.
  - The bank is chosen by `app.acquirer.provider` (`redsys` since 2026-12-16).
  - The simulated bank built with them (`SimulatedAcquirer`, answers by test card number) was removed on 2026-12-16 at José's request. Git still has it in `692f6f3`.
- Decided by José 2026-12-12: the project will include a real payment flow against a bank's test environment (Redsys, or another bank he finds), not only the simulated one. `payments-domain.md` allows it. Decided by José 2026-12-16: Redsys is the first acquirer, now, in step 4, and there is no simulated bank in the app. Failure tests use a fake `Acquirer` in the test code (`rules/testing.md`).
- Done 2026-12-13, written by Claude at José's request: the Postman collection of the whole workflow, in `postman/`. 66 requests in 11 folders; each folder is one story that creates its own payment and checks the status after every call. With it: the `dev` environment, and `dev-merchants.sql` (shops A and B active, C inactive; development keys).
  - Format: Postman v12's own YAML (collection v3), one file per request, in `postman/collections/Payment Gateway/` and `postman/environments/`. José opens the project root as a folder in Postman, and that view shows only this format: the first version, a v2.1 JSON file, appeared there as an empty folder. Newman can't run v3 files; the Postman CLI can.
  - Steps that aren't built are red. With the code of 2026-12-13 (plus the missing `return` in `AuthorizeResponse.from`), 25 of its 67 checks pass.
  - What it assumes about open decisions is in the collection description: the paths of capture, void and refund, `cardNumber`, `expiryMonth`, `expiryYear` and `cvc` for authorize (since 2026-12-14), a `status` field in every answer, and the HTTP statuses that count as refused, declined and unknown. When José decides one of these, update the tests in the same change.
  - Checked against Postman's official v3 schema, and (converted back to v2.1) with Newman 6.2.3 on scratch copies: all 67 pass against a throwaway implementation, and each of nine planted bugs fails in the folder that covers it. Not opened in the Postman app.
  - Added 2026-12-16 at José's request: folder 12, "Redsys without the gateway". Six requests straight to Redsys's test environment: no 3D Secure (`SIS0218`), the card's 3D Secure data, authorize (0000), the same order again (`SIS0051`), capture (type 2, 0900) and refund (type 3, 0900). The body is plain JSON, and the folder's script signs it. All six pass with Newman 6.2.3 against the real test environment; not opened in the Postman app.
    - `cardApproved` is now Redsys's frictionless card. The public test key is in the `dev` environment, because Postman doesn't read `.env`.
    - Folders 07 and 08 still send the cards of the simulated bank, which no longer exists: Redsys has no card for a slow or a silent answer.
- Done 2026-12-13, written by Claude at José's request (core code): `Idempotency-Key` on create (step 2). José wrote V2, the header in the controller, the first `INSERT` and the two branches.
  - `createPaymentOrder` saves the key first (`INSERT ... ON CONFLICT DO NOTHING`), then the payment, its event and the key's `payment_id`, all in one transaction (`TransactionTemplate`). When the key was already used, the key and the payment are read after that transaction ends, because José plans a cache in front of the payment read (see The cache under Open decisions).
  - Answers: same amount and currency, 201 with the first payment as it is now (after a status change, a retry shows the new status, not a stored copy of the first answer); another amount or currency, 422; a key that is missing, empty or longer than 255 characters, 400. A payment refused by the amount or currency check doesn't use up its key; Stripe does the same. Of two requests at the same time, the second waits and gets the first one's payment: no 409, because create makes no outside call.
  - `request_hash` is `HashUtil.sha256(amount + "|" + currency)`, never a hash of the key: with that, a reused key with another amount got a 201 and the first payment (scratch copy). `MerchantAuthService.hashApiKey` uses the same helper. For authorize, keep the card number out of a plain SHA-256 (see Card vault).
  - Why the `INSERT` comes first (two threads, scratch copies): with `SELECT` then `INSERT`, two payments every time without the unique constraint; with it, one payment, but the second request fails with `DuplicateKeyException` (a 500).
  - Tests: `CreatePaymentTest` (12) and `IdempotencyKeyTest` (2); each of ten planted bugs fails at least one. Committed by José in `ab9fae3`; all 855 backend tests pass.
  - Nothing deletes old keys yet. For comparison: Stripe keeps a key at least 24 hours (255 characters), Adyen 7 to 14 days (64 characters).
- Done 2026-12-16, written by Claude at José's request (the types in `acquirer/application` and the call in `PaymentOrderService` are core code): the request to Redsys and the handling of its answer, without 3D Secure.
  - `acquirer/adapter/redsys`: `RedsysAcquirer` (a preauthorization, type 1, to `trataPeticionREST` through José's `ExternalApiService`), `RedsysSignature` (HMAC_SHA512_V2, checked against the example on Redsys's signing page) and `RedsysMessage`.
  - The order number has 12 characters and is calculated from the payment id, so there is no new column, and after a timeout the payment can still be named. `Approved` returns it as `acquirerReference`: confirmation (2) and cancellation (9) use the same order.
  - Answers: `Ds_Response` 0000 to 0099 is `Approved`, any other is `Declined`, an `errorCode` is `Rejected`. A timeout, an HTTP error, a wrong signature, an unreadable body or a repeated order (`SIS0051`, 913) is `NoAnswer`.
  - `Rejected` and `NoAnswer` are saved in `system_log` through `SystemLogService` (José's choice), with the payment id and the order, and the reasons `ACQUIRER_REJECTED` and `ACQUIRER_UNKNOWN_OUTCOME`. Never save the bank's response body there.
  - Claude's assumption, José hasn't decided: `Rejected` saves FAILED, so the shop creates a new payment. It is one line in the `switch` of `authorizePayment`.
  - Configuration: `app.acquirer.redsys.*` and the timeouts (`spring.http.clients`: connect 3 s, read 20 s since José's change; 2 s and 15 s before) in `application-dev.yaml`. The key is `REDSYS_SECRET_KEY` in `.env` at the project root (ignored by git), read by Spring and by compose; without it the app doesn't start.
  - Tests never call Redsys: `src/test/resources/config/application-dev.yaml` sets `provider: fake`, and `FakeAcquirer` comes with `TestcontainersConfiguration`. `RedsysAcquirerTest` uses a small local HTTP server (no WireMock: it would be a new dependency), `AuthorizePaymentTest` the API. The concurrency test of authorize (two keys, one payment) is missing; José writes it.
  - Checked against Redsys's test environment with scratch programs (€1.00, public test card 4548 8144 7972 7229):
    - With 3D Secure data (`iniciaPeticionREST`, then `trataPeticionREST` with browser data), the payment is approved with no browser step: `Ds_Response` 0000. It took 5.2 and 5.3 s.
    - The same order again gives `SIS0051`, although the first one was approved. Its cancellation (type 9) gives 0400.
    - Redsys labels its JSON `text/plain`, so Spring can't map it to a class: the adapter reads text.
    - The real app, with no 3D Secure data, gets `SIS0218`, and the payment ends FAILED.
- Done 2026-12-19, written by Claude at José's request (core code): capture without 3D Secure, the bank's answer included.
  - The Redsys fix: each answer is read with the operation that asked for it (`Operation` in `RedsysAcquirer`). 0000 to 0099 approves a preauthorization (type 1), 0900 a confirmation (type 2). Before, every answer was read as a preauthorization's, so a capture that took the money (0900) would have been `Declined`.
  - `Acquirer.capture(CaptureRequest)`: payment id, `acquirerReference`, amount, currency. Redsys's capture is a confirmation with the order that `Approved` returned, and no card. `PaymentOrderModel` now has `acquirerReference`, so every query of `payment_order` returns that column.
  - `capturePayment`: `request_hash` is `requestHash("capture", paymentId)` (add the amount when partial captures exist). One transaction saves the key, moves AUTHORIZED to CAPTURING with a conditional update, and saves the event and the key's payment. The bank is called after the commit.
  - Answers: not AUTHORIZED, 409 (the key isn't used up); unknown payment or another shop's, 404; a retry while CAPTURING, 409 (`error.capturing`); the same key for another request, 422 (also the key that authorized the payment); otherwise a retry gets the payment as it is now.
  - What each answer saves, with José's mapping from his draft: `Approved`, CAPTURED; `Declined` and `Rejected`, FAILED; `NoAnswer`, nothing (the payment stays CAPTURING: the bank may have taken the money).
  - The same day, at José's request, the shared code was extracted:
    - `PaymentOrderRepository.moveStatus(merchant, payment, from, to)` is now the one conditional update for every move. It replaced `authorizing`, `saveAuthorizationResult`, `capturing` and José's draft `saveCaptureResult`, whose copy still had `WHERE status = 'AUTHORIZING'`: with it, every capture would have ended in a 500 and stayed CAPTURING, even after the bank took the money.
    - It saves the bank's reference only while the payment has none (`COALESCE`). So a refused capture can't erase the authorization's reference, and a later answer can't replace it. Void and refund need that reference.
    - `saveResult` in `PaymentOrderService` is the one transaction that saves any bank answer.
    - The `switch` stays one per operation: a capture saves no reference, and the challenge answer planned for 3D Secure exists only for authorize.
  - Tests: `CapturePaymentTest` (20) and four more in `RedsysAcquirerTest`; all 912 backend tests pass. The concurrency test (two keys, one payment, one bank call) is José's.
  - Not verified: what Redsys answers to a second confirmation of the same order (milestone 3 needs it, to resolve a capture with no answer), and a capture through the adapter against Redsys's test environment (Postman folder 12 sent the same six parameters and got 0900).
- Decided by José 2026-12-14: he builds the 3D Secure part himself, as a must of the project, after authorize works without it. He also wants the fraud check and the PCI DSS rules for card data. The plan has its own section below: "Authorize with 3D Secure, fraud and PCI DSS".
- Decided by José 2026-12-19: he learns the maths of his own list of nine topics, from the base to master's level, at the gateway step that uses each one: a stop on paper before the code, then the code, a proof and a note in `docs/maths/`. The method and the map of topics are in "Maths through the gateway"; each step's "Maths" line is under Next steps or under its milestone.

**Next steps, in order.** Roadmap proposed by Claude on 2026-12-12 at José's request. José confirmed the same day that payments (step 1) come next; he hasn't commented on the order of the rest. Later that day he asked whether 3D Secure or fraud comes next. The answer was step 2: both need a card and an authorize call, and neither exists yet. Each step is a thin slice through every layer (domain, use case, database, controller) and ends with its tests and a `curl` with a test merchant inserted by hand. José writes the core parts (see `collaboration.md`); you explain and review.

The recipe every state-changing call follows, given to José as his mental map: (1) the filter says which merchant is calling (done), and the rate limiter whether that merchant may go on (step 1b); (2) idempotency: a merchant plus key seen before replays the stored answer and does nothing again; it comes before the status check, so a retried capture that already succeeded gets its success again, not "already captured"; (3) the domain decides whether the move is allowed from the current status (plain Java); (4) save the intent and commit, call the acquirer outside any transaction, save the result in a new transaction with `WHERE status = :expected`; (5) later, the ledger entries (milestone 4) and the outbox row (milestone 5) go in the same transaction as the result.

1. **Create a payment**, with no card and no acquirer (the vault recommendation under Open decisions also says the first create endpoint takes no card).
   - Decide first: the request (amount in minor units plus an ISO 4217 currency), the first status, the response, and the error contract (see Open decisions).
   - Build: the money rules in `payment/domain`, the use case, `payment_order` with a `status` column, the controller. You write the web side of errors when asked: Spring MVC's own errors stop being 500s, domain errors map to the chosen format, and Spring Security's 401 and 403 use it too (today `HttpStatusEntryPoint` sends a 401 with an empty body, from a filter that runs before `GlobalExceptionHandler` can see it).
   - Proof: plain unit tests for the money rules, and an API test per endpoint and per error.
   - Still open on 2026-12-12, after the payment is saved: `19.99` is saved as 19; the amount rule (`amount <= 0`) is still in the service, proved by the API test and not by a plain unit test.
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
   - (a) Decided by José 2026-12-15: when the bank doesn't answer, the payment stays AUTHORIZING, and FAILED is saved only when the bank confirms that it cancelled the payment. A timeout after sending is an unknown outcome (`payments-domain.md`): the bank may have approved it.
     - In authorize (step 4), `NoAnswer` saves no new status, and the shop is told that the payment isn't finished.
     - Recommended for the job of milestone 3: it sends a cancel to the bank and saves only what the bank confirms, so it never moves a payment to AUTHORIZED (José's worry was a job that turns pending into paid by itself). It needs a cancel operation in `Acquirer` that uses our payment id: after a timeout there is no `acquirerReference`.
     - Checked the same day: Redsys's REST manual 4.0.1 (17/10/2025), page 51: after a timeout on a payment, preauthorization or confirmation, send its cancellation; refunds and cancellations can be sent again. Adyen lets the shop cancel with its own `reference`, up to 24 hours after authorization.
   - (b) refunds as payment statuses work for one full refund only, while Stripe and Adyen both allow several partial refunds, each with its own status (checked 2026-12-11). Decide it by step 5.
   - (c) overlaps and gaps: CANCELLED vs VOID (both providers call it "cancel"); whether FAILED means a decline, a technical failure or both; no waiting status for a void. PENDING and PAYED are no longer in the enum (2026-12-12).
   - (d) the moves (FROM → TO, with their trigger) and the final statuses are not written yet.
   - Build: the statuses and allowed moves in one place in `payment/domain`, each move with its plain JUnit test, plus tests for rejected moves (a plain Java error with no HTTP status); transitions as conditional updates (0 rows updated means another request moved first). Then remove `allowEmptyShould(true)` from the domain rule in `ArchitectureTest`, and José writes his decisions in `docs/payment-state-machine.md`.
   - Proof: two threads try the same move, and exactly one wins.
   - Maths (topics 4 and 2; method under "Maths through the gateway"). The point: show by proof, not only by the tests you thought of, that no payment can get stuck in a status with no way out, and that the bank is never asked to capture twice.
     - Base: MCS chapter 3 (Logical Formulas) and chapter 5 (Induction), with 5.4 (State Machines: the Invariant Principle, partial correctness and termination). Advanced: the moves as a finite automaton (statuses are its states, triggers its input, final statuses its accepting states) and as a directed graph: MCS 9.5 (Directed Acyclic Graphs and Scheduling), DPV 3.3 (depth-first search in directed graphs). Optional, not planned: TLA+ checks every order of two requests' steps by machine (a new tool, so ask first).
     - On paper, before the code: draw every move (FROM → TO, with its trigger) and circle the final statuses; find by hand any status with no path to a final one; prove by induction on the number of moves that a payment enters CAPTURING at most once; show that every payment ends (with no cycle in the graph, give a number that drops with every move; with a cycle, name what bounds it). Then say why the proof needs each move to be one atomic step, and which statement makes it one in the database.
     - Proof: a plain test that searches the graph from every status and reaches a final one; the invariant and its proof in `docs/payment-state-machine.md`.
     - Also topic 2, on code that exists: the packages form a directed graph through their imports, and today `acquirer`, `config`, `exception`, `merchant`, `payment` and `util` are one strongly connected component: each reaches all the others (checked 2026-12-19 with a scratch Tarjan run; for example `util` → `config` through `CardValidationUtil` and `IpAddressUtil`, and `config` → `util` through `DebugConfigurer`). Read DPV 3.4 (Strongly connected components); on paper, draw the graph from the imports and find the component by hand; then decide which edges to cut (Open decisions). ArchUnit 1.5.1's jar includes Tarjan's and Johnson's algorithms, and `slices().matching("com.gateway.(*)..").should().beFreeOfCycles()` keeps it fixed once the cycle is gone.
   - The other design questions wait for the milestone that needs them (unknown outcomes: milestone 3; 3D Secure: milestone 3b; fraud: after milestone 6).
4. **The first acquirer, Redsys: authorize.** Started on 2026-12-12, before steps 2 and 3. José wrote the endpoint and the use case; the call to Redsys works since 2026-12-16 (see Done). Still missing: the 3D Secure data, so every real payment ends FAILED with `SIS0218`.
   - Found 2026-12-16: Redsys's test merchant refuses a payment without 3D Secure data (see Open decisions), so this step needs at least its frictionless flow: `iniciaPeticionREST`, then `trataPeticionREST` with the 3D Secure and browser data.
   - Next: the frictionless flow. It needs the browser data in `AuthorizeRequest` and a fifth `AcquirerAnswer` for "the shopper must confirm" (a challenge).
   - Decide first: one call or two. Checked 2026-12-12: at Stripe, creating a PaymentIntent doesn't charge ("Upon confirmation, the PaymentIntent attempts to initiate a payment", payment-intents page); at Adyen, one `POST /payments` returns the result in `resultCode` (`Authorised`, `Refused`) for a direct flow (API reference, read through a summary). Also: how the card arrives (public test numbers only; the vault under Open decisions), and what a merchant gets for a decline (error contract). Point (a) is decided (2026-12-15).
   - The authorize request. Decided by José 2026-12-13: card number, expiry date and CVV, as a real gateway takes them (not only the number, as Claude had recommended). The amount and the currency come from the saved payment, never from the body. `AuthorizationRequest` has all of them since 2026-12-16. The 13 authorize requests in Postman send `cardNumber`, `expiryMonth`, `expiryYear` and `cvc` (2026-12-14); with another name in `AuthorizeRequest` (it still had `int ccv` that day) they all get a 400.
     - Checked 2026-12-13: Stripe requires number, `exp_month` and `exp_year`, and calls `cvc` optional but "highly recommended"; Adyen's card form requires all of them. The CVV must be a `String`: an `int` turns `"012"` into 12 (scratch test). It is never stored after authorization, "even if encrypted" (PCI DSS 3.3.1.2, PCI SSC FAQ), so the vault never holds it.
     - Check the card before the first transaction (number: digits only, 10 to 19, ISO's range; month 1 to 12; CVV 3 or 4 digits): in a scratch test, a request without a card got a 500 and left the payment in `AUTHORIZING`, so the right card then got a 409.
     - Where each check goes (José asked; scratch test 2026-12-14). Broken JSON or a missing month fails while Jackson builds the record, before the service or any annotation runs, so only `GlobalExceptionHandler.handleUnreadableBody` turns that 500 into a 400 (added 2026-12-14 at José's request, for every endpoint; `CreatePaymentTest.aBodyThatCannotBeReadGets400AndSavesNothing`). For wrong values, recommended: a plain check in the service, like `validCurrency`. Annotations on the record still give a 500 without a second handler method, and the text of their `MethodArgumentNotValidException` holds the rejected value, so Spring's DEBUG log showed the full card number. The text of `HttpMessageNotReadableException` can hold it too: never return or log `ex.getMessage()` there.
     - Recommended, not answered yet: finish authorize with the card only in memory, then build the vault as its own step. Authorize uses the card once; capture, void and refund use `acquirerReference`.
   - The key on authorize (José asked on 2026-12-13): yes, as on every `POST` that changes a payment, but not with create's structure. Both ways were tested on a scratch copy with the simulated bank:
     - Copy of create (key, bank call and result in one transaction): a failure after the bank's yes rolls the key back, so the retry calls the bank again (2 calls). Two keys for one payment also give 2 calls, and 12 slow cards make another shop's create wait 2.7 s.
     - Key saved together with `AUTHORIZING`, the bank called with no transaction open, the result in a second transaction: 1 call in every case, and 7 ms for the other shop. A retry while the payment is still `AUTHORIZING` gets a 409 (IETF draft and Stripe; Adyen uses 422 or 409). V2 needs no change.
     - `request_hash` is the SHA-256 of `authorize|<payment id>`. The operation has to be in it: without it, capture and void of the same payment would have the same hash, and a reused key would look like a retry. The card number stays out.
     - The status already stops a second authorize; the key gives the retry its answer. For partial refunds only the key tells a retry from a second refund.
   - Build: save the intent, commit, call the bank, save the result. `acquirerReference` needs a column (V3), because capture, void and refund send it back to the bank. The request record with the card number needs its own `toString()`: at DEBUG, Spring MVC logs the body it read, full number included (checked 2026-12-12). OpenTelemetry tracing starts with this first call (Scope).
   - Maths (topics 5, 6 and 4; method under "Maths through the gateway"). Four pieces, each tied to a decision of this step:
     - The card check, with Luhn's mod-10 digit. The point: refuse a mistyped card number before the first transaction, without asking Redsys. Base: MCS 8.6 (Modular Arithmetic) and 8.7 (Remainder Arithmetic), DPV 1.2. On paper: check 4548 8144 7972 7229 by hand; prove that changing any one digit always changes the sum mod 10 (doubling a digit and adding the digits of the result maps 0 to 9 onto 0 to 9 with no repeats); find the one swap of two neighbouring digits it misses. Proof: every public test card passes, and a test with one digit changed fails. José writes it in the card check (`CardValidationUtil` has no Luhn check today).
     - The order number, with the birthday bound. The point: the 12-character order (Claude's adapter, 2026-12-16) is computed from the payment id with no uniqueness check, so two payments can get the same one. There are N = 10⁴ × 62⁸ ≈ 2.2 × 10¹⁸ orders (4 digits, then 8 letters or digits). Base: MCS 16.4 (The Birthday Principle). Advanced: p ≈ 1 − e^(−n²/2N). On paper: derive it from 1 − x ≤ e^(−x); find n for p = 50% (about 1.74 billion payments) and p for 365 million payments, a year at a million a day (about 3%); follow both payments when Redsys answers `SIS0051` to the second, and again when milestone 3's job sends a cancel with that order; say what would make a shared order impossible instead of unlikely. Proof: the numbers and the decision in the step's design note.
     - The threads while Redsys answers, with queueing. The point: decide `spring.threads.virtual.enabled` (`performance.md`) with a number. By Little's law (L = λW), 40 authorizations a second (an assumption: a third of the 120 a second peak) that take 5.3 s each keep 212 requests waiting for Redsys at once, each holding a thread, and Tomcat has 200 (the other way round: 200 threads finish at most 200 ÷ 5.3 ≈ 37.7 a second). Base: MCS 18.4 and 18.5 (expectation) and chapter 20 (Random Walks, a first Markov chain). Advanced: Adan and Resing, "Queueing Systems": 3.4 (Little's law), chapter 4 (M/M/1 from its balance equations), 5.1 (M/M/c and its delay probability, the Erlang C formula), 11.3 (a stable recursion for many servers). On paper: derive M/M/1's distribution; compute the delay probability for 2 servers at 90% load by hand and check it against their table 5.1 (0.85); then code the recursion in jshell, which comes with JDK 25 (no Python needed), for 200, 220, 230 and 250 threads (to check yours: overloaded, 47.7%, 15.3%, 0.7%). The model assumes random service times, and Redsys takes about 5.3 s every time; milestone 6 shows how much that matters. Proof: the prediction in the note, then a load test against a fake acquirer that waits 5.3 s (never against Redsys: `payments-domain.md`).
     - The bank reference, with logic (topic 4). The point: the database itself refuses an approved payment with no `acquirer_reference`. V3 added the column, null until the bank approves; V3 is committed, so the rule goes in the next migration. "AUTHORIZED implies a reference" is p → q, written ¬p ∨ q: `CHECK (status <> 'AUTHORIZED' OR acquirer_reference IS NOT NULL)`, and the same for every status that comes after the bank's yes (José's list from step 3). Base: MCS 3.1 (Propositions from Propositions) and 3.3 (Equivalence and Validity). Advanced: SQL's three-valued logic: a CHECK passes when its expression is unknown, so `CHECK (amount > 0)` alone lets a NULL amount in (V1's `amount` also has `NOT NULL`), while `IS NOT NULL` is never unknown. On paper: the truth table of ¬p ∨ q, then the same table with unknown as a third value. Proof: a test where saving AUTHORIZED without a reference fails (checked 2026-12-19 on PostgreSQL 18.7: such a CHECK refuses ('AUTHORIZED', NULL)).
5. **Capture, void and refund:** the same recipe three times.
   - Capture: built 2026-12-19 (see Done). Open: a refused capture saves FAILED (José's draft), and the authorization may still hold the money on the card. From FAILED, the shop can neither void the payment nor capture it again.
   - Decide first: partial captures, and point (b).
   - Proof: the rejected moves (capture twice, refund before capture, void after capture) and a double refund from two threads. This ends milestone 2; then the milestones below, from 3.
   - Maths: no new topic; step 3's method again. Write the invariant "the amount refunded never exceeds the amount captured" (with partial refunds, their sum), prove that every move keeps it, and name the database statement that keeps it when two refunds arrive at once. Sums use `Math.addExact` (`payments-domain.md`).

Merchants, after milestone 2 unless a step needs them sooner:
- creating a merchant and its key from the app: a long random key from `SecureRandom`, stored as `hashApiKey`, shown once;
- `merchant_account` (José added it to V1 by 2026-12-12) is the dashboard login, with its own chain (`security.md`). Its passwords need a slow salted hash such as Spring Security's `BCryptPasswordEncoder` (`spring-security-crypto` 7.2.0), never the SHA-256 of `hashApiKey`.

Tables: V1 (committed 2026-12-12 in `649b2ba`) holds `merchant`, `payment_order` and `payment_event`, all in use, plus two that came early: `outbox_event` (milestone 5; its columns depend on the retry design) and `merchant_account` (the dashboard). It can't change any more: each step adds its own migration. V2 is step 2's `idempotency_key`, committed 2026-12-13 in `ab9fae3`, so it can't change either. V3 adds `acquirer_reference` (committed in `692f6f3`). V4 (`card_vault`) is José's, started on 2026-12-19 and not committed. A migration already applied to the dev database (named volume `postgres`) can't change: Spring Boot 4.2 runs Flyway with `validate-on-migrate` true by default, and Flyway 12.11.0 reports `CHECKSUM_MISMATCH`.

Steps 1 to 5 finish milestones 1 and 2 of seven:
1. Design: states, API, tables.
2. Happy path end to end: authorize, capture, void, refund against Redsys's test environment, with idempotency keys.
3. Failures: timeouts, duplicate answers, declines, no answer; resolving unknown outcomes; a second acquirer with failover.
   - 3b (added 2026-12-14). The card vault, then José's own 3D Secure: see "Authorize with 3D Secure, fraud and PCI DSS".
   - Maths for 3b (topic 5): client-side encryption. The point: the shop's server passes the card on without being able to read it, and only the gateway can. It adds one piece to 3b: the shop's page encrypts the card with the gateway's public key. Base: MCS 8.9 (Multiplicative Inverses and Cancelling) and 8.10 (Euler's Theorem). Advanced: RSA (MCS 8.11, DPV 1.4), then elliptic curves (X25519) and hybrid encryption, where the public-key step protects an AES-GCM key (JDK 25 has X25519, RSA-OAEP and AES-GCM, and no HPKE cipher). On paper: RSA with p = 61, q = 53 and e = 17: find d, encrypt 65, decrypt it, and prove why decryption works (to check yours: d = 2753, and 65 becomes 2790); add points on y² = x³ + 2x + 2 mod 17 from P = (5, 1) (to check: 2P = (6, 3), and P has order 19). Proof: a test where the shop's side holds only the public key and can't decrypt, the gateway can, and one changed byte fails AES-GCM's check.
4. Ledger and reconciliation.
   - Maths (topics 2 and 3, and NP-completeness). The point: most settlement lines match the ledger by reference (a join); the maths is for the lines without one. Base: DPV 7.3 (Bipartite matching) and 6.4 (Knapsack: the dynamic-programming table). Advanced: matching as a linear program and as a flow (DPV 7.1 to 7.3, including why whole-number capacities give a whole-number answer); a payout without a batch reference is subset-sum, which is NP-complete (DPV chapter 8). On paper: write a 3 × 3 matching as a linear program and solve it by hand; fill the table for a payout of 87.50 from payments of 12.50, 30.00, 45.00 and 57.50, find its two answers, and say what the report does then. In SQL, write "in the ledger but not in the file" with `NOT EXISTS`, not `NOT IN`: one NULL reference in the file makes `NOT IN` return no rows at all (three-valued logic again; checked 2026-12-19 on PostgreSQL 18.7). The ledger's "entries sum to zero per currency" is step 3's invariant method again. Proof: a test with planted mismatches (missing, extra, another amount) and an ambiguous payout reported as ambiguous, never guessed.
5. Webhooks: outbox, retries with backoff, signatures, dead-letter.
   - Maths (topic 5, with 1). The point: how a merchant knows that a webhook came from the gateway. `security.md` says HMAC-SHA256; compare it with Ed25519, which the merchant checks with a public key, so a copy of what the merchant holds can't forge a webhook. Decide here. Advanced: Schnorr signatures, the idea behind Ed25519. On paper: on 3b's small curve, sign one message and check it, then change one bit and watch the check fail; and how long a retry schedule lasts when each wait doubles (a geometric series; to check yours: 10 tries starting at 1 minute cover 1,023 minutes). Proof: a test where one changed byte in the body or the timestamp fails the check, and an old timestamp is refused.
6. Proof: load test against the targets in `rules/performance.md`, tracing, the README's failure catalogue.
   - Maths (topics 1 and 6). The point: check the predictions against real numbers. Base: DPV 0.3 (Big-O notation) and MCS 13.7 (Asymptotic Notation). On paper: how many levels a B-tree needs for a million keys when a page holds 100 or 300 of them (to check yours: 3 in both cases), and why the rate limiter does O(1) work per request on average (each request is added once and removed once). Proof: `EXPLAIN ANALYZE` on a million rows (`performance.md`), and the measured p95 and p99 next to step 4's queueing prediction. Measured on 2026-12-19 (PostgreSQL 18.7, a million rows): an index on `uuidv7()` keys ended 90% full and 30 MB, one on random UUIDs 71% full and 38 MB, because time-ordered keys fill pages at the right edge instead of splitting pages in the middle.
   - Maths, also topics 6 and 7: the payment lifecycle as an absorbing Markov chain. The point: from the load test's `payment_event` rows, how many moves a payment makes on average (each one an UPDATE and an event row) and what share ends in each final status. Read: Grinstead and Snell, "Introduction to Probability", 11.2 (Absorbing Markov Chains: the fundamental matrix N = (I − Q)⁻¹, the expected steps t = Nc, the end probabilities B = NR). On paper: a chain of 4 statuses with made-up probabilities, N by hand; then the real numbers in jshell. Proof: probabilities from the first half of the load test predict the second half's moves per payment.
7. A real bank (added 2026-12-12): moved to step 4 on 2026-12-16. What Redsys asks for is under Open decisions.

Only after 6: milestone 7, fraud rules with Redis, Kafka, ISO 8583. Done means a public repo, 10 or more catalogued failures each with a test, load-test numbers, 4 or 5 short design notes, and José can explain the whole system in 30 minutes without notes. The whole map (diagram, difficulty per area, one payment's path, and since 2026-12-12 a diagram of authorize with 3D Secure (2026-12-14) and a section "The guide" with the recipe and steps 1 to 5 above, 1b included; when Next steps changes, update that section too): https://claude.ai/artifact/K2DfFsmwLNba3qKxZnuepL

Maths after 6:
- Milestone 7's fraud rules (topic 8, in part). The point: base rates. With 0.1% fraud, a rule that catches 90% of it and flags 1% of good payments is right about only 8.3% of the payments it flags (Bayes' rule). Base: MCS chapter 17 (Conditional Probability). On paper: derive the 8.3%, then choose a rule's threshold from the cost of a missed fraud and of a refused good customer.
- Not decided: a machine-learning fraud module (topics 7 and 8, and convex optimization from 3). Recommended shape (Claude's, 2026-12-19): logistic regression scored in plain Java in the fraud area and trained offline with NumPy (scikit-learn only to check, no PyTorch); José writes the scorer, the training and the evaluation, Claude only the fake traffic and the plumbing, if asked. The maths: its log-loss, gradient and convexity; the correction after undersampling; precision and recall on simulated traffic, split by date (MCS 19.4 and 19.5 for the error bars). It would reverse "Out of scope: machine learning" (Scope), and its Python folder would be a new dependency (`collaboration.md`). No Python setup until the module is decided and starts (the answer to José's question of 2026-12-19). The research behind it (PSD2's TRA exemption, how Stripe and Adyen score, the Kaggle dataset, a traffic simulator, the setup for later): `.claude/reference/fraud-ml-research.md`.

**Open decisions**
- Design drift to settle before core code: Redis, Kafka and cache dependencies plus Redis and Kafka containers (the plan puts them after milestone 6; Spring Boot starts both on every local run, and the tests start a Redis container only to keep the health check UP; José wants to discuss Redis later; recommended: remove them until the fraud rules need Redis; the rate limiter doesn't need it with one instance); CORS on the merchant chain (a server-to-server API with secret keys; `security.md` gives the dashboard its own chain later); `ErrorResponse` lives in `payment/adapter/web` but the global handler uses it for every area; the `LocaleChangeInterceptor` bean is never registered, so `?lang=` does nothing.
- The cache (José is building it, 2026-12-13), for the payment that a retry gets back. Recommended: don't cache that read. With a million payments, it takes about 0.2 ms from PostgreSQL and the same from Redis (median, local containers). Checked on a scratch copy with his `CacheConfig` finished and `@Cacheable` on `PaymentOrderRepository.findPaymentOrder`:
  - It works, but after a status change a retry still gets the old status (CREATED, with AUTHORIZED in the database) until the entry is removed or expires (10 minutes).
  - With Redis paused and 12 retries from one shop: without `spring.data.redis.timeout`, each retry waits 60 s. Every failed cache call writes to `system_log`; when that took two connections at once, another shop's payment took up to 29.5 s. José fixed it the same day in `ab9fae3` (only `SystemLogWriter` opens a transaction now): 17 ms.
  - Authorize must read the payment's status from PostgreSQL, not from a cached `findPaymentOrder`: the answer to a retry depends on it.
- Error contract: decided with the first endpoint (step 1), and for declines and timeouts with the acquirers (step 4, milestone 3). Nothing before step 1 waits for it, because a domain error is plain Java with no HTTP status. Checked 2026-12-11: Stripe's errors page answers a declined card with a 4xx error of type `card_error` (the page names no exact status); Adyen answers a refusal with HTTP 200 and `resultCode: Refused` plus a `refusalReason`. `architecture.md` says RFC 9457 Problem Details with a stable code. Commit `3b11b01` copied LiftSync's `ErrorDTO(message)` instead (no code; the text follows `Accept-Language`) and removed `spring.mvc.problemdetails.enabled`. A standalone MockMvc probe (2026-12-10) showed that malformed JSON, a missing `Idempotency-Key`, a wrong method and an unknown path all return 500, because the `@ExceptionHandler(Exception.class)` catch-all also catches Spring MVC's own exceptions (a missing header is a 400 since 2026-12-13 and unreadable JSON since 2026-12-14; the rest still are 500s). `ApiException` holds an `HttpStatus`, so a domain error can't extend it without failing `ArchitectureTest`. Recommended: keep the rule (plain-Java domain errors, mapped to `ProblemDetail` plus a `code` in the web layer; English text). Public source: the IETF Idempotency-Key draft (-09) uses Problem Details, with 400 for a missing key, 409 while the first request is still running, and 422 for a key reused with a different body.
- Other LiftSync code from `3b11b01` that cannot run here: `QueryUtil` (José fixed its package name on 2026-12-11, but it is fed by a Hibernate `StatementInspector` and the project has no Hibernate ORM, so it records nothing), `Debug` (since `78a8976` a `DebugConfigurer` turns it on in dev, where `dd` puts whole objects into HTTP responses: a card-number leak once the vault exists), `IpAddressUtil.messageResolver` (static, never set), `EmailMessageValidationException`, `TransactionalGatewayManager` (its catch block swallows every failure), the Makefile's `restart` (calls a missing `up` target). Recommended: delete them; git keeps them. `QueryUtil` is José's N+1 tool: bring it back for milestone 6 (tracing) with a JDBC-level hook instead of Hibernate's.
- `ArchitectureTest`'s domain rule accepts any package named `domain`, so Spring Data's `Sort` or `Pageable` (on the classpath through `spring-boot-starter-data-redis`) would pass it (scratch probe, 2026-12-11). Recommended: allow only `com.gateway..domain..`, a test-only change; José hasn't answered yet. The rule also rejects `javax.crypto` (relevant to webhook signing, milestone 5, and to the vault's encryption), and it can't catch `Instant.now()` or I/O done with `java..` classes; review has to.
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
- Which bank's test environment to use. Decided by José 2026-12-16: Redsys, in step 4. What it asks for, checked 2026-12-12 on pagosonline.redsys.es and the Stripe and Adyen testing pages:
  - Redsys has a public test merchant that needs no registration, test cards, and a REST operation for each of our moves: preauthorization (1), confirmation (2), refund (3), cancellation (9). A CVV of 999 declines.
  - Its REST request needs the expiry date, and the CVV depending on the merchant's configuration. Its order number has at most 12 characters, so our UUID doesn't fit: the adapter calculates one from it (see Done, 2026-12-16).
  - Stripe recommends `pm_card_visa` instead of card numbers in server code, even in test mode. Adyen takes test card numbers with the prefix `test_`, and needs a test account.
  - Redsys ignores a request to skip authentication (`DS_MERCHANT_DIRECTPAYMENT: true`) for a card under PSD2, in its test environment too; the exemptions (`DS_MERCHANT_EXCEP_SCA`) must be activated by the bank (its parameter table).
  - Tested 2026-12-16, with José's OK: one preauthorization (type 1, €1.00, generic test Visa, no 3D Secure data) sent to `trataPeticionREST` with the public test merchant. Refused: HTTP 200 with `{"errorCode": "SIS0218", "errorCodeDescription": "El comercio está configurado como seguro y la operación es No segura"}`. So this merchant needs 3D Secure data, and a Redsys error comes with HTTP 200, with no `Ds_MerchantParameters` and no signature.
  - Tested the same day: the frictionless test card 4548 8144 7972 7229 is approved without a browser step (see Done). Not verified: whether the exemptions are activated.
- A second rate limit, per IP, for requests with a missing or unknown key: the limit per merchant can't see them (`rules/security.md`). Recommended: decide it after the first load test. If it is built, `IpAddressUtil` already reads the client's IP.
- The project name, and whether the GitHub repo is public from day one (recommended: yes).
- A package cycle (found 2026-12-19): `acquirer`, `config`, `exception`, `merchant`, `payment` and `util` form one cycle through their imports (the edges are in step 3's Maths line). José hasn't decided which edges to cut.

## Maths through the gateway

Decided by José on 2026-12-19. He learns the nine topics of his own list, from the base to master's level, at the gateway step that uses each one, so that each topic answers a real question about the gateway. Each step with maths has a "Maths" line under Next steps or under its milestone, with six parts, done in this order:
1. **The point:** the question about the gateway that the maths answers. A line that loses it is only homework.
2. **Base, then advanced:** the sections to read, base half first.
3. **On paper, before the code:** José works the exercises by hand until he can do them without notes (`collaboration.md`, Study). Claude sets them, checks his answers and gives hints; it doesn't solve them first unless he asks.
4. **Build:** the code that uses it, as in any step.
5. **Proof:** a test or a measured number.
6. **Note:** José writes the maths in his own words in `docs/maths/<topic>.md`, created with the first one; the step's design note links to it.

Where each topic of his list is learned:

| # | Topic | Where |
|---|---|---|
| 1 | Asymptotic analysis and recurrences | milestone 6; recurrences and the Master theorem from the book only (DPV 2.2) |
| 2 | Graphs and network flows | step 3 (the graph of statuses, and the package graph), milestone 4 (matching as a flow) |
| 3 | Linear programming and convex optimization | milestone 4 (linear programming); convex optimization only with the machine-learning module |
| 4 | Logic, automata and computability | step 3; step 4 (the bank-reference CHECK, SQL's three-valued logic); milestone 4 (`NOT IN`); computability from the book only |
| 5 | Number theory | step 4 (Luhn), milestone 3b (RSA, elliptic curves), milestone 5 (signatures) |
| 6 | Probability, hashing and randomized processes | step 4 (birthday bound, queueing), milestone 6 (queueing measured, the absorbing chain) |
| 7 | Linear algebra and spectral methods | milestone 6 (the absorbing chain's matrix inverse); the rest only with the machine-learning module; spectral methods from a book only |
| 8 | Bayesian and computational statistics | milestone 7 (base rates of the fraud rules); more only with the machine-learning module |
| 9 | Fourier analysis | from the book only (DPV 2.6) |

The books are under "Sources to learn from". Section numbers (MCS 5.4, DPV 3.3) are those of the editions named there.

## Authorize with 3D Secure, fraud and PCI DSS

Written on 2026-12-14 at José's request, after he asked how the parts fit together. José decided to build 3D Secure himself; the shape, the order and the levels below are Claude's recommendations that he asked to record here. The diagram (your code and the outside): https://claude.ai/artifact/K2DfFsmwLNba3qKxZnuepL#authorize

**Three separate things, plus authorize**

| | Question | Who decides |
|---|---|---|
| Fraud check | Does this payment look suspicious? | the gateway, with its own rules |
| 3D Secure | Is this person the owner of the card? | the issuer (the shopper's bank) |
| Authorize | Is there money, and does the bank accept? | the issuer, through the acquirer |
| PCI DSS | How must card data be protected? | nobody: rules for every step that touches the card |

When explaining, always name which bank: the issuer (the shopper's) or the acquirer (the shop's).

**The flow.** The shop makes one call, `/authorize`; it never chooses between 3DS and authorize.
- Without a challenge: CREATED, AUTHORIZING, AUTHORIZED.
- With one: CREATED, REQUIRES_ACTION, AUTHORIZING, AUTHORIZED.

1. The card arrives, with the shop's `returnUrl` (a field `AuthorizeRequest` doesn't have yet).
2. The fraud check blocks, continues or asks for 3DS. Until it exists, the test card decides.
3. The 3DS Server sends the `AReq` through the Directory Server. The `ARes` says fine, no, or challenge.
4. On a challenge: save REQUIRES_ACTION, keep the card in the vault, answer with a URL. The HTTP request ends here.
5. The browser opens the issuer's page (`CReq`) and the shopper approves.
6. The result arrives from server to server (`RReq`).
7. The browser comes back with the `CRes` and goes to the shop's `returnUrl`.
8. Save AUTHORIZING, commit, call the acquirer with the card and the 3DS proof, save the answer.

**What is our code and what is outside**

| Our code (real) | Outside (a fake or a test server) |
|---|---|
| Merchant API, fraud check, 3DS Server, card vault, acquirer adapter, recovery job | the shop, the shopper's browser, the Directory Server (Visa's, only for 3DS), the issuer's 3DS page (ACS), the acquirer, the Visa network with the issuer |

**Rules**
- 3DS is its own part of the gateway, behind an interface such as `ThreeDSecure` (start a check, receive its result). It gives a proof, and `Acquirer.authorize` takes that proof. Why not inside the acquirer's answer: AUTHORIZING then always means "we asked for the money", and the proof works with any acquirer (Stripe's import of 3DS results, Adyen's `mpiData`, Redsys's `DS_MERCHANT_MPIEXTERNAL`, which the shop must be allowed to use).
- Two endpoints, one for the result and one for the browser. Trust the `RReq`, never the browser.
- The browser has no API key: its endpoint is outside `/api/v1`, in its own filter chain, with a random token in the URL and only the token's hash saved. A payment id is not a secret (RFC 9562, section 8).
- A shopper can come back twice: the move out of REQUIRES_ACTION is a conditional update, so the acquirer is called once.
- Handle every `transStatus`, not only pass and fail: Y, N, C (challenge), A (attempt), U (could not be done), R (rejected, don't authorize).
- Each outside system has its URL in the configuration, so a fake can be changed for a test server. Use the real message names, with only the fields needed.
- PCI DSS: the project follows its main ideas and never claims to be compliant. Card number encrypted in the vault with the key outside the database, CVV never stored, no full card number in logs.

**How real the outside can be**
1. Our own small fake that plays the Directory Server and the issuer's page (two buttons), for the tests. Keep it small: a detailed card-network or issuer simulation is out of scope.
2. The same 3DS Server against /n software's public test Directory Server (nsoftware.com/kb/articles/3dsecure-tests; `https://3dstest.nsoftware.com/DirectoryServer.aspx`, no client certificate; challenge card 7654370980201119, password `password`). It checks less than a real one. Read its terms first: only its URL was opened, no message was sent.
3. Redsys's test environment, with Redsys's own 3DS (milestone 7).

Visa's real Directory Server is not possible: each 3DS Server is certified with Visa before it gets access (/n software, same page).

**Open since 2026-12-16: is our own 3DS Server still needed?** With Redsys, the gateway only integrates 3D Secure: Redsys gives the `threeDSServerTransID`, so it appears to run the 3DS Server (an inference: its pages don't say it). Our part is the browser data, REQUIRES_ACTION, the return URL and the second call with the `CRes`. Recommended: build that now, and our own 3DS Server only for an acquirer without 3DS, or to use one proof with two acquirers (Redsys lists `DS_MERCHANT_MPIEXTERNAL` for types 0, 1 and 7). José hasn't answered; it would change his decision of 2026-12-14.

**Order (written before Redsys became the first acquirer):** authorize without 3DS (step 4), step 5, milestone 3, then milestone 3b: the vault, then 3DS. 3DS needs the vault because the card must survive until the shopper is back, and the timed job of milestone 3 to close payments whose shopper never returns. Fraud rules stay after milestone 6.

**Tried on a scratch copy (2026-12-14),** with 3DS still inside the acquirer's answer and the card in memory: the browser steps work, two returns at once call the acquirer once (20 rounds), and a `CRes` sent after pressing Fail never authorizes. The shape with its own 3DS part has not been run.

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

- `backend/`: the Spring Boot app, base package `com.gateway`
- `frontend/`: the React app
- `docs/`: short design notes in English, one decision per file (created with the first note); `docs/maths/` holds José's maths notes, one topic per file, in his own words (see "Maths through the gateway")
- `postman/`: the Postman collection of the whole workflow, its dev environment, and the SQL for its three test shops
- `README.md`: overview and the failure catalogue (see `rules/testing.md`)

## Commands

Docker must be running for the app and for the tests. Maven needs JDK 25: in a terminal, `export JAVA_HOME=$(/usr/libexec/java_home -v 25)` first (the machine default is 21).

| What | Command |
|---|---|
| Run the backend (starts PostgreSQL through compose) | `cd backend && ./mvnw spring-boot:run` |
| Run everything in containers, backend and frontend included (stop the backend on the Mac first: both use port 8080, with no error) | `make start`, then `make down` |
| Backend tests | `cd backend && ./mvnw test` |
| Frontend dev server | `cd frontend && npm run dev` |
| Frontend build (includes the type check) | `cd frontend && npm run build` |
| Frontend lint | `cd frontend && npm run lint` |

## Scope

First scenario: a Spanish online shop requests a €100 Visa payment. The gateway checks fraud rules, optionally asks for 3D Secure, routes the payment to the acquirer (Redsys's test environment), gets the issuer's decision, and later captures it.

Build deep (the core):
1. Payment API and state machine: authorize, capture, void, refund, with idempotency keys.
2. Acquirers that misbehave (timeouts, slow or duplicate answers, declines, unknown outcomes), proved with fakes in the tests, and a router with failover between two acquirers.
3. A double-entry ledger, plus reconciliation against a simulated settlement file.
4. Webhooks to merchants: outbox, retries with backoff, signatures, dead-letter.

Keep small: 3D Secure (a small 3DS Server built by José plus a fake issuer page, not the full specification), fraud (rules and velocity counters, no machine learning), tokenization (a minimal vault), ISO 8583 (optional, later).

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
- Maths (see "Maths through the gateway"): "Mathematics for Computer Science" by Lehman, Leighton and Meyer (MCS; free; the plan's numbers are those of its LibreTexts edition); "Algorithms" by Dasgupta, Papadimitriou and Vazirani (DPV, 2006); "Queueing Systems" by Adan and Resing (Eindhoven University of Technology lecture notes, version of 26 March 2015, free); "Introduction to Probability" by Grinstead and Snell (free; its LibreTexts edition).
