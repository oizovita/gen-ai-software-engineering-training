---
type: epic
title: "The Card Service and Processor never silently drift"
parent: "initiative-virtual-card-lifecycle"
covers: ["BR-12"]
okrs: []
invariants: ["INV-1", "INV-5"]
sources:
  - _bmad-output/initiative-virtual-card-lifecycle/initiative-virtual-card-lifecycle.md
  - _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md
companions: []
after: []
refined: false
risk: medium
---

# The Card Service and Processor never silently drift

## Description

Every 24 hours, a job compares each live card status and spend controls with the Processor. It resends restrictive state when the Processor is looser, never loosens the Card record, applies late issuance results, terminates orphan cards, and audits and alerts on every mismatch.

## Outcome

Operations learns of every Card Service and Processor mismatch within a day, and a looser Processor state is repaired automatically.

## OKRs

None at this altitude; the parent records the missing success measure as an open question.

## Invariants

Binds parent INV-1, INV-5 (see the parent's Invariants).

## Done when

- A stub Processor unblocked card under a hold is re-blocked, with `RECONCILIATION_MISMATCH` and an alert (FR-24 – FR-26).
- A more restrictive Processor state leaves the Card record unchanged (FR-27).
- Race test: Account closure of a `PENDING` card followed by late issuance ends with the Processor card terminated (FR-29).
- Every SRS id this epic owns maps to an automated test named by its id, passing in staging.

## Boundaries

- Non-goal: manual resolution of `STUCK` cards (OQ-14).

## References

- parent — _bmad-output/initiative-virtual-card-lifecycle/initiative-virtual-card-lifecycle.md, section Capabilities
- srs — _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md, owned ids: FR-23 – FR-29
- companion — _bmad-output/initiative-virtual-card-lifecycle/requirement-ownership.md
