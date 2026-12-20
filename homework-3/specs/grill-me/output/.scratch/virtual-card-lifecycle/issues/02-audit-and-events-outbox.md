# 02: Audit entries and domain events through the outbox

**What to build:** Every state change in the Card Service produces an immutable audit entry and the matching domain events, written atomically with the change and delivered reliably. Audit entries go to the central audit store and events to RabbitMQ. A local audit read model backs staff screens. Card creation and renaming (from 01) are the first users. See spec "Audit", "Events" and ADR-0004.

**Blocked by:** 01

**Status:** ready-for-agent

- [ ] Audit entries and events are written to an outbox table in the same DB transaction as the change. A rolled-back change produces neither.
- [ ] An outbox relay (a job that can be triggered on demand) delivers audit entries to the audit sink and events to the event publisher at least once, deduplicated by entry/event id. Failed deliveries are retried. A metric exposes outbox lag, and an alert fires when lag exceeds 5 min.
- [ ] Audit entries carry every field listed in the spec (actor type/id/role, on-behalf-of, channel, action, outcome, before/after, reason, note, SCA time, request and correlation ids, processor outcome).
- [ ] The local audit read model is populated, and the application DB role has no `UPDATE`/`DELETE` on it.
- [ ] The event envelope has event id, type, schema version 1, occurred at, card/customer/account ids, correlation id and payload. Creating a card emits `card.created` (and `card.activated` when it is active). Renaming a card writes a `CARD_RENAMED` audit entry.
- [ ] Every state-changing command produces exactly one audit entry. Tests assert this through the fake audit sink.
