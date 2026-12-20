# 07: Authorisation decisions

**What to build:** The Card Service answers the processor's real-time authorisation webhook, approving or declining each payment attempt within the processor's deadline. It enforces card state, freeze holds, expiry, amount, limits and available funds (through a ledger authorisation hold), and records every decision. See spec "Authorisation engine", "Processor webhook security" and ADR-0001.

**Blocked by:** 05, 06

**Status:** ready-for-agent

- [ ] Webhook signature is HMAC-SHA256 over timestamp + raw body, compared in constant time, with skew ≤ 5 min and two secrets active at once. An invalid signature returns 401 with no decision.
- [ ] A repeated processor event id returns the stored decision without re-evaluating (dedup records kept 30 days).
- [ ] The checks run in the spec's order and each failing check returns its decline code: `CARD_NOT_FOUND`, `CARD_NOT_ACTIVE`, `CARD_FROZEN`, `CARD_EXPIRED`, `INVALID_AMOUNT`, `CURRENCY_NOT_SUPPORTED`, `LIMIT_PER_TRANSACTION`, `LIMIT_DAILY`, `LIMIT_MONTHLY`, `INSUFFICIENT_FUNDS`, `ACCOUNT_NOT_ACTIVE`, `SYSTEM_ERROR`.
- [ ] A frozen card declines even while its hold is `PENDING_SYNC`.
- [ ] On approval, the ledger hold (400 ms timeout, reference = authorisation id), the authorisation record and the usage counter increments commit together. Declines are recorded too.
- [ ] Authorisations on one card are serialised: concurrent requests never jointly exceed a limit (concurrency test).
- [ ] Usage counters are per Europe/Dublin day and calendar month, attributed to the authorisation time. Tests cover midnight, month end and both DST changes with the fake clock.
- [ ] If no decision is ready by 1.2 s (fake ledger stalls), the response declines with `SYSTEM_ERROR` and the ledger hold is released by reference asynchronously.
- [ ] The response is always HTTP 200 with {decision, decline_reason}, except an invalid signature.
- [ ] `GET /v1/cards/{id}/limits` now shows real usage.
- [ ] The authorisation webhook runs as its own Deployment (same image) with ≥ 3 replicas.
