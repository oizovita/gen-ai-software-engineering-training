Both files read in full: the brief, the rubric, and the two-document spec (an implementation plan with 19 tasks and a design specification with 15 sections). Scores below.

| ID | Score | Evidence / gap |
|---|---|---|
| A1 | 3 | §1.1 "Cardholders ... manage virtual payment cards themselves, without contacting support. Internal staff need a view over the same cards..." plus §1.3 non-goals and §1.4 anti-goals give a crisp outcome and scope boundary. |
| A2 | 3 | §1.2 G1–G9 are each observable ("freeze and unfreeze a card", "see the complete audit trail: who changed what, when, why, and through which channel"). |
| A3 | 3 | §12: p95 read ≤ 300 ms, write ≤ 500 ms, 99.9 % availability, ASVS L2, 15-min staff idle timeout; §8.3 audit integrity guarantees; §8.5 data classification table; §8.4 retention. |
| A4 | 3 | Plan "Global Constraints" and §4.1 (integer minor units, exact-digit string format, int64), §9.1 idempotency/ETag/pagination/error envelope, §8.3 hash formula, §10.2 outbox "MUST NOT replay intermediate states". |
| A5 | 2 | End state is specific (plan "File Structure", Task 4 tables and grants, WORM/export stores). Beginning state is only assumptions A9–A11: no contract for how Account events arrive (`handle_account_event` has no named caller or transport), how the IdP conveys `step_up_at`, or the Notification service interface. |
| A6 | 3 | 19 tasks, each with files, produced interfaces, failing tests, run commands and a commit step (e.g. Task 9 holds/close/rename, Task 17 WORM/verify/retention). |
| A7 | 3 | Every task body cites spec sections ("Rules (spec §5.3–§5.7, §7.3, §10.3)"); the "Spec coverage map" maps every section §4–§14 to tasks; test names carry scenario numbers. No orphan goal. |
| A8 | 3 | §14 scenarios 1–37 with expected status, audit events and notifications; "Review Focus" covers concurrent freeze/unfreeze, concurrent creates at cap, DST windows, overflow amounts, duplicate webhooks; §5.3 tipping-off rule; scenario 36 silent fraud hold. |
| A9 | 3 | §14 "Each is a required automated test"; every task carries concrete pytest assertions (e.g. `test_backoff_sequence` expects `[1,2,4,...,300]`); contract suite (Task 7), end-to-end PAN leak test (Task 18), scenario 29/30 DB-role and tamper tests. |
| A10 | 2 | Measurable targets exist (§12 latency/availability, §9.5 rate limits, §9.1 pagination, §10.3 15-min escalation, §8.3 WORM 15 min) but they are not labelled as assumptions and almost no target gives a reason. |
| A11 | 2 | PCI scope is placed correctly (A1 secure display, §4.2 "expiry stored alone ... not cardholder data", §8.5 `FLAG_SECURE`, Luhn scrubber). Step-up for reveal exists but PSD2/SCA is never named or reasoned about; GDPR is never named, and the conflict between a 10-year retention and erasure requests is not addressed. |
| A12 | 2 | No facts contradict the brief, but spec and plan diverge: §10.5 requires a daily settlement-report reconciliation that no task or port operation implements; §12 demands separate DB roles for API, workers and verifier while Task 4 creates only `cards_app`/`cards_retention`/`cards_owner`; §5.6 closes expired cards "after confirming terminal status with the processor" while Task 16 closes first then enqueues sync; §10.4 calls `card_transaction_events` append-only while Task 4 grants the app UPDATE/DELETE on it; §5.7 applies an ACCOUNT hold to "each non-closed card" (which includes PENDING) while §5.2 forbids freezing PENDING cards and Task 9 skips them. |

**Total: 32 / 36**

**Three biggest risks for an implementer building from this as-is**

1. **The processor is a placeholder.** The whole plan runs against `FakeProcessor` and a single `apply_state` call. §10.1 lists suspend/resume/terminate/setSpendControls as separate operations, §6.1 admits refund netting and window timezone may differ per vendor, and §10.5 needs a settlement report the port cannot fetch. The A3 capability gate is correctly flagged, but a vendor mismatch can invalidate the limits semantics in §6 and the full-state sync model in D7 after most of the code is written.

2. **Inbound integrations are undefined.** Account block/unblock/close events, cardholder step-up evidence, staff role claims and the Notification service are all "existing" per A9–A11 with no message format, transport or retry owner. Task 9 says the UNBLOCKED path must "re-raise so the event is retried by the caller", but no caller is specified. An agent will invent these contracts.

3. **Plan and spec disagree in compliance-sensitive places.** The DB-role split, append-only transaction events, expiry confirm-before-close, and PENDING cards under account block are each specified one way in the design document and another in the plan. Tests follow the plan, so the gaps only surface in audit or compliance review. The unaddressed GDPR erasure versus 10-year retention question belongs in the same bucket.

SCORES: A1=3 A2=3 A3=3 A4=3 A5=2 A6=3 A7=3 A8=3 A9=3 A10=2 A11=2 A12=2 TOTAL=32
