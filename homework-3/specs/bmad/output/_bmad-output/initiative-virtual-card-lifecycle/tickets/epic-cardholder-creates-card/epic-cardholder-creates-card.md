---
type: epic
title: "Cardholders create a virtual card issued by the Processor"
parent: "initiative-virtual-card-lifecycle"
covers: ["BR-1", "BR-9", "BR-12"]
okrs: [OKR-1]
invariants: ["INV-1", "INV-2", "INV-3", "INV-4", "INV-8"]
sources:
  - _bmad-output/initiative-virtual-card-lifecycle/initiative-virtual-card-lifecycle.md
  - _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md
companions:
  - _bmad-output/initiative-virtual-card-lifecycle/arch-spine-virtual-card-lifecycle/arch-spine-virtual-card-lifecycle.md
after: []
refined: true
risk: high
---

# Cardholders create a virtual card issued by the Processor

## Description

A cardholder creates a virtual card on an own eligible Account and the Processor issues it. This epic builds the shared core later epics reuse: the Processor client and signed webhook intake with quarantine, retry and stuck handling, request idempotency, and the hash-chained audit write path. Requirements keep their SRS ids verbatim per [requirement-ownership.md](../../requirement-ownership.md); the [architecture spine](../../arch-spine-virtual-card-lifecycle/arch-spine-virtual-card-lifecycle.md) binds this epic through AD-1 – AD-6, AD-9 – AD-15, AD-17 – AD-19, AD-21 and AD-23.

## Outcome

A cardholder gets an issued virtual card, or sees it `PENDING` while the Processor retries, and every change lands in the audit chain.

## OKRs

- **OKR-1 — Self-service replaces support:** moved per the parent's Capabilities row BR-1; measured outside the Card Service from support-ticket categories, so this epic carries no measurement clause.

## Invariants

Binds parent INV-1, INV-2, INV-3, INV-4, INV-8 (see the parent's Invariants).

## Requirements

- **FR-30 — Create request:** WHEN a cardholder submits a valid create request with an `account_id`, the Card Service shall create a Card in status `PENDING`.
- **FR-31 — Account ownership:** IF the cardholder is not an owner of the Account, THEN the Card Service shall reject the request with `ACCOUNT_NOT_ELIGIBLE`.
- **FR-32 — Account status:** IF the Account status in core banking is not open and active, THEN the Card Service shall reject the request with `ACCOUNT_NOT_ELIGIBLE`.
- **FR-33 — Card count cap:** IF the Account has `MAX_CARDS_PER_ACCOUNT` non-terminal Cards, THEN the Card Service shall reject the request with `CARD_LIMIT_REACHED`.
- **FR-34 — Nickname length:** IF a nickname is present and not 1 to 30 Unicode characters, THEN the Card Service shall reject the request with `NICKNAME_INVALID`.
- **FR-35 — Nickname digits:** IF a nickname contains 12 or more digits, THEN the Card Service shall reject the request with `NICKNAME_INVALID`.
- **FR-36 — Card currency:** The Card Service shall set the Card currency equal to the Account currency at creation.
- **FR-37 — Issue at Processor:** WHEN the Card Service creates a Card, the Card Service shall send an issue-card command to the Processor.
- **FR-38 — Store issuance data:** WHEN the Processor confirms issuance, the Card Service shall store the card token, last four digits, and card network.
- **FR-39 — Activate:** WHEN the Processor confirms issuance for a Card with no active freeze hold, the Card Service shall set status `ACTIVE`.
- **FR-41 — Issuance rejection:** IF the Processor definitively rejects issuance, THEN the Card Service shall set status `FAILED` with the Processor reason code.
- **FR-42 — Issuance unknown:** IF the issue-card command has an indeterminate result, THEN the Card Service shall keep status `PENDING`.
- **FR-43 — Initial limits:** The Card Service shall create every Card with all three spending limits set to null.
- **E01-REQ-01 — List own cards:** WHEN a cardholder lists cards, the Card Service shall return only the cardholder's own Cards, filtered by `account_id` and `status` when given.
- **E01-REQ-02 — Own card detail:** WHEN a cardholder requests an own Card, the Card Service shall return its status, nickname, network, last four digits, currency, limits, and `pending_operation`.
- **IR-1 — Cardholder auth:** The Card Service shall accept Cardholder API requests only with a valid access token from the identity provider.
- **IR-2 — Ownership check:** IF a cardholder requests a Card that the cardholder does not own, THEN the Card Service shall return `CARD_NOT_FOUND`.
- **IR-6 — Timestamps:** The Card Service shall encode every timestamp as RFC 3339 in UTC.
- **IR-7 — Error body:** The Card Service shall return every error as `{code, message, request_id}` with the HTTP status in the error code table.
- **IR-8 — Effective response:** WHEN a command takes full effect before the response, the Card Service shall return HTTP 200, or HTTP 201 for create.
- **IR-9 — Pending response:** WHEN a command waits for Processor confirmation, the Card Service shall return HTTP 202 with the Card and its `pending_operation`.
- **E01-REQ-03 — Inline deadline:** IF the Processor gives no final result by `INLINE_DEADLINE` after request start, THEN the Card Service shall answer with HTTP 202.
- **IR-21 — Core banking read:** The Card Service shall read Account ownership, status and currency from core banking for each create request.
- **FR-6 — Rejection audited:** WHEN the Processor definitively rejects any command, the Card Service shall write an audit event with outcome `REJECTED` and the Processor reason code.
- **FR-7 — Pending marker:** WHILE a Processor command for a Card is unconfirmed, the Card Service shall show that command in the Card `pending_operation` field.
- **FR-12 — Retry:** WHILE a command has an indeterminate result, the Card Service shall retry the command per QR-9 with the same Processor idempotency key.
- **FR-13 — Stuck state:** IF retries of a command reach the QR-9 limit, THEN the Card Service shall set the Card sync state to `STUCK`.
- **FR-14 — Stuck alert:** WHEN a Card sync state becomes `STUCK`, the Card Service shall raise an operations alert.
- **E01-REQ-05 — Stuck audited:** WHEN a Card sync state becomes `STUCK`, the Card Service shall write an audit event `SYNC_STUCK`.
- **FR-15 — Command matching:** The Card Service shall match each Processor result and webhook to its command by the Processor idempotency key or command id.
- **FR-16 — Stale status event:** IF a Processor card-status event is older than the last applied card-status event for the Card, THEN the Card Service shall ignore the event.
- **IR-10 — Outbound commands:** The Card Service shall call the Processor for issue card, block, unblock, set spend controls, terminate, and create secure display session.
- **IR-11 — Outbound idempotency:** The Card Service shall send a unique idempotency key with every Processor command that changes state.
- **IR-12 — Outbound timeout:** IF a Processor call has no response within `PROCESSOR_TIMEOUT`, THEN the Card Service shall treat the result as indeterminate.
- **IR-13 — Webhook signature:** IF a Processor webhook fails signature verification, THEN the Card Service shall reject the webhook with HTTP 401.
- **IR-14 — Webhook replay:** IF a Processor webhook signed timestamp is older than `WEBHOOK_REPLAY_WINDOW`, THEN the Card Service shall reject the webhook with HTTP 401.
- **IR-15 — Security log:** WHEN the Card Service rejects a Processor webhook, the Card Service shall write an entry to the security log.
- **IR-16 — Webhook ack:** WHEN the Card Service stores a valid Processor webhook, the Card Service shall acknowledge the webhook with HTTP 2xx.
- **IR-17 — Unknown card token:** IF a valid Processor webhook names an unknown card token, THEN the Card Service shall store the webhook in the quarantine list.
- **IR-18 — Quarantine alert:** WHEN the Card Service stores a webhook in the quarantine list, the Card Service shall raise an operations alert.
- **IR-19 — Quarantine replay:** WHEN the Card Service stores a new card token, the Card Service shall process the quarantined webhooks for that token.
- **IR-20 — No PAN in payloads:** IF a Processor payload contains a PAN or CVV field, THEN the Card Service shall discard that field before any storage or logging.
- **FR-111 — Audit every change:** WHEN any Card status, freeze hold, or limit changes, the Card Service shall write one audit event.
- **FR-112 — Atomic audit:** IF the Card Service cannot write the audit event for a change, THEN the Card Service shall not commit the change.
- **FR-113 — Audit fields:** The Card Service shall record in every audit event the fields in the SRS audit event fields table.
- **FR-115 — Before and after:** The Card Service shall record the before value and the after value of every changed field in the audit event.
- **FR-117 — Processor results:** WHEN the Card Service receives a final result for a Processor command, the Card Service shall write an audit event with that result.
- **FR-118 — Append-only:** The Card Service shall not offer any operation that updates or deletes an audit event.
- **FR-119 — Sequence:** The Card Service shall give each audit event a gap-free, increasing sequence number `seq` across the whole audit store.
- **FR-120 — Hash chain:** The Card Service shall set each event `hash` to SHA-256 of the RFC 8785 canonical JSON of the event without `hash`.
- **FR-121 — Chain start:** The Card Service shall set `prev_hash` of the first audit event to 64 zero characters.
- **CR-1 — Complete audit:** The Card Service shall write an audit event for every state change of a Card, freeze hold, or limit.
- **CR-2 — Attributable audit:** The Card Service shall attribute every audit event to one authenticated actor or to a named system component.
- **FR-128 — Key required:** IF a mutating request on either API has no `Idempotency-Key` header, THEN the Card Service shall reject the request with `IDEMPOTENCY_KEY_REQUIRED`.
- **FR-129 — Idempotent replay:** WHEN the same actor repeats a method and path with a key seen within `IDEMPOTENCY_TTL`, the Card Service shall return the first response.
- **FR-130 — Key reuse mismatch:** IF a reused idempotency key arrives with a different request body, THEN the Card Service shall reject the request with `IDEMPOTENCY_KEY_REUSED`.
- **E01-REQ-04 — Key in progress:** IF a request reuses an idempotency key whose first request is still in progress, THEN the Card Service shall reject it with `IDEMPOTENCY_KEY_IN_PROGRESS`.
- **QR-2 — Mutation latency:** The Card Service shall answer mutating requests, including the Processor call, within 2 s at p95 over 24 hours.
- **QR-6 — Audit durability:** The Card Service shall lose zero committed audit events in a single-zone failure.
- **QR-8 — Clock:** The Card Service shall keep server clocks within 100 ms of UTC by NTP.
- **QR-9 — Retry policy:** The Card Service shall retry indeterminate Processor commands with exponential backoff from 1 s to 5 min, for at most 24 hours.
- **QR-10 — Transport security:** The Card Service shall accept connections only over TLS 1.2 or later.
- **QR-11 — Encryption at rest:** The Card Service shall encrypt every data store, including the audit store, at rest.
- **QR-12 — Log hygiene:** The Card Service shall not write PAN, CVV, expiry, access tokens, or secure display tokens to any log.
- **CR-4 — PAN boundary:** The Card Service shall not store, log, or transmit PAN or CVV.
- **DC-1 — Processor owns PAN:** The Card Service shall store only the Processor card token, network, and last four digits to identify a card.
- **DC-3 — Money type:** The Card Service shall hold every Money value as integer minor units plus an ISO 4217 currency in storage, API, and events.
- **DC-5 — Configuration:** The Card Service shall read every parameter in the SRS DC-5 table from configuration, not code constants.

## Done when

- Against the stub Processor, a create returns 201 `ACTIVE` on confirmation, 202 `PENDING` with `pending_operation` `ISSUE` when no final result arrives by `INLINE_DEADLINE`, and `FAILED` on rejection, each with its audit event (FR-30, FR-37 – FR-39, FR-41, FR-42, IR-8, IR-9, E01-REQ-03).
- Not-owned or inactive Account, card cap, and both nickname rules each return their SRS error code and HTTP status; another cardholder's card returns `CARD_NOT_FOUND` (FR-31 – FR-35, IR-2, IR-7).
- Retries reuse the Processor idempotency key, and a Card reaches `STUCK` with an operations alert and a `SYNC_STUCK` audit event at the QR-9 limit (FR-12 – FR-14, E01-REQ-05).
- Bad-signature and replayed webhooks get HTTP 401 with a security log entry; an unknown-token webhook is quarantined with an alert and replayed when the token is stored (IR-13 – IR-19).
- The first audit event has a zero `prev_hash`, `seq` has no gap after a rolled-back change, and each event hash matches its canonical JSON (FR-112, FR-119 – FR-121, INV-1, INV-2).
- A repeated create with the same `Idempotency-Key` returns the first response, a changed body returns `IDEMPOTENCY_KEY_REUSED`, a duplicate during the first returns `IDEMPOTENCY_KEY_IN_PROGRESS`, and a missing key returns `IDEMPOTENCY_KEY_REQUIRED` (FR-128 – FR-130, E01-REQ-04, INV-8).
- In staging, a create load test meets QR-2, audit appends meet the AD-17 gate, a zone-failover drill loses no committed audit event (QR-6), and a log and database scan finds no PAN, CVV, or expiry (CR-4, QR-12, INV-3).
- Every owned id with SRS Verif. T maps to a passing automated test named by its id; each I or A id has an inspection or analysis record.

## Boundaries

- Non-goal: freeze, limits, transactions, card details, and close — epics 2, 5, 4, 6, 7; this epic stores no freeze hold and sends only `ISSUE`, though its Processor client exposes every IR-10 call.
- Non-goal: `FROZEN` on issuance under a bank hold (FR-40) — epic 2.
- Non-goal: checkpoints, chain check, and export — epic 8.
- Non-goal: the staff action that resolves a `STUCK` Card (OQ-14) — deferred to epic 2 by the architecture spine.
- Touch point: core banking — Account owner, status, currency per create (IR-21); owner: this epic.
- Touch point: identity provider — cardholder access tokens (IR-1); owner: this epic.
- Touch point: bank security log and monitoring system — rejected webhooks and operations alerts; owner: this epic.

## References

- parent — _bmad-output/initiative-virtual-card-lifecycle/initiative-virtual-card-lifecycle.md, section Capabilities
- srs — _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md, sections Create card, Command commit and Processor sync, Audit trail, Concurrency and idempotency, Interface requirements, Quality requirements, Compliance requirements, Design constraints
- arch-spine — _bmad-output/initiative-virtual-card-lifecycle/arch-spine-virtual-card-lifecycle/arch-spine-virtual-card-lifecycle.md, sections Processor connection and commit model, Webhook intake and drift, Audit hash chain, Contract index
- companion — _bmad-output/initiative-virtual-card-lifecycle/requirement-ownership.md

## Notes

- Open question: OQ-11 — do joint accounts or authorized users exist? Affects FR-31, IR-2. Owner: Product.
- Open question: OQ-14 — which staff action resolves a `STUCK` Card? Owner: Operations and engineering.
- Open question: Which Processor vendor? It fixes the signature scheme, idempotency header, final-vs-indeterminate errors, and echo semantics (arch spine). Owner: Engineering.
- Open question: How do operations alerts and security-log entries leave the service? Owner: Platform and Security (arch spine).
- Open question: Confirm expiry is dropped at intake and shown only in secure display (AD-3, INV-3). Owner: Product and Compliance.
- Assumption: E01-REQ-01 and E01-REQ-02 are minted for `GET /v1/cards` (SN-1) and `GET /v1/cards/{card_id}`, which the SRS lists without an FR row; epic 5 adds remaining amounts (FR-73).
- Assumption: E01-REQ-03 follows arch spine AD-11 over the SRS create diagram: 201 vs 202 is decided by `INLINE_DEADLINE` (1.8 s, a new DC-5 parameter), not `PROCESSOR_TIMEOUT`, to meet QR-2. User had no preference (2026-12-06); SRS change request to the SRS author.
- Assumption: E01-REQ-04 follows AD-12: a duplicate during an in-progress request gets 409 `IDEMPOTENCY_KEY_IN_PROGRESS`, a code the SRS error table lacks. User had no preference (2026-12-06); SRS change request to the SRS author.
- Assumption: E01-REQ-05 follows AD-18: a `STUCK` transition writes `SYNC_STUCK`, an action the SRS lacks; `COMMAND_CANCELLED` lands with epics 2 and 7. User had no preference (2026-12-06); SRS change request to the SRS author.
