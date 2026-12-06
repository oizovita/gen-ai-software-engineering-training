# 18: Expiry closure job

**What to build:** Cards close automatically once they pass their expiry date, so no expired card stays active. There is no automatic renewal. See spec "Lifecycle rules: Expiry".

**Blocked by:** 10

**Status:** ready-for-agent

- [ ] A daily job (triggerable) closes every non-closed card whose expiry month has ended in Europe/Dublin time, with reason `EXPIRED`, reusing the close path.
- [ ] A card is still valid on the last day of its expiry month and closed from the next day (fake clock tests around the boundary).
- [ ] Processor failure leaves the card for the next run and raises an alert. Authorisations are declined `CARD_EXPIRED` regardless.
- [ ] Actor is `system:expiry-job`. Audit entry and `card.closed` event are written.
- [ ] Running the job twice in a row is harmless.
