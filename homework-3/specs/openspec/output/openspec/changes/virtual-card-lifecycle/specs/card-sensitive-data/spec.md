## ADDED Requirements

### Requirement: No storage or transit of full card data
The system SHALL NOT store, log, cache, or transmit through its own backend the full card number (PAN), card security code (CVV/CVC), or any card authentication data. The system SHALL store only: the processor's card reference/token, the last 4 digits of the PAN, expiry month and year, and network brand. Processor API operations used SHALL be ones that do not return PAN or CVV to our backend.

#### Scenario: Processor payload contains a PAN-like value
- **WHEN** an inbound processor payload unexpectedly contains a field matching a PAN pattern (13–19 digits passing Luhn check)
- **THEN** the value is redacted before persistence or logging and a security alert is raised

#### Scenario: Logs are scanned
- **WHEN** the automated PAN-detection scan runs over application logs and databases
- **THEN** it finds no PAN or CVV values

### Requirement: Masked display
Wherever a card number is shown in our APIs, it SHALL be shown only as the last 4 digits (`maskedNumber`, e.g. `"•••• 4821"`). This applies to cardholders and to all staff roles.

#### Scenario: Staff card view
- **WHEN** a compliance officer views a card
- **THEN** the response contains only the masked number, expiry month/year and brand, never the full PAN or CVV

### Requirement: Cardholder reveals card details via secure display
A cardholder SHALL be able to view the full PAN, CVV and expiry of an own `ACTIVE` or `FROZEN` card only through the processor's secure display component. To do so the system SHALL: require that the cardholder completed step-up authentication (biometric or OTP) within the last 5 minutes; request from the processor a single-use display token valid for at most 5 minutes and bound to the card; and return only that token to the client, which renders the details directly from the processor. Each successful reveal SHALL be audited as `CARD_DETAILS_REVEALED`. Reveals SHALL be rate limited per card (configurable, default 10 per rolling hour). Staff SHALL NOT be able to reveal card details by any means.

#### Scenario: Reveal with recent step-up
- **WHEN** a cardholder who completed step-up authentication 2 minutes ago requests card details for their active card
- **THEN** the system returns a processor display token and its expiry, and records `CARD_DETAILS_REVEALED`

#### Scenario: Reveal without step-up
- **WHEN** a cardholder without step-up authentication in the last 5 minutes requests card details
- **THEN** the system responds `401` with error code `STEP_UP_REQUIRED` and no token is issued

#### Scenario: Reveal on closed card
- **WHEN** a cardholder requests details of a `CLOSED` or `CLOSING` card
- **THEN** the system responds `409` with `CARD_CLOSED` or `CARD_CLOSING`

#### Scenario: Rate limit exceeded
- **WHEN** a cardholder requests an 11th reveal for the same card within an hour
- **THEN** the system responds `429` with error code `RATE_LIMITED`

#### Scenario: Staff attempts reveal
- **WHEN** any staff identity calls the reveal endpoint
- **THEN** the system responds `403` with `FORBIDDEN` and records a `ACCESS_DENIED` audit event

### Requirement: Data minimization in staff views
Staff responses SHALL include only the cardholder data needed for the task: customer id and full name of the card owner. They SHALL NOT include the cardholder's contact details, address or identity documents.

#### Scenario: Support views card owner
- **WHEN** a support agent views a card
- **THEN** the owner block contains only customer id and full name
