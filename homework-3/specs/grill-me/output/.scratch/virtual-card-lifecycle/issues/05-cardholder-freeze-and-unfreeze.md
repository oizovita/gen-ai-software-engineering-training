# 05: Cardholder freeze and unfreeze with freeze holds

**What to build:** A cardholder can freeze a card instantly and unfreeze it after step-up. Freezes are modelled as freeze holds (source `CARDHOLDER` or `BANK`), and a card is frozen while any hold is active. A freeze still works when the processor is down: it is recorded as pending sync and retried until the processor matches our desired state. See spec "Card model", "Lifecycle rules" and ADR-0003.

**Blocked by:** 02, 03, 04

**Status:** ready-for-agent

- [ ] `POST /v1/cards/{id}/freeze` (no SCA) adds a `CARDHOLDER` freeze hold. If one is already active it returns 200 as a no-op. Freezing a `PENDING` or `CLOSED` card returns 409.
- [ ] When the processor accepts, the hold is `SYNCED`. When the processor fails or times out, the hold is committed with `PENDING_SYNC` and the response shows `sync_status: PENDING_SYNC`.
- [ ] The freeze-sync retrier (triggerable job) pushes the card's *current desired state* to the processor, with backoff, until it is synced. An alert/metric fires for holds unsynced for more than 5 min.
- [ ] `POST /v1/cards/{id}/unfreeze` requires SCA and lifts the cardholder's hold. With no cardholder hold it returns `409 NOT_FROZEN_BY_CARDHOLDER`. Unfreeze is synchronous with the processor: 503 on failure, with no local change.
- [ ] The processor is told to unfreeze only when no active holds remain. If a `BANK` hold remains, the card stays frozen and the response says so.
- [ ] Freeze then unfreeze while the freeze is still `PENDING_SYNC` converges to the correct processor state.
- [ ] The card representation shows `frozen` and `frozen_by`. Bank hold reason codes and notes are never shown to the customer.
- [ ] Audit entries `FREEZE_HOLD_PLACED` / `FREEZE_HOLD_LIFTED` / `FREEZE_SYNCED`. Events `card.frozen` / `card.unfrozen` carry the hold source and the resulting frozen state.
- [ ] The model supports `BANK` holds (multiple at once). They are created by later tickets but covered by tests at the model level here.
