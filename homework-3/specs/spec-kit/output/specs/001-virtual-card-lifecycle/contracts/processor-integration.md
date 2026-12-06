# Contract: Card Issuing Processor Integration

The processor is a third party; its exact API is vendor-specific. This document fixes what the
Card Service **requires** from it and how the Card Service **behaves** at the boundary. A thin
`ProcessorClient` adapter maps these operations to the vendor's REST API.

## Outbound operations (Card Service → processor REST API)

All calls: TLS, service credentials from the secret store, `Idempotency-Key` = `CardOperation.id`,
timeout 3 s. Responses are deserialised into allow-listed fields only; raw bodies are never logged.

| Operation | Input | Success result we store | Used by |
|-----------|-------|-------------------------|---------|
| `createCard` | account reference, currency, initial controls | `cardToken`, `last4`, `expiryMonth/Year`, status | FR-004 |
| `freezeCard` | `cardToken` | status `FROZEN` | first hold placed |
| `unfreezeCard` | `cardToken` | status `ACTIVE` | last hold lifted |
| `setControls` | `cardToken`, per-transaction / daily / monthly amounts (minor units + currency), window time zone | controls echo | FR-018–FR-023 |
| `closeCard` | `cardToken` | status `CLOSED` | FR-028 |
| `getCard` | `cardToken` | status, controls | reconciliation, UNKNOWN resolution |
| `createDisplaySession` | `cardToken`, TTL ≤ 60 s | opaque `displayToken`, `expiresAt` | FR-030 |

### Outcome handling (Constitution VI, FR-045)

| Processor response | Classification | Card Service behaviour |
|--------------------|----------------|------------------------|
| 2xx | `CONFIRMED` | Apply result in a transaction with audit `PROCESSOR_CONFIRMED`; clear `pendingOperation`; emit domain event |
| 4xx business rejection | `FAILED` | Revert pending change (e.g. remove pending hold, `ISSUANCE_FAILED` for create); audit `PROCESSOR_FAILED`; notify actor |
| 409 / idempotency replay | `CONFIRMED` (same as original) | Same as 2xx |
| timeout, 5xx, network error | `UNKNOWN` | Call `getCard` to determine actual state; if still unknown retry with backoff (1 s→30 s); audit `UNKNOWN` once per operation |
| Freeze/close still `UNKNOWN` after 5 min | `ESCALATED` | Create `OpsEscalation` (FRAUD_OPS for freeze, OPERATIONS for close), alert; keep retrying |

A freeze is **never** reported as confirmed unless the processor confirmed it (2xx or `getCard`
shows FROZEN).

## Inbound webhooks (processor → Card Service)

Endpoint: `POST https://webhooks.bank.example/v1/processor/events` (network allow-list of
processor egress IPs in addition to signatures).

Headers: `X-Signature-Timestamp` (unix seconds), `X-Signature` (`v1=<hex HMAC-SHA256>` over
`<timestamp>.<raw body>`). Two secrets accepted during rotation.

Processing order:

1. Reject (`401`, security metric + alert, no persistence of payload) if signature invalid or
   timestamp skew > 300 s.
2. Parse allow-listed fields; reject (`400`) if any field matches a PAN pattern (defence in depth).
3. `INSERT processor_event ON CONFLICT (event_id) DO NOTHING`; duplicate → `200` without
   reprocessing.
4. Respond `200` after commit; apply asynchronously (ordered per `cardToken`).

Event types and application rules:

| Event | Key fields | Applied to |
|-------|-----------|------------|
| `authorization` | `eventId`, `cardToken`, `authorizationId`, `occurredAt`, `approved`, `declineReason`, `amountMinor`, `currency`, `originalAmountMinor`, `originalCurrency`, `merchantName` | Create/update `CardTransaction` (`PENDING` or `DECLINED` + mapped `declineCategory`) |
| `clearing` | `eventId`, `cardToken`, `authorizationId`, `occurredAt`, `amountMinor`, `currency`, `type` (`SALE`, `REVERSAL`, `REFUND`) | Update transaction to `SETTLED` / `REVERSED` / `REFUNDED` with final amount; refund without prior auth creates a new `REFUNDED` row |
| `card.status` | `eventId`, `cardToken`, `occurredAt`, `status` | If `occurredAt > card.processor_state_at`: confirm pending op, or — if unrequested — apply, audit `PROCESSOR_STATUS_CHANGED` (actor `PROCESSOR`), notify cardholder (FR-017); else `IGNORED_STALE` |

Decline reason mapping (processor → `declineCategory`): card frozen/inactive → `CARD_FROZEN`;
velocity/spend control → `LIMIT_EXCEEDED`; closed → `CARD_CLOSED`; insufficient funds →
`INSUFFICIENT_FUNDS`; fraud/risk → `SUSPECTED_FRAUD`; anything else → `OTHER`.

## Secure display (PCI boundary)

```text
App ──POST /reveal-sessions (step-up)──▶ Card Service ──createDisplaySession──▶ Processor
App ◀──────────── displayToken ───────── Card Service
App ── processor iframe/SDK(displayToken) ──▶ Processor   (PAN/CVV rendered by processor only)
```

The Card Service never proxies the iframe/SDK traffic and has no code path that accepts PAN/CVV.
