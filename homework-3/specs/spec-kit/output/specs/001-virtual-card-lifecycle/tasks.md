---

description: "Task list for Virtual Card Lifecycle implementation"
---

# Tasks: Virtual Card Lifecycle

**Input**: Design documents from `/specs/001-virtual-card-lifecycle/`

**Prerequisites**: plan.md, spec.md, research.md, data-model.md, contracts/, quickstart.md

**Tests**: Included. The constitution (Development Workflow & Quality Gates) makes tests mandatory
for state transitions, permission checks, audit emission, money arithmetic, and processor failure
handling, written before or alongside the code they cover.

**Organization**: Tasks are grouped by user story (US1–US9 from spec.md) so each story can be
implemented and tested independently once the Foundational phase is complete.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependencies on incomplete tasks)
- **[Story]**: Which user story this task belongs to (US1…US9)
- Field constraints are cited as `data-model.md Entity.field`; that document is canonical.

## Path Conventions

Single backend service per plan.md:

- Main code: `card-service/src/main/kotlin/com/bank/cards/`
- Migrations: `card-service/src/main/resources/db/migration/`
- Tests: `card-service/src/test/kotlin/com/bank/cards/` (`unit/`, `integration/`, `contract/`, `architecture/`)

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: Project initialization and basic structure

- [ ] T001 Create Gradle Kotlin project with Kotlin 2.0 / JVM 21, Spring Boot 3.3 (web, security oauth2-resource-server, validation, actuator), Spring Data JDBC, Flyway, PostgreSQL driver, Jackson Kotlin, Resilience4j, Micrometer/OpenTelemetry in card-service/build.gradle.kts and card-service/settings.gradle.kts
- [ ] T002 Create package skeleton per plan.md (domain, application, access, audit, processor, transactions, api/cardholder, api/staff, api/webhooks, config) with `CardServiceApplication.kt` in card-service/src/main/kotlin/com/bank/cards/CardServiceApplication.kt
- [ ] T003 [P] Add docker compose with PostgreSQL 16 and WireMock `processor-stub` (mappings dir mounted) in card-service/docker-compose.yml and card-service/wiremock/mappings/.gitkeep
- [ ] T004 [P] Configure ktlint and detekt in card-service/build.gradle.kts and card-service/config/detekt.yml
- [ ] T005 [P] Define Gradle source sets/tasks `test`, `integrationTest`, `contractTest`, `panLeakScan` (test dependencies JUnit 5, Kotest assertions, Testcontainers, WireMock, ArchUnit, openapi4j/swagger-request-validator) in card-service/build.gradle.kts
- [ ] T006 [P] Create typed configuration `CardsProperties` (reference-time-zone, max-non-closed-cards-per-account=5, product maximums per limit type and currency, freeze escalation 5 min, retry backoff 1 s→30 s, processor base URL/timeout 3 s, webhook secrets ×2, retention years=10) in card-service/src/main/kotlin/com/bank/cards/config/CardsProperties.kt and card-service/src/main/resources/application.yml (plus application-local.yml)

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: Core infrastructure that MUST be complete before ANY user story can be implemented

**⚠️ CRITICAL**: No user story work can begin until this phase is complete

### Schema

- [ ] T007 Create migration for card and per-account lock table with columns, enums, nullability, uniqueness and indexes from data-model.md Card.id, Card.account_id, Card.cardholder_id, Card.processor_card_token, Card.last4, Card.expiry_month, Card.expiry_year, Card.nickname, Card.currency, Card.status, Card.processor_state_at, Card.divergence_flag, Card.version, Card.created_at, Card.closed_at in card-service/src/main/resources/db/migration/V1__card.sql
- [ ] T008 Create migration for the outbox/pending-operation table including the partial unique index for one in-flight non-freeze operation per card, per data-model.md CardOperation.id, CardOperation.card_id, CardOperation.type, CardOperation.payload, CardOperation.status, CardOperation.attempts, CardOperation.next_attempt_at, CardOperation.last_error_code, CardOperation.requested_by_actor_id, CardOperation.correlation_id, CardOperation.created_at, CardOperation.completed_at in card-service/src/main/resources/db/migration/V2__card_operation.sql
- [ ] T009 [P] Create migration for idempotency records per data-model.md IdempotencyRecord.actor_id, IdempotencyRecord.idempotency_key, IdempotencyRecord.request_hash, IdempotencyRecord.response_status, IdempotencyRecord.response_body, IdempotencyRecord.created_at in card-service/src/main/resources/db/migration/V3__idempotency_record.sql
- [ ] T010 [P] Create migration for processor events (PK on event id for dedupe) per data-model.md ProcessorEvent.event_id, ProcessorEvent.type, ProcessorEvent.card_token, ProcessorEvent.occurred_at, ProcessorEvent.payload, ProcessorEvent.received_at, ProcessorEvent.applied_at, ProcessorEvent.apply_result in card-service/src/main/resources/db/migration/V4__processor_event.sql
- [ ] T011 Create migration for append-only audit and staff access tables: monthly range partitions, INSERT/SELECT-only grants for the app role, trigger rejecting UPDATE/DELETE, per data-model.md AuditRecord.id, AuditRecord.card_id, AuditRecord.account_id, AuditRecord.sequence, AuditRecord.actor_type, AuditRecord.actor_id, AuditRecord.actor_role, AuditRecord.on_behalf_of_cardholder_id, AuditRecord.action, AuditRecord.previous_value, AuditRecord.new_value, AuditRecord.reason, AuditRecord.outcome, AuditRecord.correlation_id, AuditRecord.occurred_at, AuditRecord.prev_hash, AuditRecord.hash and StaffAccessRecord.id, StaffAccessRecord.staff_id, StaffAccessRecord.staff_role, StaffAccessRecord.action, StaffAccessRecord.card_id, StaffAccessRecord.query, StaffAccessRecord.occurred_at, StaffAccessRecord.correlation_id in card-service/src/main/resources/db/migration/V5__audit.sql

### Domain core

- [ ] T012 [P] Write unit tests for Money/CurrencyCode: parsing decimal strings, rejection when scale exceeds ISO 4217 exponent (EUR "10.005", JPY "1.5"), zero/negative rejection, no rounding, comparison across currencies forbidden, in card-service/src/test/kotlin/com/bank/cards/unit/domain/MoneyTest.kt
- [ ] T013 [P] Implement `Money(amountMinor: Long, currency)` and `CurrencyCode` with ISO 4217 exponent table (research.md R8) in card-service/src/main/kotlin/com/bank/cards/domain/Money.kt
- [ ] T014 [P] Write unit tests covering every allowed and forbidden transition of FR-007/FR-008 (including terminal CLOSED and ISSUANCE_FAILED, hold-count-driven ACTIVE↔FROZEN, EXPIRED→CLOSED) in card-service/src/test/kotlin/com/bank/cards/unit/domain/CardStateMachineTest.kt
- [ ] T015 [P] Implement `CardStatus`, `PendingOperation` display enum, and `CardStateMachine` with command preconditions (data-model.md Card.status, "State machine" section) returning typed `InvalidTransition` errors in card-service/src/main/kotlin/com/bank/cards/domain/CardStateMachine.kt
- [ ] T016 Implement `Card` aggregate and `CardRepository` (Spring Data JDBC, optimistic locking via data-model.md Card.version; immutability of Card.account_id and Card.cardholder_id) in card-service/src/main/kotlin/com/bank/cards/domain/Card.kt and card-service/src/main/kotlin/com/bank/cards/domain/CardRepository.kt
- [ ] T017 [P] Implement domain error catalogue matching contracts/cardholder-api.yaml `Error.code` enum and a `@ControllerAdvice` mapping to HTTP statuses with `correlationId` in card-service/src/main/kotlin/com/bank/cards/api/ErrorHandling.kt
- [ ] T018 [P] Implement injectable `Clock` bean and test `MutableClock` for time-based behaviour (escalation, expiry, limits) in card-service/src/main/kotlin/com/bank/cards/config/ClockConfig.kt

### Identity, access, idempotency

- [ ] T019 Configure two OAuth2 resource-server chains (customer issuer for `/v1/cardholder/**`, workforce issuer for `/v1/staff/**`, webhooks path excluded and handled by signature) and `Actor` resolution (cardholder id, staff id + single role) in card-service/src/main/kotlin/com/bank/cards/config/SecurityConfig.kt and card-service/src/main/kotlin/com/bank/cards/access/Actor.kt
- [ ] T020 [P] Implement `StepUpVerifier` (acr ≥ configured strong level and auth_time ≤ 5 min, else `STEP_UP_REQUIRED`) in card-service/src/main/kotlin/com/bank/cards/access/StepUpVerifier.kt
- [ ] T021 [P] Write table-driven test asserting the complete FR-036 matrix (every role × every action, deny by default, cardholder ownership) in card-service/src/test/kotlin/com/bank/cards/unit/access/AccessPolicyMatrixTest.kt
- [ ] T022 Implement `AccessPolicy.check(actor, action, card?)` implementing the FR-036 matrix and FR-037 ownership (via `AccountDirectory`), evaluated at execution time, in card-service/src/main/kotlin/com/bank/cards/access/AccessPolicy.kt
- [ ] T023 [P] Implement `AccountDirectory` port and HTTP adapter (account owner(s), status open/blocked/closed, currency) plus `CustomerDirectory` (cardholder name lookup) with local stub in card-service/src/main/kotlin/com/bank/cards/access/AccountDirectory.kt and card-service/src/main/kotlin/com/bank/cards/access/CustomerDirectory.kt
- [ ] T024 Implement `Idempotency-Key` handling (required header, request hash, replay stored response, 422 `IDEMPOTENCY_KEY_REUSED`, 24 h expiry) per data-model.md IdempotencyRecord.request_hash and IdempotencyRecord.created_at in card-service/src/main/kotlin/com/bank/cards/api/IdempotencyInterceptor.kt

### Audit

- [ ] T025 [P] Write unit tests for audit hash chain (per-card sequence, prev_hash linkage, tamper detection) in card-service/src/test/kotlin/com/bank/cards/unit/audit/AuditHashChainTest.kt
- [ ] T026 Implement `AuditWriter` (same-transaction write; separate transaction for REJECTED/DENIED outcomes; per-card sequence and SHA-256 chain per data-model.md AuditRecord.sequence, AuditRecord.prev_hash, AuditRecord.hash; non-sensitive values only in AuditRecord.previous_value and AuditRecord.new_value; reason length per AuditRecord.reason) in card-service/src/main/kotlin/com/bank/cards/audit/AuditWriter.kt
- [ ] T027 [P] Implement `StaffAccessWriter` (fail-closed: if the write fails, the staff read fails; sanitised StaffAccessRecord.query) in card-service/src/main/kotlin/com/bank/cards/audit/StaffAccessWriter.kt
- [ ] T028 Implement `CommandExecutor` template used by all commands: access check → state machine → change + audit(REQUESTED) + outbox row in one DB transaction; denial/rejection audited; in card-service/src/main/kotlin/com/bank/cards/application/CommandExecutor.kt

### Processor boundary

- [ ] T029 [P] Implement `ProcessorClient` interface and REST adapter skeleton (TLS, 3 s timeout, `Idempotency-Key` = CardOperation.id, allow-listed DTOs, no raw body logging) with `getCard` implemented, per contracts/processor-integration.md, in card-service/src/main/kotlin/com/bank/cards/processor/ProcessorClient.kt and card-service/src/main/kotlin/com/bank/cards/processor/RestProcessorClient.kt
- [ ] T030 [P] Write unit tests for outcome classification (2xx/409 replay → CONFIRMED, 4xx → FAILED, timeout/5xx → UNKNOWN then `getCard` resolution, backoff schedule) in card-service/src/test/kotlin/com/bank/cards/unit/processor/OutcomeClassifierTest.kt
- [ ] T031 Implement `OutboxWorker` (poll due CardOperation rows with `SKIP LOCKED`, dispatch to per-type `OperationHandler`, classify outcome, apply result + audit PROCESSOR_CONFIRMED/FAILED/UNKNOWN in second transaction, exponential backoff with jitter per data-model.md CardOperation.attempts and CardOperation.next_attempt_at) in card-service/src/main/kotlin/com/bank/cards/processor/OutboxWorker.kt
- [ ] T032 [P] Write unit tests for webhook signature verification (valid, wrong secret, rotated second secret, skew > 300 s, tampered body) in card-service/src/test/kotlin/com/bank/cards/unit/processor/WebhookVerifierTest.kt
- [ ] T033 [P] Implement `WebhookVerifier` (HMAC-SHA256 over `timestamp.rawBody`, two secrets, 300 s skew) in card-service/src/main/kotlin/com/bank/cards/processor/WebhookVerifier.kt
- [ ] T034 Implement webhook endpoint `POST /v1/processor/events`: verify → reject PAN-like fields → insert processor event with dedupe on ProcessorEvent.event_id → 200 after commit → ordered async dispatch per ProcessorEvent.card_token to registered `ProcessorEventHandler`s, recording ProcessorEvent.apply_result; invalid signature → 401 + `security.webhook_signature_invalid` in card-service/src/main/kotlin/com/bank/cards/api/webhooks/ProcessorWebhookController.kt and card-service/src/main/kotlin/com/bank/cards/processor/ProcessorEventDispatcher.kt
- [ ] T035 [P] Implement `DomainEventPublisher` (writes envelope from contracts/domain-events.md to outbox; relay publishes to topic `cards.v1`) in card-service/src/main/kotlin/com/bank/cards/application/DomainEventPublisher.kt

### Logging, architecture guards, test harness

- [ ] T036 [P] Implement structured JSON logging with field allow-list and Luhn-based PAN scrubber (13–19 digits) in card-service/src/main/kotlin/com/bank/cards/config/PanScrubbingLayout.kt and card-service/src/main/resources/logback-spring.xml
- [ ] T037 [P] Write ArchUnit rules: no `Double`/`Float`/`BigDecimal` fields in domain (BigDecimal allowed only in api boundary parsers), no field named like pan/cardNumber/cvv anywhere, controllers only call application layer, in card-service/src/test/kotlin/com/bank/cards/architecture/ArchitectureRulesTest.kt
- [ ] T038 [P] Create integration test base: Testcontainers PostgreSQL, WireMock processor, fake OIDC issuer minting tokens for alice/bob/sam/fiona/carol with optional step-up, webhook signing helper, `MutableClock`, in card-service/src/test/kotlin/com/bank/cards/integration/IntegrationTestBase.kt
- [ ] T039 [P] Create local dev scripts `token.sh <user> [--step-up]` and `send-webhook.sh <fixture>` plus fake issuer for the `local` profile in card-service/scripts/token.sh, card-service/scripts/send-webhook.sh, card-service/src/main/kotlin/com/bank/cards/config/LocalFakeIssuer.kt
- [ ] T040 Integration test proving audit tables reject UPDATE/DELETE for the app DB role and that a command whose audit insert fails leaves no card change, in card-service/src/test/kotlin/com/bank/cards/integration/AuditImmutabilityIT.kt

**Checkpoint**: Foundation ready — user story implementation can now begin in parallel

---

## Phase 3: User Story 1 - Create a virtual card (Priority: P1) 🎯 MVP

**Goal**: Cardholder requests a virtual card on an owned, open account; it becomes ACTIVE when the processor confirms issuance.

**Independent Test**: As `alice`, create a card on ACC-1 and see it ACTIVE with last4/expiry and a CARD_CREATE audit trail; replay with same Idempotency-Key returns the same card; 6th card → 409 CARD_LIMIT_REACHED; stub rejection → ISSUANCE_FAILED (quickstart scenario 1).

### Tests for User Story 1

- [ ] T041 [P] [US1] Contract test for `createCard`, `listCards`, `getCard` against contracts/cardholder-api.yaml in card-service/src/test/kotlin/com/bank/cards/contract/CardholderCardsContractTest.kt
- [ ] T042 [P] [US1] Integration test for create happy path, idempotent replay, max-5 limit, account not owned/not open (audited rejection), issuance rejected, issuance UNKNOWN then resolved via getCard, in card-service/src/test/kotlin/com/bank/cards/integration/CreateCardIT.kt
- [ ] T043 [P] [US1] Unit test nickname validation (≤30 chars, reject ≥13 consecutive digits) in card-service/src/test/kotlin/com/bank/cards/unit/application/NicknameValidatorTest.kt

### Implementation for User Story 1

- [ ] T044 [P] [US1] Implement `NicknameValidator` per data-model.md Card.nickname (error `NICKNAME_LOOKS_LIKE_CARD_NUMBER`) in card-service/src/main/kotlin/com/bank/cards/application/NicknameValidator.kt
- [ ] T045 [US1] Implement `CreateCardHandler`: ownership + account open check, lock account row and count non-closed cards against `CardsProperties.maxNonClosedCardsPerAccount`, set data-model.md Card.currency from account, create Card.status=PENDING_ISSUANCE, enqueue ISSUE operation, audit CARD_CREATE, in card-service/src/main/kotlin/com/bank/cards/application/CreateCardHandler.kt
- [ ] T046 [US1] Implement `createCard` in `RestProcessorClient` and `IssueOperationHandler` applying confirmation (data-model.md Card.processor_card_token, Card.last4, Card.expiry_month, Card.expiry_year; status ACTIVE) or rejection (ISSUANCE_FAILED), publishing `card.issued` / `card.issuance_failed`, in card-service/src/main/kotlin/com/bank/cards/processor/IssueOperationHandler.kt
- [ ] T047 [US1] Implement `CardView` mapper (status + pendingOperation, holds origins, limits placeholder, ETag from Card.version) and cardholder queries (list with optional accountId, get with 404 for non-owned) in card-service/src/main/kotlin/com/bank/cards/application/CardQueries.kt and card-service/src/main/kotlin/com/bank/cards/api/cardholder/CardView.kt
- [ ] T048 [US1] Implement `GET /cards`, `POST /cards`, `GET /cards/{cardId}` per contracts/cardholder-api.yaml in card-service/src/main/kotlin/com/bank/cards/api/cardholder/CardsController.kt
- [ ] T049 [P] [US1] Add WireMock mappings `create-card-ok`, `create-card-reject`, `create-card-timeout` in card-service/wiremock/mappings/create-card.json

**Checkpoint**: User Story 1 fully functional and testable independently (MVP)

---

## Phase 4: User Story 2 - See full card details securely (Priority: P1)

**Goal**: Cardholder obtains a short-lived processor display token after step-up; full details are rendered only by the processor SDK.

**Independent Test**: Without step-up → 401 STEP_UP_REQUIRED (audited); with step-up on ACTIVE card → 201 with displayToken only; on FROZEN card → 409 CARD_NOT_ACTIVE; staff have no reveal operation (quickstart scenario 2).

### Tests for User Story 2

- [ ] T050 [P] [US2] Contract test for `createRevealSession` in card-service/src/test/kotlin/com/bank/cards/contract/RevealSessionContractTest.kt
- [ ] T051 [P] [US2] Integration test: step-up missing/expired, non-ACTIVE states, in-flight close, other cardholder's card, audit record contains no card data, response contains only token/expiry, in card-service/src/test/kotlin/com/bank/cards/integration/RevealSessionIT.kt

### Implementation for User Story 2

- [ ] T052 [P] [US2] Implement `createDisplaySession(cardToken, ttl ≤ 60 s)` in card-service/src/main/kotlin/com/bank/cards/processor/RestProcessorClient.kt
- [ ] T053 [US2] Implement `RevealSessionHandler` (policy check, StepUpVerifier, status ACTIVE and no in-flight CLOSE, call processor synchronously, audit CARD_DETAILS_REVEAL with outcome CONFIRMED/DENIED/REJECTED/FAILED) in card-service/src/main/kotlin/com/bank/cards/application/RevealSessionHandler.kt
- [ ] T054 [US2] Implement `POST /cards/{cardId}/reveal-sessions` in card-service/src/main/kotlin/com/bank/cards/api/cardholder/RevealSessionController.kt
- [ ] T055 [P] [US2] Add WireMock mapping for display session in card-service/wiremock/mappings/display-session.json

**Checkpoint**: US1 + US2 give a usable card

---

## Phase 5: User Story 3 - Freeze and unfreeze a card (Priority: P1)

**Goal**: Cardholder places/lifts the CARDHOLDER hold; card is FROZEN while any hold exists; freezes are fail-safe and escalate after 5 min.

**Independent Test**: Freeze → FROZEN after confirmation; unfreeze → ACTIVE; with BANK hold present unfreeze leaves FROZEN; processor timeout shows FREEZE_IN_PROGRESS and escalates to FRAUD_OPS after 5 min (test clock) (quickstart scenario 3).

### Tests for User Story 3

- [ ] T056 [P] [US3] Unit tests for `HoldService` (first hold → FREEZE op, second origin → no processor call, last lift → UNFREEZE op, duplicate same-origin hold is audited no-op, lift blocked when account not open) in card-service/src/test/kotlin/com/bank/cards/unit/application/HoldServiceTest.kt
- [ ] T057 [P] [US3] Contract test for `freezeCard` / `unfreezeCard` in card-service/src/test/kotlin/com/bank/cards/contract/FreezeContractTest.kt
- [ ] T058 [P] [US3] Integration test: freeze/unfreeze happy path, freeze accepted while another operation is in flight, processor timeout → FREEZE_IN_PROGRESS never reported FROZEN, escalation after 5 min, `card.status` webhook confirming freeze, in card-service/src/test/kotlin/com/bank/cards/integration/FreezeIT.kt

### Implementation for User Story 3

- [ ] T059 [US3] Create migrations for freeze holds and ops escalations per data-model.md FreezeHold.id, FreezeHold.card_id, FreezeHold.origin, FreezeHold.placed_by_actor_id, FreezeHold.placed_by_role, FreezeHold.on_behalf_of_cardholder_id, FreezeHold.reason, FreezeHold.placed_at, FreezeHold.lifted_at, FreezeHold.lifted_by_actor_id, FreezeHold.lift_reason, FreezeHold.confirmation (partial unique active hold per origin) and OpsEscalation.id, OpsEscalation.card_id, OpsEscalation.operation_id, OpsEscalation.queue, OpsEscalation.reason_code, OpsEscalation.created_at, OpsEscalation.resolved_at, OpsEscalation.resolved_by in card-service/src/main/resources/db/migration/V6__freeze_hold_escalation.sql
- [ ] T060 [P] [US3] Implement `FreezeHold` entity and repository in card-service/src/main/kotlin/com/bank/cards/domain/FreezeHold.kt
- [ ] T061 [US3] Implement `HoldService` (place/lift by origin with lift-permission rules from data-model.md FreezeHold.origin, derive Card.status, enqueue FREEZE/UNFREEZE only on first/last hold, freezes bypass the in-flight index, staff reason required per FreezeHold.reason) in card-service/src/main/kotlin/com/bank/cards/application/HoldService.kt
- [ ] T062 [US3] Implement `freezeCard`/`unfreezeCard` in `RestProcessorClient` and `FreezeOperationHandler` (confirm → FreezeHold.confirmation=CONFIRMED and status, FAILED → revert pending hold, publish `card.frozen`/`card.unfrozen`/`card.bank_hold_lifted_still_frozen`) in card-service/src/main/kotlin/com/bank/cards/processor/FreezeOperationHandler.kt
- [ ] T063 [US3] Implement `EscalationService` (scheduled check: FREEZE operations UNKNOWN/IN_PROGRESS > 5 min → OpsEscalation queue FRAUD_OPS reason FREEZE_UNCONFIRMED, audit ESCALATED, publish `ops.escalation_created`; retries continue) in card-service/src/main/kotlin/com/bank/cards/processor/EscalationService.kt
- [ ] T064 [US3] Implement `CardStatusEventHandler` for `card.status` webhooks confirming pending operations, with ordering by data-model.md Card.processor_state_at (stale → IGNORED_STALE) in card-service/src/main/kotlin/com/bank/cards/processor/CardStatusEventHandler.kt
- [ ] T065 [US3] Implement `POST` / `DELETE /cards/{cardId}/freeze` (bank-held card returns 202 with status FROZEN and holds [BANK]) in card-service/src/main/kotlin/com/bank/cards/api/cardholder/FreezeController.kt
- [ ] T066 [US3] Extend `CardView` to expose active hold origins only (never reasons) and FREEZE_IN_PROGRESS/UNFREEZE_IN_PROGRESS in card-service/src/main/kotlin/com/bank/cards/api/cardholder/CardView.kt
- [ ] T067 [P] [US3] Add WireMock mappings `freeze-ok`, `freeze-timeout`, `unfreeze-ok`, `get-card-frozen` in card-service/wiremock/mappings/freeze.json

**Checkpoint**: All P1 cardholder controls work

---

## Phase 6: User Story 4 - Fraud analyst freezes and unfreezes a card (Priority: P1)

**Goal**: Staff look up cards (masked) and fraud analysts place/lift BANK holds with a reason; staff reads are logged.

**Independent Test**: `fiona` searches, places bank hold → FROZEN; `alice` unfreeze leaves FROZEN; `fiona` lifts → ACTIVE; `sam` bank-hold → 403 DENIED audited; every lookup appears in staff access records (quickstart scenario 4).

### Tests for User Story 4

- [ ] T068 [P] [US4] Contract test for `searchCards`, `getCard`, `placeBankHold`, `liftBankHold`, `listEscalations` against contracts/staff-api.yaml in card-service/src/test/kotlin/com/bank/cards/contract/StaffCardsContractTest.kt
- [ ] T069 [P] [US4] Integration test: search criteria validation (last4 requires cardholder), masked output, bank hold place/lift with reason, cardholder cannot lift bank hold, support/compliance denied, staff access logged and fail-closed, cardholder notified (`card.frozen` with initiatedBy STAFF), in card-service/src/test/kotlin/com/bank/cards/integration/BankHoldIT.kt

### Implementation for User Story 4

- [ ] T070 [P] [US4] Implement `StaffCardQueries` (search by cardholderId, cardholderName via CustomerDirectory, cardId, accountId, last4+cardholder; StaffCard projection with hold reasons, divergence flag from data-model.md Card.divergence_flag) writing StaffAccessRecord CARD_LOOKUP/CARD_VIEW in card-service/src/main/kotlin/com/bank/cards/application/StaffCardQueries.kt
- [ ] T071 [US4] Implement bank-hold commands on `HoldService` (origin BANK, FRAUD_ANALYST only, reason 10–500 chars per data-model.md FreezeHold.reason, any card) in card-service/src/main/kotlin/com/bank/cards/application/HoldService.kt
- [ ] T072 [US4] Implement `GET /staff/cards`, `GET /staff/cards/{cardId}`, `POST`/`DELETE /staff/cards/{cardId}/bank-hold` in card-service/src/main/kotlin/com/bank/cards/api/staff/StaffCardsController.kt
- [ ] T073 [US4] Implement `GET /staff/escalations` (FRAUD_ANALYST, COMPLIANCE_OFFICER) with StaffAccessRecord write in card-service/src/main/kotlin/com/bank/cards/api/staff/EscalationsController.kt
- [ ] T074 [US4] Map staff-initiated hold changes to cardholder notifications (FR-017, no reason disclosed) in card-service/src/main/kotlin/com/bank/cards/application/CardholderNotifications.kt

**Checkpoint**: All P1 stories complete

---

## Phase 7: User Story 5 - Set and change spending limits (Priority: P2)

**Goal**: Cardholder sets/changes/removes per-transaction, daily, monthly limits with exact amounts; processor enforces them in the bank reference time zone.

**Independent Test**: PUT limits with If-Match → confirmed; invalid scale/zero/over-max → 400; inconsistent ordering → 400 LIMITS_INCONSISTENT; stale ETag → 412; staff have no limit operation (quickstart scenario 5).

### Tests for User Story 5

- [ ] T075 [P] [US5] Unit tests for `LimitValidator` (scale vs currency exponent, > 0, ≤ product max, PER_TRANSACTION ≤ DAILY ≤ MONTHLY among set limits, null removes) in card-service/src/test/kotlin/com/bank/cards/unit/application/LimitValidatorTest.kt
- [ ] T076 [P] [US5] Contract test for `setLimits` and `Limit` schema in card-service/src/test/kotlin/com/bank/cards/contract/LimitsContractTest.kt
- [ ] T077 [P] [US5] Integration test: set/change/remove, stale If-Match 412, operation in progress 409, raising blocked on non-open account, closed card rejected, limits at creation, audit has old/new set, in card-service/src/test/kotlin/com/bank/cards/integration/LimitsIT.kt

### Implementation for User Story 5

- [ ] T078 [US5] Create migration for spending limits per data-model.md SpendingLimit.card_id, SpendingLimit.type, SpendingLimit.amount_minor, SpendingLimit.currency, SpendingLimit.confirmed, SpendingLimit.set_by_actor_id, SpendingLimit.effective_from in card-service/src/main/resources/db/migration/V7__spending_limit.sql
- [ ] T079 [P] [US5] Implement `SpendingLimit` entity/repository in card-service/src/main/kotlin/com/bank/cards/domain/SpendingLimit.kt
- [ ] T080 [P] [US5] Implement `LimitValidator` using `Money` and `CardsProperties` product maximums (data-model.md SpendingLimit.amount_minor, SpendingLimit.currency) in card-service/src/main/kotlin/com/bank/cards/application/LimitValidator.kt
- [ ] T081 [US5] Implement `SetLimitsHandler` (cardholder only, version check against Card.version, ACTIVE/FROZEN, raise requires open account, SET_CONTROLS operation, audit LIMITS_SET with full old/new set) in card-service/src/main/kotlin/com/bank/cards/application/SetLimitsHandler.kt
- [ ] T082 [US5] Implement `setControls` in `RestProcessorClient` (minor units + currency + reference time zone) and `SetControlsOperationHandler` (confirm → SpendingLimit.confirmed/effective_from, publish `card.limits_changed`) in card-service/src/main/kotlin/com/bank/cards/processor/SetControlsOperationHandler.kt
- [ ] T083 [US5] Implement startup check that processor control time zone equals `cards.reference-time-zone` (fail fast) in card-service/src/main/kotlin/com/bank/cards/processor/ProcessorTimeZoneCheck.kt
- [ ] T084 [US5] Implement `PUT /cards/{cardId}/limits` and extend `CardView` limits (amount strings, isProductMaximum, confirmed, resetTimeZone) in card-service/src/main/kotlin/com/bank/cards/api/cardholder/LimitsController.kt and card-service/src/main/kotlin/com/bank/cards/api/cardholder/CardView.kt
- [ ] T085 [US5] Accept optional initial `limits` on create (validated by LimitValidator, sent with createCard) in card-service/src/main/kotlin/com/bank/cards/application/CreateCardHandler.kt

**Checkpoint**: Limits work independently of transactions view

---

## Phase 8: User Story 6 - View card transactions (Priority: P2)

**Goal**: Transactions projected from authorization/clearing webhooks, shown newest first with exact amounts, FX originals, and decline categories; fraud analysts and compliance can view too.

**Independent Test**: Send authorization then clearing fixtures → one row PENDING→SETTLED; duplicate/older events ignored; decline shows category; `bob` gets 404 on `alice`'s card; `sam` gets 403 on staff transactions (quickstart scenario 6).

### Tests for User Story 6

- [ ] T086 [P] [US6] Unit tests for `TransactionProjector` (auth→PENDING/DECLINED, clearing SALE/REVERSAL/REFUND, refund without prior auth, status precedence, stale ignored, decline reason mapping) in card-service/src/test/kotlin/com/bank/cards/unit/transactions/TransactionProjectorTest.kt
- [ ] T087 [P] [US6] Contract test for cardholder `listTransactions` and staff `listCardTransactions` in card-service/src/test/kotlin/com/bank/cards/contract/TransactionsContractTest.kt
- [ ] T088 [P] [US6] Integration test via signed webhooks: merge, dedupe, ordering, closed card still listed, date filter and cursor paging, ownership 404, staff permissions and access logging, in card-service/src/test/kotlin/com/bank/cards/integration/TransactionsIT.kt

### Implementation for User Story 6

- [ ] T089 [US6] Create migration for card transactions (unique authorization id, listing index) per data-model.md CardTransaction.id, CardTransaction.card_id, CardTransaction.processor_authorization_id, CardTransaction.status, CardTransaction.merchant_name, CardTransaction.amount_minor, CardTransaction.currency, CardTransaction.original_amount_minor, CardTransaction.original_currency, CardTransaction.decline_category, CardTransaction.authorized_at, CardTransaction.settled_at, CardTransaction.updated_at in card-service/src/main/resources/db/migration/V8__card_transaction.sql
- [ ] T090 [P] [US6] Implement `CardTransaction` entity/repository with cursor query by (authorized_at DESC, id) in card-service/src/main/kotlin/com/bank/cards/transactions/CardTransaction.kt
- [ ] T091 [US6] Implement `TransactionProjector` as `ProcessorEventHandler` for AUTHORIZATION and CLEARING (precedence per research.md R6, decline mapping per contracts/processor-integration.md, amounts stored exactly as received) in card-service/src/main/kotlin/com/bank/cards/transactions/TransactionProjector.kt
- [ ] T092 [US6] Implement `TransactionQueries` (date range, cursor, limit ≤ 100; amounts rendered from minor units without recalculation) in card-service/src/main/kotlin/com/bank/cards/transactions/TransactionQueries.kt
- [ ] T093 [US6] Implement cardholder `GET /cards/{cardId}/transactions` in card-service/src/main/kotlin/com/bank/cards/api/cardholder/TransactionsController.kt
- [ ] T094 [US6] Implement staff `GET /staff/cards/{cardId}/transactions` (FRAUD_ANALYST, COMPLIANCE_OFFICER; StaffAccessRecord TRANSACTIONS_VIEW) in card-service/src/main/kotlin/com/bank/cards/api/staff/StaffTransactionsController.kt
- [ ] T095 [P] [US6] Add signed webhook fixtures (auth approved, auth declined velocity, clearing sale, clearing refund, FX auth) in card-service/src/test/resources/webhooks/

---

## Phase 9: User Story 7 - Close a card permanently (Priority: P2)

**Goal**: Cardholder closes an ACTIVE/FROZEN (incl. bank-held)/EXPIRED card after step-up and explicit confirmation; CLOSED is terminal.

**Independent Test**: Close with step-up → CLOSED; subsequent freeze/limits/reveal → 409 INVALID_TRANSITION; refund after close shows REFUNDED; staff have no close operation (quickstart scenario 7).

### Tests for User Story 7

- [ ] T096 [P] [US7] Contract test for `closeCard` in card-service/src/test/kotlin/com/bank/cards/contract/CloseContractTest.kt
- [ ] T097 [P] [US7] Integration test: step-up required, confirmPermanent required, bank-held and expired cards closable, CLOSING blocks other non-freeze commands, freeze-vs-close race ends CLOSED with both audited, UNKNOWN close escalates to OPERATIONS after 5 min, refund after close, in card-service/src/test/kotlin/com/bank/cards/integration/CloseCardIT.kt

### Implementation for User Story 7

- [ ] T098 [US7] Implement `CloseCardHandler` (cardholder only, StepUpVerifier, confirmPermanent, CLOSE operation, audit CARD_CLOSE) in card-service/src/main/kotlin/com/bank/cards/application/CloseCardHandler.kt
- [ ] T099 [US7] Implement `closeCard` in `RestProcessorClient` and `CloseOperationHandler` (confirm → status CLOSED and data-model.md Card.closed_at, lift active holds as part of closure, publish `card.closed`; later freeze requests become audited no-ops) in card-service/src/main/kotlin/com/bank/cards/processor/CloseOperationHandler.kt
- [ ] T100 [US7] Extend `EscalationService` for CLOSE operations unconfirmed > 5 min (queue OPERATIONS, reason CLOSE_UNCONFIRMED) in card-service/src/main/kotlin/com/bank/cards/processor/EscalationService.kt
- [ ] T101 [US7] Implement `POST /cards/{cardId}/close` in card-service/src/main/kotlin/com/bank/cards/api/cardholder/CloseController.kt

---

## Phase 10: User Story 8 - Compliance reviews and exports a card's audit trail (Priority: P2)

**Goal**: Compliance officers filter the full audit trail and staff access log, verify hash chains, and export CSV/NDJSON; exports are audited.

**Independent Test**: After running other scenarios, `carol` lists audit records for a card in order with chainVerified=true, exports CSV, sees the export in the audit trail; other roles get 403 (quickstart scenario 8).

### Tests for User Story 8

- [ ] T102 [P] [US8] Contract test for `listAuditRecords`, `listStaffAccess`, `createAuditExport`, `getAuditExport` in card-service/src/test/kotlin/com/bank/cards/contract/AuditContractTest.kt
- [ ] T103 [P] [US8] Integration test: chronological order with all FR-039 fields, filters (card, cardholder, actor, action, date), chain verification detects tampering (via superuser), CSV formula-injection escaping, export contains exactly filtered rows and no PAN, export audited, non-compliance roles 403, in card-service/src/test/kotlin/com/bank/cards/integration/ComplianceAuditIT.kt

### Implementation for User Story 8

- [ ] T104 [US8] Create migration for audit exports per data-model.md AuditExport.id, AuditExport.requested_by, AuditExport.filters, AuditExport.format, AuditExport.status, AuditExport.object_key, AuditExport.row_count, AuditExport.created_at, AuditExport.expires_at in card-service/src/main/resources/db/migration/V9__audit_export.sql
- [ ] T105 [P] [US8] Implement `AuditQueries` (filters, cursor, chain verification per card) and `StaffAccessQueries` in card-service/src/main/kotlin/com/bank/cards/audit/AuditQueries.kt
- [ ] T106 [US8] Implement `AuditExportService` (async job, CSV RFC 4180 with formula-injection escaping and NDJSON, encrypted object storage, 24 h signed URL, audit AUDIT_EXPORT + StaffAccessRecord AUDIT_EXPORT) in card-service/src/main/kotlin/com/bank/cards/audit/AuditExportService.kt
- [ ] T107 [P] [US8] Implement `ObjectStorage` port with S3-compatible adapter and local filesystem stub in card-service/src/main/kotlin/com/bank/cards/audit/ObjectStorage.kt
- [ ] T108 [US8] Implement `GET /staff/audit-records`, `GET /staff/staff-access-records`, `POST /staff/audit-exports`, `GET /staff/audit-exports/{exportId}` (COMPLIANCE_OFFICER only; reads logged AUDIT_VIEW) in card-service/src/main/kotlin/com/bank/cards/api/staff/ComplianceController.kt

---

## Phase 11: User Story 9 - Support agent freezes a card on the customer's request (Priority: P3)

**Goal**: Support agents view a cardholder's cards and place a CARDHOLDER-origin hold on their behalf with a reason; they cannot unfreeze or see transactions.

**Independent Test**: `sam` searches by cardholder, support-freezes with reason → hold origin CARDHOLDER, audit onBehalfOf=alice; `alice` unfreezes in app; `sam` transactions/unfreeze → 403 (quickstart scenario 9).

### Tests for User Story 9

- [ ] T109 [P] [US9] Contract test for `supportFreeze` in card-service/src/test/kotlin/com/bank/cards/contract/SupportFreezeContractTest.kt
- [ ] T110 [P] [US9] Integration test: support freeze with reason, on-behalf-of recorded, cardholder can lift it, agent denied for bank hold/transactions/audit, missing or short reason → 400, in card-service/src/test/kotlin/com/bank/cards/integration/SupportFreezeIT.kt

### Implementation for User Story 9

- [ ] T111 [US9] Add support-freeze command to `HoldService` (origin CARDHOLDER, SUPPORT_AGENT only, sets data-model.md FreezeHold.on_behalf_of_cardholder_id from card owner, reason required) in card-service/src/main/kotlin/com/bank/cards/application/HoldService.kt
- [ ] T112 [US9] Implement `POST /staff/cards/{cardId}/support-freeze` in card-service/src/main/kotlin/com/bank/cards/api/staff/SupportController.kt

---

## Phase 12: Cross-Cutting Processor Consistency (reconciliation, processor-initiated changes, expiry, retention)

**Purpose**: FR-017 (processor-initiated), FR-044/FR-048 reconciliation, expiry, FR-049 retention, security events. Requires US3 (holds) and US5 (limits) for full comparison.

- [ ] T113 Create migration for reconciliation findings per data-model.md ReconciliationFinding.id, ReconciliationFinding.card_id, ReconciliationFinding.local_status, ReconciliationFinding.processor_status, ReconciliationFinding.local_controls, ReconciliationFinding.processor_controls, ReconciliationFinding.detected_at, ReconciliationFinding.resolved_at, ReconciliationFinding.resolution in card-service/src/main/resources/db/migration/V10__reconciliation_finding.sql
- [ ] T114 [P] Integration test: divergence detected, card shown with more restrictive state and divergence=true, OPERATIONS escalation, audit RECONCILIATION_DIVERGENCE; reconciliation triggered after UNKNOWN outcome, in card-service/src/test/kotlin/com/bank/cards/integration/ReconciliationIT.kt
- [ ] T115 Implement `Reconciler` (hourly scheduled + on-demand after UNKNOWN, pages non-terminal cards, compares status and controls via getCard, sets Card.divergence_flag, creates finding + escalation + audit) in card-service/src/main/kotlin/com/bank/cards/processor/Reconciler.kt
- [ ] T116 Extend `CardView`/`StaffCard` projection to show the more restrictive of local vs processor state while divergence is open in card-service/src/main/kotlin/com/bank/cards/application/CardQueries.kt
- [ ] T117 Handle unrequested `card.status` events in `CardStatusEventHandler` (apply, audit PROCESSOR_STATUS_CHANGED with actor PROCESSOR, publish `card.status_changed_by_processor`, notify cardholder) and add integration test in card-service/src/main/kotlin/com/bank/cards/processor/CardStatusEventHandler.kt and card-service/src/test/kotlin/com/bank/cards/integration/ProcessorInitiatedStatusIT.kt
- [ ] T118 [P] Implement daily `ExpiryJob` (ACTIVE/FROZEN past end of expiry month in reference time zone → EXPIRED, audit CARD_EXPIRED, publish `card.expired`) with test in card-service/src/main/kotlin/com/bank/cards/application/ExpiryJob.kt and card-service/src/test/kotlin/com/bank/cards/integration/ExpiryIT.kt
- [ ] T119 [P] Implement `RetentionJob` (drop partitions only when all referenced cards closed > retention years; idempotency records 24 h; processor events 13 months) in card-service/src/main/kotlin/com/bank/cards/audit/RetentionJob.kt
- [ ] T120 [P] Implement `RepeatedDenialDetector` (≥5 DENIED per actor in 10 min → `security.repeated_denials`) in card-service/src/main/kotlin/com/bank/cards/access/RepeatedDenialDetector.kt

---

## Phase 13: Polish & Cross-Cutting Concerns

- [ ] T121 [P] Implement `panLeakScan` Gradle task scanning integration-test logs, audit rows, exports and published events for Luhn-valid 13–19 digit sequences (fails build on any hit, SC-005) in card-service/buildSrc/src/main/kotlin/PanLeakScanTask.kt
- [ ] T122 [P] Add Micrometer metrics and alerts: freeze confirmation latency (SC-003), webhook processing latency, invalid signatures, open escalations, divergences, in card-service/src/main/kotlin/com/bank/cards/config/MetricsConfig.kt
- [ ] T123 [P] Add load smoke test for webhook intake at 200 events/s and read p95 < 300 ms in card-service/src/test/kotlin/com/bank/cards/integration/LoadSmokeIT.kt
- [ ] T124 [P] Write service README (run, config, roles, processor stub modes, links to specs) in card-service/README.md
- [ ] T125 Run quickstart.md scenarios 1–9 and security checks end-to-end against `bootRun` and record results in specs/001-virtual-card-lifecycle/quickstart-results.md
- [ ] T126 Constitution compliance review of the implementation (Principles I–VII checklist from plan.md Constitution Check) recorded in specs/001-virtual-card-lifecycle/checklists/constitution-review.md

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: no dependencies
- **Foundational (Phase 2)**: depends on Setup — BLOCKS all user stories
- **US1 (Phase 3)**: after Foundational — MVP
- **US2, US3**: after Foundational; operate on ACTIVE cards, so integration tests seed cards via US1's `CreateCardHandler` or direct fixtures — can proceed in parallel with US1 if fixtures are used
- **US4**: after US3 (reuses `HoldService`, FreezeHold migration V6)
- **US5**: after Foundational (extends US1's `CreateCardHandler` in T085 — do T085 after T045)
- **US6**: after Foundational (webhook dispatcher T034)
- **US7**: after Foundational; T099 lifts holds, so after US3 migration V6 (T059)
- **US8**: after Foundational; most useful after other stories produce audit data
- **US9**: after US3 and US4 (`HoldService`, staff controllers)
- **Phase 12**: after US3, US5 (holds and limits to reconcile)
- **Polish**: after all desired stories

### Story completion order (graph)

```text
Setup → Foundational ─┬─ US1 ── US5(T085)
                      ├─ US2
                      ├─ US3 ─┬─ US4 ── US9
                      │       └─ US7
                      ├─ US6
                      └─ US8
US3 + US5 → Phase 12 → Polish
```

### Within Each User Story

- Tests written first and failing before implementation
- Migration → entity → service/handler → processor handler → controller
- Shared files (`HoldService.kt`, `CardView.kt`, `RestProcessorClient.kt`, `EscalationService.kt`, `CreateCardHandler.kt`) are edited sequentially across stories, never in parallel

---

## Parallel Example: Foundational

```bash
# Independent files, can run together:
Task: "T012 MoneyTest.kt"           Task: "T014 CardStateMachineTest.kt"
Task: "T013 Money.kt"               Task: "T015 CardStateMachine.kt"
Task: "T021 AccessPolicyMatrixTest" Task: "T025 AuditHashChainTest"
Task: "T032 WebhookVerifierTest"    Task: "T033 WebhookVerifier.kt"
Task: "T036 PanScrubbingLayout"     Task: "T037 ArchitectureRulesTest"
```

## Parallel Example: User Story 1

```bash
Task: "T041 CardholderCardsContractTest.kt"
Task: "T042 CreateCardIT.kt"
Task: "T043 NicknameValidatorTest.kt"
Task: "T044 NicknameValidator.kt"
Task: "T049 wiremock create-card.json"
```

## Parallel Example: User Story 3

```bash
Task: "T056 HoldServiceTest.kt"
Task: "T057 FreezeContractTest.kt"
Task: "T058 FreezeIT.kt"
Task: "T067 wiremock freeze.json"
# then T059 migration → T060 entity → T061 HoldService → T062–T066
```

## Parallel Example: P2 stories by separate developers

```bash
Developer A: US5 (T075–T085)
Developer B: US6 (T086–T095)
Developer C: US8 (T102–T108)
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. Phase 1 Setup → Phase 2 Foundational
2. Phase 3 US1 → validate with quickstart scenario 1 → demo
3. Note: a card is only *usable* for online payments after US2, so the first customer-facing release is US1 + US2 + US3 (+ US4 for fraud control, required by the regulated-bank constraint)

### Incremental Delivery

1. Foundation → US1 (MVP demo)
2. + US2, US3, US4 → first production release (all P1)
3. + US5, US6, US7, US8 → P2 release
4. + US9, Phase 12 hardening, Polish

### Notes

- [P] tasks = different files, no dependencies on incomplete tasks
- Every state-changing task must go through `CommandExecutor` (T028) so audit atomicity is uniform
- Commit after each task or logical group; stop at any checkpoint to validate a story independently
