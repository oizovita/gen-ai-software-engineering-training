# Implementation Plan: Virtual Card Lifecycle

**Branch**: `001-virtual-card-lifecycle` | **Date**: 2026-12-06 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `/specs/001-virtual-card-lifecycle/spec.md`

**Note**: This template is filled in by the `/speckit-plan` command; its definition describes the execution workflow.

## Summary

Build a **Card Service**: a backend that lets cardholders create, freeze/unfreeze, limit, view,
reveal (via the processor's secure display), and close virtual cards, and gives support agents,
fraud analysts, and compliance officers a role-restricted view of the same cards with an
immutable audit trail and exports.

Technical approach (details in [research.md](./research.md)):

- Every command writes **state change + audit record + outbox entry** in one database transaction;
  an outbox worker calls the third-party card issuing processor with idempotency keys and only
  then confirms the change (Constitution I, V, VI).
- Card status is an explicit state machine with **freeze holds by origin** (cardholder / bank).
- The processor's **signed webhooks** (authorizations, clearings, card status) are verified,
  deduplicated by event id, and applied in order; an hourly **reconciliation job** detects
  divergence.
- Money is stored as **integer minor units + ISO 4217 code**; no floating point anywhere.
- We store only the processor **card token, last 4, expiry**. Full details are shown by the
  processor's PCI-compliant display SDK, for which we only mint a short-lived session.
- Two API surfaces: **cardholder API** (customer identity provider) and **staff API**
  (workforce identity provider, role-based); permission matrix FR-036 enforced by a single policy
  component and covered by a table-driven test.

## Technical Context

**Language/Version**: Kotlin 2.0 on JVM 21

**Primary Dependencies**: Spring Boot 3.3 (web, security OAuth2 resource server, validation,
actuator), Spring Data JDBC, Flyway, Jackson, Resilience4j (retry/timeout around the processor
client), Micrometer + OpenTelemetry

**Storage**: PostgreSQL 16 (cards, holds, limits, operations/outbox, processor events,
transactions, audit, staff access log); object storage for compliance exports

**Testing**: JUnit 5, Kotest assertions, Testcontainers (PostgreSQL), WireMock (processor REST +
webhook signing fixtures), ArchUnit (no `Double`/`Float` in money packages, no PAN-bearing types),
contract tests from `contracts/*.yaml` (OpenAPI validation)

**Target Platform**: Linux containers on the bank's Kubernetes platform

**Project Type**: Backend web service consumed by the existing mobile/web app (cardholder API)
and the existing internal operations console (staff API)

**Performance Goals**: Reads p95 < 300 ms; state-change requests acknowledged p95 < 500 ms;
processor confirmation reflected within 10 s for 99% of freezes (SC-003); webhook intake
sustained 200 events/s with p99 processing < 2 s

**Constraints**: No PAN/CVV in our systems (PCI scope minimisation); every state change audited
atomically; integer money; fail-safe freeze (retry, escalate after 5 min); idempotent commands
and webhook handling; audit/staff-access tables append-only at database level

**Scale/Scope**: ~1M cardholders, up to ~3M cards, ~5M processor events/day, 10-year retention of
audit and transaction data; ~25 API operations across two surfaces

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| # | Principle | How the design complies | Pre-research | Post-design |
|---|-----------|-------------------------|--------------|-------------|
| I | Every state change audited | Command handler writes card change + `audit_record` + outbox row in one transaction; rejected/denied requests audited in their own transaction; processor confirmations, webhooks, reconciliation and reveals audited; `audit_record` is INSERT-only (grants + trigger) with per-card hash chain (data-model §Audit) | ✅ | ✅ |
| II | Least privilege & role separation | Separate cardholder and staff APIs and identity providers; single `AccessPolicy` implementing FR-036 deny-by-default; staff actions require `reason`; staff reads written to `staff_access_record`; permission matrix in contracts and table-driven tests | ✅ | ✅ |
| III | Sensitive card data boundaries | Only processor token, last 4, expiry stored; reveal through processor SDK with short-lived session (contracts/processor-integration.md); log scrubbing + PAN detector test (quickstart §6); no staff reveal endpoint exists | ✅ | ✅ |
| IV | Exact money arithmetic | `Money(amountMinor: Long, currency: CurrencyCode)`; DB `BIGINT` + `CHAR(3)`; API amounts as decimal **strings** validated against ISO 4217 exponent, never rounded; ArchUnit rule bans `Double`/`Float` in domain | ✅ | ✅ |
| V | Explicit lifecycle state machine | States/transitions per FR-007 in data-model §State machine; holds model; `Idempotency-Key` on all commands; optimistic locking (`version` + `If-Match`) for limits; one in-flight non-freeze operation per card (partial unique index) | ✅ | ✅ |
| VI | Processor is source of truth | Change shown as pending until processor confirms; each processor call has success/reject/timeout/unknown handling; webhook verification, dedupe, ordering; hourly reconciliation; freeze retries + escalation after 5 min | ✅ | ✅ |
| VII | Specs unambiguous & testable | Spec has 0 open clarifications; every FR maps to a contract operation or job and a quickstart scenario | ✅ | ✅ |
| — | Regulatory & security constraints | TLS everywhere, encryption at rest (managed PostgreSQL + object storage), 10-year retention via partitioning, security events (bad webhook signature, repeated denials) exported as metrics/alerts | ✅ | ✅ |

**Result**: PASS — no violations; Complexity Tracking left empty.

## Project Structure

### Documentation (this feature)

```text
specs/001-virtual-card-lifecycle/
├── plan.md              # This file (/speckit-plan command output)
├── research.md          # Phase 0 output (/speckit-plan command)
├── data-model.md        # Phase 1 output (/speckit-plan command)
├── quickstart.md        # Phase 1 output (/speckit-plan command)
├── contracts/           # Phase 1 output (/speckit-plan command)
│   ├── cardholder-api.yaml
│   ├── staff-api.yaml
│   ├── processor-integration.md
│   └── domain-events.md
└── tasks.md             # Phase 2 output (/speckit-tasks command - NOT created by /speckit-plan)
```

### Source Code (repository root)

```text
card-service/
├── build.gradle.kts
├── src/main/kotlin/com/bank/cards/
│   ├── domain/            # Card, FreezeHold, SpendingLimit, Money, CardStateMachine, errors
│   ├── application/       # command handlers (create, hold, limits, close, reveal), queries
│   ├── access/            # AccessPolicy (FR-036), actor/role resolution, step-up checks
│   ├── audit/             # AuditWriter, StaffAccessWriter, hash chain, export
│   ├── processor/         # ProcessorClient, OutboxWorker, WebhookVerifier, EventApplier,
│   │                      # Reconciler, EscalationService
│   ├── transactions/      # transaction projection from processor events
│   ├── api/cardholder/    # cardholder REST controllers (contracts/cardholder-api.yaml)
│   ├── api/staff/         # staff REST controllers (contracts/staff-api.yaml)
│   ├── api/webhooks/      # processor webhook endpoint
│   └── config/            # security, logging scrubber, scheduling
├── src/main/resources/db/migration/   # Flyway migrations
└── src/test/kotlin/com/bank/cards/
    ├── unit/              # state machine, money, policy matrix, verifier
    ├── integration/       # Testcontainers + WireMock end-to-end flows
    ├── contract/          # OpenAPI conformance
    └── architecture/      # ArchUnit rules (no float money, no PAN fields)
```

**Structure Decision**: Single backend service (`card-service/`) with package-by-capability.
Client UIs (mobile/web app, operations console) live in existing repositories and consume the
contracts in `contracts/`; their required behaviours (e.g. hide revealed details after 60 s) are
listed in `contracts/cardholder-api.yaml` descriptions.

## Complexity Tracking

> **Fill ONLY if Constitution Check has violations that must be justified**

No violations.
