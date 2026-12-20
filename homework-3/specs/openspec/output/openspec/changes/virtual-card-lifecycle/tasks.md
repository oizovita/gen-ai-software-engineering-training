## 1. Foundations

- [ ] 1.1 Create the card management module/service skeleton with configuration keys listed in design.md (Configuration)
- [ ] 1.2 Implement the `Money` value type: decimal-string parsing with ISO 4217 minor-unit table, integer minor-unit storage, rejection of excess precision and JSON numbers, exact comparison/sum; unit tests incl. 0-, 2- and 3-decimal currencies
- [ ] 1.3 Implement the standard error body, error code catalogue and HTTP status mapping from design.md
- [ ] 1.4 Create DB schema: `cards`, `card_holds` (partial unique active-hold index), `card_transactions`, `card_audit_events`, `processor_outbox`, `processor_inbound_events`, `idempotency_keys`
- [ ] 1.5 Configure DB roles: application role has only INSERT/SELECT on `card_audit_events`; add a test proving UPDATE/DELETE fail

## 2. Access control

- [ ] 2.1 Implement cardholder authentication middleware for `/v1` and staff authentication (SSO token, MFA claim, ≤15 min lifetime) for `/internal/v1`; reject cross-use
- [ ] 2.2 Implement the policy module encoding the permission matrix as data, plus hold-type constraints
- [ ] 2.3 Add a table-driven test covering every cell of the permission matrix
- [ ] 2.4 Implement cardholder ownership checks returning 404 for non-owned cards/accounts
- [ ] 2.5 Implement self-access prevention for staff using the identity service staff→customer mapping

## 3. Audit trail

- [ ] 3.1 Implement the audit event writer (canonical JSON, per-chain sequence, prev_hash/hash) callable only inside the state-change transaction
- [ ] 3.2 Ensure chain appends are serialized per card (row lock) and test concurrent writes produce no fork
- [ ] 3.3 Record `ACCESS_DENIED` for staff denials and read events (`CARD_VIEWED`, `TRANSACTIONS_VIEWED`, `AUDIT_VIEWED`, `AUDIT_EXPORTED`)
- [ ] 3.4 Implement the daily chain verification job with alerting on mismatch/gaps; test by tampering a row
- [ ] 3.5 Add test asserting a failed audit insert rolls back the state change

## 4. Processor integration

- [ ] 4.1 Define the processor adapter interface and normalized code mappings; implement a fake processor for tests
- [ ] 4.2 Implement the concrete processor adapter (timeouts, retryable/non-retryable classification, idempotency refs)
- [ ] 4.3 Implement the outbox sync worker: exponential backoff, superseded-version skipping, `synced_controls_version` update, `PROCESSOR_SYNC_FAILED` after 5 min
- [ ] 4.4 Implement inline single-attempt delivery from API requests
- [ ] 4.5 Implement the webhook endpoint: HMAC signature + 5-min timestamp check, dual-secret rotation, PAN redaction, persistence keyed by event id, 2xx within 2 s
- [ ] 4.6 Implement async inbound event processing for card issued/failed/status changed/controls applied, with parking of unknown cards
- [ ] 4.7 Implement hourly controls/status reconciliation (drift correction, processor-initiated closure) and daily transaction reconciliation

## 5. Card issuance

- [ ] 5.1 Implement `POST /v1/cards` with nickname validation, eligibility checks (customer status, account ownership/status/currency, max cards) and error codes
- [ ] 5.2 Implement idempotency key handling (required header, request hash, 24h retention, reuse rejection)
- [ ] 5.3 Apply initial or product default limits at creation
- [ ] 5.4 Implement issuance flow: `PENDING` → inline issue attempt → `ACTIVE` (201) or remain `PENDING` (202); async completion via webhook/outbox
- [ ] 5.5 Implement pending-timeout job (lookup by idempotency ref, then `ACTIVE` or `ISSUANCE_FAILED`) and cardholder notification on failure

## 6. Lifecycle (holds and closing)

- [ ] 6.1 Implement the status derivation and transition guard (table in card-lifecycle spec) with optimistic version/row locking
- [ ] 6.2 Implement `POST /v1/cards/{id}/freeze` and `/unfreeze` (idempotent no-op, `CARD_HELD_BY_BANK`)
- [ ] 6.3 Implement `frozenBy` / `canUnfreeze` projection without exposing bank hold details
- [ ] 6.4 Implement `POST /v1/cards/{id}/close` with confirmation, `CLOSING` → block → terminate → `CLOSED`, idempotent repeat
- [ ] 6.5 Implement `GET /v1/cards` (default filter, `includeClosed`), `GET /v1/cards/{id}` with ETag, and `PATCH` nickname
- [ ] 6.6 Reject operations on `PENDING`, `CLOSING`, `CLOSED`, `ISSUANCE_FAILED` cards with the specified codes

## 7. Spending limits

- [ ] 7.1 Implement limit validation (currency, >0, ceilings, ordering) reporting all violations
- [ ] 7.2 Implement `PUT /v1/cards/{id}/limits` with `If-Match`, full replace semantics, `CARD_LIMITS_CHANGED` with before/after
- [ ] 7.3 Map limit set to processor controls in the adapter and verify window semantics against processor sandbox (Open Question 1)

## 8. Transactions

- [ ] 8.1 Implement transaction ingestion from authorization/clearing/reversal/refund/decline events with monotonic status rules and idempotency
- [ ] 8.2 Implement `GET /v1/cards/{id}/transactions` (cursor pagination, filters, limits on page size) and single transaction fetch
- [ ] 8.3 Implement staff transaction endpoints with processor references and access auditing

## 9. Sensitive data

- [ ] 9.1 Implement `POST /v1/cards/{id}/display-token` with step-up check, status check, rate limiting and `CARD_DETAILS_REVEALED`
- [ ] 9.2 Add PAN-pattern (Luhn) redaction to inbound payload persistence and log pipeline; add automated PAN scan to CI/ops
- [ ] 9.3 Verify staff serializers expose only masked number, expiry, brand, customer id and name

## 10. Operations console API

- [ ] 10.1 Implement `GET /internal/v1/cards` lookup by exactly one criterion with pagination and `CARD_VIEWED`
- [ ] 10.2 Implement staff card detail with full hold history
- [ ] 10.3 Implement place/lift hold endpoints with reason code validation per hold type, note/case ref rules and conflict codes
- [ ] 10.4 Implement cardholder notifications for bank `CARDHOLDER`/`FRAUD` holds (none for `COMPLIANCE`), non-blocking on failure
- [ ] 10.5 Implement audit trail query and JSON Lines export endpoints

## 11. Verification and rollout

- [ ] 11.1 Write acceptance tests mapping 1:1 to every spec scenario
- [ ] 11.2 Run processor sandbox end-to-end tests including outage, duplicate and out-of-order webhook simulations
- [ ] 11.3 Obtain security/PCI scope review and compliance sign-off on permission matrix, audit format and retention
- [ ] 11.4 Add feature flag, dashboards and alerts (sync lag, parked events, chain verification, reconciliation diffs) and execute staged rollout
