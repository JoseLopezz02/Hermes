# Payments domain rules

## Simulation boundaries

- No real money, no real card data, no connection to a live bank or provider. Use public test card numbers only. A provider's public test environment is allowed later, as another `Acquirer` adapter (José, 2026-12-12); its keys come from environment variables.
- Nothing from any employer or real payment provider: no code, no private documentation, no data. Public documentation only.
- Never log a full card number or a CVV, even a test one. Show at most the last 4 digits. Never store the CVV. A record that holds a card number overrides `toString()`, as `AuthorizationRequest` does.

## Money

- Amounts are a `long` in minor units plus an ISO 4217 currency code (`EUR`, 10000 = €100.00). Never `double` or `float`. Request records read the amount as `BigDecimal` and convert it once with `longValueExact()` (José, 2026-12-20); from there on it is a `long`.
- Don't assume 2 decimals: the number of minor units depends on the currency (JPY has 0).
- Overflow must fail, not wrap: use `Math.addExact`, `Math.subtractExact` and `Math.multiplyExact`.
- Never add amounts in different currencies.

## Payment state machine

- All states and allowed transitions are defined in one place in the domain (sealed types or an enum, with an exhaustive `switch`).
- An invalid transition is an explicit error, never ignored.
- In the database, a transition is a conditional update (`WHERE status = :expected`). 0 rows updated means another request changed it first.

## Idempotency

- Every state-changing API call needs an `Idempotency-Key` header, scoped to the merchant.
- Same key, same request: return the stored response and don't repeat the effect.
- Same key, different request: reject it with an error.
- The key and the effect are saved in the same database transaction.

## Acquirers and unknown outcomes

- A timeout after the request was sent is an unknown outcome, not a decline: the issuer may have approved it.
- Never retry an unknown outcome at another acquirer, because that can charge twice. Resolve it first (status check or reversal).
- Fail over to another acquirer only when the first one provably never received the request (for example, the connection was refused).
- Failures (timeout, slow or duplicate answer) come from a fake `Acquirer` in the test code, never from a bank's test environment, so a test can repeat each one. Never send a load test to a bank's test environment.

## Ledger

- Double-entry: the entries of one ledger transaction sum to zero per currency.
- Entries are never updated or deleted. A correction is a new entry.
- Balances are derived from the entries.

## Time

- Inject `java.time.Clock`. Don't call `Instant.now()` directly in the domain.
- Store times as `timestamptz`, in UTC.
