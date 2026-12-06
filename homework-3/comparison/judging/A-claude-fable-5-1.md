Both files read in full. The spec is five documents: an initiative ticket, an architecture spine, a requirement-ownership map, a 130-requirement SRS, and nine epics (one refined).

| ID | Score | Evidence / gap |
|---|---|---|
| A1 | 3 | Initiative "Outcome": "Cardholders manage their own virtual cards and staff act on cards safely, with every state change audited, no PAN or CVV inside the bank, and exact money." Scope boundary in "Boundaries" (non-goals BR-14, notifications, renewal, screens). |
| A2 | 3 | Capabilities BR-1..BR-12 each mapped to an epic; each epic has an observable "Outcome" (e.g. epic 2: "A fraud analyst freezes a suspicious card and it stays blocked whatever the Processor does"). OKR-1/OKR-2 measurable. |
| A3 | 3 | QR-1..QR-16 (latency, availability 99.9 %, zero audit loss, TLS 1.2+, log hygiene), CR-1..CR-8 (complete, attributable, tamper-evident audit, SoD), all labeled A-27 proposals. |
| A4 | 3 | Consistency conventions table: UUID v4 ids, integer minor units + ISO 4217, RFC 3339 UTC, `{code,message,request_id}` errors; AD-4 lock order; AD-12 idempotency inside commit; INV-1..INV-8 as rules not to break. |
| A5 | 3 | "Greenfield: no application code exists yet"; scaffold tree, five Kubernetes workloads, ERD of nine entities, PostgreSQL as sole system of record, RabbitMQ only for core-banking feed, external checkpoint store. |
| A6 | 2 | 181 atomic EARS requirements with one owning epic each, but only epic 1 is refined; 8 of 9 epics are marked `refined: false` and "Table columns, indexes, API payloads" are deferred to per-epic `arch-epic`. No task-level breakdown or sequencing inside an epic. |
| A7 | 3 | Every FR/IR/QR/CR row cites BR-n/SN-n; requirement-ownership.md gives every SRS id exactly one epic; each AD has a "Binds" line; capability map epic → module → ADs. BR-11/BR-13 bound as INV-7/INV-4, so no orphans. |
| A8 | 3 | FR-1..FR-22 (commit model, stale events, unrequested block/unblock), AD-5..AD-16 (echo, late UNBLOCK after BLOCK, quarantine race, orphan card), five named race tests, FR-65..69 invalid limits, permission matrix forbidden cells, each with audit outcome (`REJECTED`, `RECONCILIATION_MISMATCH`, `SYNC_STUCK`). |
| A9 | 3 | Verif. column (T/D/I/A) on every row; Verification section (environments, mandatory negative tests, race tests, money boundary tests, tamper tests); every epic has "Done when" with requirement ids; epic 1 DoD is fully checkable. |
| A10 | 2 | QR-1 300 ms p95, QR-2 2 s p95, QR-3 60 s p99, QR-4 10 s, QR-7 200/s, FR-83 paging 1–100 default 25, all labeled A-27. Gaps: no API rate limits for cardholder/staff endpoints; numbers are "proposals" with no stated rationale beyond AD-1/AD-11. |
| A11 | 2 | PCI boundary placed correctly (DC-1/DC-2, AD-3 allowlist parsing, FR-105 no PAN search, staging PAN scan). Audit/SoD in the right layer (AD-17..AD-22, CR-8/AD-24). Gaps: SCA/PSD2 only as OQ-4, GDPR/data-protection not addressed (retention OQ-3, `client_ip`/`user_agent` collected with no minimisation or subject-rights note). |
| A12 | 2 | SRS create diagram decides 201/202 at `PROCESSOR_TIMEOUT` while AD-11/E01-REQ-03 use `INLINE_DEADLINE` 1.8 s; `IDEMPOTENCY_KEY_IN_PROGRESS`, `COMMAND_CANCELLED`, `SYNC_STUCK` absent from SRS tables (acknowledged as change requests, but two conflicting baselines ship together). SRS frontmatter says version 1.5.0 while revision history and every reference say v0.1. AD-6 returns 202 with `pending_operation` on definitive rejection although AD-10 makes `REJECTED` final. "Owner: Product (John)" names a person not in the brief. No contradictions with the brief itself. |

**Total: 32 / 36**

Three biggest risks for an implementer building from this as-is:

1. **Two competing baselines.** The SRS and the architecture spine disagree on inline deadline, error codes and audit actions. The spine wins by decision note, but an agent reading the SRS tables alone will build the wrong 201/202 rule and miss three codes. The change requests must land before epic 1 starts.
2. **The Processor vendor is unknown.** Signature scheme, idempotency header, final-vs-indeterminate error classification and whether status echoes carry a command id are all deferred. The entire commit model (AD-5, AD-10, AD-13 routing order) depends on those answers, and OQ-5 can reopen the spine if spend controls need an authorization webhook.
3. **Eight of nine epics are unrefined and the regulatory layer is open.** Payloads, columns and indexes for freeze, limits, close, staff and audit epics are not specified, so an agent would invent them. SCA applicability (OQ-4), retention (OQ-3) and GDPR handling are unresolved, and the single chain-head lock (AD-17) is an acknowledged throughput gamble gated only by a staging load test.

SCORES: A1=3 A2=3 A3=3 A4=3 A5=3 A6=2 A7=3 A8=3 A9=3 A10=2 A11=2 A12=2 TOTAL=32
