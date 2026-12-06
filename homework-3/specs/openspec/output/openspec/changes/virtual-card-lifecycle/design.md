## Context

This is a greenfield capability: there are no existing card specs or card code. The card management service sits between three internal parties and one external one:

- **Cardholder app** (mobile/web) → public API `/v1/...`, authenticated with customer tokens from the existing customer identity provider (which also performs step-up authentication).
- **Operations console** (support, compliance, fraud) → internal API `/internal/v1/...`, authenticated via corporate SSO with MFA; roles come from the IdP.
- **Existing services**: accounts service (ownership, status, currency), identity service (customer status, legal name, staff↔customer mapping), notification service (push/in-app).
- **Card issuing processor** (external): issues cards, stores PAN/CVV, enforces authorization controls, sends webhooks.

Constraints from the brief: regulated institution (auditability, sensitive data boundaries, least privilege), card numbers held only by the processor, exact money. Requirements are in `specs/`; this document records the decisions behind them and how the pieces fit.

## Goals / Non-Goals

**Goals:**
- Self-service virtual card lifecycle for cardholders: create, freeze/unfreeze, limits, transactions, close, reveal details.
- Staff console API with lookup, history, audit trail and on-behalf holds.
- Keep our systems out of PCI cardholder-data scope (no PAN/CVV storage or transit).
- A complete, atomic, tamper-evident audit trail.
- Correct behaviour under processor outages, retries, duplicate and out-of-order webhooks.

**Non-Goals:**
- Physical cards, PIN management, disputes/chargebacks, building the processor (brief).
- Authorization decisioning in our system (just-in-time funding / real-time auth webhooks) — the processor enforces controls.
- Account balance holds/ledger posting for card transactions — owned by the core ledger integration, not this change.
- Staff UI implementation — this change defines the internal API the console uses.
- Digital wallet provisioning (Apple Pay / Google Pay).

## Decisions

### D1. Card status is derived from holds, not toggled
Freeze is modelled as typed holds (`CARDHOLDER`, `FRAUD`, `COMPLIANCE`), at most one active per type; `FROZEN` ⇔ ≥1 active hold. *Why:* a single `frozen` boolean cannot express "the customer may unfreeze their own freeze but not the bank's fraud freeze", and loses who froze it. *Alternative:* a `frozen_by` field on the card — rejected because overlapping freezes (customer freezes, then fraud freezes, then customer unfreezes) would either unlock the fraud freeze or require ad hoc precedence rules.

### D2. `CLOSING` intermediate state
Closing requires a processor call that can fail. *Why:* marking `CLOSED` before the processor confirms would show a card as dead that can still authorize; refusing the close on processor failure frustrates a customer reporting compromise. `CLOSING` is blocked immediately (via controls sync) and terminal-in-intent. *Alternative:* synchronous close only — rejected for availability reasons.

### D3. Desired-state controls sync via transactional outbox
Every hold/limit change bumps `controls_version` and writes an outbox row in the same DB transaction; a worker pushes the *full* desired controls (`blocked`, limits) to the processor, dropping superseded versions. *Why:* idempotent, order-insensitive (latest wins), survives processor outages, and the hourly reconciliation can reuse the same "push desired state" operation to correct drift. API calls attempt one inline delivery (bounded by the 5 s adapter timeout) so the common case returns `processorSync: SYNCED`. *Alternative:* imperative commands (`freeze`, `unfreeze`) called synchronously — rejected: ordering bugs under retry, and outages would block freezes, which is the worst failure mode for fraud.

Note the safety asymmetry this gives: risk-reducing changes (freeze, close, lower limit) are never refused because of the processor; risk-increasing changes (unfreeze, raise limit) simply don't take effect at the processor until synced, and the API tells the truth via `processorSync`.

### D4. Processor enforces limits
Limits are pushed to the processor's spend controls rather than evaluated by us at authorization time. *Why:* avoids putting our service in the authorization latency/availability path. *Trade-off:* our window semantics (calendar day/month in the bank's limit timezone, reversals restore capacity, refunds don't) must be supported by the processor — see Open Questions. The adapter maps our limit set onto processor controls.

### D5. Money: decimal strings on the wire, integer minor units at rest
API amounts are `{ "value": "123.45", "currency": "EUR" }`; JSON numbers are rejected. Storage uses `BIGINT` minor units plus `CHAR(3)` currency; the minor-unit exponent comes from an ISO 4217 table. Values with excess precision are rejected, never rounded. *Why:* JSON numbers are parsed as binary floats by many clients; strings make exactness the client's explicit contract. *Alternative:* `DECIMAL(19,4)` columns — acceptable but invites silent scale coercion; integer minor units make "no rounding" structural.

### D6. PCI boundary: processor secure display
Card details are revealed only through the processor's hosted display component/SDK using a single-use display token our backend requests and passes through. Our backend stores only processor card reference, last 4, expiry month/year, brand. Staff have no reveal path at all. *Why:* keeps the service and console out of PCI DSS cardholder-data scope. *Alternative:* proxying PAN through our backend with tokenization — rejected; it enlarges scope for no product benefit.

### D7. Audit: same-transaction write, append-only, per-card hash chain
Audit rows are inserted in the same transaction as the state change (D3's outbox in the same transaction too). The DB role has `INSERT`/`SELECT` only on `card_audit_events`. Each row stores `prev_hash` and `hash = SHA-256(canonical_json(event) || prev_hash)`; chains are per card (plus one chain for card-less events such as denied lookups). Chain appends take a row lock on the card (`SELECT ... FOR UPDATE` on `cards`), which the state change already holds, so no extra contention. A daily verifier recomputes chains. *Why per card:* a single global chain serializes all writes system-wide. *Alternative:* external WORM storage / ledger DB — compatible future addition (stream events out via the outbox), not required to meet the spec.

Canonical form: JSON with keys sorted, UTF-8, no insignificant whitespace, timestamps as ISO 8601 UTC with milliseconds, amounts as minor-unit integers.

### D8. Authorization: deny-by-default policy table
A single policy module implements the permission matrix in `card-access-control` as data (operation × role → allowed, plus hold-type constraints). Every handler calls `authorize(actor, operation, card)` before loading mutable state; denials by staff produce `ACCESS_DENIED` audit events. Cardholder non-ownership returns 404 to prevent enumeration. *Why one module:* the matrix is the reviewable artifact for compliance and should be testable exhaustively (table-driven test over every cell).

### D9. Concurrency
`cards.version` (integer) supports optimistic concurrency and is exposed as a weak ETag. Limits replacement requires `If-Match` (412 on mismatch) because it is a full replace where lost updates matter. Freeze/unfreeze/close are idempotent intent operations and do not require `If-Match`; they serialize with a row lock. 

### Data model (logical)

- `cards`: `id` (UUID), `customer_id`, `account_id`, `status`, `currency`, `nickname`, `processor_card_ref` (unique, nullable until issued), `issuance_idempotency_ref` (unique), `last4`, `exp_month`, `exp_year`, `brand`, `close_reason`, `issuance_failure_reason`, `limit_per_txn_minor`, `limit_daily_minor`, `limit_monthly_minor` (nullable), `controls_version`, `synced_controls_version`, `last_synced_at`, `version`, `created_at`, `issued_at`, `closed_at`.
- `card_holds`: `id`, `card_id`, `type`, `reason_code`, `note`, `case_ref`, `placed_by_type`, `placed_by_id`, `placed_at`, `lifted_by_type`, `lifted_by_id`, `lift_note`, `lifted_at`. Partial unique index on (`card_id`, `type`) where `lifted_at IS NULL`.
- `card_transactions`: `id`, `card_id`, `processor_txn_ref` (unique), `kind`, `status`, `billing_amount_minor`, `authorized_amount_minor`, `currency`, `original_amount_minor`, `original_currency`, `merchant_name`, `mcc`, `merchant_country`, `decline_reason`, `processor_decline_code`, `related_txn_id`, `authorized_at`, `settled_at`, `reversed_at`, `declined_at`, `last_event_at`.
- `card_audit_events`: fields per `card-audit-trail` + `chain_key`, `chain_seq`, `prev_hash`, `hash`. Unique (`chain_key`, `chain_seq`).
- `processor_outbox`: `id`, `card_id`, `operation` (`ISSUE`, `APPLY_CONTROLS`, `TERMINATE`), `controls_version`, `attempts`, `next_attempt_at`, `last_error`, `completed_at`.
- `processor_inbound_events`: `processor_event_id` (unique), `type`, `received_at`, `redacted_payload`, `status` (`RECEIVED`, `PROCESSED`, `PARKED`), `error`.
- `idempotency_keys`: (`customer_id`, `key`) unique, `request_hash`, `response`, `created_at`.

### API surface

Public (cardholder):

| Method & path | Purpose |
|---|---|
| `POST /v1/cards` | Create card (`Idempotency-Key` required) |
| `GET /v1/cards?includeClosed=` | List own cards |
| `GET /v1/cards/{cardId}` | View card (returns `ETag`) |
| `PATCH /v1/cards/{cardId}` | Change nickname |
| `POST /v1/cards/{cardId}/freeze` | Place `CARDHOLDER` hold |
| `POST /v1/cards/{cardId}/unfreeze` | Lift `CARDHOLDER` hold |
| `PUT /v1/cards/{cardId}/limits` | Replace limits (`If-Match` required) |
| `POST /v1/cards/{cardId}/close` | Close (`{ "confirm": true, "reason": ... }`) |
| `POST /v1/cards/{cardId}/display-token` | Reveal via secure display (step-up required) |
| `GET /v1/cards/{cardId}/transactions` | List transactions |
| `GET /v1/cards/{cardId}/transactions/{txnId}` | Transaction detail |

Internal (staff):

| Method & path | Purpose |
|---|---|
| `GET /internal/v1/cards?cardId=|customerId=|accountId=|processorCardRef=` | Lookup (exactly one criterion) |
| `GET /internal/v1/cards/{cardId}` | Staff card detail incl. holds |
| `POST /internal/v1/cards/{cardId}/holds` | Place hold `{ type, reasonCode, note, caseRef? }` |
| `POST /internal/v1/cards/{cardId}/holds/{type}/lift` | Lift hold `{ note, caseRef? }` |
| `GET /internal/v1/cards/{cardId}/transactions` | Transactions (with processor refs) |
| `GET /internal/v1/cards/{cardId}/audit-events` | Audit trail query |
| `GET /internal/v1/cards/{cardId}/audit-events/export` | JSON Lines export (compliance) |

Processor: `POST /webhooks/card-processor` (signature-authenticated; not exposed via the customer API gateway).

Error body (all endpoints): `{ "error": { "code": "CARD_NOT_FOUND", "message": "...", "details": [ { "field": "limits.DAILY", "code": "LIMIT_OUT_OF_RANGE" } ], "correlationId": "..." } }`. HTTP status per the specs: 400 malformed/missing header, 401 authn/step-up, 403 authz, 404 not found/not owned, 409 state conflict, 412 stale ETag, 422 validation/business rule, 429 rate limit, 5xx server/dependency.

### Configuration
`cards.maxActivePerCustomer` (5), `cards.supportedCurrencies`, `cards.limitTimezone` (IANA), `cards.productCeilings[currency][type]`, `cards.productDefaults[currency][type]`, `cards.maxPendingDuration` (24h), `cards.reveal.rateLimitPerHour` (10), `cards.reveal.stepUpMaxAge` (5m), `processor.timeout` (5s), `processor.syncAlertAfter` (5m), `audit.retentionYears` (10).

## Risks / Trade-offs

- [Processor cannot express our limit windows exactly (timezone, reversal/refund semantics)] → Confirm with processor before build (Open Question 1); if unsupported, adapt spec to processor semantics or move to real-time authorization decisioning in a follow-up change.
- [Window between local freeze and processor block during outage] → Inline delivery attempt, aggressive retry, alert after 5 min; `processorSync: PENDING` shown truthfully to user and staff.
- [Audit hash chain proves tampering but does not prevent a DB superuser rewriting the whole chain] → Daily export of chain heads to a separate write-once store (follow-up); restrict superuser access operationally.
- [Staff misuse of read access] → Every staff read is audited; no free-text search; self-access forbidden.
- [Webhook flood or processor replay] → Signature + timestamp window, dedupe by event id, async processing queue.
- [Compliance hold invisibility could confuse customers] → Cardholder sees `frozenBy: BANK`; support scripts direct them; this intentionally avoids tipping-off.
- [Idempotency key storage growth] → TTL cleanup after 24h (keys only; never audit data).

## Migration Plan

New capability, no data migration. Rollout: (1) deploy schema and service dark; (2) processor sandbox end-to-end tests incl. webhook replay and outage simulation; (3) security/PCI scope review and compliance sign-off of permission matrix and audit format; (4) enable internal API for staff; (5) enable cardholder features behind a feature flag for employees, then gradual percentage rollout. Rollback: disable the feature flag (stops new cards and cardholder mutations); existing cards remain at the processor and remain manageable via the internal API; no data is deleted.

## Open Questions

1. Does the selected processor support per-transaction/daily/monthly controls with a configurable timezone and our reversal/refund semantics? (Blocks D4 final shape.)
2. Which processor and which secure-display mechanism (iframe vs native SDK) will mobile use?
3. Should staff (e.g. fraud analysts) be able to close a card on the customer's behalf? Currently not allowed; fraud freezes and the customer closes/reissues.
4. Is four-eyes approval required for lifting `FRAUD`/`COMPLIANCE` holds?
5. What happens to cards when the linked account is closed or the customer is offboarded? Proposed: account closure triggers automatic card closure with reason `ACCOUNT_CLOSED` (follow-up change).
6. Joint accounts: can each holder issue their own card on the account? Current rule delegates to the accounts service's "may issue cards" check; card owner is always a single customer.
7. Do fraud analysts need lookup by full PAN (from network fraud alerts)? That would require a processor-side PAN→reference lookup so the PAN never enters our system.
8. Confirm audit retention period (default 10 years) with compliance/legal for each operating jurisdiction.
