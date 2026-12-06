# Plan: Write the Virtual Card Lifecycle specification

## Context
`BRIEF.md` (the repo's only file) asks for a **specification** of a virtual card lifecycle feature for a
regulated digital bank. An engineering team or AI coding agent must be able to implement it "without
guessing", and the spec must contain no implementation code. The repo has no code, no stack and no
conventions, so the spec has to be stack-agnostic and make every decision explicitly. Where the brief
leaves a gap, the spec picks a default and records it in a "Decisions & assumptions" table, so nothing is
left ambiguous. Things only the business can confirm go in "Open questions", each with the default that
applies until someone answers.

**Deliverable:** one new file, `/Users/oizovita/spec-runs/hw3-plan-mode/SPEC.md`. `BRIEF.md` stays
untouched.

## Key design decisions the spec will lock in
1. **Card states:** `PENDING_ISSUE → ACTIVE ⇄ FROZEN → CLOSING → CLOSED`, plus `ISSUE_FAILED`.
   `CLOSED` and `ISSUE_FAILED` are terminal. A full transition table lists every (state × command) pair
   and its result or error code.
2. **Freeze as holds, not a flag:** a card carries a set of freeze holds (`CARDHOLDER`, `SUPPORT`,
   `FRAUD`), each with an actor, a reason and a timestamp. The card is `FROZEN` while any hold exists.
   A cardholder can lift only their own hold, so they can't undo a fraud freeze. Each staff role can lift
   only the hold types it is allowed to.
3. **Sensitive data boundary:** the full card number (PAN), CVV and PIN never enter our systems. Showing
   card details uses the processor's secure reveal (an ephemeral token plus a processor-hosted
   iframe/SDK). We store only the processor card token, last4, expiry month/year and network. Staff
   never see the PAN. Logs and the audit trail contain only masked data.
4. **Money:** amounts are integer minor units plus an ISO 4217 currency, and the card currency equals the
   account currency. Limits are `PER_TRANSACTION`, `DAILY` and `MONTHLY`, using calendar windows in a
   configured bank timezone. Bank-wide product maximums are configurable. Transactions in other
   currencies count toward limits at the billing amount the processor sends.
5. **Authorization decisioning:** our Card Service answers the processor's real-time authorization
   webhook. It checks card state, holds and limits, and asks the existing core banking system for the
   available balance. If it can't answer before the timeout, the result is a decline. Card state is also
   mirrored to the processor (suspend/close) as a second line of defense.
6. **Audit:** an append-only, hash-chained audit log. Each event is written in the same database
   transaction as the state change, via a transactional outbox. Events record the actor, any on-behalf-of
   customer, the before and after state, the reason, the request ID and the channel. Denied attempts are
   logged too, and so is staff read access to card data. Default retention is 7 years after closure
   (listed as an open question for compliance).
7. **RBAC (least privilege):** a permission matrix covering Cardholder, Support Agent, Fraud Analyst,
   Compliance Officer and System. Highlights:
   - Support can view and freeze/unfreeze with a `SUPPORT` hold, and must give a reason.
   - Fraud can place and lift `FRAUD` holds and close compromised cards.
   - Compliance is read-only but gets the full audit log.
   - No staff role can create cards or change limits.
8. **Integration robustness:** every mutating API call takes an idempotency key and uses optimistic
   concurrency (`version` / `If-Match`). Processor webhooks are signature-verified and de-duplicated by
   event ID. Outbound processor calls retry with backoff. A daily reconciliation job compares our cards
   against the processor's.

## SPEC.md outline
1. Overview, goals, non-goals (the brief's out-of-scope items)
2. Glossary
3. Actors and roles, with the permission matrix
4. Domain model: Card, FreezeHold, SpendingLimit, CardTransaction, AuditEvent. Each gets fields, types,
   constraints and invariants.
5. Card lifecycle state machine and the full transition table
6. Functional requirements by capability. Each one has numbered requirements (FR-x), business rules,
   errors and Given/When/Then acceptance criteria:
   - create
   - freeze/unfreeze
   - limits
   - transactions view
   - close
   - ops lookup and history
   - ops freeze
   - cardholder notifications
7. Authorization (transaction) decisioning flow, including the decline reason codes
8. External card processor integration: commands, webhooks, retries, reconciliation and failure modes
9. API contract (REST, resource level): cardholder endpoints and `/ops` endpoints, request and response
   fields, status codes, error code catalogue, pagination, idempotency and concurrency
10. Audit and compliance requirements, including the audit event schema and the list of auditable
    actions
11. Security and privacy: PCI scope, data classification, masking, authentication (step-up for
    reveal/close), staff access logging
12. Non-functional requirements: latency budget for auth decisions, availability, consistency, rate
    limits, observability
13. Configuration parameters, with defaults (max cards per account, product limit maximums, timezone,
    processor timeout, retention)
14. Decisions & assumptions table
15. Open questions, each with its interim default

## Verification
- Read the finished SPEC.md against every bullet in BRIEF.md (capabilities, stakeholders, constraints,
  out of scope). Each bullet must map to at least one FR or section, using a traceability table at the
  end of the spec.
- Check the state transition table is complete: every state × command pair is defined.
- Check every FR has acceptance criteria and every error code used is in the catalogue.
- Confirm there's no implementation code: endpoint and field tables are fine, source code is not.
