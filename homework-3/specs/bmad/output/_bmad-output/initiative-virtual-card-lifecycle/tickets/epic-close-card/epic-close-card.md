---
type: epic
title: "Cards close for good"
parent: "initiative-virtual-card-lifecycle"
covers: ["BR-5"]
okrs: []
invariants: ["INV-1", "INV-2", "INV-5", "INV-8"]
sources:
  - _bmad-output/initiative-virtual-card-lifecycle/initiative-virtual-card-lifecycle.md
  - _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md
companions: []
after: []
refined: false
risk: medium
---

# Cards close for good

## Description

A cardholder closes a card with explicit confirmation, even under a bank hold. Account closure, Processor expiry, and Processor termination close cards too. Closed cards keep their history readable and still ingest late events. Epic 9 terminates any card the Processor issues after closure (FR-29).

## Outcome

A closed card can never be used or reopened, and its history stays available to the cardholder and staff.

## OKRs

None at this altitude; the parent records the missing success measure as an open question.

## Invariants

Binds parent INV-1, INV-2, INV-5, INV-8 (see the parent's Invariants).

## Done when

- Close without `confirm: true` returns `CONFIRMATION_REQUIRED`, and a close sets `CLOSED` before the terminate command (FR-94, FR-95, FR-98, INV-5).
- Any mutation on a `CLOSED` or `FAILED` card returns `INVALID_STATE_TRANSITION` (FR-101).
- Race test: close during a pending limit change cancels the limit change (FR-99).
- Account closure, expiry, and termination events close cards with their reasons (FR-100, FR-102, FR-103, FR-22).
- Every SRS id this epic owns maps to an automated test named by its id, passing in staging.

## Boundaries

- Non-goal: card renewal on expiry (OQ-8).
- Touch point: core banking Account closure feed (IR-22); owner: this epic.

## References

- parent — _bmad-output/initiative-virtual-card-lifecycle/initiative-virtual-card-lifecycle.md, section Capabilities
- srs — _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md, owned ids: FR-17, FR-22, FR-87, FR-88, FR-94 – FR-103, IR-22
- companion — _bmad-output/initiative-virtual-card-lifecycle/requirement-ownership.md

## Notes

- Open question: OQ-12 — how does the Processor treat refunds and settlements on closed cards?
- Open question: OQ-17 — what happens to cards when an Account is blocked but not closed?
