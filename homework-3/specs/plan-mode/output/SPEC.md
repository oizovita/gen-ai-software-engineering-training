# Specification: Virtual Card Lifecycle

| | |
|---|---|
| **Status** | Draft v1.0 — ready for implementation planning |
| **Source** | `BRIEF.md` (Feature brief: Virtual Card Lifecycle) |
| **Audience** | Engineering team and AI coding agents implementing the feature; product, compliance, security and fraud reviewers |
| **Normative language** | **MUST**, **MUST NOT**, **SHOULD**, **MAY** are used as in RFC 2119. Anything not marked SHOULD/MAY is mandatory. |

This document is stack-agnostic. It defines behaviour, data, contracts and rules; it does not prescribe
languages, frameworks, databases or code. Where the brief leaves a gap, a decision is made here and recorded
in §14 (Decisions & assumptions). Questions only the business can answer are in §15 (Open questions); each
has an interim default that **applies until it is answered**, so nothing in this spec is left to guess.

---

## Table of contents

1. Overview, goals, non-goals
2. Glossary
3. Actors, roles and permission matrix
4. Domain model
5. Card lifecycle state machine
6. Functional requirements
7. Authorization (transaction) decisioning
8. Card processor integration
9. API contract
10. Audit and compliance
11. Security and privacy
12. Non-functional requirements
13. Configuration parameters
14. Decisions & assumptions
15. Open questions
16. Traceability matrix (brief → spec)

---

## 1. Overview, goals, non-goals

### 1.1 Overview

Cardholders of the bank manage **virtual payment cards** in the mobile and web apps: create a card linked to
one of their accounts, freeze/unfreeze it, set spending limits, view its transactions and close it. Internal
staff (support, fraud, compliance) get an operations view of the same cards: look-up, full history ("who
changed what and when") and freezing on the customer's behalf.

Card numbers are issued and stored by an external **card issuing processor** ("the Processor"). The bank's
new component, the **Card Service**, owns the card lifecycle, limits, the authorization decision, the audit
trail and the APIs. It never holds full card numbers.

### 1.2 Context diagram (logical)

```
 Mobile/Web app ──(Cardholder API)──┐                    ┌──> Core Banking (accounts, balances, reservations)
                                     ├──> Card Service ───┼──> Notification Service (push / in-app)
 Ops Console ─────(Ops API)─────────┘     │   ▲          └──> Audit Store (append-only, WORM)
                                          │   │
                         commands (REST)  │   │ webhooks: authorization requests, transaction & card events
                                          ▼   │
                                   Card Issuing Processor  <── card networks / merchants
 Mobile/Web app ── processor reveal SDK/iframe ──> Processor   (PAN/CVV shown to cardholder only, never via bank)
```

### 1.3 Goals

- G1. Cardholders self-serve the full virtual card lifecycle (create, freeze/unfreeze, limits, transactions, close).
- G2. Staff can look up any card, see its complete history and freeze it on the customer's behalf.
- G3. Every state change is auditable with a complete, tamper-evident trail.
- G4. Sensitive card data (PAN, CVV) never enters bank systems; access follows least privilege.
- G5. All money amounts and limits are exact (integer minor units; no floating point anywhere).
- G6. The bank's view of a card and the Processor's view are kept consistent, and the bank's view wins.

### 1.4 Non-goals (out of scope)

From the brief: physical cards; card PIN management; disputes/chargebacks; building the card processor.

Additionally out of scope for this version (see §14):

- Card renewal/reissue on expiry (an expired card is closed; the cardholder creates a new one).
- Wallet tokenization (Apple Pay / Google Pay provisioning).
- Merchant-category or country spending controls; ATM/cash withdrawal controls (virtual cards are card-not-present only).
- 3-D Secure challenge flows (handled by the Processor with its default configuration; see Q-08).
- Multi-currency cards (card currency always equals account currency).
- Editing a card after creation other than holds, limits and closure (e.g., renaming).
- Customer onboarding/KYC and account management (owned by existing systems).

---

## 2. Glossary

| Term | Definition |
|---|---|
| **Card Service** | The bank component specified here. System of record for card lifecycle state, holds, limits, card transactions and the card audit trail. |
| **Processor** | External card issuing processor. Issues card numbers, stores PAN/CVV, connects to card networks, sends authorization requests and transaction events. |
| **Core Banking** | Existing bank system holding accounts, balances and fund reservations. |
| **PAN** | Primary Account Number — the full card number. Never stored, logged or transmitted by bank systems. |
| **CVV** | Card verification value. Same treatment as PAN. |
| **Processor card token** | Opaque identifier the Processor assigns to a card. Not a PAN; safe to store. |
| **last4** | Last four digits of the PAN, supplied by the Processor. Safe to store and display. |
| **Freeze hold** | A reason a card is frozen, of a given type (`CARDHOLDER`, `SUPPORT`, `FRAUD`). A card is frozen while it has at least one hold. |
| **Spending limit** | A cap on spend of type `PER_TRANSACTION`, `DAILY` or `MONTHLY`, in minor units of the card currency. |
| **Product maximum** | Bank-wide configured ceiling per limit type that applies to every card, whether or not the cardholder set a limit. |
| **Effective limit** | `min(cardholder limit if set, product maximum)` per limit type. |
| **Minor units** | Smallest unit of a currency per ISO 4217 (e.g., cents for EUR with exponent 2; JPY exponent 0). |
| **Billing amount** | Amount of a transaction expressed in the card currency, as provided by the Processor. |
| **Authorization** | Real-time request from the Processor asking whether to approve a card payment. |
| **Clearing** | Final (settled) presentment of a transaction by the merchant via the network. |
| **Reversal** | Full or partial cancellation of a previously approved authorization. |
| **Reservation** | Funds earmarked in Core Banking for an approved authorization, reducing available balance. |
| **Step-up authentication** | Fresh strong customer authentication (e.g., biometric or OTP) performed within a short window before a sensitive action. |
| **Bank timezone** | Configured IANA timezone (`bankTimezone`, §13) used for calendar limit windows and scheduled jobs. |
| **Staff** | Support agents, fraud analysts and compliance officers using the Ops Console. |
| **On behalf of** | A staff action performed for a specific customer; recorded in the audit event. |

---

## 3. Actors, roles and permission matrix

### 3.1 Roles

| Role | Code | Authenticated by | Description |
|---|---|---|---|
| Cardholder | `CARDHOLDER` | Existing customer identity provider (OAuth 2.0 bearer token) | Customer who owns the card. Acts only on cards they own. |
| Support Agent | `SUPPORT_AGENT` | Corporate SSO with MFA; role from IdP group | Helps cardholders; may view cards and freeze/unfreeze with a `SUPPORT` hold. |
| Fraud Analyst | `FRAUD_ANALYST` | Corporate SSO with MFA | Reacts to suspicious activity; places/lifts `FRAUD` holds; closes compromised cards. |
| Compliance Officer | `COMPLIANCE_OFFICER` | Corporate SSO with MFA | Read-only; full audit trail including staff access events; integrity verification. |
| System | `SYSTEM` | Service identity (mTLS / workload identity) | Internal automated actors: issuance worker, processor sync, reconciliation, expiry job, account-closure handler. |
| Processor | `PROCESSOR` | Webhook signature (§8.4) | Sends authorization requests and events. Not a user role; listed for audit attribution. |

A staff user has exactly one of the three staff roles at a time. A user with no recognised role is denied all
Ops API access (`403 FORBIDDEN`).

### 3.2 Permission matrix

Legend: ✅ allowed · ❌ denied · "own" = only cards where `card.customerId` equals the caller's customer ID.

| # | Permission | Cardholder | Support Agent | Fraud Analyst | Compliance Officer | System |
|---|---|---|---|---|---|---|
| P1 | Create card | ✅ own accounts | ❌ | ❌ | ❌ | ❌ |
| P2 | View card (masked data, holds, limits) | ✅ own | ✅ | ✅ | ✅ | ✅ |
| P3 | Reveal card details (PAN/CVV via Processor) | ✅ own, step-up | ❌ | ❌ | ❌ | ❌ |
| P4 | Place / lift `CARDHOLDER` hold | ✅ own | ❌ | ❌ | ❌ | ❌ |
| P5 | Place `SUPPORT` hold | ❌ | ✅ reason required | ❌ | ❌ | ❌ |
| P6 | Lift `SUPPORT` hold | ❌ | ✅ reason required | ✅ reason required | ❌ | ❌ |
| P7 | Place / lift `FRAUD` hold | ❌ | ❌ | ✅ reason required | ❌ | ✅ place only (processor-reported suspension, §8.5) |
| P8 | Set / change / remove spending limits | ✅ own | ❌ | ❌ | ❌ | ❌ |
| P9 | Close card | ✅ own, step-up | ❌ | ✅ reason required (`COMPROMISED`) | ❌ | ✅ (expiry, account closure, processor-reported closure) |
| P10 | View card transactions | ✅ own | ✅ | ✅ | ✅ | ✅ |
| P11 | Search cards (by customer, account, token, last4) | ❌ | ✅ | ✅ | ✅ | ✅ |
| P12 | View card history (card-scoped audit events, excl. staff-access events) | ❌ | ✅ | ✅ | ✅ | ✅ |
| P13 | View full audit log (all event types incl. staff access and denied attempts, cross-card search, export) | ❌ | ❌ | ❌ | ✅ | ❌ |
| P14 | Run audit integrity verification | ❌ | ❌ | ❌ | ✅ | ✅ |
| P15 | Authorization decisioning, processor sync, reconciliation | ❌ | ❌ | ❌ | ❌ | ✅ |

Rules:

- R-RBAC-1. **No staff role can create cards, change limits or reveal card details.** No role, including System, can see a PAN or CVV.
- R-RBAC-2. **Segregation of duties:** a staff user MUST NOT perform any Ops API action (read or write) on a card whose `customerId` is linked to that staff user's own customer profile. The Card Service obtains the link from the staff identity claim `linkedCustomerId` (§14 A-07). Violation → `403 SELF_ACCESS_FORBIDDEN`, audited as denied.
- R-RBAC-3. Ownership failures for cardholders return `404 CARD_NOT_FOUND` (never `403`) so card existence is not leaked.
- R-RBAC-4. Every denied attempt (authorization failure, role failure, segregation failure) MUST produce an audit event with `outcome = DENIED` (§10).
- R-RBAC-5. Permissions are enforced in the Card Service on every request; UI hiding is not a control.

---

## 4. Domain model

All identifiers generated by the Card Service are UUIDs (RFC 9562, version 7 recommended for ordering). All
timestamps are UTC, ISO 8601 with millisecond precision. All money amounts are **signed 64-bit integers in
minor units** paired with an ISO 4217 alphabetic currency code; the minor-unit exponent comes from ISO 4217.
Floating-point types MUST NOT be used for money anywhere (storage, computation, API, logs, analytics exports).

### 4.1 Money

| Field | Type | Constraints |
|---|---|---|
| `amount` | integer (int64) | Minor units. `0 ≤ amount ≤ 999 999 999 999` unless a field states otherwise. JSON number, no fraction, no exponent. |
| `currency` | string | ISO 4217 alpha-3, upper case, MUST be in `supportedCurrencies` (§13). |

Two money values may only be compared or combined if their currencies are equal; otherwise it is a programming
error and the operation MUST fail closed (decline / reject), never convert.

### 4.2 Card

| Field | Type | Constraints / notes |
|---|---|---|
| `id` | UUID | Card Service identifier. Immutable. |
| `customerId` | UUID | Owner (the cardholder who created it). Immutable. |
| `accountId` | UUID | Linked Core Banking account. Immutable. |
| `status` | enum | `PENDING_ISSUE`, `ACTIVE`, `FROZEN`, `CLOSING`, `CLOSED`, `ISSUE_FAILED` (§5). |
| `currency` | string | ISO 4217; equals the account currency at creation. Immutable. |
| `nickname` | string \| null | 1–40 Unicode characters after trimming; printable characters only; MUST NOT contain 12 or more digits in total (prevents PAN-like content). Set at creation only. |
| `processorCardToken` | string \| null | ≤ 128 chars, unique across all cards. Null until issued. |
| `last4` | string \| null | Exactly 4 digits. Null until issued. |
| `expiryMonth` | integer \| null | 1–12. Null until issued. |
| `expiryYear` | integer \| null | Four-digit year. Null until issued. |
| `network` | enum \| null | `VISA`, `MASTERCARD` (as reported by Processor). Null until issued. |
| `freezeHolds` | set of FreezeHold | At most one hold per type. |
| `limits` | set of SpendingLimit | At most one limit per type. |
| `issueFailureReason` | enum \| null | `PROCESSOR_REJECTED`, `PROCESSOR_UNAVAILABLE`, `ACCOUNT_CLOSED`. Set only when `status = ISSUE_FAILED`. |
| `closeReason` | enum \| null | `CARDHOLDER_REQUEST`, `COMPROMISED`, `ACCOUNT_CLOSED`, `EXPIRED`, `PROCESSOR_CLOSED`. Set when entering `CLOSING` (or `CLOSED` directly). |
| `createdAt` | timestamp | |
| `issuedAt` | timestamp \| null | When status first became `ACTIVE`. |
| `closeRequestedAt` | timestamp \| null | When status became `CLOSING`. |
| `closedAt` | timestamp \| null | When status became `CLOSED`. |
| `processorSyncState` | enum | Internal. `IN_SYNC`, `PENDING`, `FAILED` (§8.3). Not exposed to cardholders. |
| `version` | integer | Starts at 1; incremented by exactly 1 on every committed change to the card (status, holds, limits, any field). Used for optimistic concurrency. |

Invariants (MUST hold after every committed transaction):

- I-1. If `status ∈ {ACTIVE, FROZEN}`: `status = FROZEN` ⇔ `freezeHolds` is non-empty.
- I-2. `processorCardToken`, `last4`, `expiryMonth`, `expiryYear`, `network` are all non-null when `status ∈ {ACTIVE, FROZEN, CLOSING, CLOSED}` and all null when `status = PENDING_ISSUE`.
- I-3. `closeReason` is non-null ⇔ `status ∈ {CLOSING, CLOSED}`. `issueFailureReason` is non-null ⇔ `status = ISSUE_FAILED`.
- I-4. For each limit, `limit.amount.currency = card.currency` and `1 ≤ limit.amount.amount ≤ productMaximum[type]`.
- I-5. If set, `PER_TRANSACTION ≤ DAILY ≤ MONTHLY` (each comparison applies only when both sides are set).
- I-6. `CLOSED` and `ISSUE_FAILED` cards never change again except for the processor-side clean-up described in §5.3 (which changes no Card fields other than `processorSyncState` and `version`).
- I-7. Holds present when a card enters `CLOSING` are kept on the record (for history) but have no further effect.

### 4.3 FreezeHold

| Field | Type | Constraints / notes |
|---|---|---|
| `type` | enum | `CARDHOLDER`, `SUPPORT`, `FRAUD`. Unique per card. |
| `placedByActorType` | enum | `CUSTOMER`, `STAFF`, `SYSTEM`. |
| `placedByActorId` | string | Customer ID, staff user ID or system component name. |
| `placedAt` | timestamp | |
| `reasonCode` | enum \| null | See §6.2 reason codes. Required for `SUPPORT` and `FRAUD`; optional for `CARDHOLDER`. |
| `reasonText` | string \| null | 10–500 chars. Required for staff; MUST NOT be accepted from cardholders (cardholders choose only a reason code). Same digit rule as `nickname` (no 12+ digits). |
| `caseReference` | string \| null | 1–64 chars. Support ticket / fraud case ID. Required for staff. |

Lifting a hold removes it from the card; the placement and lifting are preserved in the audit trail.

### 4.4 SpendingLimit

| Field | Type | Constraints / notes |
|---|---|---|
| `type` | enum | `PER_TRANSACTION`, `DAILY`, `MONTHLY`. Unique per card. |
| `amount` | Money | Currency = card currency. `1 ≤ amount ≤ productMaximum[type]`. |
| `updatedAt` | timestamp | |
| `updatedByCustomerId` | UUID | Always the card owner (only cardholders set limits). |

### 4.5 LimitUsage (derived, per card)

| Field | Type | Notes |
|---|---|---|
| `windowType` | enum | `DAILY`, `MONTHLY`. |
| `windowStart` | timestamp | Start of the current calendar day / calendar month in `bankTimezone`. |
| `windowEnd` | timestamp | Exclusive end of the window. |
| `used` | Money | Sum of counted amounts in the window (rules in §6.3.3). Never negative (floored at 0). |

### 4.6 CardTransaction

| Field | Type | Constraints / notes |
|---|---|---|
| `id` | UUID | Card Service identifier. |
| `cardId` | UUID | |
| `processorTransactionId` | string | ≤ 128 chars; unique per card. Links authorization, clearing and reversals of the same purchase. |
| `type` | enum | `PURCHASE`, `REFUND`. |
| `status` | enum | `PENDING` (approved authorization, not cleared), `SETTLED`, `DECLINED`, `REVERSED` (fully reversed or expired authorization). |
| `merchantName` | string | As supplied by Processor, ≤ 100 chars. |
| `merchantCategoryCode` | string | 4 digits (ISO 18245). |
| `merchantCountry` | string \| null | ISO 3166-1 alpha-2. |
| `transactionAmount` | Money | Amount in the merchant's currency (may differ from card currency; any ISO 4217 currency allowed here). |
| `billingAmount` | Money | Amount in card currency, as supplied by Processor. Used for limits and balance. For a `PENDING` purchase: the currently authorized amount; for `SETTLED`: the cleared amount. |
| `declineReason` | enum \| null | §7.3 code. Set only when `status = DECLINED`. |
| `authorizedAt` | timestamp \| null | When the authorization decision was made. |
| `settledAt` | timestamp \| null | When clearing was received. |
| `updatedAt` | timestamp | |

Cardholder-facing representations MUST map `declineReason` to the customer-safe subset defined in §7.3.

### 4.7 AuditEvent

Defined in §10.2.

---

## 5. Card lifecycle state machine

### 5.1 States

| State | Meaning | Terminal | Can authorize payments |
|---|---|---|---|
| `PENDING_ISSUE` | Card record created; issuance at Processor in progress. | No | No |
| `ACTIVE` | Issued and usable. | No | Yes (subject to limits/balance) |
| `FROZEN` | Issued, at least one freeze hold present. | No | No |
| `CLOSING` | Closure decided; Processor close in progress. Treated as closed for all customer purposes. | No (system-only exit) | No |
| `CLOSED` | Permanently terminated. | Yes | No |
| `ISSUE_FAILED` | Issuance failed definitively. | Yes | No |

```
                ISSUE_SUCCEEDED                 PLACE_HOLD (first)
 [create] ──> PENDING_ISSUE ──────────────> ACTIVE ─────────────────> FROZEN
                   │                          ▲  <───────────────────── │
                   │ ISSUE_REJECTED /         │   LIFT_HOLD (last)      │
                   │ SYSTEM_CLOSE             │                         │
                   ▼                          │ CLOSE / SYSTEM_CLOSE    │ CLOSE / SYSTEM_CLOSE
             ISSUE_FAILED                     └──────> CLOSING <────────┘
                                                         │ CLOSE_CONFIRMED
                                                         ▼
                      PROCESSOR_REPORTED_CLOSED ───>  CLOSED   (from PENDING_ISSUE, ACTIVE, FROZEN, CLOSING)
```

### 5.2 Commands

| Command | Issued by | Description |
|---|---|---|
| `CREATE` | Cardholder | Creates a new card in `PENDING_ISSUE` (§6.1). Not applicable to an existing card. |
| `ISSUE_SUCCEEDED` | System (Processor response/event) | Processor created the card; carries token, last4, expiry, network. |
| `ISSUE_REJECTED` | System | Processor definitively rejected issuance, or retries exhausted. |
| `PLACE_HOLD(type)` | Cardholder / Staff / System per §3.2 | Adds a freeze hold. |
| `LIFT_HOLD(type)` | Cardholder / Staff per §3.2 | Removes a freeze hold. |
| `SET_LIMITS` | Cardholder | Replaces the card's limit set. |
| `REVEAL_DETAILS` | Cardholder | Requests a Processor reveal session. |
| `CLOSE` | Cardholder / Fraud Analyst | Requests permanent closure. |
| `SYSTEM_CLOSE(reason)` | System | Closure for `EXPIRED` or `ACCOUNT_CLOSED`. |
| `CLOSE_CONFIRMED` | System | Processor confirmed the card is closed. |
| `PROCESSOR_REPORTED_CLOSED` | Processor event / reconciliation | Processor reports the card closed without our request. |
| `PROCESSOR_REPORTED_SUSPENDED` | Processor event / reconciliation | Processor reports the card suspended. |
| `PROCESSOR_REPORTED_ACTIVE` | Processor event / reconciliation | Processor reports the card active/resumed. |
| `AUTHORIZE` | Processor | Real-time authorization request (§7). |

### 5.3 Complete transition table

Cell format: **→ NEW_STATE** (side effects) or **error code** (HTTP status in §9.9) or **no-op**. "Conflict"
means `409 CARD_STATE_CONFLICT` with `details.currentStatus`. Every row × column pair is defined; anything
not listed here is impossible by construction.

| Command ↓ / State → | `PENDING_ISSUE` | `ACTIVE` | `FROZEN` | `CLOSING` | `CLOSED` | `ISSUE_FAILED` |
|---|---|---|---|---|---|---|
| `ISSUE_SUCCEEDED` | **→ ACTIVE** (store token/last4/expiry/network; notify `CARD_ISSUED`) | no-op (duplicate) | no-op (duplicate) | no-op (duplicate) | no-op (duplicate) | no-op on state; send Processor `CloseCard` for the late-created card; raise alert `LATE_ISSUE_AFTER_FAILURE` |
| `ISSUE_REJECTED` | **→ ISSUE_FAILED** (`issueFailureReason` set; notify `CARD_ISSUE_FAILED`) | no-op; alert `ISSUE_EVENT_ANOMALY` | no-op; alert | no-op; alert | no-op; alert | no-op (duplicate) |
| `PLACE_HOLD(t)` | Conflict | **→ FROZEN** (add hold; Processor `SuspendCard`; notify) | if hold `t` exists: `409 HOLD_ALREADY_EXISTS`; else **→ FROZEN** (add hold; no Processor call; notify) | Conflict | Conflict | Conflict |
| `LIFT_HOLD(t)` | Conflict | `409 HOLD_NOT_FOUND` | if hold `t` absent: `409 HOLD_NOT_FOUND`; if it is the last hold: **→ ACTIVE** (Processor `ResumeCard`; notify); else **→ FROZEN** (remove hold; notify) | Conflict | Conflict | Conflict |
| `SET_LIMITS` | Conflict | **→ ACTIVE** (limits replaced; notify) | **→ FROZEN** (limits replaced; notify) | Conflict | Conflict | Conflict |
| `REVEAL_DETAILS` | Conflict | allowed (no state change) | allowed only if the sole hold is `CARDHOLDER`; otherwise `409 CARD_FROZEN_BY_BANK` | Conflict | Conflict | Conflict |
| `CLOSE` | Conflict | **→ CLOSING** (Processor `CloseCard`; notify) | **→ CLOSING** (holds retained; Processor `CloseCard`; notify) | Conflict | Conflict | Conflict |
| `SYSTEM_CLOSE(r)` | if `r = ACCOUNT_CLOSED`: **→ ISSUE_FAILED** (`issueFailureReason = ACCOUNT_CLOSED`; cancel issuance retries); if `r = EXPIRED`: impossible (no expiry yet) → no-op | **→ CLOSING** (notify) | **→ CLOSING** (notify) | no-op | no-op | no-op |
| `CLOSE_CONFIRMED` | no-op; alert `CLOSE_EVENT_ANOMALY` | no-op; alert | no-op; alert | **→ CLOSED** (`closedAt` set) | no-op (duplicate) | no-op (late clean-up confirmation) |
| `PROCESSOR_REPORTED_CLOSED` | **→ CLOSED** (`closeReason = PROCESSOR_CLOSED`; alert; notify) | **→ CLOSED** (same) | **→ CLOSED** (same) | **→ CLOSED** (keep existing `closeReason`) | no-op | no-op |
| `PROCESSOR_REPORTED_SUSPENDED` | no-op; alert | **→ FROZEN** (add `FRAUD` hold, actor `SYSTEM`, reasonCode `PROCESSOR_SUSPENDED`; alert fraud queue; notify) | no-op (expected echo of our suspend) | no-op | no-op | no-op |
| `PROCESSOR_REPORTED_ACTIVE` | no-op; alert | no-op (in sync) | no state change; re-send `SuspendCard`; alert `PROCESSOR_STATE_DRIFT` | no state change; re-send `CloseCard`; alert | no state change; re-send `CloseCard`; alert | no state change; send `CloseCard`; alert |
| `AUTHORIZE` | decline `CARD_NOT_ACTIVE` | evaluate per §7 | decline `CARD_FROZEN` | decline `CARD_CLOSED` | decline `CARD_CLOSED` | decline `CARD_NOT_ACTIVE` |

Additional rules:

- R-SM-1. Every arrow (state or hold change) and every listed "alert" produces an audit event (§10.3) in the same database transaction as the change.
- R-SM-2. Commands from users that fail (errors above) produce an audit event with `outcome = DENIED` and the error code.
- R-SM-3. A user-issued `CLOSE` on a card in `CLOSING` or `CLOSED` returns Conflict even though system closure is a no-op; idempotent retries of the *same* request are handled by the idempotency key (§9.6) and return the original response.
- R-SM-4. The Card Service's state is authoritative. Processor state changes that would make a card *more permissive* (`PROCESSOR_REPORTED_ACTIVE`) are never applied locally; changes that make it *more restrictive* (suspended, closed) are applied.
- R-SM-5. Local state changes are committed before any Processor command is sent; Processor commands are delivered asynchronously via the outbox (§8.3). A Processor failure never rolls back a local freeze or close.

---

## 6. Functional requirements

Each capability lists requirements (FR), business rules (BR), errors and acceptance criteria (AC). Error codes
refer to the catalogue in §9.9. All mutating operations additionally follow §9.6 (idempotency) and §9.7
(concurrency); all operations produce audit events per §10.3.

### 6.1 Create a virtual card

**FR-CRT-01.** A cardholder MUST be able to request a new virtual card linked to one of their accounts, supplying `accountId`, optional `nickname` and optional initial `limits`.

**FR-CRT-02.** Before creating the card the Card Service MUST verify, in this order, and fail with the first error:

| # | Check | Source | Error |
|---|---|---|---|
| 1 | Request body valid (types, lengths, limit rules I-4/I-5) | — | `422 VALIDATION_FAILED` |
| 2 | Caller is a holder of `accountId` with card-management entitlement | Core Banking | `404 ACCOUNT_NOT_FOUND` |
| 3 | Customer status permits new products (not blocked/restricted) | Core Banking | `422 CUSTOMER_NOT_ELIGIBLE` |
| 4 | Account status is `ACTIVE` | Core Banking | `422 ACCOUNT_NOT_ELIGIBLE` |
| 5 | Account currency ∈ `supportedCurrencies` | Core Banking + config | `422 CURRENCY_NOT_SUPPORTED` |
| 6 | Non-terminal cards on the account (`PENDING_ISSUE`, `ACTIVE`, `FROZEN`, `CLOSING`) < `maxCardsPerAccount` | Card Service | `422 CARD_LIMIT_REACHED` |
| 7 | Non-terminal cards owned by the customer across all accounts < `maxCardsPerCustomer` | Card Service | `422 CARD_LIMIT_REACHED` |

Checks 6–7 MUST be race-safe: two concurrent creates cannot both pass when only one slot remains.

**FR-CRT-03.** On success the Card Service MUST persist the card in `PENDING_ISSUE` with `currency` = account currency, persist the initial limits, write the audit event `CARD_CREATED`, enqueue a Processor `CreateCard` command (§8.2) and return `202 Accepted` with the card representation.

**FR-CRT-04.** The issuance worker MUST call Processor `CreateCard` using the card `id` as the Processor idempotency reference, retrying transient failures per §8.3 for at most `issueRetryWindow`. On success → `ISSUE_SUCCEEDED`; on definitive rejection → `ISSUE_REJECTED` with `PROCESSOR_REJECTED`; on retry window exhaustion → `ISSUE_REJECTED` with `PROCESSOR_UNAVAILABLE`.

**FR-CRT-05.** Processor card expiry MUST be requested as `cardValidityMonths` from issuance; the Card Service stores whatever expiry the Processor returns.

**FR-CRT-06.** The cardholder is notified on `CARD_ISSUED` and `CARD_ISSUE_FAILED` (§6.8). Clients obtain the final state by polling `GET /v1/cards/{cardId}` or on notification.

Business rules:

- BR-CRT-1. The card belongs to the creating customer only; other holders of a joint account cannot see or manage it (A-05).
- BR-CRT-2. Cards in `ISSUE_FAILED` or `CLOSED` do not count toward card limits.
- BR-CRT-3. No Processor call happens inside the client request; the request never waits for issuance.

Acceptance criteria:

- **AC-CRT-01** Given a cardholder with an `ACTIVE` EUR account and 0 cards, When they POST a create request with a valid idempotency key, Then the response is `202` with `status = PENDING_ISSUE`, `currency = EUR`, `last4 = null`, and a `CARD_CREATED` audit event exists with actor = the customer.
- **AC-CRT-02** Given a `PENDING_ISSUE` card, When the Processor returns success with last4 `4242`, Then the card becomes `ACTIVE`, `last4 = "4242"`, `issuedAt` is set, a `CARD_ISSUED` audit event is written and a `CARD_ISSUED` notification is sent.
- **AC-CRT-03** Given the Processor returns a definitive rejection, Then the card becomes `ISSUE_FAILED` with `issueFailureReason = PROCESSOR_REJECTED` and the cardholder is notified.
- **AC-CRT-04** Given the Processor is unreachable for longer than `issueRetryWindow`, Then the card becomes `ISSUE_FAILED` with `PROCESSOR_UNAVAILABLE`.
- **AC-CRT-05** Given an account owned by another customer, When the cardholder requests a card on it, Then the response is `404 ACCOUNT_NOT_FOUND` and a `DENIED` audit event is written.
- **AC-CRT-06** Given an account with `maxCardsPerAccount` non-terminal cards, When a create is requested, Then `422 CARD_LIMIT_REACHED`.
- **AC-CRT-07** Given one remaining slot, When two create requests with different idempotency keys arrive concurrently, Then exactly one returns `202` and the other `422 CARD_LIMIT_REACHED`.
- **AC-CRT-08** Given the same create request is retried with the same idempotency key, Then the same `202` response (same card `id`) is returned and only one card exists.
- **AC-CRT-09** Given a nickname `"My card 4111111111111111"`, Then `422 VALIDATION_FAILED` with `details.field = nickname`.
- **AC-CRT-10** Given an account in a currency not in `supportedCurrencies`, Then `422 CURRENCY_NOT_SUPPORTED`.
- **AC-CRT-11** Given a card in `ISSUE_FAILED` and a late Processor success arrives, Then the card stays `ISSUE_FAILED`, a Processor `CloseCard` is sent for the returned token and alert `LATE_ISSUE_AFTER_FAILURE` is raised.

### 6.2 Freeze and unfreeze

**FR-FRZ-01.** A cardholder MUST be able to freeze their card (places a `CARDHOLDER` hold) and unfreeze it (lifts the `CARDHOLDER` hold).

**FR-FRZ-02.** A cardholder MUST NOT be able to lift `SUPPORT` or `FRAUD` holds. Unfreeze by a cardholder when no `CARDHOLDER` hold exists → `409 HOLD_NOT_FOUND`; when a `CARDHOLDER` hold exists alongside bank holds, it is lifted and the card remains `FROZEN`.

**FR-FRZ-03.** The effect on payments is immediate: any authorization request evaluated after the hold is committed MUST be declined (§7). The Processor mirror (`SuspendCard`/`ResumeCard`) is a secondary control (R-SM-5).

**FR-FRZ-04.** Freeze/unfreeze does not require `If-Match` (holds are per-type and commute); if `If-Match` is supplied it MUST be honoured.

**FR-FRZ-05.** Cardholder freeze MAY include `reasonCode` from: `LOST_DEVICE`, `SUSPECTED_FRAUD`, `TEMPORARY_PAUSE`, `OTHER`. Free text is not accepted from cardholders.

**FR-FRZ-06.** If a cardholder freezes with `reasonCode = SUSPECTED_FRAUD`, the Card Service MUST publish an internal `FRAUD_REVIEW_REQUESTED` signal to the fraud queue (A-10).

Reason codes for staff holds (`reasonCode`): `CUSTOMER_REQUEST`, `LOST_DEVICE`, `SUSPECTED_FRAUD`, `CONFIRMED_FRAUD`, `ACCOUNT_TAKEOVER_SUSPECTED`, `COMPLIANCE_REVIEW`, `PROCESSOR_SUSPENDED` (System only), `OTHER`. Staff lift reason codes: `CUSTOMER_VERIFIED`, `FALSE_POSITIVE`, `INVESTIGATION_CLOSED`, `OTHER`.

Acceptance criteria:

- **AC-FRZ-01** Given an `ACTIVE` card, When the owner freezes it, Then `status = FROZEN`, `frozenByYou = true`, a `CARD_HOLD_PLACED` audit event (holdType `CARDHOLDER`, before `ACTIVE`, after `FROZEN`) exists, a Processor `SuspendCard` is enqueued and a `CARD_FROZEN` notification is sent.
- **AC-FRZ-02** Given a card frozen only by the cardholder, When the owner unfreezes it, Then `status = ACTIVE` and `ResumeCard` is enqueued.
- **AC-FRZ-03** Given a card with `CARDHOLDER` and `FRAUD` holds, When the owner unfreezes, Then the `CARDHOLDER` hold is removed, `status` stays `FROZEN`, `frozenByYou = false`, `frozenByBank = true`, and no `ResumeCard` is sent.
- **AC-FRZ-04** Given a card frozen only by `FRAUD`, When the owner calls unfreeze, Then `409 HOLD_NOT_FOUND` and a `DENIED` audit event.
- **AC-FRZ-05** Given a card already frozen by the cardholder, When the owner freezes again with a new idempotency key, Then `409 HOLD_ALREADY_EXISTS`.
- **AC-FRZ-06** Given a freeze committed at time T, When an authorization for that card is evaluated after T, Then it is declined with `CARD_FROZEN` even if the Processor `SuspendCard` has not yet succeeded.
- **AC-FRZ-07** Given the Processor `SuspendCard` fails permanently, Then the card remains `FROZEN` locally, `processorSyncState = FAILED` and alert `PROCESSOR_SYNC_FAILED` is raised.
- **AC-FRZ-08** Given a card in `CLOSING`, When the owner freezes, Then `409 CARD_STATE_CONFLICT` with `details.currentStatus = CLOSING`.

### 6.3 Spending limits

**FR-LIM-01.** A cardholder MUST be able to view, set, change and remove spending limits of types `PER_TRANSACTION`, `DAILY`, `MONTHLY` on a card in `ACTIVE` or `FROZEN`.

**FR-LIM-02.** The update is a full replacement of the limit set (`PUT`): types omitted from the request are removed (falling back to the product maximum). The request MUST carry `If-Match`.

**FR-LIM-03.** Validation: each amount is an integer in minor units, currency equals card currency, `1 ≤ amount ≤ productMaximum[type]`, no duplicate types, and I-5 ordering. Violations → `422 VALIDATION_FAILED` (ordering/duplicates/format) or `422 LIMIT_EXCEEDS_PRODUCT_MAXIMUM`.

**FR-LIM-04.** New limits apply to every authorization evaluated after the change commits. They are never applied retroactively; lowering a limit below current usage is allowed and simply blocks further spend in that window.

**FR-LIM-05.** The card representation MUST include, per type, the cardholder limit (or null), the product maximum, the effective limit, and for `DAILY`/`MONTHLY` the current `used` and `remaining = max(0, effective − used)` plus `windowEnd`.

#### 6.3.1 Windows

- `DAILY`: calendar day `[00:00, 24:00)` in `bankTimezone`.
- `MONTHLY`: calendar month `[1st 00:00, 1st of next month 00:00)` in `bankTimezone`.
- An event belongs to the window containing its counting timestamp (below). DST transitions follow the IANA rules of `bankTimezone` (a day may be 23 or 25 hours).

#### 6.3.2 Product maximums

Product maximums (`productMaximum`, §13) are configured per currency and per limit type and apply to every card at all times. Changing a product maximum does not modify stored cardholder limits; the effective limit becomes `min(stored, new maximum)`. A stored limit above a newly lowered maximum is shown with `cappedByProduct = true`.

#### 6.3.3 Usage counting rules

| Event | Effect on `used` | Counting timestamp |
|---|---|---|
| Approved purchase authorization | `+ billingAmount` | `authorizedAt` |
| Incremental authorization approved | `+ increment billingAmount` | its decision time |
| Declined authorization | none | — |
| Full reversal / authorization expiry | `− counted amount` | original window (if that window is the current one; otherwise no effect) |
| Partial reversal | `− reversed amount` | as above |
| Clearing for an authorized purchase, amount differs | `± (cleared − authorized)` | original authorization's window (if current) |
| Clearing without prior authorization (force post) | `+ billingAmount` | `settledAt` |
| Refund (credit) | none (refunds do not restore limit headroom) | — |
| Zero-amount authorization (account verification) | none | — |

`used` is floored at 0. Usage counters are maintained per card; a card's counters are unaffected by other cards.

Acceptance criteria:

- **AC-LIM-01** Given an `ACTIVE` EUR card, When the owner PUTs `DAILY = 50000` (€500.00) with the current version in `If-Match`, Then `200`, version incremented, a `CARD_LIMITS_CHANGED` audit event records before/after limit sets, and a notification is sent.
- **AC-LIM-02** Given `PER_TRANSACTION = 60000` and `DAILY = 50000` in one request, Then `422 VALIDATION_FAILED` with `details.rule = LIMIT_ORDERING`.
- **AC-LIM-03** Given `productMaximum.DAILY[EUR] = 1000000`, When the owner sets `DAILY = 1000001`, Then `422 LIMIT_EXCEEDS_PRODUCT_MAXIMUM`.
- **AC-LIM-04** Given a stale `If-Match`, Then `412 VERSION_CONFLICT` and no change.
- **AC-LIM-05** Given `DAILY = 10000`, used today `9000`, When an authorization with billing amount `1001` arrives, Then it is declined with `LIMIT_DAILY_EXCEEDED`; an authorization of `1000` is approved.
- **AC-LIM-06** Given `bankTimezone = Europe/Berlin`, a purchase at 23:30 local is counted in that day; a purchase at 00:10 local the next day counts against the new day's limit.
- **AC-LIM-07** Given an approved authorization of `5000` today and its full reversal today, Then today's `used` decreases by `5000`.
- **AC-LIM-08** Given a refund of `3000` today, Then today's `used` is unchanged.
- **AC-LIM-09** Given the request body contains an amount `100.5` or `"100"`, Then `422 VALIDATION_FAILED` (integers only).
- **AC-LIM-10** Given a PUT with an empty limit set, Then all cardholder limits are removed and effective limits equal the product maximums.
- **AC-LIM-11** Given a card in `CLOSED`, When limits are set, Then `409 CARD_STATE_CONFLICT`.

### 6.4 View card transactions

**FR-TXN-01.** A cardholder MUST be able to list the transactions of their card, newest first by `COALESCE(authorizedAt, settledAt)`, with cursor pagination (§9.5) and optional filters `status` (multi-value) and `from`/`to` (inclusive/exclusive, on the same sort timestamp, max range 400 days).

**FR-TXN-02.** The list includes `PENDING`, `SETTLED`, `DECLINED` and `REVERSED` transactions. Declined transactions show the customer-safe decline reason (§7.3).

**FR-TXN-03.** A cardholder MUST be able to fetch a single transaction by `id`.

**FR-TXN-04.** Transactions remain viewable after the card is closed, for the retention period (§13 `dataRetentionYears`).

**FR-TXN-05.** Transactions are created and updated only from Processor data (authorization decisions and webhooks); no API allows users to create or modify them.

**FR-TXN-06.** A transaction becomes visible no later than 5 seconds after the corresponding authorization decision or webhook is accepted (p99).

Acceptance criteria:

- **AC-TXN-01** Given a card with 45 transactions, When the owner requests `limit=20`, Then 20 items are returned newest-first with a `nextCursor`; following cursors yields the remaining 25 with no duplicates or gaps, even if new transactions arrive meanwhile.
- **AC-TXN-02** Given an approved authorization later cleared, Then a single transaction exists that moved `PENDING → SETTLED` with `billingAmount` = cleared amount.
- **AC-TXN-03** Given a declined authorization for limit reasons, Then it is listed with `status = DECLINED` and `declineReason = LIMIT_EXCEEDED` (customer-safe mapping).
- **AC-TXN-04** Given a purchase of USD 10.00 on a EUR card, Then `transactionAmount = {1000, USD}` and `billingAmount` is the Processor-supplied EUR amount.
- **AC-TXN-05** Given another customer's card ID, Then `404 CARD_NOT_FOUND`.
- **AC-TXN-06** Given a closed card, the owner can still list its transactions.

### 6.5 Close a card

**FR-CLS-01.** A cardholder MUST be able to close their card permanently, from `ACTIVE` or `FROZEN`, including when bank holds are present.

**FR-CLS-02.** Cardholder closure requires step-up authentication (§11.4) and `If-Match`. Request contains optional `reasonCode` (`NO_LONGER_NEEDED`, `SUSPECTED_FRAUD`, `OTHER`); `closeReason` is set to `CARDHOLDER_REQUEST`.

**FR-CLS-03.** On acceptance the card moves to `CLOSING`, a Processor `CloseCard` is enqueued, and `202` is returned. On Processor confirmation the card moves to `CLOSED`.

**FR-CLS-04.** From the moment `CLOSING` is committed, all authorizations are declined and all user mutations are rejected; the card is shown to the cardholder as closed (`status = CLOSING` with `displayStatus = CLOSED`).

**FR-CLS-05.** Closure is irreversible. There is no reopen operation for any role.

**FR-CLS-06.** After closure: clearings for authorizations approved before closure are still accepted and recorded; refunds are accepted and recorded (credits are always accepted, A-11). Reservations for pending authorizations remain until cleared, reversed or expired by Core Banking.

**FR-CLS-07.** If `CloseCard` keeps failing, retries continue per §8.3; after `processorCloseAlertAfter` the alert `PROCESSOR_CLOSE_STUCK` is raised. The card remains `CLOSING` (still fully blocked locally).

**FR-CLS-08.** System closure: (a) **Expiry** — a daily job at `expiryJobTime` in `bankTimezone` issues `SYSTEM_CLOSE(EXPIRED)` for every `ACTIVE`/`FROZEN` card whose expiry month has ended. (b) **Account closure** — on Core Banking's account-closed event, `SYSTEM_CLOSE(ACCOUNT_CLOSED)` for every non-terminal card of that account (A-08).

**FR-CLS-09.** Fraud analysts may close via the Ops API with `closeReason = COMPROMISED`, mandatory `reasonText` and `caseReference` (§6.7).

Acceptance criteria:

- **AC-CLS-01** Given an `ACTIVE` card and a fresh step-up, When the owner closes it, Then `202`, `status = CLOSING`, `closeReason = CARDHOLDER_REQUEST`, audit `CARD_CLOSE_REQUESTED`, `CloseCard` enqueued, notification sent.
- **AC-CLS-02** Given the Processor confirms closure, Then `status = CLOSED`, `closedAt` set, audit `CARD_CLOSED`.
- **AC-CLS-03** Given no step-up within `stepUpMaxAgeSeconds`, Then `401 STEP_UP_REQUIRED` and no change.
- **AC-CLS-04** Given a card `CLOSING`, When an authorization arrives, Then it is declined `CARD_CLOSED`.
- **AC-CLS-05** Given a card `FROZEN` by `FRAUD`, When the owner closes it, Then it moves to `CLOSING` and the `FRAUD` hold remains on record.
- **AC-CLS-06** Given a card `CLOSED`, When a clearing arrives for an authorization approved before closure, Then the transaction becomes `SETTLED`.
- **AC-CLS-07** Given a card with expiry 03/2027, When the expiry job runs on 2027-04-01, Then it moves to `CLOSING` with `closeReason = EXPIRED` and actor `SYSTEM`.
- **AC-CLS-08** Given Core Banking reports account A closed with one `ACTIVE` card and one `PENDING_ISSUE` card, Then the first goes to `CLOSING` (`ACCOUNT_CLOSED`) and the second to `ISSUE_FAILED` (`ACCOUNT_CLOSED`).
- **AC-CLS-09** Given a card in `CLOSED`, When the owner closes it with a new idempotency key, Then `409 CARD_STATE_CONFLICT`.

### 6.6 Ops: card look-up and history

**FR-OPS-01.** Staff with P11 MUST be able to search cards by exactly one of: `cardId`; `processorCardToken`; `customerId`; `accountId`; or `last4` combined with `customerId` or `accountId` (`last4` alone is rejected with `422 VALIDATION_FAILED` to prevent enumeration). Results are paginated.

**FR-OPS-02.** Staff MUST be able to view the card detail: every Card field (§4.2 — PAN/CVV are never held, so never shown), including all holds with actor, reason, case reference and timestamps, limits, usage and `processorSyncState`.

**FR-OPS-03.** Staff MUST be able to view the card's transactions (same data as §6.4 plus the internal `declineReason`).

**FR-OPS-04.** Staff with P12 MUST be able to view the card history: the chronological list of card-scoped audit events (§10.3) showing actor (type, ID, display name, role), on-behalf-of customer, timestamp, event type, before/after, reason, case reference, channel and outcome — i.e. "who changed what and when". Support and Fraud see events in categories `LIFECYCLE`, `HOLD`, `LIMIT`, `REVEAL`, `PROCESSOR`, `DENIED`; Compliance additionally sees `STAFF_ACCESS`.

**FR-OPS-05.** Every Ops read of card data (search results, card detail, transactions, history) MUST write an audit event `STAFF_CARD_ACCESSED` with the staff ID, role, endpoint, card IDs returned and query parameters (masked, §11.3). Search returning many cards writes one event listing all returned card IDs.

**FR-OPS-06.** Compliance officers MUST be able to query the full audit log across cards with filters (`cardId`, `customerId`, `actorId`, `actorType`, `eventType`, `outcome`, `from`, `to`), export the result as CSV or JSON Lines (asynchronous for > 10 000 events), and request an integrity verification (§10.5) for a time range.

Acceptance criteria:

- **AC-OPS-01** Given a support agent, When they search by `customerId`, Then all that customer's cards are returned with masked data only, and a `STAFF_CARD_ACCESSED` event lists the returned card IDs.
- **AC-OPS-02** Given a search with only `last4`, Then `422 VALIDATION_FAILED`.
- **AC-OPS-03** Given a card frozen by the cardholder, then frozen by fraud, then the cardholder's hold lifted, When a support agent views history, Then three events are shown in order with actor, reason and before/after states.
- **AC-OPS-04** Given a support agent, When they view history, Then no `STAFF_CARD_ACCESSED` events are included; Given a compliance officer, Then they are included.
- **AC-OPS-05** Given a staff user whose `linkedCustomerId` equals the card's `customerId`, When they open the card, Then `403 SELF_ACCESS_FORBIDDEN` and a `DENIED` audit event.
- **AC-OPS-06** Given a support agent, When they call the full audit-log endpoint, Then `403 FORBIDDEN` and a `DENIED` audit event.
- **AC-OPS-07** No Ops response contains a field holding a PAN, CVV or full card number under any name.

### 6.7 Ops: freeze on the customer's behalf (and fraud closure)

**FR-OPF-01.** A support agent MUST be able to place a `SUPPORT` hold and lift a `SUPPORT` hold; a fraud analyst MUST be able to place and lift `FRAUD` holds and lift `SUPPORT` holds (§3.2).

**FR-OPF-02.** Every staff hold placement/lift MUST include `reasonCode`, `reasonText` (10–500 chars) and `caseReference`. Missing → `422 VALIDATION_FAILED`. The audit event records `onBehalfOfCustomerId = card.customerId`.

**FR-OPF-03.** A staff user attempting a hold type outside their permission → `403 HOLD_TYPE_NOT_PERMITTED` (audited as denied).

**FR-OPF-04.** Staff hold placement and lifting take effect immediately exactly as cardholder holds (FR-FRZ-03) and trigger cardholder notifications with bank-generic wording (§6.8) that MUST NOT reveal the hold type or fraud suspicion.

**FR-OPF-05.** Fraud analysts MAY close a card (`POST /v1/ops/cards/{cardId}/close`) with `closeReason = COMPROMISED`, `reasonText`, `caseReference`. `If-Match` is not required for staff close (urgent action; holds and closure are monotonic restrictions). Step-up is satisfied by staff SSO MFA within `staffStepUpMaxAgeSeconds`.

Acceptance criteria:

- **AC-OPF-01** Given an `ACTIVE` card, When a support agent places a `SUPPORT` hold with reason and case reference, Then `status = FROZEN`, the audit event has actor = staff ID, role `SUPPORT_AGENT`, `onBehalfOfCustomerId` = owner, `channel = OPS_CONSOLE`, and the cardholder sees `frozenByBank = true`.
- **AC-OPF-02** Given a support agent, When they try to place or lift a `FRAUD` hold, Then `403 HOLD_TYPE_NOT_PERMITTED`.
- **AC-OPF-03** Given a `SUPPORT` hold, When the cardholder calls unfreeze, Then `409 HOLD_NOT_FOUND` (cardholder cannot lift it).
- **AC-OPF-04** Given a `FRAUD` hold, When a fraud analyst lifts it with `reasonCode = FALSE_POSITIVE`, and no other holds exist, Then `status = ACTIVE` and `ResumeCard` is enqueued.
- **AC-OPF-05** Given a support agent omits `reasonText`, Then `422 VALIDATION_FAILED`.
- **AC-OPF-06** Given a fraud analyst closes a `FROZEN` card, Then `status = CLOSING`, `closeReason = COMPROMISED` and the audit event contains the case reference.
- **AC-OPF-07** Given a compliance officer, When they try to place any hold, Then `403 FORBIDDEN`.

### 6.8 Cardholder notifications

**FR-NTF-01.** The Card Service MUST publish notification requests to the existing Notification Service (push + in-app) for the events below. Delivery is asynchronous from the outbox; notification failure never affects the card operation.

| Notification | Trigger | Content (template parameters) |
|---|---|---|
| `CARD_ISSUED` | → `ACTIVE` from `PENDING_ISSUE` | nickname, last4 |
| `CARD_ISSUE_FAILED` | → `ISSUE_FAILED` | nickname |
| `CARD_FROZEN` | Any hold placed | last4; "by you" if `CARDHOLDER`, else "by the bank — contact support" |
| `CARD_UNFROZEN` | Last hold lifted (→ `ACTIVE`) | last4 |
| `CARD_HOLD_LIFTED_STILL_FROZEN` | A hold lifted but card remains `FROZEN` | last4; "still frozen by the bank" |
| `CARD_LIMITS_CHANGED` | Limits changed | last4; new limits |
| `CARD_CLOSED` | → `CLOSING` (any reason) | last4; reason category (`YOU`, `BANK`, `EXPIRED`, `ACCOUNT_CLOSED`) |
| `CARD_PAYMENT_DECLINED` | Authorization declined with a customer-safe reason in `{LIMIT_EXCEEDED, INSUFFICIENT_FUNDS, CARD_FROZEN}` | last4, merchant name, billing amount, customer-safe reason |

**FR-NTF-02.** Notifications MUST NOT contain PAN, CVV, expiry, staff identities, hold types other than "you"/"bank", or fraud-related wording.

**FR-NTF-03.** Each notification request carries a deterministic idempotency key (`{auditEventId}:{notificationType}`) so the Notification Service can de-duplicate.

Acceptance criteria:

- **AC-NTF-01** Given a fraud hold is placed, Then the cardholder receives `CARD_FROZEN` with the "by the bank" variant and no fraud wording.
- **AC-NTF-02** Given the Notification Service is down, When a card is frozen, Then the freeze succeeds and the notification is delivered after recovery (retried from outbox for up to 24 h).
- **AC-NTF-03** Given an authorization declined for `LIMIT_DAILY_EXCEEDED`, Then `CARD_PAYMENT_DECLINED` with reason `LIMIT_EXCEEDED` is sent.

### 6.9 Reveal card details

**FR-RVL-01.** A cardholder MUST be able to view the full card details (PAN, CVV, expiry) in the app. The Card Service MUST implement this only by requesting a short-lived reveal token from the Processor (`CreateRevealToken`) and returning that token to the authenticated app, which renders the details using the Processor's hosted iframe/SDK. PAN/CVV flow directly Processor → device.

**FR-RVL-02.** Requires step-up authentication, card in `ACTIVE`, or `FROZEN` with only a `CARDHOLDER` hold; rate limited to `revealRateLimitPerCardPerHour`.

**FR-RVL-03.** Returned token TTL is the Processor's TTL capped at `revealTokenMaxTtlSeconds`; the Card Service never persists the token; the audit event records only that a reveal session was created (no token).

Acceptance criteria:

- **AC-RVL-01** Given an `ACTIVE` card and fresh step-up, Then `201` with `revealToken`, `expiresAt` ≤ now + `revealTokenMaxTtlSeconds`, and audit `CARD_DETAILS_REVEAL_REQUESTED` without the token value.
- **AC-RVL-02** Given a card frozen by `SUPPORT`, Then `409 CARD_FROZEN_BY_BANK`.
- **AC-RVL-03** Given 11 reveal requests within an hour (default limit 10), Then the 11th returns `429 RATE_LIMITED` with `Retry-After`.
- **AC-RVL-04** No Card Service log, trace, database row or audit event contains the reveal token or any PAN.

---

## 7. Authorization (transaction) decisioning

### 7.1 Flow

The Processor sends a synchronous authorization request (§8.4) for every purchase attempt. The Card Service
MUST respond `APPROVE` or `DECLINE` (with reason) within `authDecisionTimeoutMs` measured from receipt.

Evaluation order (the first failing check determines the decline reason):

| Step | Check | Decline reason |
|---|---|---|
| 0 | Signature valid and timestamp within tolerance (§8.4) | Reject request `401` (Processor applies its stand-in, which declines — R-AUTH-2) |
| 1 | Card found by `processorCardToken` | `UNKNOWN_CARD` |
| 2 | Status `PENDING_ISSUE` or `ISSUE_FAILED` | `CARD_NOT_ACTIVE` |
| 3 | Status `CLOSING` or `CLOSED` | `CARD_CLOSED` |
| 4 | Status `FROZEN` | `CARD_FROZEN` |
| 5 | Card expiry passed (end of expiry month in `bankTimezone`) | `CARD_EXPIRED` |
| 6 | Billing currency ≠ card currency, or billing amount missing/negative/non-integer | `INVALID_REQUEST` |
| 7 | Zero-amount (verification) authorization → **APPROVE** here without steps 8–10 | — |
| 8 | Limits, using effective limits (§6.3), in order: `billingAmount > PER_TRANSACTION` → `LIMIT_PER_TRANSACTION_EXCEEDED`; `used.DAILY + billingAmount > DAILY` → `LIMIT_DAILY_EXCEEDED`; `used.MONTHLY + billingAmount > MONTHLY` → `LIMIT_MONTHLY_EXCEEDED`. When the effective limit equals the product maximum and the cardholder limit is absent or higher, the reason is `PRODUCT_LIMIT_EXCEEDED` instead. | see left |
| 9 | Core Banking `ReserveFunds(accountId, billingAmount, reservationRef = processorTransactionId)` — atomic check of account status and available balance plus reservation | `ACCOUNT_NOT_ACTIVE` / `INSUFFICIENT_FUNDS` |
| 10 | Commit: record the transaction (`PENDING`), increment usage counters, write audit event — then respond **APPROVE** | — |

Rules:

- R-AUTH-1. **Fail closed.** Any error, timeout of Core Banking (`coreBankingTimeoutMs`), or inability to commit → `DECLINE` with `SYSTEM_ERROR`. If the overall deadline would be exceeded the Card Service responds `DECLINE / SYSTEM_ERROR` before the deadline. If a reservation was created but the commit failed, the Card Service MUST release it (retried via outbox).
- R-AUTH-2. **Processor stand-in** for no-response/timeouts MUST be configured to DECLINE (Q-03).
- R-AUTH-3. **Per-card serialization:** limit evaluation and usage increments for the same card MUST be atomic with respect to concurrent authorizations, so two concurrent authorizations cannot jointly exceed a limit.
- R-AUTH-4. **Idempotency:** an authorization request with an already-processed `processorTransactionId` (and same request type) returns the original decision without re-evaluation or double counting.
- R-AUTH-5. Declined authorizations are recorded as `DECLINED` transactions and audited (`AUTHORIZATION_DECIDED`, §10.3).
- R-AUTH-6. **Incremental authorizations** (same `processorTransactionId`, type `INCREMENTAL`) are evaluated on the increment amount through steps 1–10 and update the existing transaction's `billingAmount`.
- R-AUTH-7. **Advice messages** (authorizations the Processor approved in stand-in, or network-forced) are recorded as received; they are never declined after the fact; usage and reservation are applied; alert `STAND_IN_APPROVAL` if card was not `ACTIVE`.
- R-AUTH-8. Freeze, limit and close changes are visible to the decision from the moment they commit (no caching of card state or limits beyond the committing transaction's visibility).

### 7.2 Subsequent transaction events

| Event (webhook) | Card Service behaviour |
|---|---|
| Clearing for existing transaction | `status → SETTLED`, `billingAmount` = cleared, `settledAt` set; adjust usage (§6.3.3); Core Banking `CaptureReservation(reservationRef, clearedAmount)`. |
| Clearing without prior authorization | Create `SETTLED` transaction; count usage; Core Banking `PostDebit` (A-04). Accepted in any card state. |
| Reversal (full/partial) | Reduce `billingAmount` (full → `status = REVERSED`); adjust usage; Core Banking `ReleaseReservation` (full or partial). |
| Authorization expiry notice | As full reversal. |
| Refund | Create `REFUND` transaction `SETTLED`; Core Banking `PostCredit`. Accepted in any card state. |

All Core Banking calls carry deterministic idempotency references derived from `processorTransactionId` and event ID.

### 7.3 Decline reason codes

| Internal code (Ops/audit) | Customer-safe code (cardholder API & notifications) | Default network response code (ISO 8583; per-Processor mapping is configuration) |
|---|---|---|
| `UNKNOWN_CARD` | — (no customer to show) | `14` Invalid card number |
| `CARD_NOT_ACTIVE` | `CARD_NOT_ACTIVE` | `62` Restricted card |
| `CARD_FROZEN` | `CARD_FROZEN` | `62` Restricted card |
| `CARD_CLOSED` | `CARD_CLOSED` | `62` Restricted card |
| `CARD_EXPIRED` | `CARD_EXPIRED` | `54` Expired card |
| `INVALID_REQUEST` | `DECLINED` | `30` Format error |
| `LIMIT_PER_TRANSACTION_EXCEEDED` | `LIMIT_EXCEEDED` | `61` Exceeds amount limit |
| `LIMIT_DAILY_EXCEEDED` | `LIMIT_EXCEEDED` | `61` Exceeds amount limit |
| `LIMIT_MONTHLY_EXCEEDED` | `LIMIT_EXCEEDED` | `61` Exceeds amount limit |
| `PRODUCT_LIMIT_EXCEEDED` | `LIMIT_EXCEEDED` | `61` Exceeds amount limit |
| `INSUFFICIENT_FUNDS` | `INSUFFICIENT_FUNDS` | `51` Insufficient funds |
| `ACCOUNT_NOT_ACTIVE` | `DECLINED` | `05` Do not honour |
| `SYSTEM_ERROR` | `DECLINED` | `91` Issuer unavailable |

### 7.4 Acceptance criteria

- **AC-AUTH-01** Given an `ACTIVE` card, no cardholder limits, sufficient balance, When an authorization of `2500` EUR arrives, Then `APPROVE` within `authDecisionTimeoutMs`, a `PENDING` transaction is recorded, daily and monthly usage increase by `2500`, and a reservation exists in Core Banking.
- **AC-AUTH-02** Given Core Banking does not respond within `coreBankingTimeoutMs`, Then `DECLINE / SYSTEM_ERROR`, no usage counted, and any created reservation is released.
- **AC-AUTH-03** Given `DAILY = 10000`, used `0`, When two authorizations of `6000` arrive concurrently, Then exactly one is approved.
- **AC-AUTH-04** Given the same authorization request delivered twice, Then the same decision is returned and usage counted once.
- **AC-AUTH-05** Given a `FROZEN` card, Then `DECLINE / CARD_FROZEN` and Core Banking is not called.
- **AC-AUTH-06** Given an unknown token, Then `DECLINE / UNKNOWN_CARD` and alert metric incremented.
- **AC-AUTH-07** Given an invalid webhook signature, Then `401` and audit event `PROCESSOR_WEBHOOK_REJECTED`.
- **AC-AUTH-08** Given a zero-amount authorization on an `ACTIVE` card, Then `APPROVE`, no reservation, no usage.
- **AC-AUTH-09** Given no cardholder limit and `productMaximum.PER_TRANSACTION[EUR] = 500000`, When an authorization of `500001` arrives, Then `DECLINE / PRODUCT_LIMIT_EXCEEDED`.
- **AC-AUTH-10** Given a stand-in approval advice for a `FROZEN` card, Then the transaction is recorded as `PENDING`, usage counted, reservation created, and alert `STAND_IN_APPROVAL` raised.

---

## 8. Card processor integration

The Processor is abstracted behind a **Processor Adapter** boundary inside the Card Service. The capabilities
below are required of any Processor; concrete endpoint/field mapping is part of adapter configuration and
MUST NOT leak Processor-specific identifiers into the domain model except `processorCardToken` and
`processorTransactionId`.

### 8.1 Data boundary

- The Card Service receives from the Processor only: card token, last4, expiry month/year, network, status, transaction data (amounts, merchant data, IDs, timestamps) and reveal tokens.
- The Adapter MUST reject (and alert on, without logging the value) any inbound payload field whose value matches a PAN pattern (13–19 digits passing the Luhn check) outside the allowed fields `last4`; such payloads are processed with the offending field dropped.

### 8.2 Outbound commands

| Command | Input | Output | Idempotency | Definitive failures |
|---|---|---|---|---|
| `CreateCard` | card `id` (as reference), Processor cardholder reference for customer, currency, requested validity | token, last4, expiryMonth, expiryYear, network | card `id` | Processor rejects (e.g., invalid cardholder, program limits) |
| `SuspendCard` | token | status | `{cardId}:{version}:suspend` | token unknown |
| `ResumeCard` | token | status | `{cardId}:{version}:resume` | token unknown, card closed at Processor |
| `CloseCard` | token | status | `{cardId}:close` | token unknown (treated as success if Processor confirms the card does not exist / is closed) |
| `CreateRevealToken` | token | reveal token, TTL | none (synchronous, not retried) | card not active at Processor |
| `GetCard` | token | status, last4, expiry | read | — |
| `ListCards` | page cursor | cards with token, status, last4, expiry | read | — |

Processor cardholder reference: the Adapter MUST create/lookup a Processor cardholder record per customer using only the data the Processor contractually requires (name and billing address from Core Banking; A-09) and store only the Processor's cardholder reference.

### 8.3 Delivery, retries and sync state

- R-PRC-1. All state-changing Processor commands (`CreateCard`, `SuspendCard`, `ResumeCard`, `CloseCard`) are written to a transactional outbox in the same database transaction as the triggering card change, and delivered by a worker.
- R-PRC-2. Retries on transient failures (timeouts, connection errors, HTTP 408/429/5xx): exponential backoff starting at `processorRetryBaseMs`, factor 2, full jitter, capped at `processorRetryMaxDelayMs`; for `CreateCard` until `issueRetryWindow`; for others until `processorSyncRetryWindow`, after which `processorSyncState = FAILED` and alert `PROCESSOR_SYNC_FAILED` is raised; retries then continue hourly until success or manual resolution.
- R-PRC-3. Commands for the same card are delivered in commit order; a later command supersedes an earlier undelivered one when the end state makes it redundant (e.g., pending `SuspendCard` followed by `CloseCard` → only `CloseCard` needs delivery). The desired Processor status is always derived from the current local state: `ACTIVE` → active; `FROZEN` → suspended; `CLOSING`/`CLOSED` → closed.
- R-PRC-4. `processorSyncState` is `PENDING` while a command is outstanding, `IN_SYNC` when the Processor acknowledged the desired status, `FAILED` per R-PRC-2.
- R-PRC-5. Outbound timeouts: `processorCommandTimeoutMs` per attempt.

### 8.4 Inbound webhooks

| Webhook | Sync? | Purpose |
|---|---|---|
| `authorization.request` | synchronous (decision in response) | §7 |
| `authorization.advice` | async | stand-in / forced approvals (R-AUTH-7) |
| `transaction.cleared` / `transaction.reversed` / `transaction.refund` / `authorization.expired` | async | §7.2 |
| `card.issued` (if the Processor issues asynchronously) | async | `ISSUE_SUCCEEDED` / `ISSUE_REJECTED` |
| `card.status_changed` | async | `CLOSE_CONFIRMED`, `PROCESSOR_REPORTED_*` |

Rules:

- R-WH-1. Every webhook MUST be authenticated by the Processor's signature scheme (HMAC-SHA-256 over the raw body with a shared secret, or the Processor's asymmetric equivalent) and a timestamp within `webhookTimestampToleranceSeconds`; failure → `401`, no processing, audit event `PROCESSOR_WEBHOOK_REJECTED`. Transport is TLS 1.2+; source IP allow-listing SHOULD be applied in addition.
- R-WH-2. Async webhooks are de-duplicated by Processor event ID (retained `webhookDedupRetentionDays`); duplicates return `200` without reprocessing.
- R-WH-3. Async webhooks return `2xx` only after the event is durably persisted (inbox); processing happens from the inbox, with retry; failed processing after `inboxMaxAttempts` goes to a dead-letter queue with alert `WEBHOOK_PROCESSING_FAILED`.
- R-WH-4. Out-of-order events are tolerated: transaction events are applied by lifecycle (e.g., a clearing received before its authorization creates the transaction as `SETTLED`; the later authorization record only fills `authorizedAt`). Card status events apply per §5.3 regardless of order (they are monotonic or ignored).
- R-WH-5. Webhook secrets support rotation with two active secrets.

### 8.5 Reconciliation

**FR-REC-01.** A daily job at `reconciliationTime` (`bankTimezone`) MUST compare all cards known to the Card Service (non-terminal, plus cards closed in the last 7 days) with the Processor's `ListCards`.

| Mismatch | Action |
|---|---|
| Processor active, ours `FROZEN`/`CLOSING`/`CLOSED`/`ISSUE_FAILED` | Apply `PROCESSOR_REPORTED_ACTIVE` (re-send command); alert |
| Processor suspended, ours `ACTIVE` | Apply `PROCESSOR_REPORTED_SUSPENDED`; alert |
| Processor closed, ours non-terminal | Apply `PROCESSOR_REPORTED_CLOSED`; alert |
| last4/expiry differ | Alert `PROCESSOR_DATA_MISMATCH` (no auto-change) |
| Card at Processor unknown to us | Alert `ORPHAN_PROCESSOR_CARD` (manual handling; no auto-close) |
| Ours `PENDING_ISSUE` older than `issueRetryWindow` + 1 h | Apply `ISSUE_REJECTED` (`PROCESSOR_UNAVAILABLE`) if Processor has no such card; else `ISSUE_SUCCEEDED` |

**FR-REC-02.** A daily transaction reconciliation compares the Processor's settlement report totals (count and sum of billing amounts per card currency, per day) with `SETTLED` transactions; any difference raises `SETTLEMENT_MISMATCH` with the list of differing `processorTransactionId`s.

**FR-REC-03.** Reconciliation actions are audited with actor `SYSTEM` and `channel = RECONCILIATION`.

Acceptance criteria:

- **AC-REC-01** Given a card `FROZEN` locally and active at the Processor, When reconciliation runs, Then `SuspendCard` is re-sent, the local state is unchanged and `PROCESSOR_STATE_DRIFT` is raised.
- **AC-REC-02** Given a card `ACTIVE` locally and closed at the Processor, Then the card becomes `CLOSED` with `closeReason = PROCESSOR_CLOSED` and the cardholder is notified.
- **AC-REC-03** Given a settlement report missing one transaction we hold as `SETTLED`, Then `SETTLEMENT_MISMATCH` is raised naming it.

### 8.6 Failure modes

| Failure | Behaviour |
|---|---|
| Processor down during create | Card stays `PENDING_ISSUE`, retried; `ISSUE_FAILED` after `issueRetryWindow`. |
| Processor down during freeze/close | Local change committed and effective (our auth decisions decline); command retried; alert after window. |
| Processor down during reveal | `503 PROCESSOR_UNAVAILABLE`; no retry by server; client may retry. |
| Card Service down during authorization | Processor stand-in declines (R-AUTH-2). |
| Core Banking down during authorization | Decline `SYSTEM_ERROR`. |
| Core Banking down during create | `503 DEPENDENCY_UNAVAILABLE`; no card created. |
| Duplicate / out-of-order webhooks | De-duplicated / tolerated (R-WH-2, R-WH-4). |
| Webhook signature invalid | `401`, audited, alert if rate > threshold. |
| Audit store unavailable | Card DB + outbox still commit atomically (audit rows live in the Card DB first); shipping to the WORM store retries; alert if lag > `auditShippingMaxLagSeconds`. |

---

## 9. API contract

### 9.1 Conventions

- REST over HTTPS (TLS 1.2+), JSON (`application/json; charset=utf-8`), base path `/v1`. Field names `camelCase`. Enums upper snake case. Unknown request fields → `422 VALIDATION_FAILED`.
- Every response carries `X-Request-Id` (echoed from request if a valid UUID was supplied, else generated); this ID is recorded in audit events.
- Money fields are objects `{ "amount": <integer minor units>, "currency": "<ISO 4217>" }`.
- Timestamps are ISO 8601 UTC with milliseconds, e.g. `2026-12-06T10:15:30.123Z`.
- Cardholder endpoints authenticate with the customer bearer token; `/v1/ops/*` with staff tokens; `/v1/processor/*` with webhook signatures. A token of the wrong audience on an endpoint → `401 UNAUTHENTICATED`.
- Cardholder endpoints accept the `X-Channel` header with `MOBILE_APP` or `WEB_APP` (default `MOBILE_APP` if absent); recorded as audit `channel`.

### 9.2 Card representation (cardholder view)

| Field | Type | Notes |
|---|---|---|
| `id` | UUID | |
| `accountId` | UUID | |
| `status` | enum | Actual state. |
| `displayStatus` | enum | `PENDING`, `ACTIVE`, `FROZEN`, `CLOSED`, `FAILED` (`CLOSING` → `CLOSED`, `ISSUE_FAILED` → `FAILED`, `PENDING_ISSUE` → `PENDING`). |
| `nickname` | string \| null | |
| `last4`, `expiryMonth`, `expiryYear`, `network` | | Null until issued. |
| `currency` | string | |
| `frozenByYou` | boolean | `CARDHOLDER` hold present. |
| `frozenByBank` | boolean | Any `SUPPORT` or `FRAUD` hold present (types not disclosed). |
| `limits` | array of LimitView | One entry per type, always three entries. |
| `closeReason` | enum \| null | Customer-safe: `YOU`, `BANK`, `EXPIRED`, `ACCOUNT_CLOSED` (`COMPROMISED`/`PROCESSOR_CLOSED` → `BANK`). |
| `createdAt`, `issuedAt`, `closedAt` | timestamp \| null | `closedAt` = `closeRequestedAt` for display. |
| `version` | integer | Also returned as `ETag: "<version>"`. |

LimitView: `type`, `cardholderLimit` (Money \| null), `productMaximum` (Money), `effectiveLimit` (Money), `cappedByProduct` (boolean), and for `DAILY`/`MONTHLY`: `used` (Money), `remaining` (Money), `windowEnd` (timestamp).

Ops view (§9.4) adds: `customerId`, `processorCardToken`, full `freezeHolds` (all FreezeHold fields), internal `closeReason`, `issueFailureReason`, `closeRequestedAt`, `processorSyncState`.

### 9.3 Cardholder endpoints

| Method & path | Purpose | Request | Success | Errors (besides common) | Headers required |
|---|---|---|---|---|---|
| `POST /v1/cards` | Create card (§6.1) | `accountId`, `nickname?`, `limits?` [{`type`, `amount`}] | `202` Card | `VALIDATION_FAILED`, `ACCOUNT_NOT_FOUND`, `CUSTOMER_NOT_ELIGIBLE`, `ACCOUNT_NOT_ELIGIBLE`, `CURRENCY_NOT_SUPPORTED`, `CARD_LIMIT_REACHED`, `LIMIT_EXCEEDS_PRODUCT_MAXIMUM`, `DEPENDENCY_UNAVAILABLE` | `Idempotency-Key` |
| `GET /v1/cards` | List own cards | query: `accountId?`, `status?` (multi), `cursor?`, `limit?` | `200` page of Card | `VALIDATION_FAILED` | — |
| `GET /v1/cards/{cardId}` | Get card | — | `200` Card + `ETag` | `CARD_NOT_FOUND` | — |
| `POST /v1/cards/{cardId}/freeze` | Place `CARDHOLDER` hold | `reasonCode?` | `200` Card | `CARD_NOT_FOUND`, `CARD_STATE_CONFLICT`, `HOLD_ALREADY_EXISTS`, `VERSION_CONFLICT` | `Idempotency-Key`; `If-Match` optional |
| `POST /v1/cards/{cardId}/unfreeze` | Lift `CARDHOLDER` hold | — | `200` Card | `CARD_NOT_FOUND`, `CARD_STATE_CONFLICT`, `HOLD_NOT_FOUND`, `VERSION_CONFLICT` | `Idempotency-Key`; `If-Match` optional |
| `PUT /v1/cards/{cardId}/limits` | Replace limits (§6.3) | `limits`: [{`type`, `amount`}] (0–3 items) | `200` Card | `CARD_NOT_FOUND`, `CARD_STATE_CONFLICT`, `VALIDATION_FAILED`, `LIMIT_EXCEEDS_PRODUCT_MAXIMUM`, `VERSION_CONFLICT`, `PRECONDITION_REQUIRED` | `Idempotency-Key`, `If-Match` |
| `GET /v1/cards/{cardId}/transactions` | List transactions | query: `status?` (multi), `from?`, `to?`, `cursor?`, `limit?` | `200` page of Transaction | `CARD_NOT_FOUND`, `VALIDATION_FAILED` | — |
| `GET /v1/cards/{cardId}/transactions/{transactionId}` | Get transaction | — | `200` Transaction | `CARD_NOT_FOUND`, `TRANSACTION_NOT_FOUND` | — |
| `POST /v1/cards/{cardId}/reveal-sessions` | Reveal details (§6.9) | — | `201` {`revealToken`, `expiresAt`, `processorSdkConfig`} | `CARD_NOT_FOUND`, `CARD_STATE_CONFLICT`, `CARD_FROZEN_BY_BANK`, `STEP_UP_REQUIRED`, `RATE_LIMITED`, `PROCESSOR_UNAVAILABLE` | `Idempotency-Key` |
| `POST /v1/cards/{cardId}/close` | Close (§6.5) | `reasonCode?` | `202` Card | `CARD_NOT_FOUND`, `CARD_STATE_CONFLICT`, `STEP_UP_REQUIRED`, `VERSION_CONFLICT`, `PRECONDITION_REQUIRED` | `Idempotency-Key`, `If-Match` |

Transaction representation (cardholder): `id`, `type`, `status`, `merchantName`, `merchantCategoryCode`, `merchantCountry`, `transactionAmount`, `billingAmount`, `declineReason` (customer-safe code), `authorizedAt`, `settledAt`. Ops adds `processorTransactionId` and internal `declineReason`.

`reveal-sessions` responses carry `Cache-Control: no-store`. The idempotency layer MUST NOT store the reveal token: a replay with the same key returns `409 IDEMPOTENCY_KEY_REUSED` instead of the stored body.

### 9.4 Ops endpoints

All Ops endpoints require a staff token and apply §3.2 and R-RBAC-2. All writes require `reasonCode`, `reasonText`, `caseReference`.

| Method & path | Purpose | Permission | Request | Success | Errors (besides common) |
|---|---|---|---|---|---|
| `GET /v1/ops/cards` | Search (§6.6) | P11 | query: one selector per FR-OPS-01, `cursor?`, `limit?` | `200` page of Ops Card | `VALIDATION_FAILED`, `SELF_ACCESS_FORBIDDEN` (if any result is the caller's own; the whole request is denied) |
| `GET /v1/ops/cards/{cardId}` | Card detail | P2 | — | `200` Ops Card | `CARD_NOT_FOUND`, `SELF_ACCESS_FORBIDDEN` |
| `GET /v1/ops/cards/{cardId}/transactions` | Transactions | P10 | as cardholder | `200` page | `CARD_NOT_FOUND`, `SELF_ACCESS_FORBIDDEN` |
| `GET /v1/ops/cards/{cardId}/history` | Card history | P12 | query: `eventType?`, `from?`, `to?`, `cursor?`, `limit?` | `200` page of AuditEvent (filtered by role per FR-OPS-04) | `CARD_NOT_FOUND`, `SELF_ACCESS_FORBIDDEN` |
| `POST /v1/ops/cards/{cardId}/holds` | Place hold | P5/P7 | `type` (`SUPPORT`\|`FRAUD`), `reasonCode`, `reasonText`, `caseReference` | `200` Ops Card | `HOLD_TYPE_NOT_PERMITTED`, `HOLD_ALREADY_EXISTS`, `CARD_STATE_CONFLICT`, `VALIDATION_FAILED`, `SELF_ACCESS_FORBIDDEN` |
| `POST /v1/ops/cards/{cardId}/holds/{holdType}/lift` | Lift hold | P6/P7 | `reasonCode`, `reasonText`, `caseReference` | `200` Ops Card | `HOLD_TYPE_NOT_PERMITTED`, `HOLD_NOT_FOUND`, `CARD_STATE_CONFLICT`, `VALIDATION_FAILED`, `SELF_ACCESS_FORBIDDEN` |
| `POST /v1/ops/cards/{cardId}/close` | Fraud closure | P9 (Fraud) | `reasonText`, `caseReference` (`closeReason` fixed to `COMPROMISED`) | `202` Ops Card | `CARD_STATE_CONFLICT`, `STEP_UP_REQUIRED`, `VALIDATION_FAILED`, `SELF_ACCESS_FORBIDDEN` |
| `GET /v1/ops/audit-events` | Full audit log | P13 | filters per FR-OPS-06, `cursor?`, `limit?` | `200` page of AuditEvent | `VALIDATION_FAILED` |
| `POST /v1/ops/audit-exports` | Export audit log | P13 | filters, `format` (`CSV`\|`JSONL`) | `202` {`exportId`} | `VALIDATION_FAILED` |
| `GET /v1/ops/audit-exports/{exportId}` | Export status / download link (expires in 15 min) | P13 | — | `200` {`status`, `downloadUrl?`, `sha256?`} | `EXPORT_NOT_FOUND` |
| `POST /v1/ops/audit-integrity-checks` | Verify hash chains (§10.5) | P14 | `from`, `to`, `cardId?` | `202` {`checkId`} | `VALIDATION_FAILED` |
| `GET /v1/ops/audit-integrity-checks/{checkId}` | Verification result | P14 | — | `200` {`status`, `eventsChecked`, `firstBrokenEventId?`} | `CHECK_NOT_FOUND` |

All Ops writes require `Idempotency-Key`; `If-Match` is optional for Ops writes (honoured if present).

### 9.5 Pagination

Cursor-based. Query `limit` (default 20, min 1, max 100) and `cursor` (opaque, from the previous response). Response: `{ "items": [...], "nextCursor": "<string|null>" }`. Cursors encode the sort key and ID (stable under inserts), expire after 24 h (`422 INVALID_CURSOR`). Total counts are not returned.

### 9.6 Idempotency

- Every `POST`/`PUT` (cardholder and Ops) requires `Idempotency-Key` (UUID). Missing → `400 IDEMPOTENCY_KEY_REQUIRED`.
- Scope: (authenticated principal, HTTP method, path). Retained for `idempotencyKeyTtlHours`.
- Same key + same request body hash → the original status code and body are replayed (except reveal, §9.3). Same key + different body → `422 IDEMPOTENCY_KEY_REUSED`. Same key while the first request is still executing → `409 IDEMPOTENCY_IN_PROGRESS`.
- Replays do not create new audit events for the state change; they write nothing.
- Error responses `4xx` caused by validation are stored and replayed; `5xx` responses are not stored (the client may retry with the same key).

### 9.7 Optimistic concurrency

- Card responses include `ETag: "<version>"` and the `version` field.
- `If-Match: "<version>"` is **required** on `PUT /limits` and cardholder `POST /close` (missing → `428 PRECONDITION_REQUIRED`), optional on hold operations and Ops writes.
- Mismatch → `412 VERSION_CONFLICT` with `details.currentVersion`; no change is made.

### 9.8 Error format

```
{
  "error": {
    "code": "CARD_STATE_CONFLICT",
    "message": "Human-readable, non-sensitive English message.",
    "requestId": "0193a7c2-...",
    "details": { "currentStatus": "CLOSING" }
  }
}
```

`message` is for logs/developers and MUST NOT include sensitive data; clients localise from `code`.

### 9.9 Error code catalogue

| Code | HTTP | Meaning / `details` |
|---|---|---|
| `VALIDATION_FAILED` | 422 | Invalid request. `details`: `field`, `rule` (e.g., `REQUIRED`, `FORMAT`, `RANGE`, `LIMIT_ORDERING`, `DUPLICATE_TYPE`, `CURRENCY_MISMATCH`, `PAN_LIKE_CONTENT`, `UNKNOWN_FIELD`). |
| `UNAUTHENTICATED` | 401 | Missing/invalid/expired token, or wrong audience. |
| `STEP_UP_REQUIRED` | 401 | Step-up missing or older than allowed. `details.maxAgeSeconds`. Header `WWW-Authenticate` indicates required `acr`. |
| `FORBIDDEN` | 403 | Role lacks permission. |
| `HOLD_TYPE_NOT_PERMITTED` | 403 | Staff role may not place/lift this hold type. |
| `SELF_ACCESS_FORBIDDEN` | 403 | Segregation of duties (R-RBAC-2). |
| `CARD_NOT_FOUND` | 404 | Card absent or not owned by caller. |
| `ACCOUNT_NOT_FOUND` | 404 | Account absent or caller not entitled. |
| `TRANSACTION_NOT_FOUND` | 404 | |
| `EXPORT_NOT_FOUND` | 404 | |
| `CHECK_NOT_FOUND` | 404 | |
| `CARD_STATE_CONFLICT` | 409 | Command not allowed in current state. `details.currentStatus`. |
| `HOLD_ALREADY_EXISTS` | 409 | `details.holdType`. |
| `HOLD_NOT_FOUND` | 409 | `details.holdType`. |
| `CARD_FROZEN_BY_BANK` | 409 | Reveal blocked by a bank hold. |
| `IDEMPOTENCY_IN_PROGRESS` | 409 | |
| `IDEMPOTENCY_KEY_REQUIRED` | 400 | |
| `IDEMPOTENCY_KEY_REUSED` | 422 | |
| `INVALID_CURSOR` | 422 | |
| `PRECONDITION_REQUIRED` | 428 | `If-Match` missing where required. |
| `VERSION_CONFLICT` | 412 | `details.currentVersion`. |
| `CUSTOMER_NOT_ELIGIBLE` | 422 | |
| `ACCOUNT_NOT_ELIGIBLE` | 422 | `details.accountStatus`. |
| `CURRENCY_NOT_SUPPORTED` | 422 | `details.currency`. |
| `CARD_LIMIT_REACHED` | 422 | `details.scope` (`ACCOUNT`\|`CUSTOMER`), `details.max`. |
| `LIMIT_EXCEEDS_PRODUCT_MAXIMUM` | 422 | `details.type`, `details.productMaximum` (Money). |
| `RATE_LIMITED` | 429 | Header `Retry-After` (seconds). |
| `PROCESSOR_UNAVAILABLE` | 503 | Synchronous Processor call failed (reveal only). |
| `DEPENDENCY_UNAVAILABLE` | 503 | Core Banking or another dependency unavailable. Header `Retry-After`. |
| `INTERNAL_ERROR` | 500 | Unexpected error; no details. |

### 9.10 Processor-facing endpoints

| Method & path | Purpose | Response |
|---|---|---|
| `POST /v1/processor/webhooks/authorizations` | Authorization requests (sync) and advices | `200` with decision `{ decision: APPROVE\|DECLINE, declineReason?, networkResponseCode, approvedAmount? }`; `401` on signature failure |
| `POST /v1/processor/webhooks/events` | All async events | `200` after durable persist (incl. duplicates); `401` on signature failure; `5xx` if not persisted (Processor retries) |

Exact Processor payload mapping is defined in the Adapter configuration for the chosen Processor (Q-01).

---

## 10. Audit and compliance

### 10.1 Principles

- R-AUD-1. **Every state change is audited**: every committed change to a Card (status, hold, limit, any field) MUST have exactly one audit event written in the **same database transaction**. If the audit row cannot be written, the change MUST NOT commit.
- R-AUD-2. **Denied and failed attempts** are audited (`outcome = DENIED` or `FAILED`) in a separate transaction.
- R-AUD-3. **Staff read access** to card data is audited (`STAFF_CARD_ACCESSED`). Cardholder reads are not individually audited (application access logs suffice).
- R-AUD-4. **Append-only**: no API, role or service account can update or delete audit events. The audit table permits insert and select only for the Card Service identity. Events are shipped via the transactional outbox to an external WORM (write-once-read-many) store within `auditShippingMaxLagSeconds`.
- R-AUD-5. **Tamper evidence**: hash chain per card plus daily anchors (§10.5).
- R-AUD-6. **No sensitive data**: audit events never contain PAN, CVV, reveal tokens, bearer tokens, webhook signatures or secrets; masking rules §11.3 apply.
- R-AUD-7. Audit events are retained for `dataRetentionYears` after card closure (or after `ISSUE_FAILED`), then deleted only by a compliance-approved retention process that itself writes an audit record (Q-04).

### 10.2 AuditEvent schema

| Field | Type | Notes |
|---|---|---|
| `eventId` | UUID | |
| `chainKey` | string | `card:{cardId}` for card-scoped events; `global` for events without a card (e.g., audit-log queries, rejected webhooks with unknown card). |
| `sequenceNumber` | integer | Monotonic per `chainKey`, starting at 1, no gaps. |
| `occurredAt` | timestamp | Commit time of the change (UTC, ms). |
| `eventType` | enum | §10.3. |
| `category` | enum | `LIFECYCLE`, `HOLD`, `LIMIT`, `REVEAL`, `PROCESSOR`, `AUTHORIZATION`, `DENIED`, `STAFF_ACCESS`, `AUDIT_ACCESS`. |
| `outcome` | enum | `SUCCESS`, `DENIED`, `FAILED`. |
| `cardId` | UUID \| null | |
| `accountId` | UUID \| null | |
| `customerId` | UUID \| null | Card owner. |
| `actorType` | enum | `CUSTOMER`, `STAFF`, `SYSTEM`, `PROCESSOR`. |
| `actorId` | string | Customer ID, staff user ID, system component name, or `processor`. |
| `actorRole` | enum \| null | Role code (§3.1) for STAFF; `CARDHOLDER` for CUSTOMER. |
| `onBehalfOfCustomerId` | UUID \| null | Set for every STAFF action on a card. |
| `channel` | enum | `MOBILE_APP`, `WEB_APP`, `OPS_CONSOLE`, `PROCESSOR_WEBHOOK`, `SYSTEM_JOB`, `RECONCILIATION`. |
| `requestId` | UUID \| null | `X-Request-Id`. |
| `idempotencyKey` | string \| null | |
| `sourceIp` | string \| null | Client IP for CUSTOMER/STAFF. |
| `userAgent` | string \| null | Truncated to 256 chars. |
| `before` | object \| null | Snapshot of changed fields before (status, holds, limits, closeReason, etc.). |
| `after` | object \| null | Snapshot after. |
| `reasonCode` | string \| null | |
| `reasonText` | string \| null | |
| `caseReference` | string \| null | |
| `errorCode` | string \| null | For DENIED/FAILED. |
| `metadata` | object | Event-specific, non-sensitive fields (e.g., `holdType`, `processorEventId`, `declineReason`, `billingAmount`, returned card IDs for access events). |
| `previousHash` | string | Hex SHA-256 of the previous event in the chain; 64 zeros for sequence 1. |
| `hash` | string | Hex SHA-256 over the canonical serialization (RFC 8785 JSON Canonicalization Scheme) of all fields above except `hash`. |

### 10.3 Auditable actions

| Event type | Category | Trigger |
|---|---|---|
| `CARD_CREATED` | LIFECYCLE | §6.1 success (→ `PENDING_ISSUE`) |
| `CARD_ISSUED` | LIFECYCLE | → `ACTIVE` |
| `CARD_ISSUE_FAILED` | LIFECYCLE | → `ISSUE_FAILED` |
| `CARD_HOLD_PLACED` | HOLD | Any hold placed (incl. System) |
| `CARD_HOLD_LIFTED` | HOLD | Any hold lifted |
| `CARD_LIMITS_CHANGED` | LIMIT | Limits replaced |
| `CARD_CLOSE_REQUESTED` | LIFECYCLE | → `CLOSING` (any actor) |
| `CARD_CLOSED` | LIFECYCLE | → `CLOSED` |
| `CARD_DETAILS_REVEAL_REQUESTED` | REVEAL | Reveal session created |
| `PROCESSOR_COMMAND_SENT` / `PROCESSOR_COMMAND_FAILED` | PROCESSOR | Each Processor command outcome (final success, or transition to `FAILED` sync state) |
| `PROCESSOR_STATE_DRIFT` | PROCESSOR | Mismatch detected (webhook or reconciliation) |
| `PROCESSOR_WEBHOOK_REJECTED` | PROCESSOR | Signature/timestamp failure |
| `AUTHORIZATION_DECIDED` | AUTHORIZATION | Each authorization decision (approve/decline, reason, billing amount, `processorTransactionId`) |
| `ACCESS_DENIED` | DENIED | Any user request rejected for authorization, state or validation reasons on a card-mutating or Ops endpoint |
| `STAFF_CARD_ACCESSED` | STAFF_ACCESS | Any Ops read of card data |
| `AUDIT_LOG_QUERIED` / `AUDIT_LOG_EXPORTED` / `AUDIT_INTEGRITY_CHECKED` | AUDIT_ACCESS | Compliance audit access |

Transaction clearings/reversals/refunds are recorded in `CardTransaction` and processor inbox records (retained equally), not as audit events, because they do not change card state (A-12).

### 10.4 Acceptance criteria

- **AC-AUD-01** Given any successful state change, Then exactly one audit event exists with matching before/after and the card's `version` after the change in `metadata.cardVersion`.
- **AC-AUD-02** Given the audit insert fails in the transaction, Then the card change is rolled back and the API returns `500 INTERNAL_ERROR`.
- **AC-AUD-03** Given any service identity, When it attempts UPDATE or DELETE on audit records, Then the database rejects it.
- **AC-AUD-04** Given a support agent placed a hold, When compliance views the history, Then actor ID, role, on-behalf-of customer, reason, case reference, request ID, channel, source IP and timestamps are present.
- **AC-AUD-05** Given a cardholder tries to unfreeze a fraud hold, Then an `ACCESS_DENIED` event with `errorCode = HOLD_NOT_FOUND` exists.
- **AC-AUD-06** Given an event in a card chain was altered, When an integrity check covers it, Then the check reports `BROKEN` with `firstBrokenEventId`.
- **AC-AUD-07** No audit event field matches a PAN pattern (13–19 digits passing Luhn).

### 10.5 Integrity verification

- Each card-scoped event's `hash` chains to the previous event of the same card (`previousHash`).
- Daily at `auditAnchorTime`, a System job computes an **anchor**: SHA-256 over the sorted list of (`chainKey`, latest `sequenceNumber`, latest `hash`) for all chains changed that day, plus the previous anchor's hash; the anchor is written to the WORM store and is itself an audit event in the `global` chain.
- Integrity check (P14) recomputes hashes for events in the range, verifies sequence continuity, `previousHash` links and that chain heads match the anchors; result `VALID` or `BROKEN` with the first failing event.

---

## 11. Security and privacy

### 11.1 PCI DSS scope

- The Card Service, its database, logs and the Ops Console MUST stay out of cardholder-data scope: they never store, process or transmit PAN or CVV. The only sensitive authentication data path is Processor → cardholder device (reveal SDK/iframe).
- The mobile/web client integrates the Processor reveal SDK such that PAN/CVV are never accessible to the bank's application code, analytics, crash reporting or screenshots (app MUST set secure-screen flags on the reveal view where the platform supports it).

### 11.2 Data classification

| Class | Data | Rules |
|---|---|---|
| **Prohibited** | PAN, CVV, PIN, track data, reveal tokens (beyond the response) | Never stored or logged; detection triggers alert (§8.1). |
| **Confidential** | Processor card token, customer/account IDs, transaction merchant data and amounts, reason texts, IPs | Encrypted at rest and in transit; access via RBAC only; logs use IDs not names. |
| **Internal** | last4, expiry, network, status, limits | May be displayed to authorised users; logs may include last4. |

### 11.3 Masking and logging

- Application logs, traces and metrics MUST NOT contain: PAN/CVV (never present), processor card token (log only the first 4 and last 4 characters), customer names, addresses, reason texts, reveal tokens, bearer tokens, webhook signatures or secrets.
- Displays show cards as `•••• 1234`.
- Ops search query parameters containing a `processorCardToken` are stored in audit metadata in masked form.
- A log scrubber MUST redact any 13–19 digit Luhn-valid sequence before emission as a last line of defence.

### 11.4 Authentication

- **Cardholders:** existing customer IdP; access tokens ≤ 15 minutes. **Step-up** required for reveal and close: token claim `acr` at the configured strong level and `auth_time` within `stepUpMaxAgeSeconds` (default 300).
- **Staff:** corporate SSO with phishing-resistant MFA; session ≤ `staffSessionMaxHours`; fraud close requires MFA within `staffStepUpMaxAgeSeconds`; staff access only from the corporate network / managed devices (enforced at the gateway).
- **Service-to-service:** mTLS or workload identity; Core Banking calls use a dedicated Card Service identity with least privilege (reserve/release/capture/post for card transactions; read account status and currency).
- **Processor:** outbound with Processor-issued credentials stored in the secrets manager; inbound webhooks per R-WH-1.

### 11.5 Least privilege and access reviews

- Role assignment is managed in the IdP; the Card Service holds no role data of its own.
- Database credentials: the Card Service runtime identity has no DDL rights and no UPDATE/DELETE on audit tables; human database access to production requires break-glass with its own audit trail outside this system.
- Quarterly access recertification of staff roles is a process requirement for the IdP owners (not implemented by the Card Service).

### 11.6 Privacy

- Personal data minimisation: the Card Service stores IDs, not names/addresses (those are fetched from Core Banking when needed for Processor cardholder creation and not persisted).
- Data subject access requests are served from the cardholder API and audit export; erasure is subject to regulatory retention (Q-04).

---

## 12. Non-functional requirements

| ID | Requirement | Target |
|---|---|---|
| NFR-01 | Authorization decision latency (receipt → response, incl. Core Banking) | p99 ≤ 300 ms; hard deadline `authDecisionTimeoutMs` (1500 ms) |
| NFR-02 | Authorization path availability | ≥ 99.95 % monthly |
| NFR-03 | Cardholder & Ops API availability | ≥ 99.9 % monthly |
| NFR-04 | API latency (reads / writes, excluding async Processor work) | p95 ≤ 300 ms / ≤ 500 ms |
| NFR-05 | Freeze/close effective on authorization path | Immediately on commit (R-AUTH-8) |
| NFR-06 | Processor sync after local change | p95 ≤ 10 s when Processor healthy |
| NFR-07 | Consistency | Card state, holds, limits, usage, audit rows and outbox entries are strongly consistent (single ACID transaction per command). Read models used for Ops search MAY lag ≤ 5 s; Ops card detail and history MUST read the primary. |
| NFR-08 | Durability | RPO = 0 for committed card changes and audit events (synchronous replication); RTO ≤ 15 min for the authorization path, ≤ 1 h for others. |
| NFR-09 | Throughput | Sustain 200 authorizations/s and 50 management writes/s per region with headroom ×3 (Q-07). |
| NFR-10 | Rate limits | Per customer: 120 requests/min overall; card creation `createRateLimitPerCustomerPerDay`; freeze/unfreeze 30/h per card; reveal `revealRateLimitPerCardPerHour`. Per staff user: 600 requests/min; ≤ 1000 distinct cards accessed per day (alert `STAFF_ACCESS_ANOMALY` above). Exceeding → `429 RATE_LIMITED`. |
| NFR-11 | Observability — metrics | Authorization count by decision/reason, latency histogram, timeout count; Core Banking latency/errors; Processor command success/latency/retries; outbox and inbox lag; audit shipping lag; reconciliation mismatches by type; webhook signature failures; API latency/errors by endpoint. |
| NFR-12 | Observability — alerts | All alerts named in this spec, plus: auth p99 > 500 ms for 5 min; auth `SYSTEM_ERROR` rate > 0.5 % for 5 min; outbox lag > 60 s; audit shipping lag > `auditShippingMaxLagSeconds`. |
| NFR-13 | Tracing | Distributed trace across API → Card Service → Core Banking / Processor, carrying `requestId`; no sensitive data in spans. |
| NFR-14 | Time | All servers NTP-synchronised; skew alarm > 100 ms. |
| NFR-15 | Accessibility & localisation | Client concern; API returns codes, not localised text. |

---

## 13. Configuration parameters

All parameters are runtime configuration, changeable without code changes; every change to a parameter marked
**(audited)** writes an audit event with the operator identity (configuration change management).

| Parameter | Default | Description |
|---|---|---|
| `bankTimezone` | `Europe/Berlin` | IANA timezone for limit windows and jobs (Q-02). |
| `supportedCurrencies` | `["EUR"]` | Currencies in which cards may be issued. |
| `maxCardsPerAccount` | 5 | Non-terminal cards per account. |
| `maxCardsPerCustomer` | 10 | Non-terminal cards per customer. |
| `productMaximum` **(audited)** | EUR: `PER_TRANSACTION` 500 000 (€5 000.00), `DAILY` 1 000 000 (€10 000.00), `MONTHLY` 2 500 000 (€25 000.00) | Per currency, per limit type, minor units (Q-05). |
| `cardValidityMonths` | 36 | Requested card validity. |
| `authDecisionTimeoutMs` | 1500 | Hard deadline for authorization response. |
| `coreBankingTimeoutMs` | 800 | Timeout for `ReserveFunds` during authorization. |
| `processorCommandTimeoutMs` | 5000 | Per attempt. |
| `processorRetryBaseMs` | 1000 | Backoff base. |
| `processorRetryMaxDelayMs` | 300 000 | Backoff cap (5 min). |
| `issueRetryWindow` | 15 min | Max time to keep retrying `CreateCard`. |
| `processorSyncRetryWindow` | 24 h | Before `FAILED` sync state for suspend/resume/close. |
| `processorCloseAlertAfter` | 1 h | Alert `PROCESSOR_CLOSE_STUCK`. |
| `webhookTimestampToleranceSeconds` | 300 | |
| `webhookDedupRetentionDays` | 30 | |
| `inboxMaxAttempts` | 10 | |
| `idempotencyKeyTtlHours` | 24 | |
| `stepUpMaxAgeSeconds` | 300 | Cardholder step-up freshness. |
| `staffStepUpMaxAgeSeconds` | 900 | Staff MFA freshness for fraud close. |
| `staffSessionMaxHours` | 8 | |
| `revealTokenMaxTtlSeconds` | 300 | |
| `revealRateLimitPerCardPerHour` | 10 | |
| `createRateLimitPerCustomerPerDay` | 5 | Card creation attempts that reach the create checks. |
| `reconciliationTime` | 02:00 | Local time in `bankTimezone`. |
| `expiryJobTime` | 00:15 | Local time in `bankTimezone`. |
| `auditAnchorTime` | 00:05 | Local time in `bankTimezone`. |
| `auditShippingMaxLagSeconds` | 300 | |
| `dataRetentionYears` **(audited)** | 7 | After card closure / issue failure (Q-04). |

---

## 14. Decisions & assumptions

| ID | Decision / assumption | Rationale |
|---|---|---|
| D-01 | States `PENDING_ISSUE`, `ACTIVE`, `FROZEN`, `CLOSING`, `CLOSED`, `ISSUE_FAILED`; `CLOSED` and `ISSUE_FAILED` terminal. | Processor issuance and closure are asynchronous; explicit intermediate states avoid lying to users. |
| D-02 | Freeze modelled as typed holds (`CARDHOLDER`, `SUPPORT`, `FRAUD`), not a boolean. | Cardholder must not undo a bank/fraud freeze; each party lifts only its own. |
| D-03 | Support cannot lift `CARDHOLDER` holds; cardholders cannot lift bank holds. | Prevents social-engineering unfreeze; keeps intent ownership clear. |
| D-04 | Support agents cannot close cards; only cardholders and fraud analysts (plus System). | Least privilege; closure is irreversible. (Q-06) |
| D-05 | PAN/CVV never enter bank systems; reveal via Processor token + SDK/iframe. | Minimises PCI scope; meets "clear boundaries". |
| D-06 | Money = int64 minor units + ISO 4217; card currency = account currency; no FX by the bank. | Exactness; FX handled by network/Processor via billing amount. |
| D-07 | Limits are per card, calendar windows in `bankTimezone`; product maximums always apply. | Predictable for customers; bank risk control. |
| D-08 | Refunds do not restore limit headroom; reversals do. | Prevents limit gaming via refund cycling; reversals mean the spend never happened. |
| D-09 | Card Service decides authorizations; fail closed on any doubt. | Bank state is authoritative; regulator expectation of control. |
| D-10 | Funds checked via atomic `ReserveFunds` in Core Banking rather than read-then-decide. | Avoids race between concurrent payments across cards on one account. |
| D-11 | Local state is authoritative; Processor mirrored asynchronously; Processor changes only applied if more restrictive. | Prevents an external party from reactivating a card. |
| D-12 | Card creation is asynchronous (`202`). | Processor latency and failures must not block or duplicate. |
| D-13 | No card renaming, renewal, reopen. | Not in brief; keeps the lifecycle minimal. |
| D-14 | Expired cards are closed automatically (`EXPIRED`). | No renewal in scope; keeps state accurate. |
| D-15 | Audit is in-transaction, append-only, hash-chained per card with daily anchors, shipped to WORM. | "Complete and trustworthy audit trail". |
| D-16 | Staff read access audited; staff blocked from their own cards. | Least privilege; insider risk. |
| D-17 | Cardholder sees "frozen by bank" without hold type or fraud wording. | Avoids tipping off suspected fraudsters; consistent UX. |
| D-18 | `If-Match` mandatory for limits and cardholder close, optional for holds and Ops writes. | Holds are commutative per type; urgent staff actions must not fail on stale views. |
| A-01 | Customers are authenticated and KYC-verified by existing systems; step-up is available from the customer IdP. | Brief scopes card lifecycle only. |
| A-02 | Core Banking exposes: account lookup with holders/entitlements, status and currency; customer eligibility; `ReserveFunds`, `ReleaseReservation`, `CaptureReservation`, `PostDebit`, `PostCredit` with idempotency references; an account-closed event. | Required to decide authorizations and post money; no existing card ledger flow is described. |
| A-03 | Core Banking expires stale reservations according to its own policy and informs the Card Service via the Processor's authorization-expiry events (or its own event, mapped identically). | Reservation lifecycle owned by the ledger. |
| A-04 | The Processor supports real-time authorization webhooks, suspend/resume/close, reveal tokens, card listing, and settlement reports. | Standard for modern issuing processors; required by this design. |
| A-05 | A card belongs to the creating customer; other holders of a joint account cannot see or manage it. | Simplest least-privilege model. |
| A-06 | Only Visa/Mastercard virtual cards; network chosen by the Processor programme. | Typical programmes. |
| A-07 | Staff tokens carry `linkedCustomerId` when the staff member is also a customer. | Needed for segregation of duties; IdP/HR integration provides it. |
| A-08 | Core Banking emits an account-closed event. We do **not** assume Core Banking blocks account closure while card reservations exist. | Cards are closed on account closure regardless of pending reservations. |
| A-09 | The Processor requires a cardholder record (name, billing address); the bank provides it from Core Banking without persisting it in the Card Service. | Common processor requirement. |
| A-10 | A fraud case queue exists that can receive `FRAUD_REVIEW_REQUESTED` and `PROCESSOR_SUSPENDED` signals. | Fraud analysts "react to suspicious activity". |
| A-11 | Credits (refunds) to closed cards are accepted and posted. | Customer protection; funds belong to the customer. |
| A-12 | Clearing/reversal/refund events are retained in transaction and inbox records with the same retention as audit events. | They don't change card state, but remain evidence. |

---

## 15. Open questions

Each question has an interim default that is in force (and already reflected in this spec) until answered.

| ID | Question | Owner | Interim default |
|---|---|---|---|
| Q-01 | Which Processor is used, and what are its exact API/webhook payloads, signature scheme and response code mapping? | Product / Engineering | Adapter boundary per §8; HMAC-SHA-256 webhooks; ISO 8583 mapping per §7.3. |
| Q-02 | What is the bank timezone for limit windows? | Product | `Europe/Berlin`. |
| Q-03 | Should Processor stand-in ever approve when the Card Service is unreachable (e.g., low-value transactions)? | Risk / Product | Always decline. |
| Q-04 | What retention period applies to audit and transaction data, and what erasure rules apply after it? | Compliance / Legal | 7 years after card closure; no erasure before. |
| Q-05 | What are the product maximum limits per currency? | Risk | EUR 5 000 per transaction / 10 000 daily / 25 000 monthly. |
| Q-06 | Should support agents be allowed to close cards on behalf of customers (e.g., on the phone after verification)? | Operations / Compliance | No. |
| Q-07 | Expected volumes (cards, authorizations/s) for capacity planning? | Product | NFR-09 values. |
| Q-08 | Is 3-D Secure handled entirely by the Processor, or must the bank approve challenges in-app? | Product / Security | Processor default configuration; no bank involvement. |
| Q-09 | Should cardholders be able to see an activity timeline (who froze/changed what) for their own card? | Product | No; they see current state and notifications only. |
| Q-10 | How many cards per account/customer are allowed? | Product / Risk | 5 per account, 10 per customer. |
| Q-11 | Should joint account holders be able to see each other's cards on the shared account? | Product / Legal | No (A-05). |
| Q-12 | Are there regulatory notification obligations (e.g., to the customer within a time limit) when the bank freezes a card for fraud? | Compliance | Generic in-app/push notification immediately on freeze. |

---

## 16. Traceability matrix (brief → spec)

| Brief item | Covered by |
|---|---|
| Create a virtual card linked to one of their accounts | §6.1 FR-CRT-01…06, AC-CRT-01…11; §5; §9.3 `POST /v1/cards`; §8.2 `CreateCard` |
| Freeze and unfreeze a card | §6.2 FR-FRZ-01…06, AC-FRZ-01…08; §4.3; §5.3 `PLACE_HOLD`/`LIFT_HOLD` |
| Set and change spending limits | §6.3 FR-LIM-01…05, AC-LIM-01…11; §4.4–4.5; §7.1 step 8 |
| View the card's transactions | §6.4 FR-TXN-01…06, AC-TXN-01…06; §4.6; §7.2 |
| Close (terminate) a card for good | §6.5 FR-CLS-01…09, AC-CLS-01…09; §5.3 `CLOSE`; FR-CLS-05 (irreversible) |
| Ops/compliance: look up a card and its history | §6.6 FR-OPS-01…06, AC-OPS-01…07; §9.4 |
| Ops: see who changed what and when | §6.6 FR-OPS-04; §10.2–10.3 (actor, before/after, timestamp) |
| Ops: freeze on the customer's behalf (e.g., suspected fraud) | §6.7 FR-OPF-01…05, AC-OPF-01…07; §3.2 P5–P7 |
| Stakeholder: Cardholders | §3 role `CARDHOLDER`; §6.1–6.5, §6.8–6.9 |
| Stakeholder: Support agents (act on behalf) | §3.2; §6.6–6.7; `onBehalfOfCustomerId` §10.2 |
| Stakeholder: Compliance officers (complete, trustworthy audit trail) | §3.2 P13–P14; §6.6 FR-OPS-06; §10 (in-transaction, append-only, hash chain, WORM) |
| Stakeholder: Fraud analysts (react to suspicious activity) | §3.2 P7, P9; §6.7; FR-FRZ-06; §8.5 processor suspension; A-10 |
| Constraint: regulated — every state change auditable | R-AUD-1…7; R-SM-1…2; §10.3; AC-AUD-01…07 |
| Constraint: sensitive card data boundaries | §8.1; §6.9; §11.1–11.3; D-05; AC-RVL-04; AC-OPS-07 |
| Constraint: least privilege | §3.2 matrix; R-RBAC-1…5; §11.4–11.5 |
| Constraint: card numbers issued/stored by external processor; integrate | §8 (commands, webhooks, retries, reconciliation, failure modes); §9.10 |
| Constraint: exact money, no floating point | §4.1; D-06; FR-LIM-03; AC-LIM-09 |
| Out of scope: physical cards, PIN, disputes/chargebacks, building the processor | §1.4 |
| Deliverable: specification implementable without guessing; no code | Whole document; §14 decisions; §15 interim defaults |
