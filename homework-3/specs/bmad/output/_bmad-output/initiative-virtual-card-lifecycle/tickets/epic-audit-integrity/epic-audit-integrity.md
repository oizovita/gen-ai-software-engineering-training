---
type: epic
title: "Compliance officers prove the audit trail is intact"
parent: "initiative-virtual-card-lifecycle"
covers: ["BR-9"]
okrs: []
invariants: ["INV-1", "INV-7"]
sources:
  - _bmad-output/initiative-virtual-card-lifecycle/initiative-virtual-card-lifecycle.md
  - _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md
companions: []
after: []
refined: false
risk: medium
---

# Compliance officers prove the audit trail is intact

## Description

The Card Service writes hourly signed checkpoints to a store it cannot modify. A Compliance Officer runs chain checks over a sequence range and exports audit events as JSON Lines, and each export is itself audited. Epic 1 writes the hash chain these checks verify.

## Outcome

A compliance officer can show an auditor that no audit event was changed, deleted, or inserted.

## OKRs

None at this altitude; the parent records the missing success measure as an open question.

## Invariants

Binds parent INV-1, INV-7 (see the parent's Invariants).

## Done when

- A chain check passes on intact data and reports a changed, deleted, and inserted event (FR-123, CR-3).
- Hourly checkpoints are signed and the Card Service has no write access to their store (FR-122).
- An export returns JSON Lines for the range and writes `AUDIT_EXPORTED` (FR-124, FR-125).
- Every SRS id this epic owns maps to an automated test named by its id, passing in staging.

## Boundaries

- Non-goal: choosing a retention period (OQ-3).
- Touch point: checkpoint store the Card Service cannot modify; owner: this epic.

## References

- parent — _bmad-output/initiative-virtual-card-lifecycle/initiative-virtual-card-lifecycle.md, section Capabilities
- srs — _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md, owned ids: FR-122 – FR-126, CR-3
- companion — _bmad-output/initiative-virtual-card-lifecycle/requirement-ownership.md

## Notes

- Open question: OQ-3 — required audit retention? Blocks FR-126.
- Open question: OQ-10 — where is verification evidence kept?
