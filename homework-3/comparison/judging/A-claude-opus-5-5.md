# Spec review: Specification A (Virtual Card Lifecycle)

| ID | Score | Evidence / gap |
|----|-------|----------------|
| A1 | 3 | Initiative "Outcome": "Cardholders manage their own virtual cards and staff act on cards safely, with every state change audited, no PAN or CVV inside the bank, and exact money." The scope boundary is in "Boundaries" (BR-14 non-goals, notifications, renewal, APIs only). |
| A2 | 3 | There are 9 epics, each with an observable "Outcome". Examples: "A fraud analyst freezes a suspicious card and it stays blocked whatever the Processor does"; "Operations learns of every … mismatch within a day". These map to capabilities BR-1 to BR-12. |
| A3 | 3 | QR-1 to QR-16 give numbers: 300 ms p95 reads, 2 s p95 mutations, 99.9 %, zero audit loss in a single-zone failure, TLS 1.2+, encryption at rest, log hygiene. Security is also covered by CR-1 to CR-8, AD-19 (append-only enforced by the database) and AD-22 (KMS-signed checkpoints). |
| A4 | 3 | "Consistency conventions" covers UUID v4 IDs, Money as integer minor units with `StrictInt`, and the error body `{code, message, request_id}`. AD-4 fixes lock order and "no network inside a transaction". AD-12 places idempotency inside the commit flow. AD-3 makes the Processor parser allowlist-only. There is a full error-code table with HTTP statuses. |
| A5 | 2 | The spec says "Greenfield: no application code exists yet". The end state is given as an `app/` scaffold, workloads, an ERD and the external systems (core banking, IdP, RabbitMQ, KMS). Gap: the end state stops at directory level. There is no file-level list and no per-epic list of tables or files to create or change; AD "Deferred" pushes "Table columns, indexes, API payloads" to later epics. |
| A6 | 1 | There are no low-level tasks. Only E01 is `refined: true`, and even it lists requirements, not tasks. The other 8 epics are `refined: false` and contain only a description and "Done when". An agent would have to break the work down itself. |
| A7 | 2 | `requirement-ownership.md` gives every SRS id exactly one epic. Every FR cites its BR, SN or A source. Capabilities map to epics, and no objective is left without an owner. Gap: there are no tasks to trace, so the chain stops at requirement → epic. |
| A8 | 3 | Edge cases are specific to card lifecycle: five named race tests plus AD-8 (late UNBLOCK after BLOCK) and the AD-13 status echo; stale and terminal-event rules (FR-16, FR-17); Processor unblock while a bank hold is active, with re-block and alert (FR-20, FR-21); limit validation (FR-65 to FR-69); the permission matrix; staff acting on their own card (FR-59); the orphan card case (FR-29); quarantine. Audit effects are stated: FR-116 audits rejected attempts, FR-25 audits mismatches. |
| A9 | 3 | Every requirement has a "Verif." column (T/D/I/A). The Verification section lists test categories: negative, race, money boundary, PAN scan, chain tamper. Every epic has checkable "Done when" items, e.g. "`seq` has no gap after a rolled-back change". |
| A10 | 2 | Targets are given and labelled as assumptions ("proposals (A-27) until the approver confirms"): QR-1 to QR-4, QR-7 at 200 webhooks/s, paging of 1–100 items with default 25, transactions readable within 10 s at p95, a chain-head lock-wait gate. Gaps: there are no API rate limits, and almost no reasons are given for the chosen numbers (AD-1 and AD-11 are the exceptions). |
| A11 | 2 | PCI scope is handled in the right layer: the Processor iframe and allowlist parsing mean the PAN never enters the bank (DC-2, AD-3). Staff reveal is forbidden, step-up is required, and separation of duties is CR-8. Gaps: PSD2/SCA, which clearly applies to an EU e-money institution, is left as OQ-4. GDPR is not addressed: there is no data minimisation or erasure stance, even though `client_ip` and `user_agent` go into an append-only audit chain that is never pruned. OQ-2 even asks which regulations apply. |
| A12 | 2 | Nothing contradicts the brief. Several contradictions inside the spec are acknowledged but still unresolved: the SRS create diagram decides 201/202 on `PROCESSOR_TIMEOUT` (10 s), while AD-11 uses `INLINE_DEADLINE` of 1.8 s; `IDEMPOTENCY_KEY_IN_PROGRESS`, `SYNC_STUCK` and `COMMAND_CANCELLED` are missing from the SRS tables; FR-99 cancels only "permissive" commands, while AD-6 cancels "every open command except ISSUE"; QR-16 is binding in the SRS but moved out of scope by the initiative; CR-4 covers PAN and CVV, while INV-3 adds expiry. |

**Total: 29 / 36**

## Three biggest risks for an implementer

1. **There is no task breakdown, and most epics are thin.** 8 of 9 epics are `refined: false`, and table columns and API payloads are deferred to later work. An AI agent would have to decompose the work and design the schemas itself. That is where its guesses would creep into the most sensitive mechanics: the command lifecycle, the restrictive/permissive commit model, and the hash chain.

2. **The documents disagree, and blocking questions are open.** The SRS and the architecture spine conflict (201/202 deadline, missing error codes and audit actions, which commands close cancels). The resolutions sit in "SRS change requests" that haven't been applied, so an agent following the SRS literally will build the wrong behaviour. Open questions also block owned requirements:
   - OQ-5 (spend controls) could reopen the architecture.
   - OQ-15 (display token binding) blocks FR-90.
   - OQ-7 (product maximums and limit time zone) blocks FR-67.
   - OQ-14 (resolving `STUCK` cards) has no answer.

3. **The regulatory and scaling bets aren't settled.** Two parts of the design are hard to reverse once data exists:
   - **SCA and GDPR:** SCA for freeze, limits and close is undecided (OQ-4). Personal data is written into an append-only audit chain that is never deleted, which conflicts with erasure and retention duties.
   - **Global chain-head lock:** every audited write, including staff reads, serialises on one row through a synchronous-standby commit (AD-17). The fallback is deferred until a load gate fails.

SCORES: A1=3 A2=3 A3=3 A4=3 A5=2 A6=1 A7=2 A8=3 A9=3 A10=2 A11=2 A12=2 TOTAL=29
