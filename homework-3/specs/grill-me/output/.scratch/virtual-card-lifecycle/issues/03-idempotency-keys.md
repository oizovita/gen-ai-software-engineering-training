# 03: Idempotency keys on commands

**What to build:** Clients can safely retry any state-changing call. A retry with the same `Idempotency-Key` replays the original response instead of applying the change twice. Applied to create card and rename now; every later command reuses it. See spec "Customer API: Idempotency".

**Blocked by:** 01

**Status:** ready-for-agent

- [ ] State-changing customer (and later staff) requests without an `Idempotency-Key` return `400 IDEMPOTENCY_KEY_REQUIRED`.
- [ ] Keys are scoped to (actor, route). A replay within 24 h returns the stored status and body without re-executing (no second processor call, no second audit entry).
- [ ] The same key with a different request body returns `422 IDEMPOTENCY_KEY_REUSED`.
- [ ] Two concurrent requests with the same key execute the command once.
- [ ] Keys expire after 24 h (tested with the fake clock).
