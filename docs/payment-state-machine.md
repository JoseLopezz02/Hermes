# Payment state machine

Status: draft

## Scope

In: one card payment with separate authorization and capture, an optional fraud check and 3D Secure step, void, refund, decline, and acquirer calls that time out.

Out (for now): disputes and chargebacks, incremental authorization, several captures on one payment, payouts, settlement (that belongs to the ledger).

## Diagram

<!-- Mermaid syntax reminder (replace with your design):
```mermaid
stateDiagram-v2
    [*] --> StateA : command or event
    StateA --> StateB : event / side effect
    StateB --> [*]
```
-->

## Transitions

| From | Command or event | To | Triggered by (merchant API, acquirer answer, shopper, scheduled job) | Side effects (ledger entry? webhook?) |
|---|---|---|---|---|
| | | | | |

## Final states

## Requests that must be rejected

| Request | In state | Error returned |
|---|---|---|
| | | |

## Decisions

1. Is a refund part of the payment's state machine, or does each refund have its own?
2. Which states are final, and what happens when a request arrives for a payment in a final state?
3. Every call to an acquirer can time out (authorize, capture, void, refund). What is the payment's state while it waits for an answer, and where does it go after a timeout?
4. Who moves a payment out of an unknown outcome, and to which states?
5. What does 3D Secure add, and what happens if the shopper never comes back?
6. What happens to an authorization that is never captured?
7. Partial capture, partial refund, several refunds: which ones are allowed in the first version, and why?
8. Is "the acquirer could not be reached" the same outcome as "the issuer declined"?
9. Where does the fraud check sit, and what state does a rejection lead to?

## Open questions
