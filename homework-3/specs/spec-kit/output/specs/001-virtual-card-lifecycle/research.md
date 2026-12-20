# Research: Virtual Card Lifecycle

All Technical Context items are resolved below. No `NEEDS CLARIFICATION` remains.

## R1. Language, framework, storage

- **Decision**: Kotlin 2.0 / JVM 21, Spring Boot 3.3, PostgreSQL 16, Flyway.
- **Rationale**: Mainstream in regulated banking; mature OAuth2 resource-server support, strong
  transactional guarantees, rich test tooling (Testcontainers, WireMock). PostgreSQL gives
  serializable transactions, partial unique indexes, row-level triggers, and partitioning needed
  for audit immutability and 10-year retention.
- **Alternatives considered**: Go + PostgreSQL (lighter, but less built-in security/validation
  stack); event-sourced store (natural audit, but higher complexity than an append-only audit table
  next to a current-state model — rejected under simplicity).

## R2. Atomic state change + audit + processor call

- **Decision**: Transactional outbox. A command handler, in one DB transaction: validates via
  state machine and access policy, records the requested change (pending operation / hold), writes
  the `audit_record` (outcome `REQUESTED`), and inserts an `outbox` row. An outbox worker calls the
  processor and, in a second transaction, applies the confirmed result and audits it
  (`CONFIRMED` / `FAILED` / `UNKNOWN`).
- **Rationale**: Satisfies Constitution I (no change without audit) and VI (not effective until
  processor confirms) without distributed transactions; survives crashes.
- **Alternatives considered**: Calling the processor inside the request (couples latency and
  failure; risk of committed-without-processor or vice versa); 2PC (not supported by processor).

## R3. Idempotency and concurrency

- **Decision**: All commands require an `Idempotency-Key` header (UUID). Stored per actor with the
  request hash and response for 24 h; a replay returns the stored response, a different body with
  the same key returns `422`. The same key is forwarded to the processor. Limits use optimistic
  locking (`version`, `ETag`/`If-Match`) → `412` on stale. A partial unique index allows at most one
  in-flight non-freeze operation per card → `409 OPERATION_IN_PROGRESS`. Freezes bypass that index.
- **Rationale**: Implements FR-005, spec edge cases "concurrent changes" and "operation in
  progress", Constitution V.
- **Alternatives considered**: Pessimistic row locks across processor calls (holds locks during
  network I/O — rejected).

## R4. Freeze holds and close/freeze races

- **Decision**: `freeze_hold` rows by origin (`CARDHOLDER`, `BANK`). Card status derived:
  `FROZEN` iff ≥1 active hold and status in {ACTIVE, FROZEN}. The processor only knows
  frozen/unfrozen; we send "freeze" when the first hold is added and "unfreeze" only when the last
  hold is lifted. Close wins over freeze: a close in flight causes later freeze requests to be
  audited and no-op'd once Closed.
- **Rationale**: Deterministic outcome for combined holds (FR-010, FR-016), matches spec edge
  cases.

## R5. Fail-safe freeze and escalation

- **Decision**: Outbox worker retries freeze/unfreeze/close with exponential backoff (1 s → 30 s,
  jitter) and a per-call timeout of 3 s. Timeout/5xx = `UNKNOWN`: query processor card status
  before retrying. If a freeze is not confirmed within 5 min, create an `ops_escalation` (queue
  `FRAUD_OPS`), audit it, and raise an alert; the worker keeps retrying.
- **Rationale**: FR-012, Constitution VI fail-safe.

## R6. Webhooks: authenticity, dedupe, ordering

- **Decision**: Verify HMAC-SHA256 signature over `timestamp + "." + raw body` with the shared
  secret (support two active secrets for rotation), reject if timestamp skew > 5 min. Persist
  `processor_event` with unique `event_id` (dedupe) before applying; respond `2xx` only after the
  event is durably stored. Apply status events only if `occurred_at`/sequence is newer than
  `card.processor_state_at`; transaction events merge by `authorization_id` with status precedence
  (`DECLINED`/`PENDING` < `SETTLED` < `REVERSED`/`REFUNDED`). Invalid signature → `401`, metric +
  security alert, no state change.
- **Rationale**: FR-046, FR-047; standard webhook hardening.
- **Alternatives considered**: mTLS only (does not protect payload integrity end-to-end if
  terminated at an ingress); processor polling only (latency too high for SC-003).

## R7. Reconciliation

- **Decision**: Hourly job pages through non-terminal cards, fetches processor status and
  controls, and compares. Divergence → `reconciliation_finding` + audit (`actor = SYSTEM`) +
  operations alert; local view shows the more restrictive of the two states until an operator or
  the processor resolves it. Also triggered immediately for any `UNKNOWN` outcome.
- **Rationale**: FR-048, SC-010.

## R8. Money representation

- **Decision**: `Money(amountMinor: Long, currency)`; currency exponent from ISO 4217 table
  (e.g. EUR 2, JPY 0, BHD 3). API amounts are JSON **strings** (`"150.00"`), parsed with
  `BigDecimal` only at the boundary, rejected if scale > exponent or ≤ 0 (no rounding). DB
  `BIGINT`. ArchUnit forbids `Double`/`Float` in domain/api packages.
- **Rationale**: Constitution IV, FR-019.

## R9. Limit windows and reference time zone

- **Decision**: Configuration `cards.reference-time-zone` (IANA, e.g. `Europe/Kyiv`). Processor
  spending controls are created with interval `DAILY`/`MONTHLY` in that time zone; API returns the
  zone with each limit (FR-022). Startup check fails if the processor account is configured with a
  different control time zone.
- **Rationale**: Processor enforces limits at authorization; our displayed windows must match.
- **Risk**: If the processor supports only UTC windows, the bank must set the reference zone to
  UTC; the startup check makes the mismatch visible rather than silent.

## R10. Card-details reveal

- **Decision**: `POST /cards/{id}/reveal-sessions` requires step-up authentication (`acr` ≥ the
  bank's strong level and `auth_time` ≤ 5 min). The service asks the processor for a short-lived
  (≤ 60 s), single-use display token bound to the card token and returns it to the client, which
  passes it to the processor's iframe/SDK. Our backend never receives PAN/CVV. Each request is
  audited (`CARD_DETAILS_REVEAL_REQUESTED`, outcome). Client hides details after 60 s.
- **Rationale**: FR-030–FR-032, Constitution III; keeps us out of PCI cardholder-data scope.

## R11. Authentication and authorization

- **Decision**: Two OAuth2/OIDC issuers: customer IdP for `/v1/cardholder/**`, workforce IdP for
  `/v1/staff/**` with roles `SUPPORT_AGENT`, `FRAUD_ANALYST`, `COMPLIANCE_OFFICER` (one per staff
  member). `AccessPolicy.check(actor, action, card)` implements the FR-036 matrix, evaluated at
  execution time. Close and reveal require step-up. Denials return `403` and are audited.
- **Rationale**: Constitution II; separates customer and staff trust domains.

## R12. Audit immutability, staff access log, export

- **Decision**: `audit_record` and `staff_access_record` are INSERT-only: application DB role has
  no UPDATE/DELETE grants, plus a trigger raising on UPDATE/DELETE. Each audit row stores
  `prev_hash` and `hash = SHA-256(prev_hash || canonical_row)` per card for tamper evidence; a
  verification endpoint/job checks chains. Monthly range partitions; retention 10 years after card
  closure enforced by a partition-drop job gated on closure dates. Exports: async job produces CSV
  (RFC 4180, formula-injection-safe) and NDJSON to encrypted object storage with a 24 h signed URL;
  the export request is itself audited.
- **Rationale**: FR-039–FR-042, FR-049, Constitution I.

## R13. Logging and PAN leakage prevention

- **Decision**: Structured JSON logs with an allow-list of fields; a log scrubber masks any digit
  run of 13–19 that passes Luhn; processor client deserialises only known fields
  (`FAIL_ON_UNKNOWN_PROPERTIES` off but ignored, no raw body logging). CI test scans logs/audit
  output from integration runs for Luhn-valid PANs (SC-005). Nicknames rejected if they contain
  ≥13 consecutive digits (FR-003).

## R14. Notifications and escalations

- **Decision**: Domain events (contracts/domain-events.md) written to the outbox and published to
  the bank's existing notification platform and operations alerting. Cardholder notifications for
  staff-placed/lifted holds and processor-initiated status changes (FR-017); messages never
  contain the internal reason or card data beyond last 4.

## R15. Expiry

- **Decision**: Daily job transitions ACTIVE/FROZEN cards to EXPIRED after the last day of the
  expiry month (reference time zone), and also applies processor `card.status` = expired events.
