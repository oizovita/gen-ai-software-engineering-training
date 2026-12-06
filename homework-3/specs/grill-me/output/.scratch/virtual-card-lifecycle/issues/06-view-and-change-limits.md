# 06: View and change limits

**What to build:** A cardholder can see their card's per-transaction, daily and monthly limits, the bank ceilings, and how much of the daily and monthly limit is used. They can lower limits freely, and raise them up to the ceiling with step-up. Every change is mirrored to the processor as controls. See spec "Card model: Limits", "Customer API".

**Blocked by:** 03, 04

**Status:** ready-for-agent

- [ ] `GET /v1/cards/{id}/limits` returns limits, ceilings, and current daily/monthly usage and remaining in cents. Usage is 0 until authorisations exist (07).
- [ ] `PUT /v1/cards/{id}/limits` validates each value: 0 ≤ value ≤ ceiling → otherwise `422 LIMIT_ABOVE_CEILING`, and per-transaction ≤ daily ≤ monthly → otherwise `422 LIMIT_INCONSISTENT`.
- [ ] SCA is required only if any value increases. Lowering only, or leaving values unchanged, needs no step-up.
- [ ] New limits are pushed to the processor as controls synchronously. If the processor fails it returns 503 and nothing changes.
- [ ] Setting a limit below current usage is allowed.
- [ ] A closed card returns `409 CARD_CLOSED`.
- [ ] Audit entry `LIMITS_CHANGED` with before/after. Event `card.limits_changed` with old and new values.
- [ ] Default and ceiling values come from configuration (the spec's placeholder values).
