---
type: epic
title: "Cardholders and staff freeze cards with holds"
parent: "initiative-virtual-card-lifecycle"
covers: ["BR-2", "BR-8"]
okrs: []
invariants: ["INV-1", "INV-2", "INV-5", "INV-6", "INV-7", "INV-8"]
sources:
  - _bmad-output/initiative-virtual-card-lifecycle/initiative-virtual-card-lifecycle.md
  - _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md
companions: []
after: []
refined: false
risk: high
---

# Cardholders and staff freeze cards with holds

## Description

Cardholders freeze and unfreeze their cards, and Support Agents and Fraud Analysts place and remove bank holds that a cardholder cannot lift. Restrictive holds take effect at once; the last-hold unblock waits for the Processor. This epic builds staff SSO, roles, and the permission matrix that later staff endpoints reuse.

## Outcome

A fraud analyst freezes a suspicious card and it stays blocked whatever the Processor does, and a cardholder freezes and unfreezes an own card in one step.

## OKRs

None at this altitude; the parent records the missing success measure as an open question.

## Invariants

Binds parent INV-1, INV-2, INV-5, INV-6, INV-7, INV-8 (see the parent's Invariants).

## Done when

- A bank hold sets `FROZEN` before the Processor call and stays on Processor rejection or timeout, with an operations alert on rejection (FR-1 – FR-3, INV-5).
- Cardholder unfreeze returns `BANK_HOLD_ACTIVE` under a bank or processor hold; the last-hold unblock commits only after Processor confirmation (FR-4, FR-50, FR-62, INV-6).
- Race tests pass: bank hold during a pending unblock, and Processor unblock during a bank hold (FR-10, FR-11, FR-20, FR-21).
- Every forbidden cell of the permission matrix for holds returns `FORBIDDEN` with a `REJECTED` audit event (IR-4, FR-57, FR-59, FR-116, INV-7).
- Processor block confirmation for a bank hold meets QR-3 in staging.
- Every SRS id this epic owns maps to an automated test named by its id, passing in staging.

## Boundaries

- Non-goal: staff search and card detail views — epic 3.
- Touch point: identity provider — staff SSO with MFA and role groups (IR-3, CR-7); owner: this epic.

## References

- parent — _bmad-output/initiative-virtual-card-lifecycle/initiative-virtual-card-lifecycle.md, section Capabilities
- srs — _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md, owned ids: FR-1 – FR-5, FR-8 – FR-11, FR-18 – FR-21, FR-40, FR-44 – FR-62, FR-114, FR-116, IR-3, IR-4, QR-3, CR-5, CR-7, CR-8
- companion — _bmad-output/initiative-virtual-card-lifecycle/requirement-ownership.md

## Notes

- Open question: OQ-13 — does a four-eyes rule apply to removing a `SUSPECTED_FRAUD` bank hold?
- Open question: OQ-4 — does strong customer authentication apply to freeze or unfreeze?
- Open question: OQ-9 — must a fraud bank hold notify the cardholder? (notifications are out of scope)
