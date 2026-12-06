# Data Model: Virtual Card Lifecycle

Types: `uuid`, `timestamptz` (UTC), `money_minor` = `BIGINT` minor units, `currency` = ISO 4217
`CHAR(3)`. No column anywhere holds a full card number or security code (Constitution III).

## Card

| Field | Type | Rules |
|-------|------|-------|
| id | uuid | PK, internal card identifier |
| account_id | uuid | Linked account (external system); immutable |
| cardholder_id | uuid | Owner at creation; immutable |
| processor_card_token | text | Unique; null while `PENDING_ISSUANCE` |
| last4 | char(4) | Digits only; null until issued |
| expiry_month / expiry_year | smallint | Null until issued |
| nickname | varchar(30) | Optional; rejected if it contains ≥13 consecutive digits (FR-003) |
| currency | currency | = account currency at creation (FR-006) |
| status | enum | `PENDING_ISSUANCE, ACTIVE, FROZEN, EXPIRED, CLOSED, ISSUANCE_FAILED` |
| processor_state_at | timestamptz | Timestamp of the newest processor status applied (ordering, FR-047) |
| divergence_flag | boolean | Set by reconciliation; restricts displayed state (FR-048) |
| version | bigint | Optimistic lock; exposed as ETag |
| created_at, closed_at | timestamptz | |

Indexes: `(account_id) WHERE status NOT IN ('CLOSED','ISSUANCE_FAILED')` for the max-5 check
(FR-002, enforced in the create transaction with `SELECT … FOR UPDATE` on the account row
`card_account_lock`); `(cardholder_id)`; `(last4, cardholder_id)` for staff lookup.

### State machine (FR-007 – FR-009)

```text
PENDING_ISSUANCE ──issue confirmed──▶ ACTIVE ◀──last hold lifted── FROZEN
       │                               │  ──first hold placed──▶    │
       └─issue rejected─▶ ISSUANCE_FAILED (terminal)                 │
ACTIVE, FROZEN ──expiry date passed──▶ EXPIRED
ACTIVE, FROZEN, EXPIRED ──close confirmed──▶ CLOSED (terminal)
```

- Command preconditions:
  - add hold: status ∈ {ACTIVE, FROZEN}
  - lift hold: status ∈ {ACTIVE, FROZEN}, linked account open (edge case "account blocked")
  - set limits: status ∈ {ACTIVE, FROZEN}; raising requires account open
  - reveal: status = ACTIVE and no in-flight close
  - close: status ∈ {ACTIVE, FROZEN, EXPIRED}
- Any other request → `409 INVALID_TRANSITION`, audited with outcome `REJECTED`.
- Displayed status while an operation is pending: confirmed status + `pendingOperation`
  (e.g. `FREEZE_IN_PROGRESS`, `CLOSING`). While closing, all other non-freeze commands are rejected.

## FreezeHold

| Field | Type | Rules |
|-------|------|-------|
| id | uuid | PK |
| card_id | uuid | FK Card |
| origin | enum | `CARDHOLDER`, `BANK` |
| placed_by_actor_id, placed_by_role | text | Cardholder, support agent (origin CARDHOLDER), or fraud analyst (origin BANK) |
| on_behalf_of_cardholder_id | uuid | Set when a support agent places it |
| reason | varchar(500) | Required (10–500) when placed/lifted by staff (FR-038) |
| placed_at | timestamptz | |
| lifted_at, lifted_by_actor_id, lift_reason | | Null while active |
| confirmation | enum | `PENDING, CONFIRMED` (processor confirmation of resulting freeze) |

Constraint: at most one active hold per `(card_id, origin)` (partial unique index
`WHERE lifted_at IS NULL`); a second request of the same origin is an audited no-op.
Who may lift: `CARDHOLDER` hold → cardholder only; `BANK` hold → fraud analyst only (FR-013–FR-016).

## SpendingLimit

| Field | Type | Rules |
|-------|------|-------|
| card_id | uuid | PK part |
| type | enum | `PER_TRANSACTION`, `DAILY`, `MONTHLY`; PK part |
| amount_minor | money_minor | > 0, ≤ product max for type & currency; null = removed (product max applies) |
| currency | currency | = card currency |
| confirmed | boolean | False until processor confirms (FR-023) |
| set_by_actor_id | text | Cardholder only (FR-018) |
| effective_from | timestamptz | Processor confirmation time |

Cross-field rule (FR-020): `PER_TRANSACTION ≤ DAILY ≤ MONTHLY` among those set. Limits are updated
as one set per request (one operation, one audit record with old/new set).

## CardOperation (pending operation + outbox)

| Field | Type | Rules |
|-------|------|-------|
| id | uuid | PK; also processor idempotency key |
| card_id | uuid | |
| type | enum | `ISSUE, FREEZE, UNFREEZE, SET_CONTROLS, CLOSE, RECONCILE` |
| payload | jsonb | Non-sensitive parameters (e.g. limit set) |
| status | enum | `QUEUED, IN_PROGRESS, CONFIRMED, FAILED, UNKNOWN, ESCALATED` |
| attempts, next_attempt_at, last_error_code | | Retry bookkeeping |
| requested_by_actor_id, correlation_id, created_at, completed_at | | |

Partial unique index: one row per `card_id` with status ∈ {QUEUED, IN_PROGRESS, UNKNOWN} and
`type IN ('ISSUE','UNFREEZE','SET_CONTROLS','CLOSE')` (edge case "operation in progress").

## IdempotencyRecord

`(actor_id, idempotency_key)` PK, `request_hash`, `response_status`, `response_body`,
`created_at`; expires after 24 h.

## ProcessorEvent

| Field | Type | Rules |
|-------|------|-------|
| event_id | text | PK — dedupe (FR-047) |
| type | enum | `AUTHORIZATION`, `CLEARING`, `CARD_STATUS` |
| card_token | text | |
| occurred_at | timestamptz | Processor time; used for ordering |
| payload | jsonb | Verified body with only allow-listed fields (no PAN) |
| received_at, applied_at | timestamptz | |
| apply_result | enum | `APPLIED, IGNORED_STALE, IGNORED_UNKNOWN_CARD` |

## CardTransaction

| Field | Type | Rules |
|-------|------|-------|
| id | uuid | PK |
| card_id | uuid | |
| processor_authorization_id | text | Unique; merges authorization + clearing (FR-025) |
| status | enum | `PENDING, SETTLED, DECLINED, REVERSED, REFUNDED`; precedence per research R6 |
| merchant_name | text | |
| amount_minor, currency | | Card/account currency amount, final = cleared amount |
| original_amount_minor, original_currency | | Nullable (FX) |
| decline_category | enum | `CARD_FROZEN, LIMIT_EXCEEDED, CARD_CLOSED, INSUFFICIENT_FUNDS, SUSPECTED_FRAUD, OTHER` |
| authorized_at, settled_at, updated_at | timestamptz | |

Index `(card_id, authorized_at DESC)` for listing.

## AuditRecord (append-only)

| Field | Type | Rules |
|-------|------|-------|
| id | uuid | PK |
| card_id | uuid | Nullable only for pre-card rejections (e.g. create denied; then `account_id` set) |
| account_id | uuid | |
| sequence | bigint | Per-card monotonic |
| actor_type | enum | `CARDHOLDER, STAFF, PROCESSOR, SYSTEM` |
| actor_id, actor_role | text | |
| on_behalf_of_cardholder_id | uuid | |
| action | enum | e.g. `CARD_CREATE, HOLD_PLACE, HOLD_LIFT, LIMITS_SET, CARD_CLOSE, CARD_DETAILS_REVEAL, PROCESSOR_CONFIRMED, PROCESSOR_FAILED, PROCESSOR_STATUS_CHANGED, RECONCILIATION_DIVERGENCE, ESCALATED, CARD_EXPIRED, AUDIT_EXPORT` |
| previous_value, new_value | jsonb | Non-sensitive values only |
| reason | varchar(500) | |
| outcome | enum | `REQUESTED, CONFIRMED, REJECTED, DENIED, FAILED, UNKNOWN` |
| correlation_id | text | |
| occurred_at | timestamptz | UTC |
| prev_hash, hash | bytea | Per-card SHA-256 chain (research R12) |

DB: INSERT/SELECT grants only; trigger rejects UPDATE/DELETE; monthly partitions.

## StaffAccessRecord (append-only)

`id, staff_id, staff_role, action (CARD_LOOKUP, CARD_VIEW, TRANSACTIONS_VIEW, AUDIT_VIEW,
AUDIT_EXPORT), card_id (nullable for searches), query (sanitised search criteria), occurred_at,
correlation_id`. Same immutability rules as AuditRecord (FR-035).

## OpsEscalation

`id, card_id, operation_id, queue (FRAUD_OPS | OPERATIONS), reason_code (FREEZE_UNCONFIRMED,
DIVERGENCE, CLOSE_UNCONFIRMED), created_at, resolved_at, resolved_by`.

## ReconciliationFinding

`id, card_id, local_status, processor_status, local_controls, processor_controls, detected_at,
resolved_at, resolution`.

## AuditExport

`id, requested_by, filters (jsonb), format (CSV | NDJSON), status (QUEUED, READY, FAILED),
object_key, row_count, created_at, expires_at`.

## Relationships

```text
Account 1─* Card 1─* FreezeHold
                 1─* SpendingLimit (≤3)
                 1─* CardOperation
                 1─* CardTransaction *─* ProcessorEvent (via authorization id)
                 1─* AuditRecord
                 0─* StaffAccessRecord
                 0─* OpsEscalation, ReconciliationFinding
```

## Retention (FR-049)

Card, transactions, audit, staff access records: kept ≥ 10 years after `closed_at`
(configurable upward). Partition drop job only removes partitions whose every referenced card
closed > retention period ago. Idempotency records: 24 h. Processor events: 13 months (derived
data lives in transactions/audit).
