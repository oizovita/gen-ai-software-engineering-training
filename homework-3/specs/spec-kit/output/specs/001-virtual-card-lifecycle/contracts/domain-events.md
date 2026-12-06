# Contract: Domain Events (outbound)

Published via the transactional outbox to the bank's event bus (topic `cards.v1`), consumed by the
notification platform and operations alerting. At-least-once delivery; consumers dedupe by
`eventId`. Payloads never contain PAN/CVV, internal hold reasons, or staff identities.

Common envelope:

```json
{
  "eventId": "uuid",
  "type": "card.frozen",
  "occurredAt": "2026-12-06T10:15:00Z",
  "cardId": "uuid",
  "cardholderId": "uuid",
  "last4": "1234",
  "correlationId": "string",
  "data": {}
}
```

| Type | When | `data` | Cardholder notified? |
|------|------|--------|----------------------|
| `card.issued` | Issuance confirmed | `{}` | Yes |
| `card.issuance_failed` | Processor rejected | `{}` | Yes |
| `card.frozen` | Card became FROZEN | `{ "origin": "CARDHOLDER" \| "BANK", "initiatedBy": "CARDHOLDER" \| "STAFF" \| "PROCESSOR" }` | Yes if `initiatedBy` ≠ CARDHOLDER (FR-017) |
| `card.unfrozen` | Card became ACTIVE from FROZEN | same as above | Yes if `initiatedBy` ≠ CARDHOLDER |
| `card.bank_hold_lifted_still_frozen` | Bank hold lifted, cardholder hold remains | `{}` | Yes |
| `card.limits_changed` | Limits confirmed | `{ "limits": [...] }` (amounts as strings) | No (in-app only) |
| `card.closed` | Close confirmed | `{ "initiatedBy": "CARDHOLDER" \| "PROCESSOR" }` | Yes |
| `card.expired` | Expiry transition | `{}` | Yes |
| `card.status_changed_by_processor` | Unrequested processor change | `{ "status": "..." }` | Yes |
| `ops.escalation_created` | Freeze/close unconfirmed 5 min, divergence | `{ "queue": "...", "reasonCode": "..." }` | No (ops alert) |
| `security.webhook_signature_invalid` | Bad webhook | `{ "sourceIp": "..." }` | No (security alert) |
| `security.repeated_denials` | ≥5 denied requests by one actor in 10 min | `{ "actorType": "...", "actorId": "..." }` | No (security alert) |
