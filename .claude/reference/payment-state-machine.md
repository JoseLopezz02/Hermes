# Reference design: payment state machine

Made by Claude on 2026-12-09 to check José's draft against. This is **not** José's design document: his own decisions, in his own words, go in `docs/payment-state-machine.md`.

How to use it:
- Use it to review José's worksheet, domain code and tests: compare, then point out differences as questions.
- Don't paste it into his files, and don't give him the answers to the worksheet questions.
- If José decides differently and can justify it, his decision wins. Note the difference in `docs/`, not here.

Times marked "for example" are placeholders.

## Payment

```mermaid
stateDiagram-v2
    state "REQUIRES_ACTION (3DS)" as REQUIRES_ACTION
    [*] --> CREATED : merchant creates payment
    CREATED --> DECLINED : fraud check rejects
    CREATED --> REQUIRES_ACTION : 3DS needed
    CREATED --> AUTHORIZING : no 3DS needed
    REQUIRES_ACTION --> AUTHORIZING : shopper passes 3DS
    REQUIRES_ACTION --> DECLINED : 3DS failed
    REQUIRES_ACTION --> EXPIRED : shopper never returns
    AUTHORIZING --> AUTHORIZED : approved
    AUTHORIZING --> DECLINED : issuer declines
    AUTHORIZING --> FAILED : no acquirer reachable
    AUTHORIZING --> REVERSING : no answer in time
    REVERSING --> REVERSING : no answer, repeat
    REVERSING --> FAILED : reversal confirmed
    AUTHORIZED --> CAPTURING : merchant captures
    AUTHORIZED --> VOIDING : merchant voids
    AUTHORIZED --> EXPIRED : 7 days, no capture
    CAPTURING --> CAPTURED : confirmed
    CAPTURING --> AUTHORIZED : rejected
    CAPTURING --> CAPTURING : no answer, retry
    VOIDING --> VOIDED : confirmed
    VOIDING --> VOIDING : no answer, repeat
```

Waiting states (a request is out at the acquirer, no answer yet): `AUTHORIZING`, `CAPTURING`, `VOIDING`, `REVERSING`.

### Final states

| State | Meaning |
|---|---|
| `CAPTURED` | The money is taken. Refunds continue in their own machine. |
| `VOIDED` | The merchant cancelled before capture. The hold is released. |
| `DECLINED` | The fraud rules, 3D Secure or the issuer said no. The reason is stored. |
| `FAILED` | A technical failure with no hold left: no acquirer was reachable, or the authorization was reversed after a timeout. The shopper can pay again with a new payment. |
| `EXPIRED` | The shopper never finished 3D Secure, or the merchant never captured within 7 days. The reason is stored. |

### Six rules

1. A waiting state means "sent, no answer yet". A timeout or a crash leaves the payment there. Only an answer or the recovery job moves it on.
2. An authorization with no answer is reversed. Capture, void, reversal and refund calls with no answer are repeated with the same reference: repeating those can't take money twice, but repeating an authorization could create a second hold.
3. Going back needs a definite "no": `CAPTURING` returns to `AUTHORIZED` only when the acquirer rejects the capture, never after a timeout.
4. An acquirer answer counts only in its matching waiting state. A duplicate or late answer is logged and ignored.
5. Every move is a conditional update (`WHERE status = :expected`). When two moves compete, such as a capture and the expiry job, the first commit wins.
6. If the acquirer refused the connection, the request never arrived: the router tries the next acquirer and the payment stays `AUTHORIZING`. With none left, it goes to `FAILED`.

Assumption: the simulated acquirers deduplicate capture, void, reversal and refund requests by reference.

### Every transition (21)

| From | Event | To | Triggered by | Side effects |
|---|---|---|---|---|
| start | merchant creates payment | `CREATED` | Merchant API | Fraud check runs right away |
| `CREATED` | fraud check rejects | `DECLINED` | Fraud check | Webhook `payment.declined` |
| `CREATED` | 3D Secure needed | `REQUIRES_ACTION` | Fraud check result | Response carries the 3D Secure link |
| `CREATED` | no 3D Secure needed | `AUTHORIZING` | Fraud check result | Authorization sent after commit |
| `REQUIRES_ACTION` | shopper passes 3D Secure | `AUTHORIZING` | Shopper | Authorization sent after commit |
| `REQUIRES_ACTION` | 3D Secure failed | `DECLINED` | Shopper | Webhook `payment.declined` |
| `REQUIRES_ACTION` | time limit passes (for example 30 minutes) | `EXPIRED` | Scheduled job | Webhook `payment.expired` |
| `AUTHORIZING` | approved | `AUTHORIZED` | Acquirer answer | Webhook `payment.authorized`. No ledger entry: no money moved yet |
| `AUTHORIZING` | declined | `DECLINED` | Acquirer answer | Webhook `payment.declined` |
| `AUTHORIZING` | no acquirer reachable | `FAILED` | Router | Webhook `payment.failed` |
| `AUTHORIZING` | no answer in time | `REVERSING` | Recovery job | Reversal sent |
| `REVERSING` | no answer | `REVERSING` | Recovery job | Reversal repeated, same reference |
| `REVERSING` | reversal confirmed | `FAILED` | Acquirer answer | Webhook `payment.failed` |
| `AUTHORIZED` | capture, amount ≤ authorized | `CAPTURING` | Merchant API | Capture sent after commit |
| `AUTHORIZED` | void | `VOIDING` | Merchant API | Void sent after commit |
| `AUTHORIZED` | 7 days without capture | `EXPIRED` | Scheduled job | Webhook `payment.expired` |
| `CAPTURING` | confirmed | `CAPTURED` | Acquirer answer | Ledger entry. Webhook `payment.captured` |
| `CAPTURING` | rejected | `AUTHORIZED` | Acquirer answer | Webhook `payment.capture_failed` |
| `CAPTURING` | no answer | `CAPTURING` | Recovery job | Capture repeated, same reference |
| `VOIDING` | confirmed | `VOIDED` | Acquirer answer | Webhook `payment.voided` |
| `VOIDING` | no answer | `VOIDING` | Recovery job | Void repeated, same reference |

## Refund (its own machine)

```mermaid
stateDiagram-v2
    [*] --> PENDING : accepted, amount reserved
    PENDING --> SUCCEEDED : confirmed
    PENDING --> FAILED : rejected, amount released
    PENDING --> PENDING : no answer, retry
```

- Why separate: a payment can have several refunds, each sent, timing out, failing or succeeding on its own. The payment stays `CAPTURED`; "partly refunded" is derived from the amounts.
- A refund is accepted only for a `CAPTURED` payment.
- Accepting it and reserving the amount is one conditional update on the payment: `refunded + amount ≤ captured`, pending refunds included.
- `PENDING` with no answer: repeated with the same reference. `FAILED` releases the reserved amount. `SUCCEEDED` writes the ledger entry and sends `refund.succeeded`.

## Requests the API rejects

| Request | When | Answer |
|---|---|---|
| Capture | Payment not `AUTHORIZED`, including while `CAPTURING` | 409 |
| Capture | Amount above the authorized amount | 422 |
| Void | Payment not `AUTHORIZED` (after capture, refund instead) | 409 |
| Refund | Payment not `CAPTURED` | 409 |
| Refund | Amount above captured minus refunded, pending refunds included | 422 |
| Any command | Payment in a final state (refunds on `CAPTURED` excepted) | 409 |
| Same `Idempotency-Key`, different body | Any time | 422 |
| Same `Idempotency-Key`, first request still running | Any time | 409 |
| Same `Idempotency-Key`, same body | Any time | Not an error: the first answer is returned |

## The 9 scenarios

| Scenario | What happens |
|---|---|
| 1. Merchant sends "capture" twice | Same key: the first answer is returned. New key: the payment is already `CAPTURING` or `CAPTURED`, so 409. |
| 2. Authorization times out after sending | `AUTHORIZING` → `REVERSING` → `FAILED`. No hold is left; the shopper pays again. |
| 3. Capture times out | Stays `CAPTURING`; the capture is repeated with the same reference until the acquirer answers. |
| 4. Void after capture | 409. The merchant refunds instead. |
| 5. €80 refund, then €30, on €100 | The first refund reserves €80. Second: 80 + 30 > 100, so 422. |
| 6. Shopper closes the browser during 3D Secure | `REQUIRES_ACTION` → `EXPIRED` after the time limit. Nothing was authorized. |
| 7. Nobody captures for 8 days | `AUTHORIZED` → `EXPIRED` on day 7. A capture on day 8 gets 409. |
| 8. Acquirer answers "approved" twice | The second answer finds `AUTHORIZED`, not `AUTHORIZING`, so it is ignored. |
| 9. Fraud check rejects | `CREATED` → `DECLINED`. No acquirer is called. |
