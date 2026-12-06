# 0003. Freezes are modelled as freeze holds, not a card state

Status: accepted

## Context

Cardholders and the bank both freeze cards. A cardholder must not be able to undo a fraud freeze. Several bank reasons (fraud, account blocked, processor block) can apply at the same time.

## Decision

Card state is only `PENDING`, `ACTIVE` or `CLOSED`. Freezing adds a freeze hold with source `CARDHOLDER` or `BANK`, and a card is frozen while any hold is active. Each hold is lifted on its own. Cardholders can lift only their own `CARDHOLDER` hold. Fraud analysts can lift `BANK` holds. The processor is told to unfreeze only when the last hold is lifted.

## Consequences

- When the cardholder unfreezes, the card may stay frozen. The API reports `frozen_by` so the app can explain why.
- Each hold has its own actor, reason and timestamps, which gives a clean audit trail.
- The reason for a bank hold is never shown to the customer, to avoid tipping off a suspect.
