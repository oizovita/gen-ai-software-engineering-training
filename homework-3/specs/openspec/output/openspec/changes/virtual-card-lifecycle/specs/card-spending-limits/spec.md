## ADDED Requirements

### Requirement: Limit types and windows
A card SHALL support three optional spending limits: `PER_TRANSACTION` (maximum amount of a single authorization), `DAILY` (maximum total approved spend per calendar day) and `MONTHLY` (maximum total approved spend per calendar month). Day and month boundaries SHALL be computed in the bank's configured limit timezone (one system-wide IANA timezone). Spend counted against `DAILY` and `MONTHLY` SHALL be the sum of approved purchase authorizations in the window in the card currency, reduced by reversals of those authorizations; refunds SHALL NOT restore limit capacity. A limit that is not set SHALL mean that only the product ceiling for that type applies.

#### Scenario: Daily window resets
- **WHEN** a card has reached its daily limit and the calendar day in the limit timezone ends
- **THEN** authorizations within the per-transaction and monthly limits are approved again on the new day

#### Scenario: Unset limit falls back to product ceiling
- **WHEN** a card has no `PER_TRANSACTION` limit and an authorization exceeds the product per-transaction ceiling
- **THEN** the authorization is declined

### Requirement: Exact money representation
All amounts (limits, transaction amounts, ceilings) SHALL be represented exactly. In APIs an amount SHALL be an object `{ "value": "<decimal string>", "currency": "<ISO 4217 code>" }`, where `value` is a non-negative base-10 string with at most the currency's minor-unit digits (e.g. 2 for EUR, 0 for JPY) and no exponent notation. Internally amounts SHALL be stored as integer minor units with the currency code. Binary floating-point SHALL NOT be used anywhere amounts are parsed, stored, compared or summed. The system SHALL reject, never round, values with excess precision.

#### Scenario: Excess precision rejected
- **WHEN** a cardholder sets a daily limit of `"100.005"` EUR
- **THEN** the system responds `422` with error code `INVALID_AMOUNT` and the limits are unchanged

#### Scenario: Numeric JSON rejected
- **WHEN** a request supplies a limit value as a JSON number instead of a string
- **THEN** the system responds `422` with error code `INVALID_AMOUNT`

#### Scenario: Exact round trip
- **WHEN** a cardholder sets a monthly limit of `"1234.56"` EUR and then reads the card
- **THEN** the returned value is exactly `"1234.56"` with currency `EUR`

### Requirement: Limit validation
When setting limits the system SHALL enforce: each set limit currency equals the card currency (`CURRENCY_MISMATCH` otherwise); each set limit value is greater than zero and not above the configured product ceiling for that type and currency (`LIMIT_OUT_OF_RANGE`); and, where both are set, `PER_TRANSACTION ≤ DAILY ≤ MONTHLY` and `PER_TRANSACTION ≤ MONTHLY` (`LIMITS_INCONSISTENT`). Violations SHALL be reported with `422`, listing every violated field, and SHALL leave limits unchanged.

#### Scenario: Above ceiling
- **WHEN** a cardholder sets a monthly limit above the product monthly ceiling
- **THEN** the system responds `422` with `LIMIT_OUT_OF_RANGE` for `MONTHLY`

#### Scenario: Zero limit
- **WHEN** a cardholder sets a per-transaction limit of `"0.00"`
- **THEN** the system responds `422` with `LIMIT_OUT_OF_RANGE` (freezing is the supported way to block spending)

#### Scenario: Currency mismatch
- **WHEN** a cardholder sets a USD limit on an EUR card
- **THEN** the system responds `422` with `CURRENCY_MISMATCH`

### Requirement: Cardholder sets, changes and removes limits
A cardholder SHALL be able to replace the full limit set of an own `ACTIVE` or `FROZEN` card in one request. A limit type omitted or set to `null` SHALL be removed. The request SHALL carry the card's current version (`If-Match` header with the card ETag); a stale version SHALL be rejected with `412` `PRECONDITION_FAILED`. Lowering a limit below spend already incurred in the current window SHALL be allowed and SHALL cause further authorizations in that window to be declined. Each change SHALL record a `CARD_LIMITS_CHANGED` audit event containing the full previous and new limit sets.

#### Scenario: Change limits
- **WHEN** a cardholder replaces limits `{DAILY: 200.00}` with `{PER_TRANSACTION: 50.00, DAILY: 300.00}` using the current ETag
- **THEN** the card's limits equal the new set, the audit event contains both sets, and the new limits are pushed to the processor

#### Scenario: Remove a limit
- **WHEN** a cardholder submits limits with `DAILY: null`
- **THEN** the card has no card-specific daily limit

#### Scenario: Stale version
- **WHEN** a cardholder submits limits with an outdated ETag
- **THEN** the system responds `412` with `PRECONDITION_FAILED` and limits are unchanged

#### Scenario: Limits on closed card
- **WHEN** a cardholder changes limits on a `CLOSED` card
- **THEN** the system responds `409` with `CARD_CLOSED`

### Requirement: Limit enforcement and effectiveness
Limits SHALL be enforced at authorization time by the card processor based on the limit set the system pushes. A limit change SHALL be reported to the cardholder as effective only once the processor has acknowledged it; until then the card SHALL show `processorSync: PENDING`. Authorizations declined because of a limit SHALL be recorded with the normalized decline reason `LIMIT_EXCEEDED`.

#### Scenario: Authorization above per-transaction limit
- **WHEN** a merchant requests authorization for 60.00 EUR on a card with a 50.00 EUR per-transaction limit
- **THEN** the authorization is declined and the card's transactions show a declined transaction with reason `LIMIT_EXCEEDED`

#### Scenario: Processor acknowledgement pending
- **WHEN** the processor has not yet acknowledged a limit change
- **THEN** the card is returned with the new limits and `processorSync: PENDING`, and becomes `SYNCED` after acknowledgement
