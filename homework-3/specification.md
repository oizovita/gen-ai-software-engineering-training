# Virtual Card Lifecycle — Specification

> Ingest the information from this file, implement the Low-Level Tasks, and generate the code that will
> satisfy the High and Mid-Level Objectives.

| | |
|---|---|
| Status | v1.0, ready for implementation |
| Date | 2026-12-06 |
| Inputs | [comparison/BRIEF.md](comparison/BRIEF.md) (product brief) and [comparison/DECISIONS.md](comparison/DECISIONS.md) (product-owner answers D1–D18) |
| Built from | Six tool-generated specs in [specs/](specs/), compared in [comparison/RESULTS.md](comparison/RESULTS.md). Section provenance in §11 |
| Audience | Backend engineers and AI coding agents (see [agents.md](agents.md)) |

**Normative words.** MUST, MUST NOT, SHOULD and MAY are used as in RFC 2119. Numbers marked **(assumed)**
are targets chosen in this spec, not given by the product owner; §3.6 explains each one. Every other
number traces to a decision-sheet row (`D<n>`) or the brief.

---

## 1. High-Level Objective

Cardholders of our EU e-money institution create, freeze, limit, inspect and close their own Visa
virtual debit cards in the app, while operations, fraud and compliance staff can look up, freeze and
audit the same cards, with every change auditable and no card number ever entering our systems.

**Scope boundary.** In scope is the Card Service backend: cardholder and staff APIs, the processor
integration (including real-time authorisation decisions), audit and events. Out of scope are
physical cards, PIN, disputes/chargebacks, building the processor, app/back-office UI screens, and
anything about how accounts are opened, funded or closed.

---

## 2. Mid-Level Objectives

Each objective states what is observably true when it is met. §8 says how each one is verified; §9
maps them to tasks.

| ID | Objective (observable outcome) | Source |
|----|--------------------------------|--------|
| **MO-1** | A cardholder creates a virtual card on an EUR account they own and gets an `ACTIVE` card (token, last 4, expiry) without contacting support. No customer ever holds more than 5 non-closed cards. | Brief; D4–D6 |
| **MO-2** | A cardholder can see the full card number, expiry and CVV in the app, through the processor's PCI-compliant display only. No PAN or CVV is ever stored, logged or transmitted by any of our systems. | D9; brief constraint |
| **MO-3** | A cardholder freezes and unfreezes a card. A freeze takes effect on the very next authorisation we decide. A freeze placed by the bank can never be lifted by the cardholder. | Brief; D16 |
| **MO-4** | A cardholder sets per-transaction, daily and monthly limits in EUR. Authorisations that would exceed any limit are declined, with exact integer-cent arithmetic. | Brief; D7 |
| **MO-5** | Every authorisation request from the processor gets an approve/decline answer within the processor's 1.5 s deadline, applying card state, freezes, limits and available balance. | D10, D8 |
| **MO-6** | Cardholders and staff see each card's transactions (pending, settled, reversed, declined, refunds), with amounts equal to the processor's to the cent. | Brief |
| **MO-7** | A cardholder closes a card permanently. New authorisations are declined, while late clearings and refunds are still posted. | Brief |
| **MO-8** | Support, fraud and compliance staff look up cards and act strictly within their role (D16). Every staff action carries a reason, and no staff member can create cards or raise limits. | Brief; D16 |
| **MO-9** | Every state change, denied attempt, staff read and card-details reveal produces exactly one immutable audit record. Records are committed atomically with the change, delivered to the central audit store, retained 7 years and exportable by compliance. | Brief; D8, D17 |
| **MO-10** | Our intended card state and the processor's enforced state never silently diverge: drift is detected within 1 hour and is either corrected or alerted. | D9; brief |

---

## 3. Non-Functional Requirements and Policy

### 3.1 Security

- **PCI DSS scope reduction.** The processor holds PAN and CVV (D9). Our backend receives only the card
  token, last 4 digits and expiry. The app shows full details through the processor's iframe/SDK using
  a short-lived, single-use display token that our backend requests and passes through once. This
  keeps the Card Service out of cardholder-data scope.
- **Authentication.** Cardholders use OIDC tokens from the existing identity service. Staff use a
  separate staff realm with MFA and role claims `support_agent`, `fraud_analyst`, `compliance_officer`
  (D8, D16).
- **Strong customer authentication (PSD2, D3).** The actions below need an SCA step-up completed in the
  last 5 minutes **(assumed)**. Without one the API returns `403 SCA_REQUIRED`, which is audited as a
  denial. Risk-reducing actions (freeze, lowering a limit) need only a normal session.

  | Action | SCA step-up |
  |---|---|
  | Create card | Required |
  | Reveal card details | Required |
  | Unfreeze | Required |
  | Raise or remove any limit | Required |
  | Close card | Required |
  | Freeze, lower a limit, rename, read | Not required |

- **Least privilege.** Separate DB roles for migrations, the application, the outbox relay and the
  retention job. The application role has no `UPDATE`/`DELETE` on audit tables. Secrets live in the
  secrets manager. TLS 1.2+ everywhere. Both APIs meet OWASP ASVS level 2.
- **Network.** The customer API is public. The staff API is reachable only from the internal network.
  The processor webhook endpoints are public behind an IP allowlist, with mTLS where the processor
  supports it.
- **Webhook authenticity.** Inbound webhooks must carry a valid HMAC-SHA256 signature over the timestamp
  and raw body, compared in constant time, with a timestamp within ±5 min. Two secrets may be active
  at once for rotation. Failures are rejected and raised as security events.

### 3.2 Privacy (GDPR, D3, D18)

- All data is stored and processed in the EU (D18).
- Bank-hold reasons and notes are never shown to the cardholder, to avoid tipping off a suspect in a
  fraud or AML case.
- A GDPR erasure request does not delete card, transaction or audit data during the retention period.
  The legal basis is legal obligation (AML/CTF record keeping, PSD2). After the retention period the
  purge job deletes the data (§4.10).
- Logs never contain the customer's name, note fields, display tokens or processor request/response
  bodies.

### 3.3 Audit and logging

- One audit record per state-changing command, per denied attempt, per staff read of card data, per
  card-details reveal and per audit export. It is written in the **same DB transaction** as the change:
  if the audit write fails, nothing changes.
- The central append-only audit store (D8) is the system of record. Records reach it through the
  transactional outbox, at least once, with the record id as the dedup key. A local append-only read
  model serves the staff console and exports.
- Retention is 7 years, immutable (D17). Authorisation decisions are kept in the authorisation log (not
  the audit trail) with the same 7-year retention.
- Logs are structured JSON with `request_id`, `correlation_id` and `card_id`. A scrubber masks any
  13–19 digit Luhn-valid sequence as defence in depth.

### 3.4 Reliability

- **Safety direction.** When the processor is unreachable, risk-reducing changes (freeze, close, lower
  a limit) are committed locally, enforced by our authorisation decisions at once, and pushed to the
  processor by a retrier. Risk-increasing changes (unfreeze, raise or remove a limit) are **fail-closed**:
  they commit only after the processor confirms, otherwise `503 PROCESSOR_UNAVAILABLE` with no change.
- No event or audit record is lost: everything leaves through the transactional outbox.
- Availability **(assumed)**: authorisation endpoint 99.95 % monthly with ≥ 3 replicas across zones;
  card-management APIs 99.9 % monthly.

### 3.5 Performance and capacity

| Area | Target | Basis |
|---|---|---|
| Authorisation webhook throughput | 1,000 req/s peak | D2 |
| Authorisation decision latency | p99 ≤ 800 ms; hard internal cutoff 1.2 s, declining with `SYSTEM_ERROR` | D10 deadline 1.5 s (assumed split, §3.6) |
| Ledger hold call during authorisation | timeout 400 ms | Assumed (§3.6) |
| Card-management APIs (customer + staff) | 300 req/s peak | D2 |
| Read endpoints | p95 ≤ 300 ms | Assumed |
| Write endpoints | p95 ≤ 500 ms excluding processor time; processor calls time out at 3 s connect / 5 s total | Assumed |
| Freeze effect | Next authorisation we decide after the commit (read-your-writes on the primary) | MO-3 |
| Freeze pushed to the processor | p99 ≤ 10 s; alert if any hold is unsynced > 5 min | Assumed |
| Read-after-write | A successful write's response carries the new state; subsequent reads hit the primary | Assumed |
| Outbox lag (events, audit) | p99 ≤ 60 s; alert at 5 min | Assumed |
| Drift detection | ≤ 1 hour (hourly reconciliation) | MO-10 |
| Pagination | Cursor-based, newest first, default 20, max 100 per page | Assumed |
| Rate limits | Cardholder writes 30/min per cardholder; card creation 10/24 h per cardholder; reveal 10/24 h per card and 30/24 h per cardholder; staff 300/min per user; `429` with `Retry-After` | Assumed |
| Data volume | Up to 2,000,000 cards; 500,000 active customers | D1 |

### 3.6 Why these assumed targets

- **1.2 s cutoff and p99 ≤ 800 ms.** The processor applies stand-in rules after 1.5 s (D10). Deciding
  by 1.2 s leaves about 300 ms for network transit and processor overhead, so the bank, not stand-in,
  makes the decision. p99 ≤ 800 ms keeps a 400 ms buffer for GC pauses and failovers.
- **Ledger hold timeout 400 ms.** The ledger call is the only remote call on the authorisation path.
  400 ms keeps the worst case (DB lock plus ledger) under the 1.2 s cutoff.
- **p95 300 ms / 500 ms.** These are common mobile-banking UX budgets: actions feel instant under about
  0.5 s. Processor time is excluded because we do not control it.
- **Freeze pushed in ≤ 10 s.** Our decisions enforce the freeze immediately. The push only matters for
  stand-in decisions, which are rare, so 10 s at p99 is a reasonable bound without paging anyone.
- **Rate limits.** The limits are set at about 10× normal human use. They block scripted abuse (reveal
  harvesting, creation churn) without affecting real users.

---

## 4. Implementation Notes

Rules an implementer (human or agent) MUST follow. [agents.md](agents.md) repeats the ones that are most
often violated.

### 4.1 Platform (D11, D12)

- Python 3.12, FastAPI, PostgreSQL 16, SQLAlchemy 2 (async), Alembic, pytest; RabbitMQ for async
  messaging; deployed on Kubernetes; REST + JSON documented with OpenAPI 3.1.
- One deployable, the **Card Service**. The authorisation webhook runs as its own Deployment (same
  image, ≥ 3 replicas, separate autoscaling), so customer-API load cannot starve it.

### 4.2 Money and identifiers

- Money is an integer number of euro **cents** (`int64`) plus currency `EUR` (D4). JSON fields carry
  the `_cents` suffix (`"amount_cents": 15000`). Floats are forbidden in the API, the DB, events, tests
  and analytics. Inputs that are not JSON integers are rejected with `VALIDATION_ERROR`.
- Identifiers are server-generated UUIDv7, opaque to clients. Timestamps are UTC, ISO-8601, millisecond
  precision. Client timestamps are never used for ordering.
- The processor card token is internal: it appears in staff views for fraud and compliance only, and
  never in cardholder responses.

### 4.3 Card model

- **States:** `PENDING` → `ACTIVE` → `CLOSED`. `PENDING` may go straight to `CLOSED` with reason
  `ISSUE_FAILED`. `CLOSED` is terminal.
- **Frozen is derived, not a state.** A card is frozen while it has at least one active **freeze
  hold**. Hold sources and reasons:

  | Source | Reason codes | Placed by | Lifted by |
  |---|---|---|---|
  | `CARDHOLDER` | – | cardholder | cardholder only |
  | `BANK` | `CUSTOMER_REQUEST` | support agent, fraud analyst | fraud analyst |
  | `BANK` | `SUSPECTED_FRAUD`, `CONFIRMED_FRAUD` | fraud analyst | fraud analyst |
  | `BANK` | `ACCOUNT_BLOCKED` | system (account event) | system (account unblocked) |
  | `BANK` | `PROCESSOR` | system (processor status webhook) | fraud analyst |

  At most one active `CARDHOLDER` hold exists per card. Freezing again is a no-op returning 200.
  Several `BANK` holds may coexist. API responses show `frozen_by` as a subset of `CARDHOLDER`/`BANK`
  and `can_unfreeze` (true only when the only active hold is the cardholder's).
- **Limits:** per-transaction, daily and monthly, each an integer of cents, always present (defaults
  apply at creation), `0 ≤ value ≤ ceiling`, and `per_transaction ≤ daily ≤ monthly`. Lowering a limit
  below current usage is allowed; later authorisations decline.

  | Limit | Default (assumed) | Ceiling (assumed) |
  |---|---|---|
  | Per transaction | €1,000 | €5,000 |
  | Daily | €2,000 | €10,000 |
  | Monthly | €5,000 | €20,000 |

  Daily and monthly windows are calendar day and calendar month in `Europe/Dublin` **(assumed, matches
  the Irish licence in D3)**. The service refuses to start if `CARD_LIMIT_TIMEZONE` is unset.
- **Cap:** at most 5 non-closed cards (`PENDING` + `ACTIVE`) per customer across all accounts (D6). The
  cap check and the insert are serialised per customer with an advisory lock.
- **Expiry:** issued with the processor's expiry date. A card is valid through the last day of its expiry
  month. It is not renewed automatically.

### 4.4 Idempotency

- Every state-changing endpoint requires an `Idempotency-Key` header (UUID); a missing key returns
  `400 IDEMPOTENCY_KEY_REQUIRED`. Keys are scoped to (actor, route) and kept 24 h.
- A replay with the same body returns the stored response. The same key with a different body returns
  `409 IDEMPOTENCY_KEY_REUSED`. A replay while the first request is still running returns
  `409 IDEMPOTENCY_KEY_IN_PROGRESS`.
- Processor calls use our own ids as the processor's idempotency key (the card id for issuance, the
  outbox entry id for pushes). Ledger calls use the authorisation id as their reference.
- Webhooks are deduplicated by the processor event id (kept 30 days). A duplicate returns the stored
  result.

### 4.5 Concurrency (one model, no exceptions)

- Every command on a card (cardholder, staff, system, authorisation) runs in one DB transaction that
  first takes `SELECT … FOR UPDATE` on the card row. Commands on one card are therefore serialised.
  There is no optimistic-locking error path and no `If-Match` header.
- Processor calls for a card are made while that card's lock is held. Commands for other cards are not
  blocked.
- Two concurrent authorisations on one card can never jointly exceed a limit, because they are
  serialised by the same lock.

### 4.6 Processor integration (D9, D10)

- **Port.** All processor traffic goes through the `ProcessorClient` port: `create_card`,
  `set_card_state(ACTIVE|FROZEN|CLOSED)`, `set_controls(per_tx, daily, monthly)`, `get_card`,
  `create_display_session`. It has a fake implementation for tests and a vendor adapter. The vendor is
  not chosen yet; the adapter must pass the port's contract test suite against the vendor sandbox
  before go-live.
- **Desired state, not commands.** Pushes always send the card's full current desired state and
  controls, never a replay of an individual command. Retries are therefore safe in any order.
- **Issuance.** The card is inserted as `PENDING` and the processor is called with our card id as the
  idempotency key:

  | Processor response | Result for the caller | What happens next |
  |---|---|---|
  | Success within 5 s | `201`, card `ACTIVE` | Default controls are pushed |
  | Timeout or 5xx | `202`, card `PENDING` | The reconciler retries 5 times over about 30 min, then closes the card with `ISSUE_FAILED` and tells the processor to close it in case it was created |
  | Definite rejection (4xx) | `502 ISSUE_FAILED` | The card is closed with `ISSUE_FAILED` |

- **Authorisation decisions (D10).** The processor calls our authorisation webhook in real time. The
  response is always HTTP 200 with `{decision, decline_reason}`, except for an invalid signature (401).
  Checks run in this order and stop at the first failure:
  1. Signature and timestamp valid. A duplicate event id returns the stored decision.
  2. Card found by token (`CARD_NOT_FOUND`), card `ACTIVE` (`CARD_NOT_ACTIVE`), and no active hold
     (`CARD_FROZEN`).
  3. Card not expired (`CARD_EXPIRED`).
  4. Billing amount > 0 and billing currency EUR (`INVALID_AMOUNT`, `CURRENCY_NOT_SUPPORTED`). For
     foreign-currency purchases, the processor's converted EUR billing amount is used.
  5. Amount within the per-transaction limit, and usage plus amount within the daily and monthly limits
     (`LIMIT_PER_TRANSACTION`, `LIMIT_DAILY`, `LIMIT_MONTHLY`).
  6. Ledger hold placed (`INSUFFICIENT_FUNDS`, `ACCOUNT_NOT_ACTIVE`). A ledger timeout or error gives
     `SYSTEM_ERROR`, plus an asynchronous release by reference to undo a hold that may have been placed.

  On approval, the authorisation record, the usage increment and the ledger hold reference commit in
  one transaction. Declines are recorded too.
- **Stand-in.** Every limit change and every change to the effective frozen state is mirrored to the
  processor's controls, so stand-in decisions match ours. Stand-in approvals arrive as advice webhooks
  and are recorded with `stand_in = true`. A **forced** ledger hold is placed and the amount is counted
  toward usage even if that breaches a limit or the balance; a breach raises an alert.
- **Post-authorisation events.** These are idempotent by event id and applied under the card lock.
  Usage counts in the window of the original authorisation time.

  | Event | Ledger | Record status | Usage |
  |---|---|---|---|
  | Clearing (full or partial) | Capture the hold with the final amount | `SETTLED` | Adjust by the difference |
  | Multiple partial clearings | Capture each part; release the remainder on the final clearing or on expiry | `SETTLED` | Adjust per part |
  | Force-post (clearing without authorisation) | Debit without a hold | `SETTLED` | Add in the clearing-time window |
  | Reversal (full or partial) | Release or reduce the hold | `REVERSED` on full reversal | Subtract |
  | Reversal after clearing | Treated as a refund | – | – |
  | Expiry (processor, or uncleared 30 days by the sweeper) | Release the hold | `EXPIRED` | Subtract |
  | Refund, including on closed cards | Post a credit | New refund record | No change |

  Out-of-order events never move a record backwards: `SETTLED`, `REVERSED` and `EXPIRED` win over
  `PENDING`. An event for an unknown authorisation is stored, parked in a dead-letter queue and alerted.
- **Processor-initiated status changes** may only make a card more restrictive:

  | Processor event | Effect on our card |
  |---|---|
  | `BLOCKED` | Add a `BANK`/`PROCESSOR` hold |
  | `CLOSED` or `EXPIRED` | Close with reason `PROCESSOR` or `EXPIRED` |
  | `ACTIVE` while we hold freezes, or any other mismatch | No state change, alert |

- **Reconciliation.** Every hour the drift check compares the processor's status and controls with ours
  for cards changed in the last 25 h, plus 1/24 of all cards (so every card is checked daily). If our
  side is more restrictive, it re-pushes; if the processor is more restrictive, it alerts only.

### 4.7 Audit record

Fields: id, occurred at, actor (type `CARDHOLDER`/`STAFF`/`SYSTEM`/`PROCESSOR`, id, roles),
on-behalf-of customer id, channel (`APP`/`BACKOFFICE`/`PROCESSOR`/`SYSTEM`), action, outcome
(`SUCCEEDED`/`DENIED`/`FAILED`/`PENDING_SYNC`), card id, account id, before/after snapshot of the
changed fields only, reason code, note, SCA time, request id, correlation id, processor outcome.

Actions: `CARD_CREATE_REQUESTED`, `CARD_ACTIVATED`, `CARD_ISSUE_FAILED`, `CARD_RENAMED`,
`FREEZE_HOLD_PLACED`, `FREEZE_HOLD_LIFTED`, `FREEZE_SYNCED`, `SYNC_STUCK`, `LIMITS_CHANGED`,
`CARD_CLOSED`, `CARD_DETAILS_REVEALED`, `CARD_VIEWED`, `TRANSACTIONS_VIEWED`, `AUDIT_VIEWED`,
`AUDIT_EXPORTED`, `PROCESSOR_STATUS_RECEIVED`, `DRIFT_DETECTED`, `RETENTION_PURGED`.

A command produces exactly one audit record. Creation produces `CARD_CREATE_REQUESTED`; activation
and issuance failure are later, separate system commands with their own records.

### 4.8 Error semantics

All errors use RFC 9457 `application/problem+json` with a stable `code`, a human `detail` and the
`request_id`. One code per situation:

| HTTP | Code | When |
|---|---|---|
| 400 | `VALIDATION_ERROR` | Malformed input, non-integer money, missing reason or note, invalid nickname |
| 400 | `IDEMPOTENCY_KEY_REQUIRED` | Missing `Idempotency-Key` on a write |
| 401 | `UNAUTHENTICATED` | Missing or invalid token; invalid webhook signature |
| 403 | `FORBIDDEN` | Authenticated, but the role does not permit the action |
| 403 | `SCA_REQUIRED` | No SCA step-up in the last 5 minutes for an action that needs one (§3.1) |
| 404 | `NOT_FOUND` | Card does not exist **or** is not the caller's (existence is not revealed) |
| 409 | `CARD_CLOSED` | Any write on a closed card, except repeating a close |
| 409 | `CARD_PENDING` | Freeze, limits, reveal or close on a `PENDING` card |
| 409 | `NOT_FROZEN_BY_CARDHOLDER` | Cardholder unfreeze when no cardholder hold exists |
| 409 | `CARD_CAP_REACHED` | 5 non-closed cards already |
| 409 | `IDEMPOTENCY_KEY_REUSED` / `IDEMPOTENCY_KEY_IN_PROGRESS` | §4.4 |
| 422 | `ACCOUNT_NOT_ELIGIBLE` | Account not active, not EUR, or not owned by the caller |
| 422 | `LIMIT_ABOVE_CEILING` / `LIMIT_INCONSISTENT` | Above ceiling, or `per_tx ≤ daily ≤ monthly` broken |
| 429 | `RATE_LIMITED` | §3.5 |
| 502 | `ISSUE_FAILED` | Processor definitively rejected issuance |
| 503 | `PROCESSOR_UNAVAILABLE` | Fail-closed operation could not reach the processor |

Repeating a close on a closed card returns `200` with the card. Removing a hold that does not exist
returns `409 NOT_FROZEN_BY_CARDHOLDER` (cardholder) or `404 NOT_FOUND` (staff, by hold id).

### 4.9 API surface

**Customer API** (`/v1`, customer-realm JWT):

| Method and path | Purpose | Success |
|---|---|---|
| `POST /v1/cards` `{account_id, nickname?}` | Create (SCA) | 201 `ACTIVE` / 202 `PENDING` |
| `GET /v1/cards?account_id=&include_closed=false` | List own cards | 200 |
| `GET /v1/cards/{id}` | Detail, incl. limits, usage, `frozen_by`, `can_unfreeze`, `sync_status` | 200 |
| `PATCH /v1/cards/{id}` `{nickname}` | Rename (≤ 40 chars, letters, digits, spaces and `-_.'`) | 200 |
| `POST /v1/cards/{id}/freeze` | Place the cardholder hold | 200 |
| `POST /v1/cards/{id}/unfreeze` | Lift the cardholder hold (SCA) | 200; still frozen if a bank hold remains |
| `PUT /v1/cards/{id}/limits` `{per_transaction_cents, daily_cents, monthly_cents}` | Replace limits (SCA only if any value rises) | 200 |
| `POST /v1/cards/{id}/display-session` | Reveal details: returns `{display_token, expires_at}` for the processor iframe/SDK (SCA) | 200 |
| `POST /v1/cards/{id}/close` `{confirm: true}` | Close (SCA) | 200 |
| `GET /v1/cards/{id}/transactions?cursor=&page_size=` | History, newest first, last 13 months by default | 200 |

**Staff API** (`/internal/v1`, staff realm with MFA, internal ingress only). Every write requires
`reason_code` and a non-empty `note` (≤ 1000 chars). Every read of card data is audited.

| Method and path | Support | Fraud | Compliance |
|---|---|---|---|
| `GET /internal/v1/cards?card_id=&customer_id=&last4=&card_token=` (last 4 only with customer id; token search fraud/compliance only) | ✔ | ✔ | ✔ |
| `GET /internal/v1/cards/{id}` (masked: last 4, expiry, state, holds with reasons, limits) | ✔ | ✔ | ✔ |
| `GET /internal/v1/cards/{id}/transactions` (raw decline codes) | — | ✔ | ✔ |
| `GET /internal/v1/cards/{id}/audit-events` | — | ✔ | ✔ |
| `POST /internal/v1/cards/{id}/holds` `{reason_code: CUSTOMER_REQUEST}` | ✔ | ✔ | — |
| `POST /internal/v1/cards/{id}/holds` `{reason_code: SUSPECTED_FRAUD or CONFIRMED_FRAUD}` | — | ✔ | — |
| `DELETE /internal/v1/cards/{id}/holds/{hold_id}` (bank holds only) | — | ✔ | — |
| `GET /internal/v1/audit-events?…` and `POST /internal/v1/audit-exports` (JSON Lines/CSV) | — | — | ✔ |
| Create a card, change limits, close a card | — | — | — |

D16 limits support agents to "view cards, freeze on customer request". They therefore cannot see
transactions or the audit trail, and cannot lift any hold.

**Processor webhooks** (`/webhooks/processor/…`, HMAC-signed): `authorisations` (synchronous decision),
`events` (clearing, reversal, expiry, refund, stand-in advice, card status).

### 4.10 Retention and purge

| Data | Retention |
|---|---|
| Cards, transactions and authorisation records | 7 years after card closure |
| Local audit read model | 7 years from each record |
| Idempotency keys | 24 h |
| Webhook dedup records | 30 days |

A monthly job running under its own DB role deletes data past retention. Before deleting, it writes a
`RETENTION_PURGED` audit record with the counts and id ranges. The central audit store applies its own
7-year lock (D17).

### 4.11 Events (RabbitMQ through the outbox)

All events share one envelope: event id, type, schema version (starts at 1), occurred at, card id,
customer id, account id, correlation id, payload. Delivery is at least once, and consumers dedupe by
event id.

Types:
- `card.created`
- `card.activated`
- `card.frozen` (one per hold)
- `card.unfrozen` (one per hold; payload says whether the card is still frozen)
- `card.limits_changed`
- `card.closed`
- `card.transaction_recorded`

The Notification service (D8) consumes them. Events never contain PAN or CVV; the card token appears
only in internal payloads.

---

## 5. Edge Cases and Failure Modes

| # | Situation | Expected behaviour (user-visible) | Audit / compliance implication |
|---|---|---|---|
| E1 | Cardholder has 0 cards (empty state) | `GET /v1/cards` returns `[]`. Transactions on a new card return an empty page with `next_cursor: null` | None |
| E2 | Two creates race for the 5th card slot | Exactly one succeeds. The other gets `409 CARD_CAP_REACHED` | Both commands audited (`SUCCEEDED`, `DENIED`) |
| E3 | Issuance times out | `202` with card `PENDING`. It becomes `ACTIVE` later or closes with `ISSUE_FAILED`, and the cardholder is notified | Activation or failure audited as a system action |
| E4 | Processor confirms after we closed the card with `ISSUE_FAILED` | Card stays `CLOSED`. We tell the processor to close it | `PROCESSOR_STATUS_RECEIVED` audited; no reactivation |
| E5 | Cardholder freezes while the processor is down | `200`, card frozen, `sync_status: PENDING_SYNC`. Authorisations already decline | Audit outcome `PENDING_SYNC`; `SYNC_STUCK` and alert after 5 min |
| E6 | Cardholder unfreezes while the processor is down | `503 PROCESSOR_UNAVAILABLE`. Card stays frozen | Attempt audited with outcome `FAILED` |
| E7 | Cardholder tries to unfreeze a card frozen by fraud | `409 NOT_FROZEN_BY_CARDHOLDER` (if no own hold), or `200` still frozen with `frozen_by: ["BANK"]`, `can_unfreeze: false`. No reason shown | No tipping-off; attempt audited |
| E8 | Cardholder and bank holds both active; fraud lifts its hold | Card still frozen by the cardholder hold | Lift audited with reason |
| E9 | Support agent tries to lift a fraud hold | `403 FORBIDDEN` | Denial audited with the staff id |
| E10 | Staff action without a note | `400 VALIDATION_ERROR`; nothing changes | No state-change record |
| E11 | Limit above ceiling, or `per_tx > daily` | `422 LIMIT_ABOVE_CEILING` / `LIMIT_INCONSISTENT` | Attempt audited as `DENIED` |
| E12 | Limit as a JSON float (`10.5`) or string | `400 VALIDATION_ERROR` | None |
| E13 | Raise limit with SCA older than 5 min | `403 SCA_REQUIRED` | Denial audited |
| E14 | Limit lowered below today's usage | `200`. Further authorisations today decline with `LIMIT_DAILY` | `LIMITS_CHANGED` with before/after |
| E15 | Two authorisations on one card at the same instant | Serialised by the card lock; never jointly exceed a limit | Both decisions in the authorisation log |
| E16 | Ledger stalls beyond the 1.2 s cutoff | Decline `SYSTEM_ERROR`; any ledger hold released by reference asynchronously | Decision logged with latency |
| E17 | Daily limit across midnight or a DST change (Europe/Dublin) | Usage counted in the window of the authorisation time | None |
| E18 | Stand-in approval breaches a limit | Recorded, usage updated, forced ledger hold placed | Alert to fraud and ops |
| E19 | Clearing arrives before the authorisation webhook | Final state `SETTLED`, same as in-order delivery | None |
| E20 | Duplicate webhook event | Applied once; the duplicate returns the stored result | None |
| E21 | Invalid webhook signature | `401`; nothing stored | Security event raised |
| E22 | Close a fraud-frozen card | Allowed (closing only reduces risk) | `CARD_CLOSED`; holds kept for the record |
| E23 | Freeze and close requested together | Serialised. The card ends `CLOSED`; a freeze after close returns `409 CARD_CLOSED` | Both audited |
| E24 | Refund or late clearing after close | Posted to the account; visible in the closed card's history | None |
| E25 | Account blocked / unblocked / closed (event) | `BANK`/`ACCOUNT_BLOCKED` hold added or lifted; cards closed with `ACCOUNT_CLOSED` | Actor `system:account-events` |
| E26 | Processor reports `ACTIVE` while we hold freezes | No change; alert | `DRIFT_DETECTED` |
| E27 | Processor blocks a card on its own | `BANK`/`PROCESSOR` hold added; cardholder sees "frozen by bank" | `PROCESSOR_STATUS_RECEIVED` |
| E28 | Reveal on a frozen card | Allowed (cardholder may need details to update a merchant), with SCA | `CARD_DETAILS_REVEALED`; security notification sent |
| E29 | 11th reveal on one card in 24 h | `429 RATE_LIMITED` | Attempt audited |
| E30 | Staff role revoked mid-session | Permissions evaluated per request from the token; next action `403` | Denial audited |
| E31 | Staff searches by last 4 alone | `400 VALIDATION_ERROR` (prevents enumeration) | None |
| E32 | Expired card | Daily job closes it with `EXPIRED`; authorisations decline `CARD_EXPIRED` | `CARD_CLOSED` by system |
| E33 | Central audit store unreachable | Changes still commit (outbox); delivery retries; alert at 5 min lag | No record dropped |
| E34 | Card-testing pattern: many small declined authorisations | Declines recorded with reasons; `card.transaction_recorded` events feed the fraud system | Fraud analysts can freeze in one action (MO-8) |

---

## 6. Context

### 6.1 Beginning context

| What | State |
|---|---|
| Repository | Empty service repository (no code), Python 3.12 toolchain, Docker for local PostgreSQL and RabbitMQ |
| Identity service (D8) | OIDC login for customers with SCA step-up; staff realm with MFA and role claims |
| Core accounts/ledger (D8) | Owns balances and holds; API for get account, place/capture/release hold, debit, credit; publishes `account.blocked` / `account.unblocked` / `account.closed` |
| Notification service (D8) | Push and email; consumes events from RabbitMQ |
| Central audit log store (D8) | Append-only; accepts records keyed by id; 7-year retention lock |
| Card issuing processor (D9) | Third-party, vendor not chosen; REST API and signed webhooks; sandbox expected |
| Infrastructure (D11, D18) | Kubernetes cluster in an EU region; managed PostgreSQL 16; RabbitMQ; secrets manager |
| Card functionality | None |

### 6.2 Ending context

Files (created):

```
card-service/
├── pyproject.toml, alembic.ini, Dockerfile, docker-compose.yml
├── openapi/customer.yaml, openapi/staff.yaml, openapi/processor-webhooks.yaml
├── migrations/versions/0001_initial.py … (cards, freeze_holds, card_limits, limit_usage,
│     authorisations, transactions, audit_records, outbox, idempotency_keys, webhook_dedup)
├── src/card_service/
│   ├── main.py, settings.py, deps.py
│   ├── domain/money.py, ids.py, errors.py, card.py, holds.py, limits.py
│   ├── lifecycle/service.py, issuance.py, close.py, expiry.py, account_events.py
│   ├── authorisation/engine.py, usage.py, post_events.py
│   ├── processor/port.py, fake.py, sync.py, reconcile.py, webhooks.py, signature.py
│   ├── ledger/port.py, fake.py
│   ├── access/tokens.py, roles.py, sca.py
│   ├── audit/writer.py, outbox.py, relay.py, export.py, purge.py
│   ├── idempotency/middleware.py
│   ├── api/customer.py, staff.py, processor.py
│   └── observability/logging.py, scrubber.py, metrics.py, rate_limit.py
├── tests/unit/…, tests/integration/…, tests/contract/processor/…, tests/e2e/…, tests/load/…
└── docs/runbooks/processor-down.md, sync-stuck.md, audit-lag.md
```

Running state:

- Two Deployments: `card-api` (customer + staff routers, behind separate ingresses) and
  `card-authorisation` (≥ 3 replicas).
- Workers: outbox relay, freeze-sync retrier, issuance reconciler, drift check, expiry job,
  authorisation-expiry sweeper, retention purge.
- The `card.events` topic exchange on RabbitMQ.
- Dashboards and alerts listed in T23.
- The processor contract suite green against the chosen vendor's sandbox.

---

## 7. Low-Level Tasks

Tasks run in order unless a task's "Blocked by" line says otherwise. Each task names the objectives it
serves. "DoD" lists checkable acceptance criteria.

### T01. Scaffold the service

**Serves:** all. **Blocked by:** none.

- **Prompt:** "Create a FastAPI service skeleton `card_service` with settings loaded from the
  environment, three routers (customer, staff, processor), a health endpoint, structured JSON logging,
  pytest with testcontainers PostgreSQL, and docker-compose for PostgreSQL and RabbitMQ. No business
  logic yet."
- **Files:** CREATE `pyproject.toml`, `src/card_service/main.py`, `settings.py`, `api/{customer,staff,processor}.py`, `tests/conftest.py`, `docker-compose.yml`.
- **Functions:** `create_app()`, `Settings`.
- **Details:** The service refuses to start without `CARD_LIMIT_TIMEZONE`, processor and ledger base
  URLs, and webhook secrets. The staff router is mounted under `/internal/v1`.
- **DoD:**
  - [ ] `pytest` runs green against a real PostgreSQL container.
  - [ ] Starting without `CARD_LIMIT_TIMEZONE` exits with a clear error.
  - [ ] `GET /health` returns 200.

### T02. Money, ids and the error catalogue

**Serves:** MO-4, MO-6. **Blocked by:** T01.

- **Prompt:** "Implement `Money` as integer cents with currency EUR, UUIDv7 ids, and an RFC 9457
  problem+json error model with exactly the codes in §4.8."
- **Files:** CREATE `domain/money.py`, `domain/ids.py`, `domain/errors.py`.
- **Functions:** `Money.from_cents()`, `Money.__add__`, `parse_amount_cents()`, `new_id()`, `ProblemError`, `problem_handler()`.
- **Details:** Floats, strings and booleans are rejected as amounts. The error code list is a closed
  enum.
- **DoD:**
  - [ ] Property test: adding and subtracting never yields a non-integer.
  - [ ] `10.5`, `"10.50"` and `true` → `VALIDATION_ERROR`.
  - [ ] Every error response carries `code` and `request_id`.

### T03. Schema, migrations and DB roles

**Serves:** MO-1, MO-3, MO-4, MO-9. **Blocked by:** T02.

- **Prompt:** "Create the Alembic migration for the tables in §6.2 and four DB roles (migrations, app,
  relay, purge) with least-privilege grants."
- **Files:** CREATE `migrations/versions/0001_initial.py`, `src/card_service/db.py`.
- **Functions:** `upgrade()`, `get_session()`.
- **Details:**
  - unique processor card token;
  - unique processor authorisation id;
  - partial unique index for one active `CARDHOLDER` hold per card;
  - `audit_records` and `outbox` writable by the app role only via `INSERT`.
- **DoD:**
  - [ ] The app role gets "permission denied" on `UPDATE` or `DELETE` of `audit_records`.
  - [ ] A second active cardholder hold on one card violates a constraint.
  - [ ] `alembic downgrade base` then `upgrade head` succeeds.

### T04. Audit writer and transactional outbox

**Serves:** MO-9. **Blocked by:** T03.

- **Prompt:** "Implement `record_audit()` and `enqueue_event()` that write in the caller's transaction,
  and a relay worker that delivers outbox rows to the central audit store and RabbitMQ at least once
  with exponential backoff."
- **Files:** CREATE `audit/writer.py`, `audit/outbox.py`, `audit/relay.py`, and fakes for the audit sink and event publisher.
- **Functions:** `record_audit(session, entry)`, `enqueue_event(session, event)`, `relay_once()`.
- **Details:** The audit record fields follow §4.7. The before/after snapshot includes changed fields
  only and passes through the PAN scrubber.
- **DoD:**
  - [ ] Rolling back the caller's transaction leaves no audit record and no event.
  - [ ] An audit-sink outage keeps rows queued; on recovery each is delivered exactly once by id.
  - [ ] A lag metric exists; an alert rule fires at 5 min.

### T05. Identity, roles and SCA

**Serves:** MO-2, MO-8, MO-9. **Blocked by:** T02.

- **Prompt:** "Implement token verification for the customer and staff realms, the role matrix from
  §4.9 as a single table, and an SCA-freshness dependency for the actions in §3.1."
- **Files:** CREATE `access/tokens.py`, `access/roles.py`, `access/sca.py`; a fake token verifier for tests.
- **Functions:** `current_actor()`, `require(permission)`, `require_sca(max_age=300)`.
- **Details:** Every denial writes a `DENIED` audit record. The UI is never trusted for access control.
- **DoD:**
  - [ ] Table-driven test covers every cell of the role matrix (allowed and denied).
  - [ ] SCA at 4:59 passes; SCA at 5:01 or missing → `403 SCA_REQUIRED`, audited.
  - [ ] A cardholder token on `/internal/v1/*` → `401`.

### T06. Idempotency

**Serves:** MO-1, MO-3, MO-4, MO-7. **Blocked by:** T03.

- **Prompt:** "Implement an idempotency layer for all state-changing routes per §4.4."
- **Files:** CREATE `idempotency/middleware.py`.
- **Functions:** `idempotent(route_id)`.
- **DoD:**
  - [ ] Same key + same body → identical stored response, handler runs once.
  - [ ] Same key + different body → `409 IDEMPOTENCY_KEY_REUSED`.
  - [ ] Concurrent replay while in flight → `409 IDEMPOTENCY_KEY_IN_PROGRESS`.
  - [ ] A missing key → `400 IDEMPOTENCY_KEY_REQUIRED`.

### T07. Processor and ledger ports with fakes and contract tests

**Serves:** MO-5, MO-10. **Blocked by:** T02.

- **Prompt:** "Define the `ProcessorClient` and `LedgerClient` ports (§4.6), scriptable fakes (succeed,
  4xx, 5xx, timeout, stall N ms) that record calls, and a contract test suite that runs the same tests
  against any adapter."
- **Files:** CREATE `processor/port.py`, `processor/fake.py`, `ledger/port.py`, `ledger/fake.py`, `tests/contract/processor/test_contract.py`.
- **Functions:** `ProcessorClient` protocol, `FakeProcessor`, `LedgerClient` protocol, `FakeLedger`.
- **Details:** Processor and ledger request/response bodies are never logged verbatim.
- **DoD:**
  - [ ] The contract suite passes against the fakes.
  - [ ] The suite is parameterised so a vendor adapter can be plugged in with no test changes.

### T08. Card creation and issuance reconciler

**Serves:** MO-1. **Blocked by:** T04, T05, T06, T07.

- **Prompt:** "Implement `POST /v1/cards` with the eligibility checks, the 5-card cap serialised per
  customer, the issuance flow in §4.6, and the reconciler job for `PENDING` cards."
- **Files:** CREATE `lifecycle/issuance.py`, `lifecycle/service.py`; UPDATE `api/customer.py`.
- **Functions:** `create_card()`, `reconcile_pending_issuance()`.
- **Details:** Eligibility order: ownership → account active and EUR → cap → input validation. Default
  limits are applied and pushed to the processor with the creation.
- **DoD:**
  - [ ] Success → `201 ACTIVE` with last 4 and expiry; `CARD_CREATE_REQUESTED` and `CARD_ACTIVATED` audited; `card.created` and `card.activated` published.
  - [ ] Processor timeout → `202 PENDING`; reconciler activates it, or closes it with `ISSUE_FAILED` after 5 attempts and tells the processor to close.
  - [ ] Processor 4xx → `502 ISSUE_FAILED`, card `CLOSED`.
  - [ ] 10 concurrent creates with 4 existing cards → exactly 1 success.
  - [ ] Account owned by someone else → `422 ACCOUNT_NOT_ELIGIBLE`, audited.

### T09. Cardholder freeze and unfreeze with sync retrier

**Serves:** MO-3, MO-10. **Blocked by:** T08.

- **Prompt:** "Implement freeze holds (§4.3), `POST /freeze` and `/unfreeze`, the processor push of
  the effective frozen state, and the freeze-sync retrier."
- **Files:** CREATE `domain/holds.py`, `processor/sync.py`; UPDATE `lifecycle/service.py`, `api/customer.py`.
- **Functions:** `place_hold()`, `lift_hold()`, `push_desired_state()`, `retry_pending_sync()`.
- **Details:** Freeze is risk-reducing (commit, then push). Unfreeze is fail-closed (push, then commit).
  The processor is told to unfreeze only when no holds remain.
- **DoD:**
  - [ ] Freeze then unfreeze → card frozen then active; both audited; SCA demanded only on unfreeze.
  - [ ] Processor down: freeze → `200 PENDING_SYNC` and the retrier converges; unfreeze → `503`, card stays frozen.
  - [ ] A freeze unsynced for > 5 min writes `SYNC_STUCK` and raises an alert.
  - [ ] Cardholder unfreeze leaves a bank hold in place; response `frozen_by: ["BANK"]`, `can_unfreeze: false`, no reason exposed.

### T10. Spending limits

**Serves:** MO-4. **Blocked by:** T09.

- **Prompt:** "Implement `GET` and `PUT /v1/cards/{id}/limits` with validation against ceilings and
  ordering, SCA only when a value rises, and the risk-direction rule for processor sync."
- **Files:** CREATE `domain/limits.py`; UPDATE `lifecycle/service.py`, `api/customer.py`.
- **Functions:** `set_limits()`, `effective_usage()`.
- **Details:** Lowering is committed and pushed (retry on failure). Raising or mixing is fail-closed. The
  response includes the ceilings, current usage and remaining amount per window.
- **DoD:**
  - [ ] Above ceiling → `422 LIMIT_ABOVE_CEILING`; `per_tx > daily` → `422 LIMIT_INCONSISTENT`.
  - [ ] Raising without fresh SCA → `403 SCA_REQUIRED`; lowering needs none.
  - [ ] Processor down: raise → `503`, old limits kept; lower → `200 PENDING_SYNC`.
  - [ ] `LIMITS_CHANGED` audit has before/after cents.

### T11. Authorisation engine

**Serves:** MO-5, MO-3, MO-4. **Blocked by:** T10.

- **Prompt:** "Implement the authorisation webhook per §4.6: signature check, dedup, the check order
  with decline codes, the per-card lock, usage counters per Europe/Dublin window, the ledger hold, and
  the 1.2 s deadline guard."
- **Files:** CREATE `authorisation/engine.py`, `authorisation/usage.py`, `processor/signature.py`; UPDATE `api/processor.py`.
- **Functions:** `decide(request) -> Decision`, `UsageCounter.add()`, `verify_signature()`.
- **Details:** Always HTTP 200 except an invalid signature (401). The decision, the authorisation record,
  the usage increment and the ledger hold reference commit together. Runs in the `card-authorisation`
  Deployment.
- **DoD:**
  - [ ] One test per check, in order, asserting its decline code.
  - [ ] A frozen card declines `CARD_FROZEN` even while its hold is `PENDING_SYNC`.
  - [ ] 50 concurrent authorisations on one card never jointly exceed the daily limit.
  - [ ] Ledger stalled 2 s → `SYSTEM_ERROR` by 1.2 s and an asynchronous release by reference.
  - [ ] Window tests cover midnight, month end and both DST changes using a fake clock.

### T12. Post-authorisation events and transaction records

**Serves:** MO-5, MO-6. **Blocked by:** T11.

- **Prompt:** "Implement the event webhook handling for clearing, partial clearing, force-post,
  reversal, expiry, refund and stand-in advice per the table in §4.6, plus the 30-day authorisation
  expiry sweeper."
- **Files:** CREATE `authorisation/post_events.py`; UPDATE `api/processor.py`.
- **Functions:** `apply_event(event)`, `sweep_expired_authorisations()`.
- **DoD:**
  - [ ] Clearing before authorisation and after it → the same final `SETTLED` record and usage.
  - [ ] Two partial clearings then a final one → ledger captures sum to the cleared total, the remainder is released.
  - [ ] A stand-in approval over the limit → recorded, forced hold, alert raised.
  - [ ] A refund on a closed card → credit posted, refund record created.
  - [ ] An unknown authorisation id → parked in the dead-letter queue and alerted.

### T13. Transactions API

**Serves:** MO-6. **Blocked by:** T12.

- **Prompt:** "Implement `GET /v1/cards/{id}/transactions` with cursor pagination (default 20, max
  100), newest first, the last 13 months by default, friendly decline messages for customers and raw
  codes for staff."
- **Files:** UPDATE `api/customer.py`, `api/staff.py`.
- **Functions:** `list_transactions(card_id, cursor, page_size, viewer)`.
- **DoD:**
  - [ ] Page boundaries are stable while new transactions arrive (cursor on `(occurred_at, id)`).
  - [ ] An empty card returns `[]` with `next_cursor: null`.
  - [ ] The amounts in the response equal the fake processor's amounts to the cent.

### T14. Card details reveal

**Serves:** MO-2. **Blocked by:** T09.

- **Prompt:** "Implement `POST /v1/cards/{id}/display-session` that returns the processor's
  short-lived display token, with SCA, rate limits, audit and a security notification event."
- **Files:** UPDATE `api/customer.py`, `lifecycle/service.py`.
- **Functions:** `create_display_session()`.
- **Details:** Allowed on `ACTIVE` cards, including frozen ones. The token is never logged or stored.
- **DoD:**
  - [ ] Without SCA → `403`; with SCA → token returned, `CARD_DETAILS_REVEALED` audited.
  - [ ] 11th reveal on a card in 24 h → `429`.
  - [ ] The token value does not appear in logs, the DB or audit records.

### T15. Close, account events and expiry

**Serves:** MO-7, MO-3. **Blocked by:** T09.

- **Prompt:** "Implement cardholder close (SCA, `{confirm: true}`), the account event consumer
  (blocked, unblocked, closed) and the daily expiry job."
- **Files:** CREATE `lifecycle/close.py`, `lifecycle/account_events.py`, `lifecycle/expiry.py`.
- **Functions:** `close_card()`, `handle_account_event()`, `close_expired_cards()`.
- **Details:** Close is risk-reducing (commit, then push with retry). Account events are deduplicated by
  event id.
- **DoD:**
  - [ ] Close without `confirm` → `400`; with it → `CLOSED`; repeat → `200`; any other write → `409 CARD_CLOSED`.
  - [ ] Authorisations on a closed card decline; a later clearing still settles.
  - [ ] `account.blocked` → `ACCOUNT_BLOCKED` hold on all non-closed cards; `account.unblocked` lifts only those holds; `account.closed` → cards closed with `ACCOUNT_CLOSED`.
  - [ ] A card past its expiry month is closed with `EXPIRED`.

### T16. Staff lookup and audited reads

**Serves:** MO-8, MO-9. **Blocked by:** T13.

- **Prompt:** "Implement the staff lookup, card detail, transactions and card audit-trail endpoints with
  the role matrix in §4.9; every read writes an audit record."
- **Files:** UPDATE `api/staff.py`.
- **Functions:** `search_cards()`, `get_card_for_staff()`, `list_card_audit()`.
- **DoD:**
  - [ ] Last 4 alone → `400`; last 4 + customer id → masked results.
  - [ ] A support agent calling transactions or the audit trail → `403`, audited.
  - [ ] Each successful read writes `CARD_VIEWED` / `TRANSACTIONS_VIEWED` / `AUDIT_VIEWED` with the staff id.

### T17. Staff freeze and lift

**Serves:** MO-8, MO-3. **Blocked by:** T16.

- **Prompt:** "Implement staff placement and lifting of bank holds with the reason codes and role rules
  in §4.3, as a single call so a fraud freeze takes one action."
- **Files:** UPDATE `api/staff.py`, `domain/holds.py`.
- **Functions:** `place_bank_hold()`, `lift_bank_hold()`.
- **DoD:**
  - [ ] Support places `CUSTOMER_REQUEST` → OK; support places `SUSPECTED_FRAUD` → `403`.
  - [ ] Only a fraud analyst can lift a bank hold; nobody on staff can lift a cardholder hold.
  - [ ] Missing note → `400`; the audit record carries the reason, note and on-behalf-of customer.

### T18. Compliance audit search and export

**Serves:** MO-9. **Blocked by:** T16.

- **Prompt:** "Implement audit search and a streamed export (JSON Lines and CSV) from the local audit
  read model, filtered by time range, card, customer and actor; compliance only."
- **Files:** CREATE `audit/export.py`; UPDATE `api/staff.py`.
- **Functions:** `search_audit()`, `export_audit(filters, fmt)`.
- **DoD:**
  - [ ] Export of a card's full history (incl. staff reads) completes in < 5 min for 10,000 records.
  - [ ] The export itself is audited (`AUDIT_EXPORTED`).
  - [ ] Non-compliance roles → `403`.

### T19. Processor status webhooks and drift reconciliation

**Serves:** MO-10. **Blocked by:** T15.

- **Prompt:** "Implement processor card-status webhook handling (restrict-only) and the hourly drift
  check per §4.6."
- **Files:** CREATE `processor/reconcile.py`; UPDATE `processor/webhooks.py`.
- **Functions:** `apply_processor_status()`, `run_drift_check()`.
- **DoD:**
  - [ ] Processor `BLOCKED` → `BANK`/`PROCESSOR` hold; processor `ACTIVE` while we are frozen → no change, alert.
  - [ ] Fake processor drifted looser than us → drift check re-pushes our state; tighter → alert only.
  - [ ] Every card is checked at least once per 24 h.

### T20. Retention purge

**Serves:** MO-9. **Blocked by:** T18.

- **Prompt:** "Implement the monthly retention job (§4.10) under the purge DB role."
- **Files:** CREATE `audit/purge.py`.
- **Functions:** `purge_expired_data(now)`.
- **DoD:**
  - [ ] Data 7 years past closure is deleted; younger data is untouched.
  - [ ] A `RETENTION_PURGED` audit record lists the counts and id ranges.
  - [ ] The app role cannot run the purge's `DELETE` statements.

### T21. Rate limits

**Serves:** MO-2, MO-8. **Blocked by:** T14.

- **Prompt:** "Add per-actor rate limits from §3.5 with `429` and `Retry-After`."
- **Files:** CREATE `observability/rate_limit.py`; UPDATE the routers.
- **Functions:** `rate_limit(key, limit, window)`.
- **DoD:**
  - [ ] Each limit in §3.5 has a test at the boundary (n allowed, n+1 rejected).

### T22. PAN scrubber and logging rules

**Serves:** MO-2, MO-9. **Blocked by:** T04.

- **Prompt:** "Add a log filter that masks Luhn-valid 13–19 digit sequences, drops note fields and names,
  and forbids logging processor bodies."
- **Files:** CREATE `observability/scrubber.py`, `observability/logging.py`.
- **Functions:** `ScrubbingFilter`.
- **DoD:**
  - [ ] A unit test feeds a Visa test PAN through every log path; it never appears unmasked.
  - [ ] An end-to-end test run with sandbox PANs leaves no Luhn-valid number in logs, DB dumps or audit records.

### T23. Observability and alerts

**Serves:** MO-5, MO-10, NFR. **Blocked by:** T19.

- **Prompt:** "Expose Prometheus metrics and alert rules for the signals below, and write the three
  runbooks in §6.2."
- **Files:** CREATE `observability/metrics.py`, `docs/runbooks/*.md`.
- **Functions:** metric helpers.
- **Details:** Metrics: authorisation latency and cutoff rate, decline reasons, stand-in rate and
  breaches, outbox lag, pending-sync holds, pending issuance, drift detections, processor and ledger
  error rates.
- **DoD:**
  - [ ] Each alert in §3–§4 (sync stuck, audit lag, drift, stand-in breach, webhook signature failures) has a rule and a runbook link.

### T24. Performance and end-to-end verification

**Serves:** MO-5, NFR. **Blocked by:** T23.

- **Prompt:** "Write a load test for the authorisation endpoint and the card-management APIs at the
  targets in §3.5, and one end-to-end journey test: create → reveal → limits → authorise → clear →
  freeze → decline → unfreeze → close → refund."
- **Files:** CREATE `tests/load/locustfile.py`, `tests/e2e/test_journey.py`.
- **DoD:**
  - [ ] Authorisation at 1,000 req/s for 15 min: p99 ≤ 800 ms, 0 decisions after 1.2 s.
  - [ ] Card APIs at 300 req/s: reads p95 ≤ 300 ms, writes p95 ≤ 500 ms (fake processor).
  - [ ] The journey test passes and its audit trail has exactly one record per command.

---

## 8. Verification

### 8.1 Per objective

| Objective | How we know it is met | Test categories | Checkpoint |
|---|---|---|---|
| MO-1 | T08 DoD; cap race test; reconciler tests | Unit, integration | Demo: create a card against the sandbox |
| MO-2 | T14, T22 DoD; PAN scan over the full suite | Integration, e2e | Security review of the display-token flow before go-live |
| MO-3 | T09, T11, T17 DoD | Integration | Fraud team walkthrough of the freeze action |
| MO-4 | T10, T11 DoD; window and DST tests | Unit, integration | — |
| MO-5 | T11, T12, T24 DoD | Integration, load, contract | Load-test report signed off by ops |
| MO-6 | T12, T13 DoD; daily settlement reconciliation against the processor report | Integration, reconciliation | First month: daily totals match to the cent |
| MO-7 | T15 DoD | Integration | — |
| MO-8 | T05 role-matrix table test; T16, T17 DoD | Unit, integration | Compliance review of the permission matrix |
| MO-9 | T04, T18, T20 DoD; one-record-per-command assertion in the journey test | Integration, e2e | Compliance officer exports a sample history and checks it |
| MO-10 | T19 DoD; contract suite against the vendor sandbox | Integration, contract | Gate: contract suite green before production traffic |

### 8.2 Test approach

- **Seam:** the service's public interface: the customer and staff APIs, the processor webhooks, the
  account-event consumer, and on-demand job triggers. Tests assert HTTP responses, decisions, what the
  fakes received (processor pushes, ledger holds, events, audit records) and read-endpoint results.
  They do not assert table contents or internals.
- **Real:** PostgreSQL 16 in testcontainers with the real migrations.
- **Faked:** processor, ledger, token verifier, event publisher, audit sink and clock. The fakes are
  scriptable and record calls.
- **Fixtures:** cardholders with 0, 4 and 5 cards; an EUR account plus blocked, closed and non-EUR
  accounts; staff identities per role; Visa sandbox test PANs (for the leak scan only); a fake clock
  at the DST and month-end boundaries.
- **Reconciliation:** daily settled totals per card against the processor's settlement report; the
  hourly drift check (T19).
- **Manual compliance review:** permission matrix (T05), bank-hold notification wording, a sample audit
  export, and the GDPR legal-basis statement (§3.2).

---

## 9. Traceability

| Objective | Tasks |
|---|---|
| MO-1 | T01, T02, T03, T06, T07, T08 |
| MO-2 | T05, T14, T21, T22 |
| MO-3 | T09, T11, T15, T17 |
| MO-4 | T02, T03, T10, T11 |
| MO-5 | T07, T11, T12, T23, T24 |
| MO-6 | T02, T12, T13 |
| MO-7 | T06, T15 |
| MO-8 | T05, T16, T17, T21 |
| MO-9 | T03, T04, T05, T16, T18, T20, T22 |
| MO-10 | T07, T09, T19, T23 |

Every task serves at least one objective, and every objective has at least one task and one
verification entry (§8.1).

---

## 10. Open Questions (with interim defaults)

The values below are in force until the product owner or compliance says otherwise. Changing one
changes only the section listed.

| # | Question | Interim default | Section |
|---|---|---|---|
| Q1 | Which processor vendor? Does it support all port operations, MCC controls and display tokens? | Build against the fake; contract suite gates go-live | §4.6, T07 |
| Q2 | Default limits and ceilings | Table in §4.3 | §4.3 |
| Q3 | Timezone for limit windows | `Europe/Dublin` | §4.3 |
| Q4 | SCA freshness window | 5 minutes | §3.1 |
| Q5 | Four-eyes approval to lift a fraud hold? | Not required | §4.3 |
| Q6 | Joint accounts: may each owner hold cards on the account? | Yes, each card belongs to one owner; cap counts per customer | §4.3 |
| Q7 | Merchant-category blocking (D7 "nice-to-have") | Phase 2, not in this spec's tasks | — |

---

## 11. Provenance

This spec was assembled from six tool runs ([comparison/RESULTS.md](comparison/RESULTS.md)) and
corrected against the decision sheet:

| Part | Main source | Why |
|---|---|---|
| Goals, anti-goals, hold model, safety direction, reconciliation | Superpowers design doc | Highest blind-judge score (32/32) |
| Authorisation engine, usage accounting, stand-in, platform | Grill-me spec | Only tool that designed for D10 (we decide authorisations) and recovered 12 of 15 decision-sheet facts |
| Edge-case catalogue, measurable success criteria | Spec Kit spec | Most complete edge-case list |
| Fixes beyond the sources | Judges' risk lists | One concurrency model (§4.5), one error catalogue (§4.8), explicit SCA list (§3.1), GDPR vs retention (§3.2), post-authorisation ordering (§4.6), audit one-record rule (§4.7) |
