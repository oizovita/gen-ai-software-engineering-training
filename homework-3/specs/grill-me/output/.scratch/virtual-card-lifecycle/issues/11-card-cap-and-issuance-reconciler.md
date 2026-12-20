# 11: Card cap, issuance timeouts and the reconciler

**What to build:** A customer can hold at most 5 non-closed cards. Card creation stays correct when the processor is slow or rejects the request: the card waits as `PENDING` and a reconciler either completes it or closes it as failed. See spec "Card model: Eligibility", "Lifecycle rules: Create".

**Blocked by:** 10

**Status:** ready-for-agent

- [ ] Creating a 6th non-closed card (`PENDING` + `ACTIVE`, across all accounts) returns `409 CARD_CAP_REACHED`. Concurrent creates can never exceed 5 (per-customer serialisation, concurrency test).
- [ ] A processor timeout or 5xx on create returns 202 with the card `PENDING`.
- [ ] The issuance reconciler (triggerable job) retries with the same idempotency key, up to 5 attempts with backoff. Success → `ACTIVE`, controls pushed, `card.activated`. Exhaustion → `CLOSED` / `ISSUE_FAILED`, and the processor is told to close the card if it exists.
- [ ] A definite processor 4xx on create closes the card with `ISSUE_FAILED` immediately and returns `502 ISSUE_FAILED`.
- [ ] A `PENDING` card declines authorisations and rejects freeze/limits/display session with 409.
- [ ] Audit entries `CARD_CREATE_REQUESTED`, `CARD_ACTIVATED`, `CARD_ISSUE_FAILED` with actor `system:reconciler` where applicable.
- [ ] A metric exposes the count and age of `PENDING` cards.
