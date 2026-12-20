---
type: initiative
title: "Cardholders and bank staff manage virtual cards end to end"
okrs: [OKR-1, OKR-2]
sources:
  - BRIEF.md
  - _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md
companions:
  - _bmad-output/initiative-virtual-card-lifecycle/requirement-ownership.md
  - _bmad-output/initiative-virtual-card-lifecycle/arch-spine-virtual-card-lifecycle/arch-spine-virtual-card-lifecycle.md
after: []
risk: high
---

# Cardholders and bank staff manage virtual cards end to end

## Description

The Card Service lets cardholders create, freeze, limit, inspect, and close virtual cards issued by the external Processor, and gives support, fraud, and compliance staff a least-privilege view with a tamper-evident audit trail. The SRS (`srs-virtual-card-lifecycle.md` v0.1, status `draft`) is the requirements baseline; its `FR-n`, `IR-n`, `QR-n`, `CR-n`, and `DC-n` ids stay verbatim and each one has an owning epic in [requirement-ownership.md](requirement-ownership.md).

## Outcome

Cardholders manage their own virtual cards and staff act on cards safely, with every state change audited, no PAN or CVV inside the bank, and exact money.

## OKRs

- **OKR-1 — Self-service replaces support:** Card-related support contacts (freeze, limit, close, card details) per 1,000 active virtual cards drop 30% within 6 months of launch, against a 3-month pre-launch baseline; measured monthly from the bank's support-ticket categories. [ASSUMPTION: 30% / 6 months and the support-ticket source are PM proposals pending the OQ-1 approver.]
- **OKR-2 — Processor never looser than the bank:** For 3 consecutive months after launch, no Card stays less restrictive at the Processor than in the Card record across two consecutive daily reconciliation runs; measured from `RECONCILIATION_MISMATCH` audit events (FR-23 – FR-25). [ASSUMPTION: guardrail chosen by PM; the approver confirms it.]

## Capabilities

| ID | Capability / Workstream | Owning Children | OKRs Moved |
| --- | --- | --- | --- |
| BR-1 | Create card: a cardholder creates a virtual card linked to an own Account | epic-cardholder-creates-card | OKR-1 |
| BR-2 | Freeze / unfreeze: a cardholder freezes and unfreezes a card | epic-freeze-holds | OKR-1, OKR-2 |
| BR-3 | Spending limits: a cardholder sets and changes card limits | epic-spending-limits | OKR-1, OKR-2 |
| BR-4 | View transactions: a cardholder views a card's transactions | epic-card-transactions | OKR-1 |
| BR-5 | Close card: a cardholder closes a card for good | epic-close-card | OKR-1, OKR-2 |
| BR-6 | Staff lookup: staff look up a card and its history | epic-staff-lookup | — |
| BR-7 | Who changed what: staff see who changed what and when | epic-staff-lookup | — |
| BR-8 | Freeze on behalf: staff freeze a card for the customer | epic-freeze-holds | OKR-2 |
| BR-9 | Auditable changes: every state change is auditable and tamper-evident | epic-cardholder-creates-card (write), epic-audit-integrity (verify, export) | — |
| BR-10 | Data boundaries: cardholders see card details only through Processor secure display | epic-card-details | OKR-1 |
| BR-12 | Processor owns numbers: issuance, commands, and webhooks run through the Processor | epic-cardholder-creates-card (sync core), epic-reconciliation (drift repair) | OKR-2 |

## Invariants

- **INV-1 — Every change audited:** The Card Service shall write one audit event for every state change of a Card, freeze hold, or limit (CR-1, FR-111).
- **INV-2 — Atomic audit:** IF the Card Service cannot write the audit event for a change, THEN the Card Service shall not commit the change (FR-112).
- **INV-3 — PAN boundary:** The Card Service shall not store, log, or transmit PAN, CVV, or expiry (CR-4, QR-12, DC-1).
- **INV-4 — Exact money:** The Card Service shall hold every Money value as integer minor units plus an ISO 4217 currency (DC-3, QR-13).
- **INV-5 — Restrictive first:** The Card Service shall commit every restrictive command locally before the Processor call and never revert it (FR-1, FR-2).
- **INV-6 — Permissive on confirmation:** The Card Service shall commit every permissive command only after the Processor confirms it (FR-4).
- **INV-7 — Least privilege:** The Card Service shall grant each role only the operations in the SRS permission matrix (CR-5, IR-4).
- **INV-8 — Idempotent mutations:** IF a mutating request has no `Idempotency-Key` header, THEN the Card Service shall reject it with `IDEMPOTENCY_KEY_REQUIRED` (FR-128).

## Done when

- Every SRS requirement with Verif. T maps to an automated test named by its id, and the traceability matrix shows each latest result passing (SRS Verification).
- A staging log and database scan after a full test run finds no PAN, CVV, or expiry pattern (INV-3).
- A chain check passes on intact audit data and fails on a changed, deleted, and inserted event (INV-1, INV-2, FR-119 – FR-123).
- The five SRS race tests and the money boundary tests pass in staging against the stub Processor (INV-4, INV-5, INV-6).
- Load test reports meet QR-1 – QR-4 and QR-7, and a monthly availability report meets QR-5, at the bounds the approver confirms (A-27).
- The approver named in OQ-1 accepts the release against the SRS baseline.

## Boundaries

- Non-goal: physical cards, PIN management, disputes and chargebacks, building the Processor (BR-14).
- Non-goal: customer notifications (OQ-9) and card renewal on expiry (OQ-8).
- Touch point: Processor — issuance, block, unblock, spend controls, terminate, secure display, webhooks; owner: epic-cardholder-creates-card (client and webhook intake).
- Touch point: core banking — Account owner, status, currency (owner: epic-cardholder-creates-card) and closure events (owner: epic-close-card).
- Touch point: identity provider — cardholder tokens and step-up (owner: epic-cardholder-creates-card, epic-card-details); staff SSO with MFA and role groups (owner: epic-freeze-holds).
- Touch point: bank monitoring system — operations alerts; owner: epic-cardholder-creates-card.
- Touch point: bank security log — rejected webhook entries (IR-15); owner: epic-cardholder-creates-card.
- Touch point: checkpoint store the Card Service cannot modify — hourly signed checkpoints (FR-122, CR-3); owner: epic-audit-integrity.
- Non-goal: App and Ops Console screens; this initiative delivers the Cardholder and Staff APIs only.
- Touch point: App — the App team builds the cardholder screens on the Cardholder API and owns QR-16 (WCAG 2.2 AA, A-28); OKR-1 moves only once those screens ship.
- Touch point: Ops Console — the Ops Console team builds the staff screens on the Staff API.

## References

- brief — BRIEF.md
- srs — _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md
- companion — _bmad-output/initiative-virtual-card-lifecycle/requirement-ownership.md
- arch-spine — _bmad-output/initiative-virtual-card-lifecycle/arch-spine-virtual-card-lifecycle/arch-spine-virtual-card-lifecycle.md

## Notes

- Open question: The SRS is v0.1 `draft`; its 31 assumptions (A-1 – A-31) stay binding only until the approver confirms them (OQ-1). Owner: Product owner.
- Open question: OQ-1 — who approves the baseline and accepts delivery? Owner: Product owner.
- Open question: OQ-2 — which regulations and standards apply? Owner: Compliance.
- Open question: OQ-3 — required retention for audit events and transactions? Owner: Compliance. Blocks FR-126.
- Open question: OQ-4 — does strong customer authentication apply to freeze, unfreeze, limit change, close, or card details? Owner: Compliance.
- Open question: OQ-5 — does the Processor support per-window spend controls with the counting rules? Owner: Engineering. Blocks FR-70 – FR-74.
- Open question: OQ-6 — may support agents create cards, change limits, or close cards for a customer? Owner: Product and compliance.
- Open question: OQ-7 — product maximum limits per currency and the limit-window time zone? Owner: Product. Blocks FR-67.
- Open question: OQ-10 — where is verification evidence kept? Owner: Compliance.
- Open question: OQ-11 — do joint accounts or authorized users exist? Owner: Product. Affects FR-31, IR-2.
- Open question: OQ-12 — how does the Processor treat refunds and settlements on frozen or closed cards? Owner: Engineering and finance. Affects FR-88.
- Open question: OQ-13 — does a four-eyes rule apply to removing a `SUSPECTED_FRAUD` bank hold? Owner: Fraud and compliance.
- Open question: OQ-14 — which staff action resolves a `STUCK` Card? Owner: Operations and engineering.
- Open question: OQ-15 — can the Processor bind 60-second single-use display tokens? Owner: Engineering. Blocks FR-90.
- Open question: OQ-16 — may support agents see a `SUSPECTED_FRAUD` hold reason? Owner: Fraud and compliance.
- Open question: OQ-17 — what happens to cards when an Account is blocked but not closed? Owner: Product and compliance.
- Decision (2026-12-06): Split into 9 epics, one per capability, in the build order of tickets/tickets.toml; riskiest path (commit model, fraud freeze) first.
- Decision (2026-12-06): Commit-model rows FR-1 – FR-5 and FR-8 move to epic 2, FR-127 to epic 5, IR-5, QR-13, QR-14 to epic 4, so each is tested where its first command exists.
- Decision (2026-12-06): QR-1 and QR-5 are initiative-level `Done when` checks because they span APIs built across epics 1 – 4.
- Decision (2026-12-06): Epic 1 stays the home of shared mechanisms (FR-111, CR-1, FR-128 – FR-130); FR-116 rejected-attempt audit stays with epic 2, where permission rejections start; later epics prove them on their own commands.
- Decision (2026-12-06): Card details stays its own epic (6), separate from create, because of OQ-4, OQ-15 and its PAN-boundary risk.
- Decision (2026-12-06): Staff lookup (epic 3) and audit integrity (epic 8) stay separate epics for different roles and verification.
- Decision (2026-12-06): App and Ops Console screens belong to their owning teams; this initiative ships APIs only, and QR-16 moves to the App team as a touch point.
- Decision (2026-12-06): Success measured by OKR-1 (support deflection) with OKR-2 (no Processor drift toward looser controls) as guardrail; targets stay assumptions until the OQ-1 approver confirms them.
- Open question: Who supplies the OKR-1 baseline — which support-ticket categories count as card-related, and is a 3-month pre-launch baseline available? Owner: Product (John) with Support operations.
- Assumption: BR-11 (least privilege) and BR-13 (exact money) bind every epic as INV-7 and INV-4 rather than owning a capability row.
