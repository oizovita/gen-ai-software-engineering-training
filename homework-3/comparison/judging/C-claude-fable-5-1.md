Scored against section A of the rubric after reading the brief, the full spec (both documents), and the rubric.

| ID | Score | Evidence / gap |
|---|---|---|
| A1 | 3 | §1.1 overview plus §1.4 non-goals (`spec.md:47-93`) give the outcome and an explicit scope boundary, including the brief's out-of-scope items and added exclusions. |
| A2 | 3 | G1–G6 (`spec.md:73-78`) are each observable outcomes ("staff can look up any card…", "PAN/CVV never enter bank systems", "every state change auditable"). |
| A3 | 3 | §10 audit principles, §11 security/privacy, §12 NFR table with numeric targets (p99 ≤ 300 ms, 99.95 % availability, RPO 0, rate limits at `spec.md:1089-1102`). |
| A4 | 3 | Money as int64 minor units + ISO 4217 (`spec.md:174-187`), UUID v7 IDs, idempotency semantics (§9.6), error catalogue (§9.9), invariants I-1…I-7 and MUST NOT rules (R-RBAC, R-AUD, R-SM). |
| A5 | 2 | Context diagram (`spec.md:58-69`), existing systems and their assumed interfaces (A-02, A-04), new stores (Card DB, outbox, inbox, WORM store). Missing: an explicit before/after statement, no file or repository layout, data stores named only implicitly. |
| A6 | 1 | No task breakdown exists anywhere. Granular FRs/ACs (§6–§10) could be turned into tasks, but there is no ordered work list, dependencies, or sizing; the plan document's outline is for writing the spec, not building it. |
| A7 | 2 | §16 traceability matrix maps every brief item to FR/AC/sections (`spec.md:1206-1226`). Missing: no tasks to trace, and goals G1–G6 are never referenced by any FR, AC or matrix row. |
| A8 | 3 | Full state × command table (`spec.md:335-349`), §8.6 failure modes, concurrency (AC-CRT-07, AC-AUTH-03, R-AUTH-3), stale data (412/428), invalid limits (AC-LIM-02/03/09), permissions (AC-OPS-05/06), fraud (stand-in advice, processor suspension), each with audit outcome (R-SM-2, R-RBAC-4). |
| A9 | 2 | Roughly 80 Given/When/Then ACs across §6, §7.4, §8.5, §10.4. Missing: no per-objective verification approach or test categories (unit/contract/load/security), no DoD for NFRs such as how p99 or 99.95 % will be demonstrated, no processor sandbox or contract test plan. |
| A10 | 2 | Measurable targets: NFR-01…10, pagination limits (§9.5), consistency lag (NFR-07), sync time (NFR-06), rate limits (NFR-10). Missing: only NFR-09 is labelled as an assumption (Q-07); latency, availability and timeout numbers carry no rationale (e.g. no link to network auth time budgets). |
| A11 | 3 | PCI scope kept out of CDE via processor reveal SDK (§11.1, `spec.md:1047-1048`), step-up SCA via `acr`/`auth_time` for reveal and close (§11.4), GDPR minimisation, DSAR and retention vs erasure (§11.6, Q-04), audit in-transaction with hash chain and WORM (§10), segregation of duties (R-RBAC-2). Each is placed in the right layer. |
| A12 | 2 | No facts contradict the brief; gap-fills are labelled D-/A-/Q-. Internal contradictions: `IDEMPOTENCY_KEY_REUSED` is 409 at `spec.md:855` but 422 at `spec.md:886` and `spec.md:932`; §9.4 says all Ops writes require `reasonCode` but the Ops close request has none (`spec.md:859`, `spec.md:869`); compliance placing a hold gets `FORBIDDEN` (AC-OPF-07) while FR-OPF-03 says `HOLD_TYPE_NOT_PERMITTED`; late issue after `ISSUE_FAILED` must send `CloseCard` for a token that I-6 forbids storing (`spec.md:222`, `spec.md:337`). |

**Total: 29 / 36**

**Three biggest risks for an implementer building from this as-is**

1. **No work breakdown or verification plan.** The spec is a requirements document, not a build plan. An agent must invent the task order (outbox and audit chain before any lifecycle endpoint, authorization path before webhooks) and has no stated way to prove the NFRs. Expect partial builds that pass the ACs but miss the transactional guarantees in R-AUD-1 and R-PRC-1.

2. **Large assumed external surface that may not exist.** The design hinges on the bank answering real-time authorizations (D-09) and on unverified Processor capabilities (sync auth webhook, reveal SDK, `ListCards`, settlement reports, A-04) and Core Banking primitives (`ReserveFunds`, `CaptureReservation`, account-closed event, A-02). If the chosen processor (Q-01) performs limit checks itself or lacks a sync auth hook, §7, §6.3.3 and NFR-01 are rewritten. The 300 ms p99 including an 800 ms Core Banking timeout is also unverified against the real ledger.

3. **Error-contract inconsistencies and silent edge gaps.** The 409 vs 422 conflict for `IDEMPOTENCY_KEY_REUSED`, the Ops close body mismatch, and the FORBIDDEN vs HOLD_TYPE_NOT_PERMITTED ambiguity will be resolved differently by different agents and clients. Also, a processor-side suspension of a card already frozen only by the cardholder is treated as an "echo" and dropped (`spec.md:347`), so a genuine fraud signal can be lost without a FRAUD hold or fraud-queue alert.

SCORES: A1=3 A2=3 A3=3 A4=3 A5=2 A6=1 A7=2 A8=3 A9=2 A10=2 A11=3 A12=2 TOTAL=29
