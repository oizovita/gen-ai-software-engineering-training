---
type: epic
title: "Staff find a card and see who changed what"
parent: "initiative-virtual-card-lifecycle"
covers: ["BR-6", "BR-7"]
okrs: []
invariants: ["INV-1", "INV-3", "INV-7"]
sources:
  - _bmad-output/initiative-virtual-card-lifecycle/initiative-virtual-card-lifecycle.md
  - _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md
companions: []
after: []
refined: false
risk: medium
---

# Staff find a card and see who changed what

## Description

Support Agents, Fraud Analysts, and Compliance Officers search cards without a PAN, open a masked card detail with holds, limits, sync state, and status history, and read the card audit timeline. Every staff read is itself audited and fails closed.

## Outcome

Staff find any card and see who changed what and when, and compliance can review every staff read.

## OKRs

None at this altitude; the parent records the missing success measure as an open question.

## Invariants

Binds parent INV-1, INV-3, INV-7 (see the parent's Invariants).

## Done when

- Search by each SRS key returns the card; a full PAN as a key is refused (FR-104, FR-105).
- Card detail and audit timeline show only card id, network, and last four digits (FR-106 – FR-108, INV-3).
- Every staff read writes `STAFF_DATA_VIEWED`, and a failed audit write returns an error without data (FR-109, FR-110, CR-6).
- Every SRS id this epic owns maps to an automated test named by its id, passing in staging.

## Boundaries

- Non-goal: staff mutations other than holds (OQ-6).
- Non-goal: transactions view — epic 4.

## References

- parent — _bmad-output/initiative-virtual-card-lifecycle/initiative-virtual-card-lifecycle.md, section Capabilities
- srs — _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md, owned ids: FR-104 – FR-110, CR-6
- companion — _bmad-output/initiative-virtual-card-lifecycle/requirement-ownership.md

## Notes

- Open question: OQ-16 — may support agents see a `SUSPECTED_FRAUD` hold reason?
