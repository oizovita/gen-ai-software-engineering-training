---
type: epic
title: "Cardholders see card number, CVV, and expiry through secure display"
parent: "initiative-virtual-card-lifecycle"
covers: ["BR-10"]
okrs: []
invariants: ["INV-1", "INV-3", "INV-7"]
sources:
  - _bmad-output/initiative-virtual-card-lifecycle/initiative-virtual-card-lifecycle.md
  - _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md
companions: []
after: []
refined: false
risk: high
---

# Cardholders see card number, CVV, and expiry through secure display

## Description

After step-up authentication, a cardholder receives a single-use Processor secure display session for an own active or frozen card, so PAN, CVV, and expiry flow from the Processor to the App and never through the Card Service. Each reveal is audited, and no staff role can reveal.

## Outcome

A cardholder can use a virtual card online without card numbers ever entering the bank.

## OKRs

None at this altitude; the parent records the missing success measure as an open question.

## Invariants

Binds parent INV-1, INV-3, INV-7 (see the parent's Invariants).

## Done when

- A request without step-up within `STEP_UP_WINDOW` returns `STEP_UP_REQUIRED` (FR-91).
- A valid request returns a session token bound to one card and cardholder and writes `CARD_DETAILS_REVEALED` (FR-89, FR-90, FR-92).
- Every staff role is refused a session token (FR-93, INV-7); a staging scan finds no PAN or CVV (INV-3).
- Every SRS id this epic owns maps to an automated test named by its id, passing in staging.

## Boundaries

- Non-goal: PIN management (BR-14).
- Touch point: identity provider step-up; Processor secure display component; owner: this epic.

## References

- parent — _bmad-output/initiative-virtual-card-lifecycle/initiative-virtual-card-lifecycle.md, section Capabilities
- srs — _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md, owned ids: FR-89 – FR-93, DC-2
- companion — _bmad-output/initiative-virtual-card-lifecycle/requirement-ownership.md

## Notes

- Open question: OQ-15 — can the Processor bind 60-second single-use display tokens? Blocks FR-90.
- Open question: OQ-4 — does strong customer authentication apply to card details?
