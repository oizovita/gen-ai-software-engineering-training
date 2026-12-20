## ADDED Requirements

### Requirement: Staff card lookup
Staff with card-view permission SHALL be able to look up cards by exactly one of: card id, customer id, account id, or processor card reference. Lookup by customer or account SHALL return all cards of that customer/account in any status, newest first, paginated. Free-text or partial search (e.g. by name or last 4 digits alone) SHALL NOT be supported. Each lookup that returns cards SHALL record `CARD_VIEWED` per returned card.

#### Scenario: Lookup by customer id
- **WHEN** a support agent looks up cards by a customer id that has three cards
- **THEN** all three cards are returned with masked data and three `CARD_VIEWED` events are recorded

#### Scenario: Multiple criteria
- **WHEN** a lookup supplies both a card id and a customer id
- **THEN** the system responds `422` with `VALIDATION_FAILED`

### Requirement: Staff card detail view
The staff card view SHALL include: card id, status, masked number, expiry month/year, brand, currency, nickname, linked account id, owner (customer id and full name), limits, `processorSync` and last sync time, processor card reference, created/closed timestamps and close reason, and the full list of holds (active and lifted) with type, reason code, note, case reference, placing/lifting staff or cardholder identity and timestamps.

#### Scenario: Card with lifted fraud hold
- **WHEN** a compliance officer views a card on which a fraud hold was placed and later lifted
- **THEN** the hold appears with both the placing and lifting analyst identities and timestamps

### Requirement: Staff places and lifts holds on behalf of customer
Staff SHALL be able to place and lift holds according to the permission matrix in `card-access-control`. Each staff hold operation SHALL require a reason code valid for the hold type and a note of 10–1000 characters, and MAY include a case reference (up to 64 characters). Valid reason codes: `CARDHOLDER` hold – `CUSTOMER_REQUEST`; `FRAUD` hold – `SUSPECTED_FRAUD`, `CONFIRMED_FRAUD`, `CUSTOMER_REPORTED_COMPROMISE`; `COMPLIANCE` hold – `COMPLIANCE_REVIEW`, `REGULATORY_ORDER`. Lifting a hold SHALL require a note. Placing a hold type that is already active SHALL respond `409` `HOLD_ALREADY_ACTIVE`; lifting a hold type that is not active SHALL respond `409` `HOLD_NOT_ACTIVE`. Staff SHALL be able to place holds on `ACTIVE` or `FROZEN` cards only.

#### Scenario: Fraud freeze on behalf of customer
- **WHEN** a fraud analyst places a `FRAUD` hold with reason `SUSPECTED_FRAUD` and a note on an `ACTIVE` card
- **THEN** the card becomes `FROZEN`, the blocked state is pushed to the processor, and a `CARD_HOLD_PLACED` event is recorded with the analyst as actor and the cardholder as on-behalf-of

#### Scenario: Missing note
- **WHEN** a staff hold request has no note or a note shorter than 10 characters
- **THEN** the system responds `422` with `VALIDATION_FAILED`

#### Scenario: Reason invalid for hold type
- **WHEN** a compliance officer places a `COMPLIANCE` hold with reason `SUSPECTED_FRAUD`
- **THEN** the system responds `422` with `INVALID_REASON_CODE`

#### Scenario: Hold on closed card
- **WHEN** a fraud analyst places a hold on a `CLOSED` card
- **THEN** the system responds `409` with `CARD_CLOSED`

### Requirement: Cardholder notification of bank actions
When staff place a `CARDHOLDER` or `FRAUD` hold, or lift a `FRAUD` hold, the system SHALL send the cardholder a notification (push and in-app) stating that the card was frozen or unfrozen by the bank, without staff identity or notes. Placing or lifting a `COMPLIANCE` hold SHALL NOT trigger a notification. Notification failure SHALL NOT roll back the hold.

#### Scenario: Compliance hold is silent
- **WHEN** a compliance officer places a `COMPLIANCE` hold
- **THEN** no notification is sent to the cardholder

#### Scenario: Fraud hold notifies
- **WHEN** a fraud analyst places a `FRAUD` hold
- **THEN** the cardholder receives a notification that the card was frozen by the bank for their security

### Requirement: Staff history view
Staff SHALL be able to see a card's history as two views: the audit trail (per `card-audit-trail`, subject to role) and the transaction list (per `card-transactions`).

#### Scenario: Fraud analyst opens history
- **WHEN** a fraud analyst opens the history of a card
- **THEN** both the audit trail and transactions are available and their access is audited
