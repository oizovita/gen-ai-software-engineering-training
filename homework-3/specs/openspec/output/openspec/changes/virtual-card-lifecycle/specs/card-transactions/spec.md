## ADDED Requirements

### Requirement: Transaction record
The system SHALL maintain a transaction record per processor transaction with: transaction id; card id; processor transaction reference; kind (`PURCHASE`, `REFUND`); status (`AUTHORIZED`, `SETTLED`, `REVERSED`, `DECLINED`); billing amount in card currency; original amount and currency when different; merchant name, merchant category code (MCC) and merchant country; normalized decline reason when declined (`LIMIT_EXCEEDED`, `CARD_FROZEN`, `CARD_CLOSED`, `INSUFFICIENT_FUNDS`, `SUSPECTED_FRAUD`, `INVALID_CARD_DATA`, `OTHER`); and timestamps for authorization, settlement, reversal or decline. Amounts SHALL follow the exact money rules in `card-spending-limits`. Transaction records SHALL contain no PAN or CVV.

#### Scenario: Purchase authorized then settled
- **WHEN** the processor sends an authorization for 25.00 EUR and later a clearing for 25.00 EUR referencing it
- **THEN** one transaction exists with status `SETTLED`, billing amount 25.00 EUR, and both timestamps set

#### Scenario: Clearing differs from authorization
- **WHEN** the clearing amount differs from the authorized amount (e.g. tip or partial capture)
- **THEN** the transaction's billing amount is the cleared amount and the authorized amount is retained as `authorizedAmount`

#### Scenario: Authorization reversed
- **WHEN** the processor sends a reversal for an authorized transaction
- **THEN** the transaction status becomes `REVERSED`

#### Scenario: Refund
- **WHEN** the processor sends a refund for a merchant
- **THEN** a separate transaction of kind `REFUND` is recorded and linked to the original purchase when the processor provides the reference

#### Scenario: Foreign currency purchase
- **WHEN** a purchase is made in USD on an EUR card
- **THEN** the transaction shows the original USD amount and the EUR billing amount

### Requirement: Transaction ingestion is monotonic and idempotent
Transaction updates SHALL be derived from processor events. Processing the same event more than once SHALL have no additional effect. Events arriving out of order SHALL NOT move a transaction backwards: `SETTLED`, `REVERSED` and `DECLINED` are final for purchase status, except that a settlement received after a reversal SHALL set `SETTLED` and raise a reconciliation alert.

#### Scenario: Duplicate webhook
- **WHEN** the same authorization event is delivered twice
- **THEN** exactly one transaction exists

#### Scenario: Clearing before authorization
- **WHEN** a clearing event arrives before its authorization event
- **THEN** the transaction is created as `SETTLED`, and the later authorization event only fills missing authorization fields

### Requirement: Cardholder views card transactions
A cardholder SHALL be able to list transactions of an own card in any status, including `CLOSED`. Results SHALL be sorted by the most recent event time descending, use opaque cursor pagination (default page size 20, maximum 100), and support filtering by time range (`from`, `to`, inclusive start, exclusive end, ISO 8601 with offset) and by status. Declined transactions SHALL be included with their normalized decline reason. A cardholder SHALL also be able to fetch a single transaction by id.

#### Scenario: Paginated list
- **WHEN** a cardholder lists transactions of a card with 45 transactions using the default page size
- **THEN** the first page contains the 20 most recent transactions and a `nextCursor`

#### Scenario: Page size above maximum
- **WHEN** a cardholder requests a page size of 500
- **THEN** the system responds `422` with error code `VALIDATION_FAILED`

#### Scenario: Another customer's card
- **WHEN** a cardholder lists transactions for a card they do not own
- **THEN** the system responds `404` with error code `CARD_NOT_FOUND`

### Requirement: Staff view card transactions
Staff with the transaction-view permission SHALL be able to list and fetch a card's transactions with the same filters, plus the processor transaction reference and raw processor decline code. Each staff listing SHALL be audited as `TRANSACTIONS_VIEWED`.

#### Scenario: Fraud analyst reviews transactions
- **WHEN** a fraud analyst lists transactions of a card
- **THEN** the transactions are returned with processor references and a `TRANSACTIONS_VIEWED` audit event is recorded
