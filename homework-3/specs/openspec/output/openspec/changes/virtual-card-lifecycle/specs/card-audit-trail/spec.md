## ADDED Requirements

### Requirement: Audit event content
The system SHALL record an audit event for every card state change, every privileged staff read, every cardholder card-detail reveal, and every denied staff operation. Each event SHALL contain: event id (UUID); card id (when applicable); event type; actor type (`CARDHOLDER`, `STAFF`, `SYSTEM`); actor id (customer id, staff id, or system component name); actor roles (for staff); on-behalf-of customer id (for staff actions on a customer's card); outcome (`SUCCESS`, `DENIED`); reason code and note (when supplied); case reference (when supplied); `before` and `after` values of changed fields; channel (`MOBILE`, `WEB`, `CONSOLE`, `PROCESSOR`, `JOB`); request/correlation id; client IP for human actors; and an occurred-at timestamp in UTC with millisecond precision from the server clock. Events SHALL NOT contain PAN, CVV, display tokens or authentication secrets.

Event types SHALL be at least: `CARD_CREATED`, `CARD_ISSUED`, `CARD_ISSUANCE_FAILED`, `CARD_HOLD_PLACED`, `CARD_HOLD_LIFTED`, `CARD_LIMITS_CHANGED`, `CARD_NICKNAME_CHANGED`, `CARD_CLOSE_REQUESTED`, `CARD_CLOSED`, `CARD_DETAILS_REVEALED`, `CARD_VIEWED`, `TRANSACTIONS_VIEWED`, `AUDIT_VIEWED`, `AUDIT_EXPORTED`, `PROCESSOR_SYNC_FAILED`, `PROCESSOR_DRIFT_CORRECTED`, `ACCESS_DENIED`.

#### Scenario: Staff freeze recorded
- **WHEN** a fraud analyst places a `FRAUD` hold with reason `SUSPECTED_FRAUD`, note and case reference
- **THEN** a `CARD_HOLD_PLACED` event records the analyst id and roles, on-behalf-of customer id, reason, note, case reference, `before.status: ACTIVE`, `after.status: FROZEN`, channel `CONSOLE` and timestamp

### Requirement: Atomic audit with state change
An audit event for a state change SHALL be persisted in the same database transaction as the change. If the audit event cannot be persisted, the state change SHALL NOT be committed and the request SHALL fail.

#### Scenario: Audit write fails
- **WHEN** persisting the audit event for a limit change fails
- **THEN** the limit change is rolled back and the system responds `500`

### Requirement: Append-only and tamper-evident
Audit events SHALL be immutable: there SHALL be no API, job or application code path that updates or deletes them. Each event SHALL carry `hash = SHA-256(canonical_event_content || previous_hash)`, chained per card (with a separate chain for events without a card), where `previous_hash` is the hash of the preceding event in the same chain. A verification job SHALL recompute all chains at least daily and raise a high-severity security alert on any mismatch or gap.

#### Scenario: Tampering detected
- **WHEN** an audit row is modified directly in the database
- **THEN** the next verification run reports the chain break for that card and raises an alert

#### Scenario: Concurrent events on same card
- **WHEN** two events for the same card are written concurrently
- **THEN** they are serialized so that the chain contains both with no fork

### Requirement: Audit retention
Audit events and card and transaction records SHALL be retained for at least the configured regulatory retention period (default 10 years) after the card's closure or failed issuance, and SHALL NOT be deleted before then by any process.

#### Scenario: Old closed card
- **WHEN** a card closed 6 years ago is looked up by a compliance officer
- **THEN** its full audit trail and transactions are available

### Requirement: Audit query and export
Staff with audit-view permission SHALL be able to query a card's audit trail, ordered by occurred-at ascending (tie-broken by chain position), with cursor pagination and filters by time range, event type and actor id. Compliance officers SHALL additionally be able to export a card's full audit trail as JSON Lines including hashes, so chain integrity can be verified independently. Each query SHALL be audited as `AUDIT_VIEWED` and each export as `AUDIT_EXPORTED`.

#### Scenario: Who changed what and when
- **WHEN** a compliance officer queries the audit trail of a card whose limits were changed by the cardholder and which was frozen by a fraud analyst
- **THEN** both events are returned in chronological order with actor, before/after values and timestamps

#### Scenario: Support agent attempts export
- **WHEN** a support agent requests an audit export
- **THEN** the system responds `403` with `FORBIDDEN` and records `ACCESS_DENIED`
