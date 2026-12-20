## ADDED Requirements

### Requirement: Card status model
Every card SHALL have exactly one status from: `PENDING`, `ACTIVE`, `FROZEN`, `CLOSING`, `CLOSED`, `ISSUANCE_FAILED`. `CLOSED` and `ISSUANCE_FAILED` are terminal. A card SHALL be `FROZEN` if and only if it is not closing/closed and has at least one active hold; an issued, non-closed card with no active holds SHALL be `ACTIVE`. Only these transitions are permitted:

| From | To | Trigger |
|---|---|---|
| PENDING | ACTIVE | processor confirms issuance |
| PENDING | ISSUANCE_FAILED | processor rejects / pending timeout |
| ACTIVE | FROZEN | first hold placed |
| FROZEN | ACTIVE | last active hold lifted |
| ACTIVE, FROZEN | CLOSING | close requested |
| CLOSING | CLOSED | processor confirms termination |
| ACTIVE, FROZEN | CLOSED | processor reports card terminated or expired |

Every status change SHALL be recorded as an audit event in the same transaction.

#### Scenario: Disallowed transition rejected
- **WHEN** any actor requests an operation that would transition a `CLOSED` card to another status
- **THEN** the system responds `409` with error code `CARD_CLOSED` and the card is unchanged

#### Scenario: Concurrent conflicting changes
- **WHEN** two requests concurrently change the same card's state
- **THEN** both are serialized via the card's version; each either applies to the latest state or fails with `409` `CONCURRENT_MODIFICATION`, and no update is lost

### Requirement: Holds
A freeze SHALL be represented as a hold of one of three types: `CARDHOLDER`, `FRAUD`, `COMPLIANCE`. A card SHALL have at most one active hold per type. Each hold SHALL record type, reason code, optional note, placing actor, placement time, and on lift the lifting actor and lift time. Who may place and lift each hold type is defined in `card-access-control`. Holds SHALL block all new authorizations on the card at the processor; already-authorized transactions SHALL still settle.

#### Scenario: Card with multiple holds
- **WHEN** a card has an active `CARDHOLDER` hold and an active `FRAUD` hold and the cardholder lifts their hold
- **THEN** the `CARDHOLDER` hold is lifted and the card remains `FROZEN` because the `FRAUD` hold is active

#### Scenario: Pending authorization settles on frozen card
- **WHEN** a card is frozen after a transaction was authorized and the processor later sends the clearing
- **THEN** the clearing is recorded and the transaction becomes settled

### Requirement: Cardholder freezes a card
A cardholder SHALL be able to freeze their own `ACTIVE` or `FROZEN` card, which places a `CARDHOLDER` hold with reason `CUSTOMER_REQUEST`. If a `CARDHOLDER` hold is already active, the request SHALL succeed as a no-op returning the current card without a new audit event.

#### Scenario: Freeze an active card
- **WHEN** a cardholder freezes their `ACTIVE` card
- **THEN** the card becomes `FROZEN`, a `CARD_HOLD_PLACED` audit event is recorded, and the blocked state is pushed to the processor

#### Scenario: Freeze already frozen by cardholder
- **WHEN** a cardholder freezes a card that already has an active `CARDHOLDER` hold
- **THEN** the system responds `200` with the unchanged card and records no new event

### Requirement: Cardholder unfreezes a card
A cardholder SHALL be able to lift the `CARDHOLDER` hold on their own card. A cardholder SHALL NOT be able to lift `FRAUD` or `COMPLIANCE` holds.

#### Scenario: Unfreeze with only cardholder hold
- **WHEN** a cardholder unfreezes a card whose only active hold is `CARDHOLDER`
- **THEN** the hold is lifted, the card becomes `ACTIVE`, a `CARD_HOLD_LIFTED` audit event is recorded, and the unblocked state is pushed to the processor

#### Scenario: Unfreeze blocked by bank hold
- **WHEN** a cardholder unfreezes a card that has an active `FRAUD` or `COMPLIANCE` hold
- **THEN** the system lifts the `CARDHOLDER` hold if present, the card stays `FROZEN`, and the response indicates `frozenBy: BANK` and `canUnfreeze: false`
- **AND** if there was no `CARDHOLDER` hold the system responds `409` with error code `CARD_HELD_BY_BANK`

### Requirement: Cardholder-facing freeze information
The cardholder API SHALL expose for each card `frozenBy` (`NONE`, `CARDHOLDER`, `BANK`, or `CARDHOLDER_AND_BANK`) and `canUnfreeze`. It SHALL NOT expose bank hold types, reason codes, notes or staff identities. `FRAUD` vs `COMPLIANCE` SHALL be indistinguishable to the cardholder.

#### Scenario: Compliance hold shown to cardholder
- **WHEN** a cardholder views a card with an active `COMPLIANCE` hold
- **THEN** the response shows `status: FROZEN`, `frozenBy: BANK`, `canUnfreeze: false` and no reason

### Requirement: Cardholder closes a card
A cardholder SHALL be able to permanently close their own `ACTIVE` or `FROZEN` card, including one with bank holds. The request SHALL require an explicit confirmation flag (`confirm: true`) and MAY include a reason code (`NO_LONGER_NEEDED`, `SUSPECTED_COMPROMISE`, `OTHER`). On request the card SHALL move to `CLOSING`, be blocked for authorizations immediately, and be terminated at the processor; on processor confirmation it SHALL move to `CLOSED`. Closure SHALL be irreversible; a closed card SHALL NOT be reopened by any actor. Closing SHALL NOT delete any card, transaction or audit data. Transactions authorized before closure SHALL still settle and be recorded.

#### Scenario: Close confirmed
- **WHEN** a cardholder closes their `ACTIVE` card with `confirm: true`
- **THEN** the card becomes `CLOSING`, then `CLOSED` after processor confirmation, with `CARD_CLOSE_REQUESTED` and `CARD_CLOSED` audit events recorded

#### Scenario: Close without confirmation
- **WHEN** a close request omits `confirm: true`
- **THEN** the system responds `422` with error code `CONFIRMATION_REQUIRED` and the card is unchanged

#### Scenario: Operations on closing card
- **WHEN** any actor attempts to freeze, unfreeze, change limits or reveal details of a `CLOSING` card
- **THEN** the system responds `409` with error code `CARD_CLOSING`

#### Scenario: Repeated close
- **WHEN** a cardholder closes a card that is already `CLOSING` or `CLOSED`
- **THEN** the system responds `200` with the current card and records no new event

#### Scenario: Late clearing after closure
- **WHEN** the processor sends a clearing for a transaction authorized before closure
- **THEN** the transaction is recorded against the closed card and visible in its history

### Requirement: Processor-initiated termination and expiry
If the processor reports that a card was terminated or expired outside our request (e.g. network-initiated), the system SHALL move the card to `CLOSED` with reason `PROCESSOR_TERMINATED` or `EXPIRED`, record an audit event with actor `SYSTEM`, and notify the cardholder.

#### Scenario: Card expires
- **WHEN** the processor reports a card as expired
- **THEN** the card becomes `CLOSED` with reason `EXPIRED` and a `CARD_CLOSED` event with actor `SYSTEM` is recorded

### Requirement: Cardholder lists and views own cards
A cardholder SHALL be able to list their own cards and view a single own card. The list SHALL by default include cards in `PENDING`, `ACTIVE`, `FROZEN` and `CLOSING`, and SHALL include `CLOSED` and `ISSUANCE_FAILED` cards when `includeClosed=true`. Cards SHALL be ordered by creation time, newest first. Each card SHALL include id, status, `frozenBy`, `canUnfreeze`, masked number, expiry month/year, brand, currency, nickname, linked account id, limits, `processorSync` (`SYNCED` or `PENDING`), created and closed timestamps.

#### Scenario: Default list hides closed cards
- **WHEN** a cardholder with one active and one closed card lists cards without parameters
- **THEN** only the active card is returned

### Requirement: Card nickname change
A cardholder SHALL be able to change or clear the nickname of an own non-terminal, issued card, using the nickname rules from card creation. The change SHALL be audited.

#### Scenario: Rename card
- **WHEN** a cardholder sets the nickname of their active card to "Subscriptions"
- **THEN** the nickname is updated and a `CARD_NICKNAME_CHANGED` audit event with old and new values is recorded
