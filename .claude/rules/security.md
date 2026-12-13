# Security rules

## Spring Security

- The starter is in the build, so every endpoint is locked until a `SecurityFilterChain` allows it. Configure security only with `SecurityFilterChain` beans.
- Every URL starts with `/api`. Merchant API (`/api/v1/**`): its own filter chain, stateless, CSRF disabled for this chain only, authenticated by an API key header.
- API keys are stored only as a hash. The full key is shown to the merchant once.
- Create the API key filter with `new` inside the security configuration. Don't make it a `@Component`: Spring Boot would also register it as a servlet filter, and it would run twice.
- The dashboard gets a separate filter chain later.
- Actuator: only `/actuator/health` is public.

## Rate limit per merchant

Every `/api/v1/**` request passes a thread-safe limiter with one window per merchant. It stops a buggy retry loop or a leaked key from using the capacity of the other merchants (`performance.md`). Built by José on 2026-12-12 in the `ratelimiter` package; its API test is missing (step 1b in `CLAUDE.md`).

- **Base:** José's own `PerKeyRateLimiter` and `SlidingWindowRateLimiter`. Port them with their tests from his exercise (`~/Developer/exercises/rate-limiter`), not from LiftSync: LiftSync's copy has no constructor checks and no tests of its own. The exercise's 815 tests pass on JDK 25 (2026-12-12).
- **Why it is thread-safe, and must stay so:** `ConcurrentHashMap.compute` makes "find or create the window, drop old events, check, record" one atomic step per key, and `evictIdle` uses `computeIfPresent`, so it can't remove a window in use. Never split the check from the record.
- **The key is the merchant id,** after authentication. Never the key from the header or its hash: anyone can invent keys, and each new one would get a fresh window and a new map entry.
- **Where:** a `HandlerInterceptor` on `/api/v1/**`, as in LiftSync, so that `TooManyRequestsException` goes through the global handler and uses the same error format as the rest. One limit for the whole merchant API; no `@RateLimit` annotation until an endpoint needs its own limit.
- **Before idempotency.** A 429 means nothing was done, so it is never stored as the key's answer, and the merchant can retry with the same key. Stripe does the same: an error before execution, such as rate limiting, doesn't "cache a result" (error-low-level page).
- **The answer:** 429 with `Retry-After` in seconds (RFC 6585 §4: the header is optional, and a 429 must not be cached).
- **The limit is configuration.** José chose 30 requests a second per merchant, a quarter of the peak. For comparison, Stripe's default is 100 a second per live account and 25 per endpoint; Adyen answers 429 too, with no number on its response-handling page.
- **Time:** `System.nanoTime()` through the `LongSupplier`, not the `Clock` bean. It measures elapsed time, and changes to the system clock don't affect it.
- **In memory, for one instance.** With two instances each merchant would get twice the limit; only then does the counter move to Redis.
- **What it doesn't stop:** requests with a missing or unknown key. They end in a 401 before the interceptor, and each unknown key costs one hash and one query. A limit per IP, before the key lookup, would cover them (see Open decisions in `CLAUDE.md`).
- **Tests:** many threads with one merchant never pass the limit; one merchant at its limit doesn't affect another; a 429 saves no payment.

## Outside Spring Security

- Webhooks sent to merchants are signed with HMAC-SHA256 over a timestamp and the body, in plain Java.
- Card data protection (tokenization, encryption) lives in the `vault` area.
- No secrets in the repository. Local values come from environment variables or `../../docker-compose-dev.yaml`, and those are development values only.
