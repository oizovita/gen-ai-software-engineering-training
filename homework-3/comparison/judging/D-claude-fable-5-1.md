Read all three files. Scoring section A below.

| ID | Score | Evidence / gap |
|---|---|---|
| A1 | 3 | "Why" (doc 3) gives one outcome statement; "Goals / Non-Goals" (doc 2) draws the scope boundary, including items beyond the brief (wallet provisioning, auth decisioning, ledger posting). |
| A2 | 3 | "What Changes" (doc 3) lists ten observable objectives ("Cardholders can freeze and unfreeze a card; staff can freeze... with a hold the cardholder cannot lift"), each mapped to a named capability. |
| A3 | 3 | Security (MFA, 15-min staff tokens, step-up within 5 min, deny-by-default), privacy (data minimization in staff views), audit (same-transaction write, SHA-256 chain, 10-year retention), reliability (outbox, backoff 1 s to 5 min, hourly/daily reconciliation) all stated as targets. |
| A4 | 3 | D5 money format (decimal strings on wire, BIGINT minor units at rest, reject not round); idempotency keys and outbox; error body and HTTP status mapping (doc 2 "API surface"); UUID ids; hard rules "no PAN/CVV storage or transit", "no UPDATE/DELETE on audit table". |
| A5 | 2 | Beginning: "greenfield capability: there are no existing card specs or card code"; existing accounts/identity/notification services named. Ending: seven tables, two API surfaces, webhook endpoint. Missing: no repository, module path, or deployment unit named; the existing services are asserted (e.g. IdP "also performs step-up authentication") without being confirmed by the brief. |
| A6 | 3 | Doc 13: 49 tasks across 11 groups, each concrete ("1.5 Configure DB roles: application role has only INSERT/SELECT on card_audit_events; add a test proving UPDATE/DELETE fail"). |
| A7 | 2 | Task groups mirror the nine capabilities and some tasks cite specs ("table in card-lifecycle spec", "Open Question 1"). Missing: no explicit task-to-objective references, so coverage of the "What Changes" list can only be inferred from headings; tasks cite `design.md` and spec names that are not labelled in the bundle. |
| A8 | 3 | Scenarios cover concurrency (409 / 412), stale ETag, invalid limits (excess precision, zero, currency mismatch, ordering), permissions (support lifts fraud hold, staff self-access), fraud holds overlapping cardholder holds, webhook replay/duplicate/out-of-order, clearing before auth, late clearing after closure, PAN in payload, pending timeout, each with audit outcome. |
| A9 | 3 | Every requirement has WHEN/THEN scenarios; task 11.1 "acceptance tests mapping 1:1 to every spec scenario"; test categories named in tasks (unit tests for Money, table-driven matrix test, concurrency fork test, tamper test, sandbox e2e with outage simulation, PAN scan). |
| A10 | 2 | Measurable: processor timeout 5 s, webhook ack within 2 s, backoff 1 s to 5 min, sync alert after 5 min, pagination 20/100, reveal limit 10/hour, reconciliation hourly/daily. Missing: no API latency percentiles or availability target, and the numbers are given as config defaults rather than labelled assumptions with reasons. |
| A11 | 2 | PCI handled in the right layer (D6 secure display token, Luhn redaction, no staff reveal path); SCA via step-up for reveal; audit as DB-layer invariant; tipping-off awareness for compliance holds. Missing: PSD2/SCA not considered for risk-increasing actions (card creation, raising limits, unfreeze); GDPR never addressed beyond minimization, in particular retention vs erasure requests. |
| A12 | 2 | No facts contradict the brief. Internal tension: D9 says freeze/unfreeze/close "serialize with a row lock" and limits use 412, but the lifecycle spec says concurrent changes "fail with 409 CONCURRENT_MODIFICATION", a code absent from the error catalogue. Support agents may place a CARDHOLDER hold "on customer request" but the notification text says "frozen by the bank". |

**Total: 31 / 36**

Three biggest risks for an implementer building from this as-is:

- **Limit semantics are delegated to an unnamed processor.** Calendar-day and month windows in a bank timezone, reversal restores capacity, refunds do not: all must be enforced processor-side (D4), and Open Question 1 admits this is unconfirmed. If the processor cannot express it, the whole spending-limits spec and its scenarios change shape.
- **Concurrency contract is ambiguous.** Row-lock serialization, optimistic version with 412 on limits, and a 409 CONCURRENT_MODIFICATION path are all described. An agent will pick one and the acceptance tests for the "Concurrent conflicting changes" scenario will be guessed.
- **Regulatory gaps left as open questions or unaddressed.** Four-eyes on lifting FRAUD/COMPLIANCE holds, staff-initiated close, GDPR erasure versus 10-year retention, and SCA for limit increases are not decided. Each of these changes the permission matrix or the audit model after the fact, which is costly once the table-driven test and hash chain are built.

SCORES: A1=3 A2=3 A3=3 A4=3 A5=2 A6=3 A7=2 A8=3 A9=3 A10=2 A11=2 A12=2 TOTAL=31
