# Spec: Virtual Card Lifecycle

Status: ready-for-agent

Source: `BRIEF.md`, refined in a grilling session. Vocabulary follows `GLOSSARY.md`. Architectural decisions are recorded in `docs/adr/0001`–`0004`.

## Problem Statement

Cardholders of our digital bank (an Ireland-licensed e-money institution) cannot get or control payment cards themselves. They cannot create a virtual card for online spending, stop a card they no longer trust, cap what a card can spend, see what a card was used for, or get rid of a card for good.

Operations and compliance staff have no tooling for cards either. A support agent on a call cannot see the customer's card or freeze it for them. A fraud analyst who spots suspicious activity cannot stop the card immediately. A compliance officer cannot get a complete, trustworthy record of who changed what on a card and when.

As a regulated institution we need every state change to be auditable, sensitive card data to stay outside our systems, and every actor to have only the access they need.

## Solution

A new **Card Service** lets cardholders manage **Visa virtual debit cards** in the app. Cards are denominated in EUR and spend directly from a linked account. A cardholder can:

- create a card on one of their accounts (up to 5 non-closed cards per customer);
- see the full card details through the processor's secure display;
- freeze and unfreeze the card;
- set per-transaction, daily and monthly spending limits;
- browse the card's transactions;
- close the card permanently.

Our bank **decides every card authorisation in real time**. The card issuing processor calls our webhook for each payment attempt. The Card Service checks the card's state, freeze holds and limits, and places a funds hold in the core ledger, and answers within the processor's 1.5 s deadline. Card numbers and CVVs never enter our systems: the processor stores them, and only the processor's iframe/SDK displays them.

Staff use a separate internal back-office API:

- **Support agents** look up cards and freeze them on the customer's request.
- **Fraud analysts** place and lift bank freezes, and close cards for fraud.
- **Compliance officers** have read-only access to everything, including the full audit trail and exports.

No staff member can create a card or raise a limit.

Every state-changing action is recorded, including denied attempts. Records go to the central immutable audit store and are kept for 7 years. Domain events are published so other services, such as notifications and fraud scoring, can react.

## User Stories

### Cardholder: creating and viewing cards

1. As a cardholder, I want to create a virtual card linked to one of my EUR accounts, so that I can pay online without exposing my account details.
2. As a cardholder, I want to give a card an optional nickname (e.g. "Subscriptions"), so that I can tell my cards apart.
3. As a cardholder, I want to rename a card's nickname later, so that the label stays meaningful.
4. As a cardholder, I want card creation to require strong authentication, so that someone with my unlocked phone cannot mint cards.
5. As a cardholder, I want a clear message when I already have 5 non-closed cards, so that I know I must close one before creating another.
6. As a cardholder on a joint account, I want to create my own card on that account, so that I can spend from the shared balance with a card in my own name.
7. As a cardholder, I want to be told when a card is still being issued, so that I know it isn't usable yet and will appear shortly.
8. As a cardholder, I want to list all my cards with their state, last 4 digits, expiry, nickname and linked account, so that I can see everything at a glance.
9. As a cardholder, I want to filter my cards by account and include or exclude closed cards, so that the list stays relevant.
10. As a cardholder, I want to see the full card number, expiry and CVV in the app after strong authentication, so that I can enter them at an online checkout.
11. As a cardholder, I want the full card details shown only briefly through a secure component, so that they are not stored on my device or by the bank.

### Cardholder: freezing

12. As a cardholder, I want to freeze a card instantly without step-up authentication, so that I can react immediately if I misplace my details.
13. As a cardholder, I want freezing an already-frozen card to just succeed, so that a double tap does not show an error.
14. As a cardholder, I want to unfreeze a card I froze myself (with strong authentication), so that I can use it again.
15. As a cardholder, I want to see that my card is "frozen by the bank" with a contact-support message and no unfreeze button, so that I understand why I can't unfreeze it.
16. As a cardholder, I want my own unfreeze to leave the card frozen if the bank also froze it, so that my action doesn't override a bank decision. I also want the app to tell me this.
17. As a cardholder, I want to be notified when the bank freezes or closes my card, so that I'm not surprised at checkout.

### Cardholder: limits

18. As a cardholder, I want every new card to start with sensible default per-transaction, daily and monthly limits, so that a new card is never unlimited.
19. As a cardholder, I want to lower any limit without extra authentication, so that reducing risk is effortless.
20. As a cardholder, I want to raise a limit up to the bank's ceiling after strong authentication, so that I can make a larger purchase safely.
21. As a cardholder, I want to see how much of my daily and monthly limit is already used and what remains, so that I can plan purchases.
22. As a cardholder, I want a clear validation error if I set a limit above the ceiling, below zero, or inconsistently (e.g. daily above monthly), so that I can correct it.
23. As a cardholder, I want a limit set to 0 to block all spending in that window, so that I can effectively pause a card without freezing it.
24. As a cardholder, I want daily and monthly windows to follow Irish local time, so that "today" means what I expect.
25. As a cardholder, I want reversed or expired authorisations to give my limit back, so that a cancelled purchase doesn't count against me.

### Cardholder: transactions

26. As a cardholder, I want to see my card's transactions newest first, with merchant name, amount, status and date, so that I can recognise my spending.
27. As a cardholder, I want to see whether a transaction is pending, settled, reversed or declined, so that I understand my balance.
28. As a cardholder, I want declined attempts shown with a friendly reason (e.g. "Daily limit reached", "Card frozen"), so that I know what to change.
29. As a cardholder, I want refunds shown on the card, so that I can confirm a merchant refunded me.
30. As a cardholder, I want to scroll back through up to 13 months of history, so that I can find older purchases.
31. As a cardholder, I want transactions on a closed card to remain visible, so that I can still review past spending.

### Cardholder: closing

32. As a cardholder, I want to close a card permanently after strong authentication, so that it can never be used again.
33. As a cardholder, I want to be able to close a card even if the bank has frozen it, so that I can get rid of a compromised card myself.
34. As a cardholder, I want refunds and late merchant captures for earlier purchases to still post after closing, so that my account stays correct.
35. As a cardholder, I want closing to be clearly irreversible in the API response, so that I don't expect to reopen it.

### Authorisation (cardholder-visible outcomes)

36. As a cardholder, I want payments on a frozen, closed, pending or expired card to be declined, so that the card controls actually protect me.
37. As a cardholder, I want payments that exceed any limit to be declined, so that my limits are enforced.
38. As a cardholder, I want payments exceeding my available balance to be declined, so that I don't go overdrawn.
39. As a cardholder, I want approved payments to reserve the money on my account immediately, so that my available balance is accurate.

### Support agent

40. As a support agent, I want to find a customer's cards by customer id, card id, processor card token, or last 4 digits plus customer id, so that I can quickly locate the card the customer means.
41. As a support agent, I want to see a card's state, freeze holds, limits, usage and masked details (never the full number), so that I can help without being exposed to sensitive data.
42. As a support agent, I want to see the card's transactions including raw decline reason codes, so that I can explain declines.
43. As a support agent, I want to see the card's audit history, so that I can tell the customer what changed and when.
44. As a support agent, I want to freeze a card on the customer's request with a mandatory note, so that I can help a customer who can't use the app.
45. As a support agent, I want to be prevented from unfreezing or closing cards, so that those decisions stay with the customer or fraud.

### Fraud analyst

46. As a fraud analyst, I want to place a bank freeze on any card with a fraud reason and note, so that I can stop suspected fraud instantly.
47. As a fraud analyst, I want my freeze to take effect immediately on our authorisation decisions even when the processor is unreachable, so that fraud blocking never fails open.
48. As a fraud analyst, I want to lift a bank freeze with a reason and note once the customer is verified, so that legitimate customers regain access.
49. As a fraud analyst, I want to close a card for fraud, so that a compromised card is permanently disabled.
50. As a fraud analyst, I want to see transactions and audit history on any card, so that I can investigate.

### Compliance officer

51. As a compliance officer, I want read-only access to every card, its transactions and its full audit trail, so that I can review activity without being able to change anything.
52. As a compliance officer, I want every audit entry to record actor, role, on-behalf-of, action, before/after values, reason, note, outcome, channel and time, so that the trail answers "who changed what and when".
53. As a compliance officer, I want denied attempts (missing permission, missing step-up) recorded, so that I can spot misuse of access.
54. As a compliance officer, I want staff views of card data and every reveal of full card details recorded, so that access to customer data is accountable.
55. As a compliance officer, I want to export audit entries filtered by time range, card, customer or actor, so that I can answer regulator and auditor requests.
56. As a compliance officer, I want audit records to be immutable and kept for 7 years, so that the trail is trustworthy.
57. As a compliance officer, I want my own exports to be audited, so that bulk data access is itself accountable.

### System and operations

58. As the bank, I want card numbers and CVVs never to be received, stored or logged by our systems, so that we stay outside PCI DSS cardholder-data scope.
59. As the bank, I want every money amount stored as integer euro cents, so that no rounding error ever occurs.
60. As the bank, I want card status and limits mirrored to the processor, so that the processor's stand-in decisions match ours when we're too slow.
61. As the bank, I want stand-in approvals counted toward limit usage and funds holds afterwards, so that our records match reality.
62. As the bank, I want cards whose linked account is closed to be closed automatically, and cards whose account is blocked to be bank-frozen, so that cards never outlive their account's eligibility.
63. As the bank, I want cards to be closed automatically after their expiry date, so that no expired card stays in an active state.
64. As the bank, I want card issuance that timed out at the processor to be completed or failed by a reconciler, so that no card stays pending forever.
65. As the bank, I want processor-originated status changes to only ever make a card more restrictive, so that an external system can never silently re-enable a card.
66. As the bank, I want differences between our card state/controls and the processor's to raise an alert, so that drift is caught.
67. As the bank, I want processor webhooks to be signature-verified and deduplicated, so that forged or replayed events cannot change anything.
68. As the bank, I want every state-changing API request to be idempotent by key, so that client retries never double-apply.
69. As the bank, I want events and audit records published through a transactional outbox, so that none is lost and none is emitted for a rolled-back change.
70. As the bank, I want card and transaction data retained for 7 years and then purged, so that we satisfy AML retention and GDPR minimisation.
71. As an on-call engineer, I want metrics and alerts on authorisation latency, stand-in rate, outbox lag, unsynced freezes and drift, so that I can react before customers are affected.
72. (Phase 2) As a cardholder, I want to block merchant categories such as gambling or crypto on a card, so that the card can't be used for them.

## Implementation Decisions

### Platform

- Python 3.12, FastAPI, PostgreSQL 16, SQLAlchemy 2 (async), Alembic migrations, RabbitMQ, deployed on Kubernetes. Tests use pytest.
- Customer, staff and processor-webhook routes are separate routers. They are exposed through different ingresses:
  - the customer API is public;
  - the staff API is internal-network only;
  - the processor webhook is public with an IP allowlist and mTLS where the processor supports it.
- The authorisation webhook runs as its own Deployment (same image, ≥ 3 replicas, separate HPA), so customer-API load cannot starve it.

### Modules

The Card Service is one deployable. Its internal modules are:

1. **Card lifecycle**: card aggregate, state machine, freeze holds, limits, eligibility and the cap rule. It is the only writer of card state.
2. **Authorisation engine**: the decision check order, limit usage accounting, and ledger hold orchestration. It is a deep module with one entry point ("decide this authorisation request") and one for post-hoc processor events ("apply this clearing/reversal/refund/advice/expiry").
3. **Processor sync**: pushes the desired card state and controls to the processor, runs the issuance reconciler, retries pending freezes, and checks for drift.
4. **Audit & outbox**: writes audit entries and domain events to the outbox in the caller's transaction. A relay delivers them to RabbitMQ and to the central audit store. It also maintains the local audit read model.
5. **Access control**: resolves the actor from the token, checks permissions against the role matrix and checks step-up freshness. Every denial is audited.
6. **Idempotency**: stores keys and replays responses for commands.
7. **Scheduled jobs**: expiry closure, the authorisation-expiry sweeper, the pending-issuance reconciler, the freeze-sync retrier, the drift check and the retention purge. Each can also be triggered on demand, which is how tests drive them.

**Adapters** (interfaces owned by the Card Service; each has one real and one fake implementation):

| Adapter | Operations needed |
|---|---|
| Processor client | create card (idempotent by our card id; input: cardholder legal name, card id) → card token, last 4, expiry month/year; set desired state (`ACTIVE`/`FROZEN`/`CLOSED`); set controls (per-transaction, daily, monthly limits in cents); get card (status + controls, for drift); create display session (card token) → short-lived display token + expiry |
| Ledger client | get account (id) → owners, status, currency; place hold (account, amount, reference = authorisation id, `force` flag) → hold id / `INSUFFICIENT_FUNDS` / `ACCOUNT_NOT_ACTIVE`; release hold (by hold id or by reference); capture hold (hold id, final amount); post debit without hold (force-post); post credit (refund). All calls are idempotent by reference. |
| Customer directory | get customer (id) → legal name (for issuance) |
| Token verifier | verify customer and staff JWTs from the identity service → subject, realm, roles, time of last SCA step-up |
| Event publisher | publish an event envelope to RabbitMQ (topic exchange `card.events`) |
| Audit sink | deliver an audit entry to the central audit store |
| Clock | now (UTC) |

### Card model

- **Card**: id (UUID), customer id, account id, processor card token (unique; null while `PENDING`), last 4, expiry month and year, nickname (≤ 40 chars, optional), state, close reason, closed at, created at, updated at, issuance attempts.
- **States**: `PENDING` → `ACTIVE` → `CLOSED`. `PENDING` can also go straight to `CLOSED` (reason `ISSUE_FAILED`). `CLOSED` is terminal. There is no `FROZEN` state.
- **Freeze hold**: id, card id, source (`CARDHOLDER` | `BANK`), reason code, note, placed by (actor), placed at, lifted by, lifted at, lift reason code, lift note, sync status (`SYNCED` | `PENDING_SYNC`).
  - A card is **frozen** while it has at least one unlifted hold.
  - At most one active `CARDHOLDER` hold per card. Freezing again is a no-op that returns 200.
  - Multiple `BANK` holds can coexist.
- **Limits**: per-transaction, daily and monthly, each a non-negative integer in euro cents. Rules:
  - Always present; defaults apply at creation.
  - Each value must be between 0 and its ceiling.
  - Must satisfy per-transaction ≤ daily ≤ monthly.
  - Lowering a limit below current usage is allowed. Later authorisations simply decline.
- **Configuration** (all values are placeholders, *to be confirmed by the PO*):

| Limit | Default | Ceiling |
|---|---|---|
| Per transaction | €1,000 | €5,000 |
| Daily | €2,000 | €10,000 |
| Monthly | €5,000 | €20,000 |

- **Other configuration**: the timezone is Europe/Dublin, the maximum is 5 non-closed cards per customer, and cards expire after 3 years.
- **Money**: integer cents plus a currency fixed to `EUR`. There are no floats anywhere: not in the API, the DB or events. JSON amounts are integers in cents, named with a `_cents` suffix.
- **Eligibility to create**:
  - the caller is one of the account's owners;
  - the account status is `ACTIVE`;
  - the account currency is EUR;
  - the customer has fewer than 5 non-closed cards (`PENDING` + `ACTIVE`) across all accounts.
  - The cap check and insert are serialised per customer (advisory lock or a per-customer row lock).

### Lifecycle rules

- **Processor is pushed first.** Every state or control change pushes the *desired* card state and controls to the processor synchronously. The local change commits only after the processor acknowledges. If the processor fails or times out, the API returns `503 PROCESSOR_UNAVAILABLE` and nothing changes locally. There are two exceptions:
  - **Freeze (any source)**: the hold is committed locally with `PENDING_SYNC`, and the API returns 200 with `sync_status: PENDING_SYNC`. Because we decide authorisations, the freeze is effective immediately for every non-stand-in authorisation. The freeze-sync retrier pushes the *current desired state* rather than replaying the command, with exponential backoff. If any hold stays unsynced for more than 5 minutes, an alert fires.
  - **Create**: the card is inserted as `PENDING` and the processor is called with our card id as the idempotency key.
    - On success the card becomes `ACTIVE`, the default controls are pushed, and the API returns 201.
    - On timeout or 5xx the API returns 202 with the card still `PENDING`.
    - The reconciler retries up to 5 times with backoff (about 30 min in total), then closes the card with `ISSUE_FAILED`. If the processor did create the card, the reconciler also tells it to close the card.
    - A definite processor rejection (4xx) closes the card immediately with `ISSUE_FAILED` and returns `502 ISSUE_FAILED`.
- **Unfreeze** lifts one hold. The processor is told to unfreeze only when no active holds remain. If any other hold is still active, no processor call is made.
- **Close**: the card becomes `CLOSED` and the processor is told to close it.
  - All active holds are left as they are, for the record.
  - New authorisations are declined.
  - Clearings, reversals and refunds for earlier authorisations are still processed and posted.
  - Outstanding ledger holds clear or expire normally.
  - A closed card cannot be modified: freeze, limits, nickname and display session all return `409 CARD_CLOSED`.
- **Close reasons**: `CARDHOLDER_REQUEST`, `FRAUD`, `EXPIRED`, `ACCOUNT_CLOSED`, `ISSUE_FAILED`, `PROCESSOR`.
- **Expiry**: a card is valid through the last day of its expiry month (Europe/Dublin). A daily job closes expired cards with reason `EXPIRED`. Expired cards are not renewed.
- **Account events** consumed from RabbitMQ:
  - `account.closed` → close all non-closed cards (`ACCOUNT_CLOSED`);
  - `account.blocked` → add a `BANK` hold with reason `ACCOUNT_BLOCKED` to every non-closed card;
  - `account.unblocked` → lift only the holds with reason `ACCOUNT_BLOCKED` (see Further Notes).
  - The actor is `system:account-events`.
- **Processor status webhooks** may only make a card more restrictive:
  - processor `BLOCKED` → add a `BANK` hold with reason `PROCESSOR`;
  - processor `CLOSED` / `EXPIRED` → close the card with reason `PROCESSOR` / `EXPIRED`;
  - processor `ACTIVE` while we have holds, or any other mismatch → no state change, alert.
  - The actor is `system:processor`.
- **Drift check**: runs hourly and compares processor status and controls with ours.
  - If our side is more restrictive, it re-pushes our state.
  - If the processor's side is more restrictive, it alerts only.

### Authorisation engine

- **Endpoint**: the processor-webhook route for authorisation requests. The response is always HTTP 200 with `{decision: APPROVE|DECLINE, decline_reason}`, except when the signature is invalid (401, no decision).
- **Internal budget is 1.2 s.** A deadline guard declines with `SYSTEM_ERROR` if the decision is not ready. The ledger call has a 400 ms timeout.
- **Check order** (stop at the first failure):
  1. Signature valid and timestamp within ±5 min → otherwise 401. Event id already seen → return the stored decision unchanged.
  2. Card found by token → otherwise `CARD_NOT_FOUND`. State is `ACTIVE` → otherwise `CARD_NOT_ACTIVE`. No active freeze hold → otherwise `CARD_FROZEN`.
  3. Card not expired → otherwise `CARD_EXPIRED`.
  4. Billing amount > 0 and billing currency EUR → otherwise `INVALID_AMOUNT` / `CURRENCY_NOT_SUPPORTED`. For foreign-currency purchases, the processor's converted EUR billing amount is the one used.
  5. Amount ≤ per-transaction limit; daily usage + amount ≤ daily limit; monthly usage + amount ≤ monthly limit → otherwise `LIMIT_PER_TRANSACTION` / `LIMIT_DAILY` / `LIMIT_MONTHLY`.
     - 5a (Phase 2): merchant category not blocked → otherwise `MCC_BLOCKED`.
  6. Ledger place hold succeeds → otherwise `INSUFFICIENT_FUNDS` / `ACCOUNT_NOT_ACTIVE`. A timeout or error gives `SYSTEM_ERROR`, plus an asynchronous release-by-reference to undo any hold that might have been placed.
- **Concurrency**: the decision runs in one DB transaction holding a row lock on the card. That serialises authorisations per card, so two concurrent payments cannot both slip under a limit. On approval, the same transaction records the authorisation and increments limit usage.
- **Authorisation record**: processor authorisation id (unique), card id, amount in cents, merchant name, MCC, merchant country, decision, decline reason, ledger hold id, stand-in flag, status (`PENDING` / `SETTLED` / `REVERSED` / `EXPIRED` / `DECLINED`), cleared amount, decision latency, timestamps. Declines are recorded too.
- **Limit usage** is kept as counters per card per window (daily window start, monthly window start, in Europe/Dublin). Each amount counts in the window of the original authorisation time.
  - An approved authorisation adds its amount.
  - A reversal (full or partial) or expiry subtracts the reversed amount from the original window.
  - A clearing whose amount differs from the authorisation adjusts the original window by the difference.
  - A clearing without a prior authorisation (force-post) adds its amount to the window of the clearing time.
  - Refunds don't change usage.
- **Post-authorisation events** are idempotent by processor event id:
  - **Clearing**: capture the ledger hold with the final amount and set the record to `SETTLED`. A force-post goes to the ledger as a debit without hold.
  - **Reversal**: release or reduce the hold, and set the record to `REVERSED` (on a full reversal).
  - **Expiry**: from the processor, or from the sweeper once an authorisation has been uncleared for 30 days. Release the hold and set the record to `EXPIRED`.
  - **Refund**: post a credit to the ledger and create a refund transaction record. Refunds are accepted on closed cards.
  - **Stand-in advice** (an authorisation the processor decided alone): record it with `stand_in = true`. If approved, place a **forced** ledger hold and add to usage even if that exceeds a limit or the balance. An approved stand-in that breaches a limit or the balance raises an alert.
- **Controls mirroring**: every limit change pushes per-transaction, daily and monthly controls to the processor. Every change to the effective frozen state pushes `FROZEN` or `ACTIVE`.

### Customer API (`/v1`, customer realm JWT)

All errors use RFC 9457 `application/problem+json` with a stable `code`. Every state-changing request must carry an `Idempotency-Key`; it is missing → `400 IDEMPOTENCY_KEY_REQUIRED`. "SCA" in the table below means a step-up in the last 5 minutes, otherwise `403 SCA_REQUIRED`, which is audited as `DENIED`.

| Operation | SCA | Success | Notable errors |
|---|---|---|---|
| Create card `POST /cards` {account_id, nickname?} | yes | 201 (`ACTIVE`) / 202 (`PENDING`) | 403 `NOT_ACCOUNT_OWNER`, 409 `CARD_CAP_REACHED`, 422 `ACCOUNT_NOT_ELIGIBLE`, 502 `ISSUE_FAILED` |
| List cards `GET /cards` ?account_id, ?include_closed (default false) | no | 200 | |
| Get card `GET /cards/{id}` | no | 200 | 404 for cards not owned by the caller |
| Rename `PATCH /cards/{id}` {nickname} | no | 200 | 409 `CARD_CLOSED` |
| Freeze `POST /cards/{id}/freeze` | no | 200 (`sync_status`) | 409 `CARD_CLOSED`/`CARD_PENDING` |
| Unfreeze `POST /cards/{id}/unfreeze` | yes | 200 (still frozen if a bank hold remains) | 409 `NOT_FROZEN_BY_CARDHOLDER`, 503 |
| Get limits `GET /cards/{id}/limits` | no | 200 limits + ceilings + current daily/monthly usage and remaining | |
| Set limits `PUT /cards/{id}/limits` {per_transaction_cents, daily_cents, monthly_cents} | only if any value increases | 200 | 422 `LIMIT_ABOVE_CEILING`/`LIMIT_INCONSISTENT`, 503 |
| Transactions `GET /cards/{id}/transactions` ?cursor, ?page_size ≤ 100 | no | 200, newest first, last 13 months | |
| Reveal details `POST /cards/{id}/display-session` | yes | 200 {display_token, expires_at} for the processor iframe/SDK | 409 if not `ACTIVE` (a frozen card is allowed) |
| Close `POST /cards/{id}/close` | yes | 200 `CLOSED` | 409 `CARD_CLOSED` |

- **Card representation**: id, account id, nickname, state, frozen (bool), `frozen_by` (subset of `CARDHOLDER`/`BANK`), last 4, expiry month/year, limits, created at, closed at, close reason.
  - Bank hold reason codes and notes are **never** shown to the customer. This avoids tipping off a suspect in an AML or fraud case.
- **Transaction representation**: id, type (`PURCHASE`/`REFUND`), status, amount in cents, currency, merchant name, MCC, merchant country, created at, settled at, and a customer-friendly decline message for declines (raw code omitted).
- **Idempotency**: keys are scoped to (actor, route). A replay within 24 h returns the stored response. The same key with a different body returns `422 IDEMPOTENCY_KEY_REUSED`.

### Staff API (`/internal/v1`, staff realm JWT with MFA, internal ingress only)

Permission matrix (✔ allowed, — denied and audited as `DENIED`):

| Action | Support agent | Fraud analyst | Compliance officer |
|---|---|---|---|
| Search/get cards (masked) | ✔ | ✔ | ✔ |
| View transactions (with raw decline codes) | ✔ | ✔ | ✔ |
| View card audit history | ✔ | ✔ | ✔ |
| Place bank freeze, reason `CUSTOMER_REQUEST` | ✔ | ✔ | — |
| Place bank freeze, reason `SUSPECTED_FRAUD` / `CONFIRMED_FRAUD` | — | ✔ | — |
| Lift a bank freeze hold | — | ✔ | — |
| Lift a cardholder freeze hold | — | — | — |
| Close card (reason `FRAUD`) | — | ✔ | — |
| Audit export | — | — | ✔ |
| Create card / change limits | — | — | — |

- **Search**: by card id, customer id, processor card token, or last 4 + customer id. Last 4 alone is rejected with 400. There is no search by PAN.
- **Every staff command** needs `reason_code` plus a non-empty `note` (≤ 1000 chars).
  - Lift reason codes: `FALSE_POSITIVE`, `CUSTOMER_VERIFIED`, `OTHER`.
  - Lifting a hold is addressed by hold id.
- **Staff reads** of a card, its transactions or its audit history are audited (action `CARD_VIEWED` etc.). Audit exports are audited too.
- **Audit export**: filters are time range, card id, customer id and actor id. The output is streamed JSON Lines or CSV and is read from the local audit read model.

### Audit

- **One audit entry** is written per state-changing command, per access denial, per staff read, and per card-details reveal. It is written in the same DB transaction as the change, via the outbox.
- **Fields**:
  - identity: entry id, occurred at (UTC);
  - actor: actor type (`CARDHOLDER` / `STAFF` / `SYSTEM`), actor id, actor role, on-behalf-of customer id, channel (`APP` / `BACKOFFICE` / `PROCESSOR` / `SYSTEM`);
  - what happened: action, outcome (`SUCCEEDED` / `DENIED` / `FAILED` / `PENDING_SYNC`), card id, account id, before/after snapshot of changed fields, reason code, note;
  - context: SCA performed at, request id, correlation id, processor outcome.
- **Actions**: `CARD_CREATE_REQUESTED`, `CARD_ACTIVATED`, `CARD_ISSUE_FAILED`, `CARD_RENAMED`, `FREEZE_HOLD_PLACED`, `FREEZE_HOLD_LIFTED`, `FREEZE_SYNCED`, `LIMITS_CHANGED`, `CARD_CLOSED`, `CARD_DETAILS_REVEALED`, `CARD_VIEWED`, `TRANSACTIONS_VIEWED`, `AUDIT_VIEWED`, `AUDIT_EXPORTED`, `PROCESSOR_STATUS_RECEIVED`, `DRIFT_DETECTED`.
- **Delivery**: the outbox relay delivers audit entries to the central audit store, which is the system of record (immutable, 7 years). Delivery is at-least-once with the entry id as dedup key. Failures are retried indefinitely and alert when lag exceeds 5 minutes.
- **Local read model**: the local audit table is a read model. The application DB role has no `UPDATE`/`DELETE` on it; only the purge job's role can delete.
- **Authorisation decisions** are not audit entries. They live in the authorisation records, which act as the authorisation log and have the same 7-year retention.

### Events (RabbitMQ, via the transactional outbox)

- **Envelope**: event id, event type, schema version (starts at 1), occurred at, card id, customer id, account id, correlation id, payload. Delivery is at-least-once, and consumers dedupe by event id.
- **Events**:
  - `card.created`: state `PENDING`/`ACTIVE`.
  - `card.activated`
  - `card.frozen`: one per hold placed. Payload: hold source, reason code (consumers are internal), whether the card was already frozen.
  - `card.unfrozen`: one per hold lifted. Payload includes whether the card is still frozen.
  - `card.limits_changed`: old and new values.
  - `card.closed`: close reason.
  - `card.transaction_recorded`: authorisation decision, clearing, reversal, expiry or refund. Payload: amount, status, MCC, decline reason, stand-in flag.
- The Notifications service consumes these events. A push to the cardholder on a `BANK` freeze and on any close is that service's concern. No PAN or CVV ever appears in events. The card token appears only in the internal payload.

### Processor webhook security

- HMAC-SHA256 over timestamp + raw body. Comparison is constant-time and timestamp skew must be ≤ 5 min. Two secrets can be active at once so they can be rotated.
- Each processor event id is recorded in a dedup table, kept 30 days. Duplicates return the stored result.

### Data protection and retention

- We never receive, store or log PAN or CVV. Logs are structured JSON with request and correlation ids. The note fields and the customer's legal name are excluded from logs.
- **Retention**:
  - cards and their transaction/authorisation records: 7 years after card closure;
  - audit read model: 7 years from each entry;
  - idempotency keys: 24 h;
  - webhook dedup: 30 days.
  - A monthly purge job deletes data past retention.
- **GDPR erasure** requests don't delete card data within the retention period. The legal basis is legal obligation (AML/CTF record keeping, PSD2 and regulatory record keeping).
- **Database roles**: separate roles for migrations, the application, and the purge job. Least privilege per role.

### Non-functional targets (*latency and availability are to be confirmed by the PO; throughput is confirmed*)

- **Authorisation webhook**:
  - 1,000 req/s at peak;
  - p99 ≤ 800 ms, with a hard cutoff at 1.2 s;
  - 99.95 % monthly availability;
  - ≥ 3 replicas across zones.
- **Card-management APIs** (customer + staff combined):
  - 300 req/s at peak;
  - p95 ≤ 300 ms, excluding processor calls;
  - 99.9 % availability.
- **Metrics and alerts**:
  - authorisation latency and the rate of decisions that hit the cutoff;
  - decline reasons;
  - stand-in rate and stand-in limit breaches;
  - outbox lag (events and audit);
  - pending-sync freezes older than 5 min;
  - pending-issuance cards;
  - drift detections;
  - processor and ledger error rates.

### Phase 2: merchant category blocking

- A cardholder can block whole merchant categories on a card. Changes go through `GET`/`PUT /v1/cards/{id}/blocked-categories`. The set of categories is fixed and maps to MCC ranges: gambling, crypto, adult, money transfer.
- Blocking needs no SCA; unblocking needs SCA.
- Changes are audited (`BLOCKED_CATEGORIES_CHANGED`) and published as `card.blocked_categories_changed`.
- Checked as step 5a. Not mirrored to the processor unless the processor supports MCC controls (to be confirmed).
- No core behaviour depends on this phase.

## Testing Decisions

- **Seam**: the Card Service's public interface. Tests drive:
  - the customer API;
  - the staff API;
  - the processor webhook endpoint (signed authorisation requests, clearings, reversals, expiries, refunds, stand-in advices, card-status events);
  - consumption of account events;
  - on-demand triggers for each scheduled job.
- **Real dependencies**: PostgreSQL 16 (testcontainers) with the real Alembic migrations.
- **Faked dependencies**: every outbound adapter (processor client, ledger client, customer directory, token verifier, event publisher, audit sink) and the clock.
  - The fakes can be scripted: succeed, fail, time out, stall for N ms.
  - The fakes record calls so tests can make assertions.
  - The token-verifier fake lets tests mint customer and staff identities with roles and a chosen SCA time.
- **A good test** sends input at the seam and asserts only what is externally visible:
  - HTTP status and body;
  - the authorisation decision and reason;
  - what the fakes received (desired state and controls pushed to the processor, ledger holds, published events, delivered audit entries);
  - results of the read endpoints.
  - No assertions on table contents, internal function calls or module structure.
- **What gets tested**:
  - the state machine and every invalid transition;
  - freeze-hold rules: cardholder vs bank holds, multiple holds, unfreeze leaving the card frozen;
  - the full permission matrix, including audited denials;
  - SCA requirements (fresh, stale, missing) per operation, including "SCA only when a limit increases";
  - limit validation, defaults and ceilings;
  - every authorisation check, in order, with its decline code;
  - limit usage accounting across reversals, partial reversals, clearing differences, force-posts, refunds and stand-ins;
  - window boundaries in Europe/Dublin, including DST changes and month end (driven by the fake clock);
  - concurrent authorisations on one card never jointly exceeding a limit;
  - the 1.2 s cutoff (fake ledger stalls) declining with `SYSTEM_ERROR` and releasing the hold by reference;
  - webhook signature, skew and duplicate handling;
  - idempotency-key replay and reuse;
  - card creation: success, timeout → `PENDING` → reconciler success/failure, 4xx rejection;
  - freeze when the processor is down → `PENDING_SYNC` → retrier converges to the desired state, including freeze-then-unfreeze while unsynced;
  - processor status webhooks only ever restricting;
  - account closed/blocked/unblocked cascades;
  - expiry closure;
  - closed-card behaviour: authorisations declined, clearings and refunds still accepted;
  - the 5-card cap, including under concurrent creates;
  - that no customer response leaks bank hold reasons;
  - that every state-changing command produces exactly one audit entry and the expected events, and none on rollback;
  - the retention purge.
- **Contract tests**: the real processor and ledger adapters are tested separately against their providers' sandboxes or recorded contracts, outside the main suite.
- **Performance tests**: a load test against the authorisation endpoint at 1,000 req/s verifies the p99 target before go-live.
- **Prior art**: none. The repository has no code yet; this suite sets the pattern.

## Out of Scope

- Physical cards, PIN management, disputes/chargebacks, and building the card processor (from the brief).
- Currencies other than EUR, and multi-currency cards or accounts.
- Credit or overdraft. Cards are debit only.
- Re-linking a card to another account. The cardholder closes the card and creates a new one.
- Automatic card renewal on expiry, and expiry-warning notifications.
- Staff creating cards or raising limits on a customer's behalf.
- Four-eyes approval for staff actions.
- Search by full PAN.
- Tokenised wallets (Apple Pay / Google Pay provisioning).
- Fraud scoring and rules. The Card Service publishes events for a fraud system but makes no risk decisions beyond freezes and limits.
- Notification content and delivery (owned by the Notifications service).
- Internals of the identity, ledger, and central audit services.
- Phase 2 merchant category blocking is specified above but not required for the first release.

## Further Notes

- **Assumptions to confirm with the PO** (applied as defaults, not grilled):
  - `account.unblocked` lifts only the holds that `account.blocked` placed;
  - the `per-transaction ≤ daily ≤ monthly` consistency rule;
  - nickname length 40;
  - the 30-day authorisation-expiry sweeper;
  - 5 issuance retries over about 30 min;
  - the 13-month customer history window;
  - the hourly drift check.
- **Configuration placeholders** to be confirmed by the PO: limit defaults and ceilings, and the latency and availability targets.
- **Dependencies on other teams**:
  - the ledger must support forced holds, release by reference, and a 400 ms response at 1,000 req/s;
  - the identity service must expose the time of the last SCA step-up in the token and a staff realm with role claims;
  - the Account service must publish `account.closed`, `account.blocked` and `account.unblocked` events;
  - the central audit store must accept idempotent writes keyed by entry id.
- **Regulatory frame**: PSD2 (incl. SCA under the RTS), GDPR, PCI DSS (scope minimised: see ADR-0002), EBA guidelines on ICT and security risk, and Irish AML/CTF record keeping.
- **ADRs**: 0001 we decide authorisations; 0002 the processor holds card data; 0003 freeze holds instead of a frozen state; 0004 audit via the outbox to the central audit store.
