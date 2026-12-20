# 10: Cardholder closes a card

**What to build:** A cardholder can close a card permanently after step-up, including a card the bank has frozen. A closed card can't be changed or used for new payments, but money movements for earlier payments (late captures, reversals, refunds) still go through. See spec "Lifecycle rules: Close".

**Blocked by:** 04, 07

**Status:** ready-for-agent

- [ ] `POST /v1/cards/{id}/close` requires SCA. The processor is told to close synchronously; on failure it returns 503 with no local change. On success the card is `CLOSED` with reason `CARDHOLDER_REQUEST` and closed-at.
- [ ] Closing a card with active freeze holds (including `BANK`) is allowed. The holds stay on record.
- [ ] Closing an already closed card returns `409 CARD_CLOSED`. Freeze, unfreeze, limits, rename and display session on a closed card return `409 CARD_CLOSED`.
- [ ] New authorisations on a closed card are declined `CARD_NOT_ACTIVE`. Clearings, reversals, expiries and refunds for earlier authorisations are still applied.
- [ ] Closed cards no longer count towards the card cap (used by 11).
- [ ] Audit entry `CARD_CLOSED`. Event `card.closed` with the reason.
- [ ] The close path takes a close reason and an actor, so it can be reused by staff, system jobs and the reconciler.
