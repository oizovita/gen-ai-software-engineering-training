**Scores (section A)**

| ID | Score | Evidence / gap |
|---|---|---|
| A1 | 3 | "Solution": "A new Card Service lets cardholders manage Visa virtual debit cards in the app"; scope boundary in "Out of Scope" (EUR only, debit only, no re-linking, no wallets). |
| A2 | 3 | 72 user stories grouped by actor, each with an observable outcome, e.g. story 47 "my freeze to take effect immediately on our authorisation decisions even when the processor is unreachable". |
| A3 | 3 | Security (HMAC webhook, JWT realms, mTLS, DB roles), privacy (no PAN/CVV, notes and legal names excluded from logs), audit (field list, 7-year immutable store), reliability (99.95 % / 99.9 %, outbox), performance (p99 ≤ 800 ms, 1,000 req/s) all in "Non-functional targets", "Audit", "Data protection". |
| A4 | 3 | "Customer API": RFC 9457 problem+json with stable codes, Idempotency-Key scoped to (actor, route) 24 h; "Card model: Money": integer cents with `_cents` suffix, UUID ids; "Lifecycle rules: Processor is pushed first" and "never receive, store or log PAN or CVV" as rules not to break. |
| A5 | 2 | Beginning: "Prior art: none. The repository has no code yet." Ending: modules, adapter table, routers as separate ingresses, tables (outbox, dedup, idempotency, audit read model). Gap: no repository/file layout or module paths, so an agent must invent the project structure. |
| A6 | 3 | 21 tickets, each with 5 to 11 checkable items, e.g. ticket 07 lists 11 criteria for the authorisation webhook alone. |
| A7 | 2 | Every ticket has "Blocked by" and "See spec sections ...", so tasks trace to spec sections. Gap: no ticket references the numbered user stories, and no coverage map exists; stories 7, 17 and 35 (pending notice, bank-freeze notification, irreversibility in the response) have no explicit task. |
| A8 | 3 | Concurrency (row lock per card, per-customer serialisation of the cap), stale data (PENDING_SYNC, drift check, processor webhooks only restrict), invalid limits (422 codes), permissions (matrix with audited denials), fraud (stand-in breach alerts, bank reasons hidden from customer), DST and month-end boundaries. Audit outcome `DENIED` / `PENDING_SYNC` stated. |
| A9 | 3 | "Testing Decisions" defines the seam, real Postgres plus scripted fakes, a per-area test list, contract tests and a load test; every ticket's checklist is a definition of done (e.g. ticket 03 "Two concurrent requests with the same key execute the command once"). |
| A10 | 2 | Targets are measurable and labelled: "latency and availability are to be confirmed by the PO"; p99 ≤ 800 ms, cutoff 1.2 s, page_size ≤ 100, outbox lag alert at 5 min. Gap: only the 1.2 s budget has a reason (processor's 1.5 s deadline); p99, p95, availability and the 5-minute SCA window carry no rationale, and no API rate limits are given. |
| A11 | 3 | PCI scope in ADR-0002 (processor holds PAN, display session token only); PSD2 SCA as a column per operation enforced in the access-control module; GDPR retention and erasure with legal basis in "Data protection and retention"; AML tipping-off handled in the card representation rule. Placed in the right layers, not an essay. |
| A12 | 2 | No conflict with the brief. Internal inconsistencies: ticket 02 "every state-changing command produces exactly one audit entry" versus ticket 11 writing `CARD_CREATE_REQUESTED` and `CARD_ACTIVATED` for one synchronous create; authorisation record status includes `EXPIRED` but the customer transaction status enum in ticket 09 omits it; "Visa", "Ireland-licensed" and "throughput is confirmed" are stated as facts that the brief does not contain and are not listed under assumptions. |

**Total: 32 / 36**

**Three biggest risks for an implementer**

1. **Story coverage is unverifiable.** The 72 user stories are the objectives, but tickets point only to spec sections. An agent working ticket by ticket can finish all 21 and still miss stories 7, 17 and 35, and nobody can check that without building a mapping by hand.

2. **Post-authorisation event ordering is underspecified.** The spec defines clearing, reversal, expiry, refund and stand-in individually, but not multiple partial clearings, a reversal arriving after a clearing, a clearing arriving after the 30-day sweeper expired the hold, or a stand-in advice arriving after its clearing. The ledger adapter's behaviour when capture exceeds the hold is also undefined. An agent will pick an arbitrary rule, and the audit trail and limit usage will diverge from the ledger.

3. **Unconfirmed facts are written as decisions, and one rule contradicts itself.** Visa, Ireland, EUR-only, the 5-minute SCA window, limit defaults, latency targets, ledger forced holds with a 400 ms SLA, and processor MCC support are all assumptions, some labelled and some not. Tests written to "exactly one audit entry per command" will fail on the create path that the same spec says writes two entries. The agent needs the PO answers and a resolved audit rule before ticket 02.

SCORES: A1=3 A2=3 A3=3 A4=3 A5=2 A6=3 A7=2 A8=3 A9=3 A10=2 A11=3 A12=2 TOTAL=32
