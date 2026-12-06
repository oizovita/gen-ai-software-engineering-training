# Virtual Card Lifecycle — Specification

| | |
|---|---|
| Status | Draft for review |
| Date | 2026-12-06 |
| Source | `BRIEF.md` (product brief, the only input) |
| Audience | Engineering team and AI coding agents implementing the feature |

This document specifies **what** to build and the rules it must obey, precisely enough to implement
without guessing. It does not contain implementation code. Where the brief was silent, a decision was
made and is recorded in §2 (Assumptions) so that it can be challenged explicitly.

Normative keywords **MUST**, **MUST NOT**, **SHOULD**, **MAY** are used as in RFC 2119.

---

## 1. Intent, goals, non-goals

### 1.1 Why

Cardholders of the digital bank should manage virtual payment cards themselves, without contacting
support. Internal staff need a view over the same cards to help customers, react to fraud and prove to
regulators what happened to every card. The bank is regulated: every state change must be auditable,
sensitive card data must have clear boundaries, access must follow least privilege, and money must be
exact.

### 1.2 Goals

Cardholders (mobile and web app) can:

- **G1** create a virtual card linked to one of their own accounts;
- **G2** see the card's full details (number, expiry, CVV) so they can use it online;
- **G3** freeze and unfreeze a card;
- **G4** set, change and remove spending limits on a card;
- **G5** view the card's transactions;
- **G6** close (terminate) a card permanently.

Staff (operations and compliance console) can:

- **G7** look up a card and see its current state and history;
- **G8** see the complete audit trail: who changed what, when, why, and through which channel;
- **G9** freeze a card on the customer's behalf (e.g. suspected fraud), and lift that freeze.

### 1.3 Non-goals (out of scope, from the brief)

Physical cards; PIN management; disputes and chargebacks; building the card processor; anything about
how accounts themselves are opened, funded or closed.

Additionally out of scope for this version (decided here, see §2):

- staff creating, closing, or changing limits of cards on a customer's behalf;
- merchant-category or country controls (only amount limits are in scope);
- multiple cardholders per card, or cards for accounts the cardholder does not own;
- Apple Pay / Google Pay provisioning;
- card renewal/re-issue on expiry (a card simply expires, see §5.6).

### 1.4 Anti-goals (would be a failure even if it "works")

- Any of our own systems (databases, logs, analytics, backups, crash reports) holding a full card number
  (PAN) or CVV.
- A state change (by anyone, including automated jobs) that leaves no audit record, or an audit record
  that can be edited or deleted.
- A staff member able to do more than their role needs, or able to act without a recorded reason.
- A cardholder able to undo a freeze placed by the fraud team.
- Our system showing a card as frozen/closed/limited while the processor would still approve payments
  on it, without anyone being alerted.
- Any monetary value represented, computed or transported as a binary floating-point number.

---

## 2. Assumptions and decisions

Each item was decided by the spec author because the brief was silent. Changing any of them changes
the design in the section referenced.

| # | Assumption / decision | Affects |
|---|---|---|
| A1 | **Card details are shown via the processor's secure display.** The app shows the PAN, expiry and CVV using the processor's hosted secure display component (iframe / native SDK). Our backend only requests a short-lived, single-card display token from the processor and passes it to the client. Our backend never receives, stores, logs or forwards PAN/CVV. This keeps our platform out of PCI-DSS cardholder-data scope except for the integration itself. Chosen over (B) proxying PAN through our backend (full PCI-DSS scope) and (C) wallet-only, no reveal (card unusable on many websites). | §8, §9 |
| A2 | **The processor enforces spend at authorization time.** Freeze, close and limits are pushed to the processor's native card status and spend-control features; the processor approves/declines authorizations. We do not run a real-time authorization decisioning service in this version. Our system is the system of record for the *intended* state; the processor holds the *enforced* state; reconciliation detects drift. | §6, §10 |
| A3 | The processor offers, for each card: create (async OK) **with initial spend controls, or created in suspended state**, suspend/resume, terminate, per-transaction / daily / monthly amount spend controls, secure-display tokens, and signed webhooks for card status and transaction events. The specific vendor is not chosen here; integration goes through an internal port (§10.1). If the chosen processor lacks a capability, that is a blocker to raise, not something to work around silently. | §10 |
| A4 | A card is linked to exactly one account, owned solely by the cardholder. Card currency = account currency, fixed at creation. Joint/business accounts are out of scope. | §4, §5 |
| A5 | A cardholder MAY hold at most **5 non-closed** virtual cards in total (configurable). | §5.1 |
| A6 | Limit windows (daily/monthly) are computed by the processor in one bank-wide timezone, `CARD_LIMIT_TIMEZONE` (IANA name). It has no default: the service MUST refuse to start without it, and it MUST match the processor's configuration. | §6.3 |
| A7 | Staff can only freeze/unfreeze (their own hold type) and read. Creating, closing and changing limits are cardholder-only in v1. A compromised card is handled as: fraud freezes → customer closes it and creates a new one. | §7 |
| A8 | Audit records are retained for **10 years** after card closure (configurable, never below the regulatory minimum the compliance team confirms). Card and transaction records are retained for the same period. | §8.4 |
| A9 | Cardholder identity, sessions and step-up authentication (biometric / OTP re-auth) already exist in the app platform; staff identity is provided by the corporate IdP (SSO + MFA) with group-based roles. | §7, §9 |
| A10 | An existing Account service exposes account ownership, status, and currency, and emits events when an account is blocked, unblocked or closed. | §5.7 |
| A11 | An existing Notification service delivers push/email to cardholders. | §11 |

> Note on A6: the product owner sets the value to the bank's operating timezone before launch.

---

## 3. Actors and roles

| Actor | Authenticated by | Description |
|---|---|---|
| `CARDHOLDER` | App session (A9) | Owner of the account/card. Acts only on own cards. |
| `SUPPORT_AGENT` | Staff SSO + MFA | Helps cardholders; acts on their behalf. |
| `FRAUD_ANALYST` | Staff SSO + MFA | Reacts to suspicious activity. |
| `COMPLIANCE_OFFICER` | Staff SSO + MFA | Reviews activity and audit trail. Read-only. |
| `SYSTEM` | Service identity | Internal automated actors (account-event handler, reconciliation, expiry job). |
| `PROCESSOR` | Webhook signature | The external card issuing processor. |

A staff user MAY hold several roles; permissions are the union. Role membership comes from IdP groups;
the mapping is configuration.

---

## 4. Domain model

All identifiers are opaque, server-generated (UUIDv7 or equivalent sortable). All timestamps are UTC,
ISO-8601 with millisecond precision. All money is a **Money** value.

### 4.1 Money

- Stored as an integer count of **minor units** (64-bit signed) plus an ISO 4217 currency code.
- Exposed in APIs as `{"amount": "<decimal string>", "currency": "EUR"}` where `amount` has exactly the
  currency's minor-unit digits (`"150.00"` for EUR, `"150"` for JPY). Inputs with more fractional
  digits, exponent notation, a leading `+`, or a JSON number type MUST be rejected with
  `VALIDATION_ERROR`. This avoids float parsing in any client.
- No arithmetic on Money uses floating point anywhere, including in clients, analytics exports and
  tests. Conversions between currencies are never done by us (the processor provides both the
  original and the billing amount, §4.5).

### 4.2 Card

| Field | Type | Notes |
|---|---|---|
| `id` | id | Our identifier. Safe to show to staff and in logs. |
| `cardholder_id` | id | Owner (customer). |
| `account_id` | id | Linked account (A4). Immutable. |
| `currency` | ISO 4217 | = account currency at creation. Immutable. |
| `processor_card_ref` | string | Processor's token for the card. **Internal only**: never returned to cardholder APIs; shown to staff only to Compliance and Fraud (for processor correspondence). Never a PAN. |
| `last4` | string(4) | Last four PAN digits, from processor. |
| `expiry_month`, `expiry_year` | int | From processor. Stored alone, without PAN — not cardholder data under PCI-DSS. |
| `nickname` | string ≤ 30, optional | Cardholder-chosen label. Unicode letters, digits, spaces, `-_.'`; trimmed; no control characters. |
| `status` | enum | See §5. `PENDING`, `ACTIVE`, `FROZEN`, `CLOSED`, `FAILED`. Derived for `ACTIVE`/`FROZEN` from holds (§5.3). |
| `holds` | set of Hold | Active freeze holds (§5.3). |
| `limits` | Limits | §6. |
| `processor_sync` | enum | `IN_SYNC`, `PENDING`, `FAILED` — whether the processor has confirmed our last intended state (§10.3). |
| `closed_reason` | enum, nullable | `CARDHOLDER_REQUEST`, `ACCOUNT_CLOSED`, `EXPIRED`, `PROCESSOR_TERMINATED`. |
| `created_at`, `activated_at`, `closed_at`, `failed_at` | timestamp | |
| `version` | int | Optimistic concurrency token; increments on every change. |

### 4.3 Hold

| Field | Notes |
|---|---|
| `type` | `CARDHOLDER`, `SUPPORT`, `FRAUD`, `ACCOUNT` |
| `placed_by` | actor reference (actor type + id) |
| `reason_code` | required for non-cardholder holds (§7.3) |
| `note` | free text ≤ 1000 chars, required for staff holds |
| `placed_at` | timestamp |

At most one hold of each type exists on a card at a time.

### 4.4 Limits

Three optional limits, each a Money in the card currency or `null` (= no card-level limit; the product
ceiling still applies, §6.2):

- `per_transaction`
- `daily`
- `monthly`

### 4.5 CardTransaction

Mirrored from processor events (§10.4). Read-only for everyone.

| Field | Notes |
|---|---|
| `id` | ours |
| `card_id` | |
| `processor_txn_ref` | processor's id for the transaction (groups its auth/clearing/reversal events) |
| `type` | `PURCHASE`, `REFUND`, `ATM_WITHDRAWAL` (if processor reports it), `OTHER` |
| `status` | `PENDING` (authorized), `SETTLED`, `REVERSED`, `DECLINED` |
| `decline_reason` | enum mapped from processor: `CARD_FROZEN`, `CARD_CLOSED`, `LIMIT_EXCEEDED`, `INSUFFICIENT_FUNDS`, `SUSPECTED_FRAUD`, `EXPIRED`, `OTHER` |
| `merchant_name`, `merchant_city`, `merchant_country`, `mcc` | as provided |
| `original_amount` | Money in merchant currency |
| `billing_amount` | Money in card currency (what affects the account) |
| `authorized_at`, `settled_at`, `updated_at` | |

Transaction state transitions: `PENDING → SETTLED | REVERSED`; `SETTLED` is terminal except that a
refund is a **separate** transaction. `DECLINED` is terminal. A settled amount MAY differ from the
authorized amount; `billing_amount` reflects the latest known value and the history of events is kept
(§10.4).

### 4.6 AuditEvent

See §8.

---

## 5. Card lifecycle

### 5.1 Creation

Preconditions (all MUST hold, checked in this order, first failure returned):

1. Caller is a `CARDHOLDER` and owns `account_id` → else `NOT_FOUND` (do not reveal existence).
2. Account status is open and not blocked → else `ACCOUNT_NOT_ELIGIBLE`.
3. Cardholder has fewer than 5 non-closed cards (statuses `PENDING`, `ACTIVE`, `FROZEN`) → else
   `CARD_LIMIT_REACHED`.
4. Optional initial `limits` and `nickname` are valid (§6.2, §4.2) → else `VALIDATION_ERROR`.

Flow:

1. Persist card with `status = PENDING`, write audit `CARD_CREATE_REQUESTED`, enqueue processor
   create (outbox, §10.2) — all in one DB transaction.
2. Return `202 Accepted` with the card (`PENDING`).
3. `createCard` carries the initial effective spend controls (§10.1). If the vendor cannot accept
   controls at creation, the card MUST be created suspended and resumed only after `setSpendControls`
   is confirmed. A card is never usable at the processor without controls.
4. Processor confirms (sync response or webhook) with `processor_card_ref`, `last4`, expiry, and the
   controls are confirmed. In the same DB transaction we re-read the account status: if the account is
   now blocked or closed, apply §5.7 (place `ACCOUNT` hold → card becomes `FROZEN` and is suspended at
   the processor; or close it). Otherwise the card becomes `ACTIVE`. Audit `CARD_ACTIVATED`,
   cardholder notified.
5. If the processor rejects, or does not confirm within **10 minutes** after retries (§10.2), status
   becomes `FAILED` (terminal, `failed_at` set), audit `CARD_CREATE_FAILED`, cardholder notified.
   We also send `terminateCard` (by our card id as external ref) in case the processor did create it.
   A processor confirmation arriving for a `FAILED` card is never applied: the system terminates the
   card at the processor and audits `LATE_CONFIRMATION_TERMINATED`. `FAILED` cards do
   not count toward the 5-card limit and are hidden from the default card list (visible with
   `include=failed`).

Creation MUST be idempotent on the `Idempotency-Key` header (§9.1): repeating the request returns the
same card, never a second one.

### 5.2 States and transitions

```
                 processor confirms
   PENDING ───────────────────────────▶ ACTIVE ◀──────────┐
      │                                   │  any hold      │ last hold
      │ processor rejects / timeout       │  placed        │ removed
      ▼                                   ▼                │
   FAILED                               FROZEN ────────────┘
   (terminal)                             │
                       close (from ACTIVE or FROZEN)
                                          ▼
                                       CLOSED (terminal)
```

| From | To | Trigger | Allowed actors |
|---|---|---|---|
| PENDING | ACTIVE | processor confirms creation | PROCESSOR / SYSTEM |
| PENDING | FAILED | processor rejects or timeout | SYSTEM |
| ACTIVE | FROZEN | first hold placed | see §5.3 |
| FROZEN | FROZEN | another hold placed/removed while ≥1 remains | see §5.3 |
| FROZEN | ACTIVE | last hold removed | see §5.3 |
| ACTIVE, FROZEN | CLOSED | close | CARDHOLDER (own card), SYSTEM (account closed, expiry), PROCESSOR (terminal processor event, §10.4) |
| PENDING | FAILED | terminal processor event before activation | PROCESSOR |

Any other transition MUST be rejected with `INVALID_STATE` and audited as a denied attempt.
`PENDING` cards cannot be frozen, limited or closed (return `INVALID_STATE`); limits given at creation
are applied on activation.

### 5.3 Freeze holds

A card is `FROZEN` if and only if it has at least one hold. This lets independent parties freeze a
card without being able to undo each other's freezes.

| Hold type | Placed by | Removed by |
|---|---|---|
| `CARDHOLDER` | cardholder | cardholder; also `SUPPORT_AGENT` (on customer's request, with reason) |
| `SUPPORT` | `SUPPORT_AGENT`, `FRAUD_ANALYST` | `SUPPORT_AGENT`, `FRAUD_ANALYST` |
| `FRAUD` | `FRAUD_ANALYST` | `FRAUD_ANALYST` only |
| `ACCOUNT` | `SYSTEM` (account blocked, §5.7) | `SYSTEM` only (account unblocked) |

Rules:

- Placing a hold that already exists is a no-op returning `200` with the current card (idempotent);
  it is audited only if the reason/note differs (`HOLD_UPDATED`).
- Removing a hold that does not exist returns `200` with the current card (idempotent, no audit
  event).
- When a cardholder views a card frozen by a non-cardholder hold, the API returns
  `frozen_by: "BANK"` and `can_unfreeze: false`; it MUST NOT expose the hold type, reason or note
  (tipping-off risk on fraud).
- A cardholder "unfreeze" removes only the `CARDHOLDER` hold; if other holds remain, the response
  is `200` with `status: FROZEN, can_unfreeze: false`.

### 5.4 Closing

- Irreversible. The app MUST require explicit confirmation; the API requires body
  `{"confirm": true}` (missing → `VALIDATION_ERROR`).
- Allowed from `ACTIVE` or `FROZEN` (a frozen card, including fraud-frozen, MAY be closed by the
  cardholder — closing only reduces risk).
- Closing a card already `CLOSED` returns `200` (idempotent).
- After closure: no new authorizations are approved (processor terminates the card); already-pending
  authorizations may still settle and refunds may still arrive — these are ingested and shown
  normally. Holds, limits, nickname are frozen as historical data. The card stays visible in the
  cardholder's list under "closed cards" and in the staff console.

### 5.5 Nickname

Cardholder MAY set or clear the nickname on non-closed, non-failed cards. Audited (`NICKNAME_CHANGED`).

### 5.6 Expiry

A daily `SYSTEM` job closes cards whose expiry month has passed (`closed_reason = EXPIRED`), after
confirming terminal status with the processor, notifying the cardholder 30 days and 7 days before
expiry. No auto-renewal in v1.

### 5.7 Account-driven changes

Driven by Account service events (A10), handled idempotently by event id:

| Account event | Effect on each non-closed card of the account |
|---|---|
| blocked | place `ACCOUNT` hold |
| unblocked | remove `ACCOUNT` hold |
| closed | close card with `closed_reason = ACCOUNT_CLOSED` |

`PENDING` cards on a closed account become `FAILED` (cancel at processor if already created there).

---

## 6. Spending limits

### 6.1 Semantics

- `per_transaction`: an authorization whose billing amount exceeds it is declined.
- `daily` / `monthly`: an authorization is declined if (sum of approved, non-reversed purchase and
  ATM billing amounts in the current window) + this amount exceeds the limit.
- Refunds do not increase the remaining allowance (simplest, matches common processor behaviour;
  if the chosen processor nets refunds, document the difference — see §13).
- Enforcement is by the processor (A2). Our system validates, stores, pushes, and displays.

### 6.2 Validation

- Currency MUST equal card currency → else `VALIDATION_ERROR`.
- Each set limit MUST be ≥ the currency's smallest unit (> 0) and ≤ the **product ceiling** for that
  limit type and currency (configuration, e.g. `per_transaction ≤ 10,000.00 EUR`,
  `daily ≤ 20,000.00 EUR`, `monthly ≤ 50,000.00 EUR`; real values set by product/risk).
  A `null` limit means "product ceiling applies"; the ceiling is always pushed to the processor so the
  card is never truly unlimited.
- Ordering: when both are set, `per_transaction ≤ daily ≤ monthly` → else `LIMIT_ORDER_INVALID`.
- Updates are full replacement of the three values (`PUT`), guarded by `If-Match` version.
- Lowering a limit below what has already been spent in the current window is allowed; further
  spending in that window is declined.

### 6.3 Windows

Daily window: 00:00:00 to 23:59:59.999 in `CARD_LIMIT_TIMEZONE`. Monthly window: from the 1st
00:00 to month end in the same timezone. Configuration MUST match the processor's configuration;
a startup check SHOULD compare them where the processor exposes it.

### 6.4 Effective time and failure behaviour

- A limit **decrease** or set (risk-reducing) is stored immediately, shown as pending
  (`processor_sync = PENDING`) until the processor confirms, and retried until applied (§10.3).
- A limit **increase** or removal (risk-increasing) is applied **fail-closed**: we call the processor
  synchronously; only on success do we persist the new limits. If the processor call fails, return
  `503 PROCESSOR_UNAVAILABLE` and leave the old limits in place.
- A mixed change (some up, some down) is treated as risk-increasing.

### 6.5 Displayed usage

The card detail shows, per window, `spent` (sum of our mirrored `PENDING` + `SETTLED` purchase and
ATM billing amounts in the window; reversed and declined excluded; refunds not subtracted, matching
§6.1) and `remaining = effective limit - spent` (floored at 0), where the effective limit is the
cardholder's limit or, if `null`, the product ceiling. It is
labelled as an estimate in the UI; the processor's decision is authoritative.

---

## 7. Staff console and permissions

### 7.1 Permission matrix

✓ = allowed; — = denied. "Own" = cardholder's own cards only.

| Capability | Cardholder | Support | Fraud | Compliance |
|---|---|---|---|---|
| List / view card (masked: last4, expiry, status, limits) | own | ✓ | ✓ | ✓ |
| Reveal full card details (PAN/CVV) | own (step-up) | — | — | — |
| See `processor_card_ref` | — | — | ✓ | ✓ |
| See hold types, reasons, notes | — (sees "BANK") | ✓ | ✓ | ✓ |
| Create card | ✓ | — | — | — |
| Place / remove `CARDHOLDER` hold | own | remove only | — | — |
| Place / remove `SUPPORT` hold | — | ✓ | ✓ | — |
| Place / remove `FRAUD` hold | — | — | ✓ | — |
| Set / change limits | own | — | — | — |
| Set nickname | own | — | — | — |
| Close card | own | — | — | — |
| View transactions | own | ✓ | ✓ | ✓ |
| View audit trail for a card | — | ✓ (actions only, see §7.4) | ✓ | ✓ |
| Search audit across cards / by staff actor | — | — | — | ✓ |
| Export audit (CSV/JSON) | — | — | — | ✓ |

Every authorization decision is server-side. The UI hiding a button is not access control.

### 7.2 Lookup

Staff can find cards by: card `id`; customer id (lists their cards); customer id + `last4`;
`processor_card_ref` (Fraud/Compliance only). Lookup by PAN is not supported (we never hold it).
Search results show masked data only.

### 7.3 Reason codes for staff actions

Every staff write MUST include `reason_code` and a `note` (1–1000 chars). Missing → `VALIDATION_ERROR`.

- `SUPPORT` hold reasons: `CUSTOMER_REQUEST`, `LOST_DEVICE`, `CUSTOMER_UNREACHABLE`, `OTHER`.
- `FRAUD` hold reasons: `SUSPECTED_FRAUD`, `CONFIRMED_FRAUD`, `COMPROMISED_CARD`, `INVESTIGATION`,
  `OTHER`.
- Hold removal reasons: `RESOLVED`, `CUSTOMER_VERIFIED`, `FALSE_POSITIVE`, `PLACED_IN_ERROR`, `OTHER`.

Support acting on a customer's request (e.g. removing a `CARDHOLDER` hold) MUST record that the
customer was verified (`reason_code = CUSTOMER_VERIFIED`).

### 7.4 Staff reads are audited

Viewing a card detail, its transactions, or its audit trail by any staff user writes a
`STAFF_VIEWED_*` audit event (actor, card, what was viewed). Support agents see the card's audit trail
except other staff's read events; Fraud and Compliance see everything.

---

## 8. Audit trail and sensitive data

### 8.1 What is audited

An AuditEvent is written for:

- every state change to a Card (creation request, activation, failure, hold placed/updated/removed,
  limits changed, nickname changed, closure, sync failures/drift detected and resolved);
- every denied attempt (authorization failure, invalid state) on a write endpoint;
- every reveal of card details (`CARD_DETAILS_REVEAL_REQUESTED`) — success or denial;
- every staff read of card data (§7.4);
- every audit export.

Transaction ingestion is **not** an audit event per transaction (transactions have their own immutable
event history, §10.4), but ingestion failures are logged and alerted.

### 8.2 AuditEvent fields

| Field | Notes |
|---|---|
| `id` | sortable id |
| `occurred_at` | server UTC timestamp, ms |
| `actor_type` | `CARDHOLDER`, `STAFF`, `SYSTEM`, `PROCESSOR` |
| `actor_id` | cardholder id / staff user id / service name |
| `actor_roles` | staff roles at the time of action |
| `on_behalf_of` | cardholder id when a staff member acts for a customer |
| `action` | e.g. `HOLD_PLACED`, `LIMITS_CHANGED` (catalogue maintained in code; each listed in §8.1) |
| `card_id`, `cardholder_id`, `account_id` | target |
| `outcome` | `SUCCESS`, `DENIED`, `FAILED` |
| `before`, `after` | JSON snapshots of changed fields only (never PAN/CVV — impossible by A1, but also explicitly filtered) |
| `reason_code`, `note` | for staff actions |
| `channel` | `IOS`, `ANDROID`, `WEB`, `STAFF_CONSOLE`, `INTERNAL`, `PROCESSOR_WEBHOOK` |
| `request_id`, `idempotency_key` | correlation |
| `source_ip`, `device_id`, `user_agent` | when available |
| `prev_hash`, `hash` | tamper evidence (§8.3) |

### 8.3 Integrity guarantees

- **Atomic:** the audit event is written in the same database transaction as the state change it
  describes. If the audit write fails, the change does not happen.
- **Append-only:** the application's database role has `INSERT` and `SELECT` only on the audit table;
  no `UPDATE`/`DELETE` (only the retention role may delete, §8.4). Schema migrations that touch the table require a separate privileged role.
- **Tamper-evident:** each event stores `hash = SHA-256(canonical_json(event without hash) || prev_hash)`,
  chained per card (`prev_hash` = hash of the card's previous event; genesis = 64 zeros). Staff reads
  that are not tied to a card chain into a global "staff activity" chain. A daily job verifies chains
  and alerts on mismatch.
- **Off-site copy:** events are streamed (via the outbox) to write-once (WORM) storage within
  15 minutes. The WORM copy is the regulatory record of last resort.
- Clocks: server-generated timestamps only; client timestamps, if sent, are stored separately and
  never used for ordering.

### 8.4 Retention

Per A8: a card's records (card row, transactions, raw processor events, its audit chain) are retained
10 years after `closed_at` (or `failed_at` for `FAILED` cards), then **deleted** — never anonymised in
place, because that would be an update and would break the hash chain. Rules:

- Purging is whole-chain only: all audit events of a card are deleted together, so no partial chain
  remains to fail verification. Chain verification only covers chains that exist.
- The retention job runs under its own DB role, the only role with `DELETE` on the audit table, and
  its queries are restricted to cards past retention.
- Before deleting, it appends a `RETENTION_PURGE` event to the global staff/system chain: card id,
  number of events purged, and the hash of the card chain's last event (proof of what existed).
- WORM storage is configured with a retention lock equal to the same period, so the off-site copy
  expires on the same schedule and cannot be deleted earlier.
- Staff read events in the global chain are retained 10 years from their own `occurred_at`, and
  purged in whole daily segments, with the same summary-event rule.

### 8.5 Data classification and boundaries

| Data | Class | Where it may exist |
|---|---|---|
| PAN, CVV | PCI cardholder / sensitive auth data | **Processor only**, and the processor's secure display in the client. Never in our backend, DB, logs, analytics, error trackers, screenshots (secure display MUST set `FLAG_SECURE` on Android / hide in iOS app switcher). |
| Display token | Secret, short-lived | Passed backend → client once; never logged; TTL as short as the processor allows (target ≤ 5 min), single-use. |
| `processor_card_ref` | Internal confidential | Backend, Fraud/Compliance console. Not in cardholder APIs or client logs. |
| `last4`, expiry, nickname, limits, status | Confidential customer data | Backend, apps, staff console. May appear in logs only as `card_id`, never with customer name. |
| Transactions | Confidential customer data | Backend, apps, staff console. |
| Audit events | Confidential, regulated | Audit store + WORM; visible per §7.1. |

Logging rules: structured logs reference `card_id` and `request_id`; a log scrubber MUST reject/mask
any 13–19 digit sequence passing a Luhn check as defense in depth; processor request/response bodies
MUST NOT be logged verbatim.

---

## 9. API

REST over HTTPS, JSON. Two separate API surfaces with separate authentication, deployed so that the
staff API is not reachable from the public internet (only via the corporate network / zero-trust
proxy).

### 9.1 Common conventions

- **Idempotency:** every `POST` and `PUT`/`DELETE` that changes state accepts an `Idempotency-Key`
  header (UUID). Required on `POST /cards`. Keys are scoped to the actor and kept 24 h; a replay with
  the same key and body returns the original response; same key with a different body returns
  `409 IDEMPOTENCY_KEY_REUSED`.
- **Concurrency:** card responses include `ETag: "<version>"`. `PUT .../limits` and `POST .../close`
  require `If-Match`; mismatch → `412 VERSION_CONFLICT`. Hold endpoints do not require it (they are
  commutative).
- **Pagination:** cursor-based: `?limit=` (1–100, default 20) and `?cursor=`; responses contain
  `next_cursor` (null at end). Order: newest first.
- **Errors:** `{"error": {"code": "<CODE>", "message": "<human text>", "request_id": "..."}}`.

| HTTP | Code | When |
|---|---|---|
| 400 | `VALIDATION_ERROR` | malformed input, bad money format, missing confirm/reason |
| 400 | `LIMIT_ORDER_INVALID` | §6.2 ordering |
| 401 | `UNAUTHENTICATED` | |
| 403 | `FORBIDDEN` | authenticated staff lacking permission |
| 403 | `STEP_UP_REQUIRED` | reveal without recent step-up |
| 404 | `NOT_FOUND` | not found **or** not owned by cardholder |
| 409 | `INVALID_STATE` | transition not allowed |
| 409 | `CARD_LIMIT_REACHED` | §5.1 |
| 409 | `IDEMPOTENCY_KEY_REUSED` | |
| 412 | `VERSION_CONFLICT` | |
| 422 | `ACCOUNT_NOT_ELIGIBLE` | §5.1 |
| 429 | `RATE_LIMITED` | |
| 503 | `PROCESSOR_UNAVAILABLE` | fail-closed operation could not reach processor |

### 9.2 Card representation (cardholder view)

```json
{
  "id": "crd_...",
  "account_id": "acc_...",
  "nickname": "Online shopping",
  "last4": "4821",
  "expiry": {"month": 11, "year": 2030},
  "currency": "EUR",
  "status": "FROZEN",
  "frozen_by": ["CARDHOLDER", "BANK"],
  "can_unfreeze": false,
  "limits": {
    "per_transaction": {"amount": "200.00", "currency": "EUR"},
    "daily": null,
    "monthly": {"amount": "1500.00", "currency": "EUR"}
  },
  "usage": {
    "daily":   {"spent": {"amount": "35.10", "currency": "EUR"}, "remaining": {"amount": "19964.90", "currency": "EUR"}, "limit_source": "PRODUCT_CEILING"},
    "monthly": {"spent": {"amount": "410.00", "currency": "EUR"}, "remaining": {"amount": "1090.00", "currency": "EUR"}, "limit_source": "CARDHOLDER"}
  },
  "processor_sync": "IN_SYNC",
  "closed_reason": null,
  "created_at": "2026-12-06T10:00:00.000Z",
  "closed_at": null,
  "version": 7
}
```

`frozen_by` is a list of `CARDHOLDER` and/or `BANK` (any non-cardholder hold). `remaining` is always
computed against the effective limit (the product ceiling when the limit is `null`), and each usage
entry also carries `limit_source: "CARDHOLDER" | "PRODUCT_CEILING"`. `can_unfreeze` is true only when the only hold is `CARDHOLDER`.

The staff view adds `cardholder_id`, full `holds` (type, placed_by, reason_code, note, placed_at),
and — for Fraud/Compliance — `processor_card_ref`.

### 9.3 Cardholder endpoints (`/v1/me/...`)

| Method & path | Purpose | Success |
|---|---|---|
| `GET /v1/me/cards?status=&include=failed` | list own cards | 200 list |
| `POST /v1/me/cards` body `{account_id, nickname?, limits?}` | create | 202 card (`PENDING`) |
| `GET /v1/me/cards/{id}` | detail | 200 card |
| `PATCH /v1/me/cards/{id}` body `{nickname}` | rename | 200 card |
| `POST /v1/me/cards/{id}/freeze` | place CARDHOLDER hold | 200 card |
| `POST /v1/me/cards/{id}/unfreeze` | remove CARDHOLDER hold | 200 card |
| `PUT /v1/me/cards/{id}/limits` body `{per_transaction, daily, monthly}` | replace limits | 200 card |
| `POST /v1/me/cards/{id}/close` body `{confirm: true}` | close | 200 card |
| `POST /v1/me/cards/{id}/reveal` | get secure display token | 200 `{display_token, expires_at, processor_sdk_config}` |
| `GET /v1/me/cards/{id}/transactions?from=&to=&status=` | list transactions | 200 page |
| `GET /v1/me/cards/{id}/transactions/{txn_id}` | transaction detail | 200 |

`reveal` rules: card must be `ACTIVE` or `FROZEN` (a cardholder may need to read details of a frozen
card, e.g. to update a merchant); requires a step-up authentication completed in the last **5 minutes**
(else `403 STEP_UP_REQUIRED`); rate-limited to **10 per card per 24 h** and **30 per cardholder per
24 h**; always audited.

### 9.4 Staff endpoints (`/v1/staff/...`)

| Method & path | Purpose | Roles |
|---|---|---|
| `GET /v1/staff/cards?customer_id=&last4=&card_id=&processor_card_ref=` | lookup | all staff (`processor_card_ref` filter: Fraud, Compliance) |
| `GET /v1/staff/cards/{id}` | detail | all staff |
| `GET /v1/staff/cards/{id}/transactions` | transactions | all staff |
| `GET /v1/staff/cards/{id}/audit-events?cursor=` | card audit trail | all staff (filtered per §7.4) |
| `PUT /v1/staff/cards/{id}/holds/{type}` body `{reason_code, note, notify_customer?}` | place hold of `type` | per §5.3 |
| `DELETE /v1/staff/cards/{id}/holds/{type}` body `{reason_code, note}` | remove hold | per §5.3 |
| `GET /v1/staff/audit-events?actor_id=&action=&from=&to=&card_id=` | audit search | Compliance |
| `POST /v1/staff/audit-exports` body `{filters, format: csv|json}` | async export, returns job id; result downloadable 24 h | Compliance |

Staff UI requirement: placing a `FRAUD` hold is a one-screen action (lookup → freeze with reason) so
an analyst can act within seconds.

### 9.5 Rate limits

Cardholder write endpoints: 30 requests/min per cardholder. Card creation: 10 per cardholder per
24 h (including failed). Staff endpoints: 300 requests/min per staff user. Exceeding → `429` with
`Retry-After`.

---

## 10. Processor integration

### 10.1 Port

All processor communication goes through one internal interface (adapter per vendor):

| Operation | Input | Output |
|---|---|---|
| `createCard` | our card id (as idempotency/external ref), account/program refs, currency, initial effective spend controls | `processor_card_ref`, `last4`, expiry, status — or async pending |
| `suspendCard` / `resumeCard` | `processor_card_ref` | ack |
| `terminateCard` | `processor_card_ref` | ack |
| `setSpendControls` | ref, effective per-transaction/daily/monthly (ceiling substituted for null) | ack |
| `createDisplayToken` | ref | token, expiry, SDK config |
| `getCard` | ref | status, controls (for reconciliation) |

Our card is "suspended at processor" iff it has ≥1 hold. Transport: mTLS or the vendor's strongest
auth; credentials in the secrets manager; timeouts 3 s connect / 5 s total for sync calls.

### 10.2 Reliability: outbox and retries

- Every intended processor change is recorded in an **outbox** table in the same DB transaction as the
  card change. A worker delivers it with exponential backoff (1 s → max 5 min) and the vendor's
  idempotency key = outbox entry id.
- The worker MUST NOT replay intermediate states. Each delivery reads the card's *current* intended
  state (suspended or not, terminated or not, effective controls) and sends it in full. Outbox entries
  are only "this card needs syncing" triggers, so order does not matter and retries are safe.
- **Per-card serialisation:** every processor call for a card (worker or synchronous) runs while
  holding a lock on that card's row (`SELECT … FOR UPDATE` or equivalent).
- **Synchronous fail-closed calls (§10.3):** lock the card, compute the new intended state, send it
  to the processor, then commit. If the processor call fails, roll back (`503`). If the processor
  succeeded but our commit fails, the handler immediately enqueues/sends a re-push of the stored
  (more restrictive) state, best effort; reconciliation (§10.5) is the backstop, because a processor
  that is looser than our stored state is treated as risk-reducing drift and re-pushed.

### 10.3 Safety direction

| Change | Direction | Behaviour if processor unreachable |
|---|---|---|
| freeze (hold placed), close, limit decrease/set | risk-reducing | Persist immediately, `processor_sync = PENDING`, retry until applied. Response `200` with `processor_sync: PENDING`; app shows "applying…". |
| unfreeze (last hold removed), limit increase/removal | risk-increasing | Fail-closed: call processor synchronously first; persist only on success; else `503 PROCESSOR_UNAVAILABLE`, nothing changes. |

If a risk-reducing change is still not applied after **15 minutes**, set `processor_sync = FAILED`,
page on-call (P1 for freeze/close), and audit `PROCESSOR_SYNC_FAILED`. Retries continue.

### 10.4 Webhooks (inbound)

- Endpoint authenticates every request by the vendor's signature (HMAC/asymmetric) and timestamp
  (reject if older than 5 min); unauthenticated requests are rejected and counted.
- Deduplicated by processor event id (stored 30 days). Respond `2xx` only after durable persistence.
- Events may arrive out of order: transactions are upserted by `processor_txn_ref` and each raw event
  is stored append-only in `card_transaction_events`; the derived transaction status follows
  precedence `DECLINED`/`REVERSED`/`SETTLED` over `PENDING` and the latest `occurred_at` for amounts.
- Unknown card refs → park in a dead-letter queue and alert.
- Card status events from the processor that contradict our intended state (e.g. processor says
  terminated, we say active) are **not** auto-applied, except terminal events (terminated/expired by
  processor) which close the card with actor `PROCESSOR` and `closed_reason = PROCESSOR_TERMINATED`
  (or move a `PENDING` card to `FAILED`); the cardholder is notified as for any closure. All
  contradictions raise drift alerts.

### 10.5 Reconciliation

Hourly job: for every non-closed card, and every `FAILED` card for 30 days after `failed_at`
(it must not exist, or be terminated, at the processor), changed in the last 25 h plus a rolling sample of 1/24 of all
cards (so every card is checked daily), compare `getCard` with our intended state. On drift, re-push
our state if risk-reducing; otherwise alert and audit `DRIFT_DETECTED`. A daily transaction
reconciliation compares settled totals per card with the processor's settlement report.

---

## 11. Notifications

Sent to the cardholder via the Notification service (A11), after commit (from the outbox):

| Event | Content |
|---|---|
| card activated / creation failed | card nickname/last4 |
| bank placed a hold (`SUPPORT`, `FRAUD`, `ACCOUNT`) | "Your card ••4821 has been frozen by the bank. Contact support." — no reason. Exception: a `FRAUD` hold placed with `notify_customer: false` (allowed only for reason codes `SUSPECTED_FRAUD` and `INVESTIGATION`; default `true`) sends nothing; the flag is recorded in the audit event. The card still shows as frozen by the bank in the app. |
| bank removed its hold | "Your card ••4821 can be used again" (if now ACTIVE) |
| card closed (any reason) | |
| limits changed | |
| card details revealed | security notice (so a hijacked session is noticed) |
| expiry upcoming (30 d, 7 d) | |

Cardholder-initiated freeze/unfreeze shows in-app confirmation only. Transaction notifications are out
of scope.

---

## 12. Non-functional requirements

- **Latency (p95, excluding processor time):** reads ≤ 300 ms; writes ≤ 500 ms. Freeze end-to-end
  including processor ack ≤ 3 s p95.
- **Availability:** cardholder and staff APIs 99.9 % monthly; freeze path must remain usable when the
  processor is down (§10.3).
- **Security:** least-privilege service identities (separate DB roles for API, workers, audit
  verifier, retention job); secrets in a secrets manager; TLS 1.2+; OWASP ASVS L2 for both APIs;
  staff session timeout 15 min idle.
- **Observability:** metrics for processor call latency/errors, outbox lag, `processor_sync != IN_SYNC`
  count, webhook dedupe/reject counts, audit-chain verification result; alerts per §10.3–10.5.
- **Testing:** all §14 scenarios automated; a contract test suite against the processor sandbox for
  every port operation and webhook type; a test asserting no Luhn-valid 13–19 digit numbers appear in
  logs during the full test run.

---

## 13. Left to the builder

The builder decides, without coming back to product:

- language, framework, database and queue technology (the DB MUST support transactions spanning the
  card, audit and outbox writes);
- internal module structure, table layout and indexes;
- the exact audit `action` catalogue names, as long as §8.1 is covered;
- staff console UI layout (subject to the one-screen fraud freeze in §9.4);
- the order of work. The processor vendor is not chosen yet, so the plan SHOULD start against a fake
  adapter implementing the §10.1 port. It needs an explicit gate: verify every A3 capability
  against the chosen vendor's sandbox before production work depends on it;
- the processor adapter, once the vendor is chosen — and documenting any semantic differences
  (e.g. refunds netted in limit windows, window timezone), which then MUST be reflected in §6.

---

## 14. Acceptance scenarios

Each is a required automated test (Given / When / Then).

**Creation**
1. Cardholder owns open EUR account with 0 cards → `POST /cards` → `202`, `PENDING`; after processor
   confirms → `ACTIVE`, `last4` set, audit `CARD_CREATE_REQUESTED` and `CARD_ACTIVATED`.
2. Same request repeated with same `Idempotency-Key` → same card id, only one processor create.
3. Account owned by another customer → `404 NOT_FOUND`, audit `DENIED`.
4. 5 non-closed cards exist → `409 CARD_LIMIT_REACHED`; with 4 non-closed + 3 closed + 2 failed →
   success.
5. Processor rejects → card `FAILED`, cardholder notified, not counted in the limit.

**Freeze / holds**
6. Active card; cardholder freezes → `FROZEN`, `can_unfreeze: true`; unfreezes → `ACTIVE`.
7. Fraud places `FRAUD` hold; cardholder calls unfreeze → `200`, still `FROZEN`, `frozen_by: ["BANK"]`,
   `can_unfreeze: false`; response contains no reason/note.
8. Cardholder and fraud holds both present; fraud removes its hold → still `FROZEN` (cardholder hold).
9. Support agent tries to remove `FRAUD` hold → `403 FORBIDDEN`, audit `DENIED`.
10. Staff freeze without `note` → `400 VALIDATION_ERROR`, nothing changed.
11. Processor down; cardholder freezes → `200`, `FROZEN`, `processor_sync: PENDING`; once processor
    recovers → `IN_SYNC`. Processor down; cardholder unfreezes → `503`, card stays `FROZEN`.

**Limits**
12. Set `per_transaction = 200.00 EUR`, `monthly = 1500.00 EUR` → stored, pushed; daily null → ceiling
    pushed to processor.
13. `per_transaction = 500.00`, `daily = 300.00` → `400 LIMIT_ORDER_INVALID`.
14. `"amount": 10.5` (JSON number) or `"10.555"` → `400 VALIDATION_ERROR`.
15. Limit in USD on EUR card → `400 VALIDATION_ERROR`.
16. Stale `If-Match` → `412 VERSION_CONFLICT`.
17. Processor down; raise limit → `503`, old limits unchanged; lower limit → `200`, `PENDING`.

**Closing**
18. Close without `confirm` → `400`; with confirm → `CLOSED`, processor terminated, audit, notification.
19. Close a fraud-frozen card → `CLOSED`.
20. Any write on a `CLOSED` card except repeat close → `409 INVALID_STATE`.
21. Settlement webhook for an authorization made before closure → transaction becomes `SETTLED` and is
    visible.

**Transactions**
22. Auth webhook then clearing webhook → one transaction `PENDING` then `SETTLED`; clearing arriving
    before auth → same final result.
23. Duplicate webhook event id → ingested once.
24. Invalid webhook signature → rejected `401`, nothing stored.

**Reveal**
25. Without recent step-up → `403 STEP_UP_REQUIRED`; with → token returned, audit and notification;
    11th reveal on a card in 24 h → `429`.
26. No backend log line, DB row, or audit record contains the PAN (asserted with processor sandbox PAN).

**Staff & audit**
27. Compliance views card detail → `STAFF_VIEWED_CARD` event exists with staff id.
28. Support views card audit trail → sees state changes, not other staff's view events.
29. Application DB role attempting `UPDATE`/`DELETE` on audit table → permission denied.
30. Altering any stored audit event → daily chain verification reports mismatch and alerts.
31. Account blocked event → `ACCOUNT` hold on all its cards; cardholder cannot unfreeze; unblocked →
    hold removed. Account closed → cards `CLOSED` with `ACCOUNT_CLOSED`.

**Edge cases from review**
32. `createCard` sent to the processor always includes spend controls (ceilings when none chosen).
33. Account blocked while card `PENDING`; processor then confirms → card becomes `FROZEN` with an
    `ACCOUNT` hold, never `ACTIVE`.
34. Card timed out to `FAILED`; processor confirmation arrives later → card stays `FAILED`,
    `terminateCard` sent, audit `LATE_CONFIRMATION_TERMINATED`.
35. Processor sends a terminated event for an `ACTIVE` card → `CLOSED`, `PROCESSOR_TERMINATED`,
    cardholder notified.
36. Fraud hold with `notify_customer: false` and reason `INVESTIGATION` → no notification, audit records
    the flag; same flag with reason `CONFIRMED_FRAUD` → `400 VALIDATION_ERROR`.
37. Unfreeze: processor accepts, DB commit fails → stored (frozen) state re-pushed; processor ends
    suspended.

---

## 15. Decision log (spec author's calls)

Settled by the spec author after an independent builder review; challenge any of them before
planning.

| # | Decision | Section |
|---|---|---|
| D1 | Card details shown only through processor secure display (A1). | §2, §8.5 |
| D2 | Spend controls travel with `createCard` (or the card is created suspended); a card is never live without controls. | §5.1, §10.1 |
| D3 | Account status is re-checked at activation; a blocked/closed account wins over activation. | §5.1 |
| D4 | Late processor confirmation for a `FAILED` card → auto-terminate at processor; `FAILED` cards reconciled for 30 days. | §5.1, §10.5 |
| D5 | Processor-terminated cards close with `PROCESSOR_TERMINATED`. | §4.2, §5.2, §10.4 |
| D6 | Retention purges whole audit chains by deletion (no anonymisation); WORM lock = retention period. | §8.4 |
| D7 | Processor sync always sends the full current intended state; per-card row lock serialises calls. | §10.2 |
| D8 | Displayed usage includes ATM, computed against the effective limit (ceiling when unset). | §6.5, §9.2 |
| D9 | Fraud analysts may freeze silently (`notify_customer: false`) for suspected fraud / investigation. | §9.4, §11 |
| D10 | Staff cannot create, close or change limits in v1 (A7). | §7.1 |
