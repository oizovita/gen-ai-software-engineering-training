# Quickstart & Validation Guide: Virtual Card Lifecycle

Proves the feature end-to-end against a local PostgreSQL and a WireMock processor stub. Contracts:
[cardholder-api.yaml](./contracts/cardholder-api.yaml), [staff-api.yaml](./contracts/staff-api.yaml),
[processor-integration.md](./contracts/processor-integration.md). Entities and states:
[data-model.md](./data-model.md).

## Prerequisites

- JDK 21, Docker (for Testcontainers / docker compose)
- `card-service/` checked out; no real processor credentials needed

## Setup

```bash
cd card-service
docker compose up -d postgres processor-stub   # PostgreSQL 16 + WireMock with processor mappings
./gradlew flywayMigrate
./gradlew bootRun --args='--spring.profiles.active=local'
```

The `local` profile uses a fake OIDC issuer that mints tokens for test users: `alice`
(cardholder, owns account `ACC-1` EUR), `bob` (cardholder, other account), `sam`
(SUPPORT_AGENT), `fiona` (FRAUD_ANALYST), `carol` (COMPLIANCE_OFFICER). `./scripts/token.sh <user>
[--step-up]` prints a bearer token. Webhooks are sent with `./scripts/send-webhook.sh <fixture>`,
which signs fixtures with the local secret.

## Automated validation

```bash
./gradlew test                    # unit + architecture (state machine, money, policy matrix, ArchUnit)
./gradlew integrationTest         # Testcontainers + WireMock: scenarios 1–9 below
./gradlew contractTest            # responses validated against contracts/*.yaml
./gradlew panLeakScan             # scans logs/audit/exports produced by integrationTest (SC-005)
```

Expected: all green; `panLeakScan` reports 0 Luhn-valid 13–19 digit sequences.

## Manual scenarios (expected outcomes)

1. **Create (US1)** — `alice` `POST /cards {accountId: ACC-1}` → `202`, `status=PENDING_ISSUANCE`,
   `pendingOperation=ISSUING`; within seconds `GET` shows `ACTIVE`, `last4` set. Repeat with same
   `Idempotency-Key` → same card id. Create a 6th non-closed card → `409 CARD_LIMIT_REACHED`.
   Stub mode `issue-reject` → `ISSUANCE_FAILED`.
2. **Reveal (US2)** — without step-up → `401 STEP_UP_REQUIRED`; with `--step-up` → `201` with
   `displayToken` only. On a FROZEN card → `409 CARD_NOT_ACTIVE`. Audit shows
   `CARD_DETAILS_REVEAL` without any card data.
3. **Freeze (US3)** — `POST /cards/{id}/freeze` → `FROZEN` after confirmation. Stub mode
   `timeout` → card shows `FREEZE_IN_PROGRESS`, never `FROZEN` until the stub recovers; with the
   stub kept down for 5 min (test clock), `GET /staff/escalations` lists `FREEZE_UNCONFIRMED`.
4. **Bank hold (US4)** — `fiona` `POST /staff/cards/{id}/bank-hold {reason}` → `FROZEN`, holds
   `[BANK]`. `alice` `DELETE /cards/{id}/freeze` → card stays `FROZEN`. `fiona` lifts → `ACTIVE`.
   `sam` calling bank-hold → `403`, audited as `DENIED`.
5. **Limits (US5)** — `PUT /limits {daily:"150.00"}` with `If-Match` → confirmed. Send webhook
   fixtures: auth 100.00 approved, then stub declines 50.01 with velocity reason → transaction
   `DECLINED`, `LIMIT_EXCEEDED`. `"10.005"` → `400 INVALID_AMOUNT`; `perTransaction > daily` →
   `400 LIMITS_INCONSISTENT`; stale `If-Match` → `412`.
6. **Transactions (US6)** — send `authorization` then `clearing` fixtures for one
   `authorizationId` → one row moving `PENDING → SETTLED`; send the clearing twice → no change;
   send an older `authorization` after clearing → stays `SETTLED`. `bob` listing `alice`'s card →
   `404`.
7. **Close (US7)** — close with step-up and `confirmPermanent:true` → `CLOSED`; subsequent
   freeze/limits/reveal → `409 INVALID_TRANSITION`. Refund `clearing` fixture after close → shows as
   `REFUNDED` on the closed card.
8. **Compliance (US8)** — `carol` `GET /staff/audit-records?cardId=…` → all events from
   scenarios above in order, `chainVerified=true`; `POST /staff/audit-exports {format:CSV}` →
   `READY` with download URL; the export appears in the audit trail. Direct SQL
   `UPDATE audit_record …` as the app role → permission error.
9. **Support (US9)** — `sam` searches by cardholder → masked cards; `support-freeze` with reason →
   CARDHOLDER hold, audit `onBehalfOf=alice`; `alice` can unfreeze it; `sam` calling
   `GET /staff/cards/{id}/transactions` → `403`.

## Security checks

- Webhook with wrong signature → `401`, no `processor_event` row, `security.webhook_signature_invalid`
  emitted.
- Reconciliation: set stub card status to `FROZEN` while local is `ACTIVE`, run
  `./gradlew runReconciliation` → `ReconciliationFinding` created, card shown `FROZEN` with
  `divergence=true`, escalation in `OPERATIONS` queue.
