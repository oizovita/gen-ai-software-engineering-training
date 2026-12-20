## ADDED Requirements

### Requirement: Cardholder creates a virtual card on an own account
The system SHALL allow an authenticated cardholder to request a new virtual card linked to an account they are entitled to issue cards on. The request SHALL contain the `accountId` and MAY contain a `nickname` (1–40 characters after trimming, Unicode letters, digits, spaces and `-_.'` only) and an initial set of spending limits. The card's currency SHALL equal the linked account's currency. The name on the card SHALL be the cardholder's legal name from the identity service; the cardholder SHALL NOT be able to supply it.

#### Scenario: Successful creation with immediate processor confirmation
- **WHEN** an eligible cardholder submits a create-card request for an account they own and the processor confirms issuance within the synchronous timeout
- **THEN** the system responds `201 Created` with the card in status `ACTIVE`, containing card id, masked number (last 4 digits), expiry month/year, network brand, currency, nickname, limits and linked account id
- **AND** a `CARD_CREATED` audit event and a `CARD_ISSUED` audit event are recorded

#### Scenario: Creation pending at processor
- **WHEN** an eligible cardholder submits a create-card request and the processor does not confirm within the synchronous timeout
- **THEN** the system responds `202 Accepted` with the card in status `PENDING` and no card number data
- **AND** the system continues issuance asynchronously and transitions the card to `ACTIVE` when the processor confirms

#### Scenario: Nickname invalid
- **WHEN** the request contains a nickname longer than 40 characters or with disallowed characters
- **THEN** the system responds `422` with error code `VALIDATION_FAILED` identifying the `nickname` field and creates no card

### Requirement: Issuance eligibility rules
The system SHALL create a card only if all of the following hold at request time: the cardholder's customer status is `ACTIVE` (KYC verified, not restricted); the accounts service confirms the cardholder may issue cards on the account; the account status is `ACTIVE`; the account currency is in the configured set of card-supported currencies; and the cardholder has fewer than the configured maximum (default 5) of cards in status `PENDING`, `ACTIVE`, `FROZEN` or `CLOSING`.

#### Scenario: Account not owned by cardholder
- **WHEN** a cardholder requests a card on an account they are not entitled to
- **THEN** the system responds `404` with error code `ACCOUNT_NOT_FOUND` and creates no card

#### Scenario: Account not active
- **WHEN** a cardholder requests a card on an own account whose status is not `ACTIVE`
- **THEN** the system responds `422` with error code `ACCOUNT_NOT_ELIGIBLE` and creates no card

#### Scenario: Customer restricted
- **WHEN** a cardholder whose customer status is not `ACTIVE` requests a card
- **THEN** the system responds `403` with error code `CUSTOMER_NOT_ELIGIBLE` and creates no card

#### Scenario: Card limit per customer reached
- **WHEN** a cardholder already holding the maximum number of non-terminal cards requests another card
- **THEN** the system responds `422` with error code `CARD_COUNT_LIMIT_REACHED` and creates no card

#### Scenario: Closed and failed cards do not count
- **WHEN** a cardholder at the maximum closes one card and then requests a new one
- **THEN** the closed card is not counted and the new card is created

### Requirement: Idempotent card creation
The create-card request SHALL require an `Idempotency-Key` header (a client-generated UUID). The system SHALL store the key scoped to the cardholder for at least 24 hours. A repeated request with the same key and identical body SHALL return the original response without creating another card. A repeated request with the same key and a different body SHALL be rejected.

#### Scenario: Retried request
- **WHEN** a cardholder submits the same create-card request twice with the same `Idempotency-Key`
- **THEN** exactly one card exists and both responses reference the same card id

#### Scenario: Key reused with different body
- **WHEN** a cardholder reuses an `Idempotency-Key` with a different `accountId`
- **THEN** the system responds `422` with error code `IDEMPOTENCY_KEY_REUSED` and creates no card

#### Scenario: Missing key
- **WHEN** a create-card request has no `Idempotency-Key` header
- **THEN** the system responds `400` with error code `IDEMPOTENCY_KEY_REQUIRED`

### Requirement: Default and initial limits at creation
If the create request contains limits, they SHALL be validated with the same rules as a limit change (see `card-spending-limits`) and applied to the new card. If it contains none, the system SHALL apply the configured product default limits for the card's currency.

#### Scenario: No limits supplied
- **WHEN** a card is created without limits
- **THEN** the card is created with the product default limits for its currency

#### Scenario: Invalid initial limits
- **WHEN** a card is created with a daily limit lower than its per-transaction limit
- **THEN** the system responds `422` with error code `LIMITS_INCONSISTENT` and creates no card

### Requirement: Failed issuance
If the processor definitively rejects issuance, or issuance is not confirmed within the configured maximum pending duration (default 24 hours) despite retries, the system SHALL move the card to the terminal status `ISSUANCE_FAILED` with a normalized failure reason, record a `CARD_ISSUANCE_FAILED` audit event, and notify the cardholder. A card in `ISSUANCE_FAILED` SHALL accept no further operations.

#### Scenario: Processor rejects issuance
- **WHEN** the processor responds to an issuance request with a non-retryable error
- **THEN** the card status becomes `ISSUANCE_FAILED` and the cardholder is notified that the card could not be created

#### Scenario: Pending too long
- **WHEN** a card has been `PENDING` for longer than the maximum pending duration
- **THEN** the system first checks the processor for the card by its idempotency reference; if the processor has issued it the card becomes `ACTIVE`, otherwise it becomes `ISSUANCE_FAILED`

#### Scenario: Operation on pending card
- **WHEN** a cardholder attempts to freeze, change limits, reveal details or close a `PENDING` card
- **THEN** the system responds `409` with error code `CARD_NOT_READY`
