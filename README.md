<img src="docs/images/hermes.png" align="right" width="112" alt="Hermes logo: a gold H with a wing">

# Hermes

Hermes is a simulated payment gateway: the service between an online shop and the bank. A shop calls its API to authorize, capture, void or refund a card payment. Hermes talks to the bank and keeps the payment correct when something goes wrong: the same request arrives twice, two requests arrive at once, or the bank never answers.

I'm building it to learn how payments work inside. The bank's side is the public test environment of Redsys, a Spanish card payment processor, so no real money moves and every card is a test card. The whole code base is here.

**Java 25 · Spring Boot 4.2 · PostgreSQL 18 · Flyway · Redsys · Docker · JUnit 6 · Testcontainers · ArchUnit**

## What it does today

- **The life of a payment.** Create, authorize, capture, void and refund. Every status change is saved in the payment's history.
- **3D Secure.** When the card's bank wants the shopper to confirm, the shop gets a link for them, and the payment continues when they come back.
- **Safe retries.** Every request that changes a payment carries an `Idempotency-Key`, so a shop that gets no answer can safely send it again.
- **A card vault.** A card is saved only when the shopper has to confirm, because the bank needs it again when they come back. It is encrypted with AES-256-GCM, and deleted after that.
- **Shops are separate.** Each one has its own API key, sees only its own payments, and can make 30 requests a second.

## Where to start

If you only have a few minutes, read one of these:

1. [`PaymentService`](backend/src/main/java/com/gateway/payment/application/PaymentService.java). Each operation saves what it is about to do, calls the bank, and then saves the answer.
2. [`PaymentRepository.moveStatus`](backend/src/main/java/com/gateway/payment/adapter/db/PaymentRepository.java). The one SQL statement that changes a payment's status. When two requests arrive at once, only one can win it.
3. [`AcquirerAnswer`](backend/src/main/java/com/gateway/acquirer/application/AcquirerAnswer.java). The five ways a call to the bank can end. "No answer" is one of them, and a `switch` that forgets it doesn't compile.
4. [`CapturePaymentTest`](backend/src/test/java/com/gateway/payment/CapturePaymentTest.java). Eight captures at once, a bank that never answers, and a retry with the same key.

## How a payment moves

```mermaid
stateDiagram-v2
    [*] --> CREATED
    CREATED --> AUTHORIZING: authorize
    AUTHORIZING --> AUTHORIZED: approved
    AUTHORIZING --> FAILED: refused
    AUTHORIZING --> REQUIRED_ACTION: 3D Secure
    REQUIRED_ACTION --> AUTHORIZING: shopper is back
    REQUIRED_ACTION --> FAILED: too late
    AUTHORIZED --> CAPTURING: capture
    CAPTURING --> CAPTURED: approved
    CAPTURING --> FAILED: refused
    AUTHORIZED --> VOIDING: void
    VOIDING --> VOIDED: approved
    VOIDING --> AUTHORIZED: refused
    CAPTURED --> REFUNDING: refund
    REFUNDING --> REFUNDED: approved
    REFUNDING --> CAPTURED: refused
```

A status that ends in `ING` means that Hermes is waiting for the bank. Authorize, capture, void and refund all follow the same steps:

1. In one transaction, save the `Idempotency-Key`, move the payment to its waiting status and add the change to its history.
2. Call the bank with no transaction open, so a slow bank doesn't hold a database connection.
3. In a second transaction, save the bank's answer.

If the bank doesn't answer, the payment stays in its waiting status. A timeout is not a decline: the bank may have said yes.

## When something goes wrong

Each of these failures has a test that causes it. Its name is under the failure.

| What goes wrong | What Hermes does |
|---|---|
| A shop sends the same request twice<br>[`aRetryWithTheSameKeyGetsTheFirstPayment`](backend/src/test/java/com/gateway/payment/CreatePaymentTest.java) | The second request gets the first payment. No new one is created |
| Eight requests with the same key arrive at once<br>[`requestsWithTheSameKeyAtTheSameTimeCreateOnePayment`](backend/src/test/java/com/gateway/payment/CreatePaymentTest.java) | One payment is created, and all eight get it |
| A key is used again for a different request<br>[`aKeyReusedForAnotherRequestGets422AndSavesNothing`](backend/src/test/java/com/gateway/payment/CreatePaymentTest.java) | 422, and nothing is saved |
| Eight captures of one payment arrive at once, or eight refunds<br>[`capturesAtTheSameTimeTakeTheMoneyOnce`](backend/src/test/java/com/gateway/payment/CapturePaymentTest.java)<br>[`refundsAtTheSameTimeReturnTheMoneyOnce`](backend/src/test/java/com/gateway/payment/RefundPaymentTest.java) | One wins and the others get a 409. The bank is asked once |
| Captures and voids of one payment arrive at once<br>[`capturesAndVoidsAtTheSameTimeMoveThePaymentOnce`](backend/src/test/java/com/gateway/payment/VoidPaymentTest.java) | One request wins, so a payment is never both captured and voided |
| The bank never answers a capture<br>[`aCaptureWithNoAnswerStaysCapturing`](backend/src/test/java/com/gateway/payment/CapturePaymentTest.java) | The payment stays `CAPTURING`. It is not marked as failed, because the bank may have taken the money |
| The bank never answers an authorization, and the shop tries again with a new key<br>[`afterNoAnswerANewKeyDoesNotCallTheBankAgain`](backend/src/test/java/com/gateway/payment/AuthorizePaymentTest.java) | 409. The bank may have approved the first one, so it is not asked again |
| An approval arrives with a wrong signature<br>[`anApprovalSignedWithAnotherKeyIsNotTrusted`](backend/src/test/java/com/gateway/acquirer/adapter/redsys/RedsysAcquirerTest.java) | It is not trusted. The payment is treated as one with no answer |
| The shopper's return from 3D Secure arrives eight times at once<br>[`returnsAtTheSameTimeCallTheBankOnce`](backend/src/test/java/com/gateway/payment/ChallengeTest.java) | The bank is asked once |
| The shopper comes back from 3D Secure after 15 minutes<br>[`anExpiredChallengeFailsWithoutCallingTheBank`](backend/src/test/java/com/gateway/payment/ChallengeTest.java) | The payment fails and the card is deleted. The bank is not asked |
| A shop tries to capture another shop's payment<br>[`anotherShopsPaymentGets404AndDoesNotMove`](backend/src/test/java/com/gateway/payment/CapturePaymentTest.java) | 404, as if it didn't exist |
| The database is down while an API key is checked<br>[`databaseDownDuringTheKeyLookupGets500`](backend/src/test/java/com/gateway/config/DatabaseDownDuringAuthenticationTest.java) | 500 and not 401, so the shop doesn't think its key is wrong |

## Systems and tools

| System | What it is for |
|---|---|
| Java 25, Spring Boot 4.2 | One application: Spring MVC for the API, Spring Security for the API keys |
| PostgreSQL 18 | Payments, their history, refunds and idempotency keys. The SQL is written by hand with `JdbcClient`, with no ORM |
| Flyway | The changes to the database, one numbered file for each |
| Redsys test environment | The bank's side: authorization, 3D Secure, capture, cancellation and refund, with signed messages |
| Docker Compose | PostgreSQL for development, or the whole project in containers |
| JUnit 6, Testcontainers, ArchUnit | Tests against a real PostgreSQL, and one that keeps Spring out of the domain classes |
| Postman | The whole workflow, as requests with checks |
| React 19, TypeScript, Vite | The panel where a shop sees its payments. Its screens are built, but the backend doesn't serve their data yet |

## API

| Request | What it does |
|---|---|
| `POST /api/v1/payment` | Creates a payment |
| `GET /api/v1/payment/{id}` | Returns a payment and its status |
| `POST /api/v1/payment/{id}/authorize` | Asks the bank to hold the money on the card |
| `POST /api/v1/payment/{id}/capture` | Takes the money that was held |
| `POST /api/v1/payment/{id}/void` | Releases it without taking it |
| `POST /api/v1/payment/{id}/refund` | Gives back all or part of a captured payment |
| `GET /api/3ds/challenge/{token}` | Sends the shopper's browser to the 3D Secure page |
| `POST /api/3ds/notification/{token}` | Receives the browser when it comes back |

A shop sends its API key in `Authorization: Bearer <key>`, and an `Idempotency-Key` with every `POST`. Amounts are in the smallest unit of the currency: `1999` is €19.99, and `19.99` gets a 400. Error messages are in English or Spanish, depending on `Accept-Language`.

## Run it

You need Docker and JDK 25. From the root of the project, create a `.env` file with two keys. The first one is the key that Redsys publishes for its test environment, the same for everyone:

```bash
cat > .env <<EOF
REDSYS_SECRET_KEY=sq7HjrUOBfKmC576ILgskD5srU870gJ7
CARD_VAULT_KEY_V1=$(openssl rand -base64 32)
EOF
```

Start the backend. It also starts PostgreSQL, Redis and Kafka in Docker, and creates the tables:

```bash
cd backend && ./mvnw spring-boot:run
```

Without JDK 25, `make start` runs the whole project in containers instead.

In another terminal, from the root, add the test shops and create a payment:

```bash
docker compose -f docker-compose-dev.yaml exec -T postgres psql -U root -d hermes < postman/dev-merchants.sql

curl localhost:8080/api/v1/payment \
  -H 'Authorization: Bearer dev_key_shop_a' \
  -H 'Idempotency-Key: order-1' \
  -H 'Content-Type: application/json' \
  -d '{"amount": 10000, "currency": "EUR"}'
```

Send it again and you get the same payment. Change the amount and you get a 422. The rest of the flow is in the [Postman collection](postman/collections), and `05 Authorize, capture, refund` is a good first folder. It calls the Redsys test environment.

The tests need Docker, but not the `.env` file:

```bash
cd backend && ./mvnw test
```

All 1,052 pass (December 2026). 800 of them are five concurrency tests of the rate limiter, each repeated 100 to 300 times.

## Known limits

- **A payment can wait forever.** Nothing closes it yet if the bank never answers, or if the shopper never comes back from 3D Secure. In the second case the encrypted card stays in the database too, although Hermes stops reading it after 15 minutes.
- **Only part of it has run against Redsys.** Its test environment approved one authorization sent by this code. Capture, void, refund and a 3D Secure confirmation have only run against the fakes in the tests.
- **One refund per payment.** It can be partial, but the rest can't be refunded later.
- **One instance.** The rate limit is in memory, so a second instance would let each shop make twice as many requests.
- **No load test yet.** The goal is 500,000 to 1,000,000 requests a day, and I haven't measured it.
- **Not for real cards.** It isn't PCI DSS compliant.

Still to build: a second bank to fall back on, a double-entry ledger, reconciliation with the bank's settlement file, webhooks to the shops, fraud rules and a checkout page. Docker Compose already starts Redis and Kafka, but no feature uses them yet.

## What is in this repository

| Folder | Content |
|---|---|
| [`backend/`](backend/src/main/java/com/gateway) | The gateway, with one package for each area: `payment`, `acquirer`, `vault`, `merchant`, `ratelimiter` |
| [`backend/.../db/migration/`](backend/src/main/resources/db/migration) | The database, from the first table to the last change |
| [`postman/`](postman/collections) | The Postman collection, its environment and three test shops |
| [`frontend/`](frontend) | The merchant panel, and the list of endpoints it needs |

## About me

I'm José López, a backend software engineer in Mallorca, Spain. I work at Conjurer Services SA, as part of the backend team for IKEA's e-commerce in the Canary and Balearic Islands, the Caribbean and Central America. [LiftSync](https://www.liftsync.es), a coaching platform, is my own product, and part of its backend is in [this showcase](https://github.com/JoseLopezz02/liftsync-showcase).

[LinkedIn](https://linkedin.com/in/jose-lopez-backend)
