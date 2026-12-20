# Agent Guidelines: Card Service

Guidelines for AI coding agents implementing [specification.md](specification.md). The spec is the
source of truth; this file states how to work and which rules are never negotiable. If the spec and
this file disagree, stop and ask.

## 1. Domain in one paragraph

We are an EU e-money institution (Ireland, EUR only). The Card Service lets cardholders manage Visa
virtual debit cards and lets support, fraud and compliance staff act on them. A third-party processor
holds card numbers and calls our webhook to approve or decline every payment within 1.5 s. We own the
card's intended state (holds, limits, closure), the authorisation decision, and the audit trail.
Regulations in play: PSD2 (incl. SCA), GDPR, PCI DSS, EBA guidelines, AML.

## 2. Tech stack

- Python 3.12, FastAPI, Pydantic v2, SQLAlchemy 2 (async), Alembic, PostgreSQL 16, RabbitMQ,
  Kubernetes.
- Tests: pytest, testcontainers (real PostgreSQL), hypothesis for money and window arithmetic, Locust
  for load.
- Tooling: `ruff` (lint + format), `mypy --strict` on `src/`. All must pass before a task is done.
- Do not add dependencies beyond these without asking. Prefer the standard library.

## 3. Non-negotiable domain rules

1. **No PAN, no CVV, anywhere.** Never accept, store, log, return, put in events or test fixtures
   outside the leak-scan test. The only card data we hold is the processor token, last 4 and expiry.
   Display tokens are passed through once and never stored or logged.
2. **Money is integer cents.** `int` only, field names end in `_cents`, currency is `EUR`. Never use
   `float`, `Decimal` from a float, or a JSON number with a fraction. Reject non-integer input.
3. **Every write is audited in the same transaction.** Call `record_audit()` inside the transaction
   that changes state. One command → exactly one audit record. Denials are audited too. Never write
   audit records outside the transaction, never update or delete them.
4. **Every write is idempotent.** State-changing routes go through the idempotency layer. Calls to the
   processor and ledger carry our id as their idempotency key or reference.
5. **Lock the card, then act.** Every command on a card starts with `SELECT … FOR UPDATE` on the card
   row. Do not introduce optimistic locking, `If-Match`, or a second concurrency mechanism.
6. **Safety direction.** Freeze, close and lowering a limit commit locally and then push. Unfreeze and
   raising a limit push first and commit only on processor success; otherwise `503`.
7. **Processor state is pushed as the full desired state**, never as a replay of a single command.
8. **Processor events may only restrict.** Never unfreeze, reopen or raise a limit because of a
   webhook.
9. **Permissions come from the role matrix in spec §4.9**, enforced server-side in one place. Never
   check roles ad hoc inside handlers. Staff cannot create cards, raise limits or close cards.
10. **Never tip off.** Cardholder responses show `frozen_by: BANK`, never a bank hold's reason or note.
11. **Events and audit go through the outbox.** Never publish to RabbitMQ or the central audit store
    directly from a request handler.
12. **Errors use the catalogue in spec §4.8.** Do not invent new codes; if a case is not covered, stop
    and ask.

## 4. Code style

- Layout follows spec §6.2. Domain logic in `domain/` and `lifecycle/` has no FastAPI or SQLAlchemy
  imports; routers only translate HTTP to service calls.
- One public function per command (`create_card`, `place_hold`, …) taking an `Actor` and returning a
  domain object; routers do no business logic.
- Names: snake_case; enums in UPPER_SNAKE matching the spec exactly (`CARDHOLDER`, `SUSPECTED_FRAUD`).
- Type hints everywhere; no `Any` in domain code. Pydantic models for every request and response.
- Comments explain *why* (a regulation, a race, a processor quirk), not *what*.
- Time comes from the injected `Clock`, never `datetime.now()` directly.

## 5. Testing and verification

- Write the test first for every business rule (spec §8.2 seam). Assert on HTTP responses, decisions,
  fake calls, events and audit records; do not assert on table rows or private functions.
- Each task's DoD checklist in spec §7 must be green before moving to the next task. Paste the test
  names that cover each DoD item in your summary.
- For any rule involving time windows, test midnight, month end and both DST changes in
  `Europe/Dublin` with the fake clock.
- For any rule involving concurrency, add a test with ≥ 10 concurrent requests.
- For any new endpoint, add role-matrix rows to the table-driven access test (allowed and denied).
- The PAN leak scan (T22) must stay green on every change.
- Never mark a task done with skipped, xfailed or deleted tests. If a test cannot pass, report why.

## 6. How to treat edge cases

- Look up the case in spec §5 first. If it is listed, implement exactly the listed behaviour, including
  the audit implication, and add a test named after the row (`test_e23_freeze_and_close_race`).
- If it is not listed, choose the more restrictive outcome (decline, keep frozen, keep the old limit),
  audit it, and flag it in your summary as a new edge case for the spec.
- When the processor or ledger fails or times out: never assume success. Follow the safety direction
  (rule 6) and leave a retry or reconciliation path.
- Late, duplicate or out-of-order webhooks are normal. Make handlers idempotent by event id and never
  move a record backwards.

## 7. Security and compliance checklist (per change)

- [ ] No new place where card numbers, display tokens, names or notes could be logged.
- [ ] New writes call `record_audit()` in the same transaction and are covered by a test.
- [ ] New endpoints have authentication, role checks, SCA where spec §3.1 requires it, and rate limits.
- [ ] New data has a retention rule (spec §4.10) and is stored in the EU region.
- [ ] Secrets come from settings, never from code or fixtures.

## 8. Working agreement

- Work one task (T01–T24) at a time, in dependency order. Keep each change small enough to review.
- Before writing code for a task, restate its objective (MO-x) and DoD in one line each.
- Ask instead of guessing when: the spec is silent on behaviour that a regulator, a customer or money
  would notice; two sections of the spec conflict; a dependency needs to change.
- Do not edit `specification.md` yourself. Propose changes in your summary.
