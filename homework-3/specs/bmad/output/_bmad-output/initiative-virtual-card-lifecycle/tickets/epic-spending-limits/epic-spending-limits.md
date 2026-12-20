---
type: epic
title: "Cardholders set exact spending limits"
parent: "initiative-virtual-card-lifecycle"
covers: ["BR-3"]
okrs: []
invariants: ["INV-1", "INV-4", "INV-6", "INV-8"]
sources:
  - _bmad-output/initiative-virtual-card-lifecycle/initiative-virtual-card-lifecycle.md
  - _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md
companions: []
after: []
refined: false
risk: high
---

# Cardholders set exact spending limits

## Description

A cardholder replaces per-transaction, daily, and monthly limits together. New limits take effect once the Processor confirms the spend controls, and the cardholder sees counted spend and remaining amounts computed from the transaction events epic 4 ingests.

## Outcome

A cardholder sets limits that the Processor enforces exactly, and sees how much is left in each window.

## OKRs

None at this altitude; the parent records the missing success measure as an open question.

## Invariants

Binds parent INV-1, INV-4, INV-6, INV-8 (see the parent's Invariants).

## Done when

- Every limit validation rule returns its SRS error code, including non-integer amounts (FR-65 – FR-69, QR-15).
- Limits become effective only after Processor confirmation, and a second permissive command returns `CARD_OPERATION_IN_PROGRESS` (FR-63, FR-70, INV-6).
- Every row of the spend counting rules passes, including window edges across a DST change (FR-73, FR-74).
- A stale `version` returns `VERSION_CONFLICT` (FR-127); the bank-hold-during-pending-limit-change race test passes.
- Every SRS id this epic owns maps to an automated test named by its id, passing in staging.

## Boundaries

- Non-goal: authorization-time enforcement inside the Card Service (DC-4: the Processor enforces).
- Touch point: Processor spend controls; owner: this epic.

## References

- parent — _bmad-output/initiative-virtual-card-lifecycle/initiative-virtual-card-lifecycle.md, section Capabilities
- srs — _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md, owned ids: FR-63 – FR-74, FR-127, QR-15, DC-4, and the race test "bank hold during a pending limit change"
- companion — _bmad-output/initiative-virtual-card-lifecycle/requirement-ownership.md

## Notes

- Open question: OQ-5 — does the Processor support per-window spend controls with the counting rules? Blocks FR-70 – FR-74.
- Open question: OQ-7 — product maximum limits per currency and the limit-window time zone? Blocks FR-67.
