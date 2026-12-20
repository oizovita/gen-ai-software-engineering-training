# 08: Clearings, reversals, expiries, refunds, force-posts and stand-ins

**What to build:** After an authorisation, the processor sends follow-up events. The Card Service applies them to the ledger, the authorisation records and limit usage so the cardholder's money and limits stay correct. This includes payments the processor approved on its own (stand-in) when we were too slow. See spec "Authorisation engine: Limit usage, Post-authorisation events".

**Blocked by:** 07

**Status:** ready-for-agent

- [ ] Every event type is idempotent by processor event id.
- [ ] **Clearing**: the ledger hold is captured with the final amount and the record becomes `SETTLED`. A different cleared amount adjusts usage in the *original* authorisation's window by the difference.
- [ ] **Force-post** (clearing with no authorisation): ledger debit without hold, usage added in the clearing time's window, a new record created.
- [ ] **Reversal** (full or partial): hold released or reduced, usage given back in the original window, record `REVERSED` on a full reversal.
- [ ] **Expiry**: from the processor, or from the sweeper job once an authorisation has been uncleared for 30 days. The hold is released, usage given back, record `EXPIRED`.
- [ ] **Refund**: ledger credit posted, refund record created, usage unchanged.
- [ ] **Stand-in advice**: recorded with `stand_in = true`. If approved, a forced ledger hold is placed and usage is added even beyond limits or balance. Any breach raises an alert.
- [ ] Every ledger call is idempotent by reference.
