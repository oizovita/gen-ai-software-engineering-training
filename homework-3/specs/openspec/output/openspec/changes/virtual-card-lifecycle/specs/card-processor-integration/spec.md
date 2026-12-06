## ADDED Requirements

### Requirement: Processor adapter contract
All processor interaction SHALL go through a single adapter interface exposing: `issueCard(idempotencyRef, cardholderName, currency, desiredControls)`, `findCardByIdempotencyRef(ref)`, `applyControls(processorCardRef, blocked, limits, controlsVersion)`, `terminateCard(processorCardRef)`, `getCard(processorCardRef)`, `createDisplayToken(processorCardRef)`, and `listTransactions(processorCardRef, from, to)`. Processor-specific codes SHALL be mapped to the normalized codes defined in these specs inside the adapter. Each call SHALL have a timeout (default 5 seconds) and classify failures as retryable (timeouts, 5xx, 429) or non-retryable.

#### Scenario: Processor-specific decline code
- **WHEN** the processor reports a decline with its own code for "spend limit exceeded"
- **THEN** the adapter maps it to `LIMIT_EXCEEDED`

### Requirement: Desired-state control synchronization
Our system SHALL be the source of truth for card controls (blocked/unblocked and limits). Each change to holds or limits SHALL increment the card's `controlsVersion` and enqueue, in the same transaction, an outbox entry to push the full desired controls (`blocked = any active hold or CLOSING`, current limits) to the processor. A sync worker SHALL deliver outbox entries with exponential backoff (initial 1 s, max 5 min) until acknowledged, skipping entries superseded by a higher `controlsVersion`. When the processor acknowledges the latest version, the card SHALL become `processorSync: SYNCED`. If a card stays unsynced for more than 5 minutes, a `PROCESSOR_SYNC_FAILED` event SHALL be recorded and operations alerted.

#### Scenario: Freeze while processor unavailable
- **WHEN** a cardholder freezes a card while the processor is unreachable
- **THEN** the request succeeds with `status: FROZEN` and `processorSync: PENDING`, and the block is applied when the processor recovers

#### Scenario: Out-of-order changes
- **WHEN** a freeze and an immediate unfreeze are both queued
- **THEN** only the latest desired state (unblocked) is guaranteed to reach the processor and the final processor state matches our state

### Requirement: Card termination at processor
Closing a card SHALL first push `blocked = true` and then call `terminateCard`, retrying retryable failures with backoff until success. On success the card SHALL become `CLOSED`. Non-retryable termination failures SHALL alert operations while the card remains `CLOSING` and blocked.

#### Scenario: Termination retried
- **WHEN** the termination call times out twice and succeeds on the third attempt
- **THEN** the card becomes `CLOSED` once, with a single `CARD_CLOSED` event

### Requirement: Inbound webhook authentication
The webhook endpoint SHALL verify the processor's signature (HMAC over timestamp and raw body using the shared secret) and reject requests with an invalid signature or a timestamp more than 5 minutes from server time with `401`, without processing. The endpoint SHALL support two active secrets for rotation.

#### Scenario: Invalid signature
- **WHEN** a webhook arrives with an invalid signature
- **THEN** the system responds `401`, does not process it, and logs a security event

#### Scenario: Replayed old webhook
- **WHEN** a correctly signed webhook arrives with a timestamp 10 minutes old
- **THEN** the system responds `401` and does not process it

### Requirement: Idempotent, durable webhook processing
After verification the system SHALL persist the event (with sensitive fields redacted) keyed by the processor event id and respond `2xx` within 2 seconds, processing it asynchronously. An event id already persisted SHALL be acknowledged without reprocessing. Events referencing an unknown card SHALL be parked and alerted, not dropped. Supported event categories: card issued, issuance failed, card status changed (terminated/expired), controls applied, authorization (approved/declined), clearing, reversal, refund.

#### Scenario: Duplicate event id
- **WHEN** the processor redelivers an event with an id already processed
- **THEN** the system responds `200` and no state changes

#### Scenario: Unknown card reference
- **WHEN** a transaction event references a processor card reference we do not know
- **THEN** the event is parked for investigation and an alert is raised

### Requirement: Reconciliation
A reconciliation job SHALL run at least hourly comparing every non-terminal card's status and controls with the processor. If processor controls differ from our desired controls, the system SHALL re-push our controls and record `PROCESSOR_DRIFT_CORRECTED`. If the processor reports a card terminated or expired, the system SHALL apply processor-initiated closure (see `card-lifecycle`). A daily job SHALL compare the previous day's transactions with the processor and ingest missing ones; unresolved differences SHALL alert operations.

#### Scenario: Drift detected
- **WHEN** reconciliation finds a card unblocked at the processor while it has an active `FRAUD` hold in our system
- **THEN** the system re-pushes `blocked = true` and records `PROCESSOR_DRIFT_CORRECTED`

#### Scenario: Missed transaction webhook
- **WHEN** the daily reconciliation finds a processor transaction with no matching record
- **THEN** the transaction is ingested as if its events had been received
