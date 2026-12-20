# 21: Phase 2: merchant category blocking

**What to build:** A cardholder can block whole merchant categories (gambling, crypto, adult, money transfer) on a card, and payments at those merchants are declined. See spec "Phase 2: merchant category blocking".

**Blocked by:** 07

**Status:** ready-for-agent

- [ ] `GET /v1/cards/{id}/blocked-categories` returns the fixed category set with the blocked state of each.
- [ ] `PUT /v1/cards/{id}/blocked-categories` updates the set. Blocking needs no SCA; unblocking any category requires SCA. Closed cards return 409.
- [ ] Each category maps to configured MCC ranges. The authorisation check 5a declines with `MCC_BLOCKED` after the limit checks and before the ledger hold.
- [ ] Audit entry `BLOCKED_CATEGORIES_CHANGED` and event `card.blocked_categories_changed`.
- [ ] Changes are not mirrored to the processor unless the processor supports MCC controls (open question in the spec). If they aren't, stand-in can't enforce blocked categories, and this is documented.
- [ ] A friendly decline message for `MCC_BLOCKED` is shown in the transaction history.
