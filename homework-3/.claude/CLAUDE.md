# Card Service: Claude Code rules

Read [../specification.md](../specification.md) for what to build and [../agents.md](../agents.md) for how.
These rules are the short version Claude Code must apply on every edit in this project.

## Always

- Money: `int` cents, fields named `*_cents`, currency `EUR`. Reject floats and fractional JSON numbers.
- Card data: only the processor token, `last4` and expiry. Never a PAN or CVV in code, logs, fixtures,
  events, errors or test names (the PAN leak-scan test is the only exception).
- State changes: lock the card row (`SELECT … FOR UPDATE`), change state, call `record_audit()` and
  `enqueue_event()`, all in one transaction.
- Writes: go through the idempotency layer; outbound processor and ledger calls carry our id as the
  idempotency key or reference.
- Access: use `require(permission)` and `require_sca()` from `access/`; never inspect roles inside
  handlers.
- Errors: raise `ProblemError` with a code from spec §4.8 only.
- Time: inject `Clock`; limit windows use `Europe/Dublin`.
- Tests first for business rules; run `ruff check`, `ruff format --check`, `mypy --strict src` and
  `pytest` before saying a task is done.

## Never

- `float`, `round()` on money, or `Decimal(float)`.
- Logging request or response bodies from the processor or ledger, display tokens, customer names or
  note fields.
- `UPDATE`/`DELETE` on `audit_records` or `outbox` from application code.
- Publishing to RabbitMQ or the central audit store from a request handler (use the outbox).
- Optimistic locking or `If-Match` headers (the spec uses one row-lock model).
- Showing a bank hold's reason or note in any cardholder response.
- Letting a processor webhook unfreeze, reopen or loosen a card.
- Adding dependencies, error codes or endpoints that the spec does not list. Ask first.
- Weakening, skipping or deleting a failing test to finish a task.

## Naming

- Modules and functions: `snake_case`; commands are verbs (`place_hold`, `set_limits`).
- Enums and error codes: `UPPER_SNAKE`, spelled exactly as in the spec.
- Tests: `test_<rule>` for rules, `test_e<NN>_<slug>` for spec §5 edge cases, `test_t<NN>_<dod>` for DoD items.

## When unsure

Pick the more restrictive behaviour, audit it, and say so in the summary. Ask before deviating from the
spec on anything a regulator, a cardholder or the money would notice.
