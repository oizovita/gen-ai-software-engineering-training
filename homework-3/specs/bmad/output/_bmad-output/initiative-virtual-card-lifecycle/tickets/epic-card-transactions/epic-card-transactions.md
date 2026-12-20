---
type: epic
title: "Cardholders and staff view card transactions"
parent: "initiative-virtual-card-lifecycle"
covers: ["BR-4"]
okrs: []
invariants: ["INV-1", "INV-3", "INV-4", "INV-7"]
sources:
  - _bmad-output/initiative-virtual-card-lifecycle/initiative-virtual-card-lifecycle.md
  - _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md
companions: []
after: []
refined: false
risk: medium
---

# Cardholders and staff view card transactions

## Description

Processor transaction events are ingested once and grouped into Transactions with derived status. Cardholders page through them with decline categories; staff see raw decline codes. Epic 5 counts spend from these events and epic 7 keeps them readable after closure.

## Outcome

Cardholders and staff see each card transaction with its exact amount and status within seconds of the Processor event.

## OKRs

None at this altitude; the parent records the missing success measure as an open question.

## Invariants

Binds parent INV-1, INV-3, INV-4, INV-7 (see the parent's Invariants).

## Done when

- Duplicate, out-of-order, and partial-reversal event sequences from the stub Processor produce the SRS statuses and amounts (FR-76 – FR-81).
- Cardholders see decline categories only and staff see raw codes (FR-85, FR-86).
- Money boundary tests pass for exponents 0, 2, and 3 (IR-5, QR-13, QR-14, INV-4).
- Load test shows QR-4 freshness at QR-7 throughput.
- Every SRS id this epic owns maps to an automated test named by its id, passing in staging.

## Boundaries

- Non-goal: disputes and chargebacks (BR-14).
- Non-goal: closed-card history and late events — epic 7.

## References

- parent — _bmad-output/initiative-virtual-card-lifecycle/initiative-virtual-card-lifecycle.md, section Capabilities
- srs — _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md, owned ids: FR-75 – FR-86, IR-5, QR-4, QR-7, QR-13, QR-14
- companion — _bmad-output/initiative-virtual-card-lifecycle/requirement-ownership.md

## Notes

- Open question: OQ-3 — required transaction retention?
