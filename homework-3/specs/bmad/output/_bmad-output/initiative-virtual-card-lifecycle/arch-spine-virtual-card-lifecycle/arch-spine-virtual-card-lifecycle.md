---
title: "Virtual Card Lifecycle — Architecture Spine"
template: arch-spine
label: "Architecture Spine"
version: 1.0.0
category: delivery
status: final
created: "2026-12-06"
updated: "2026-12-06"
sources:
  - BRIEF.md
  - _bmad-output/initiative-virtual-card-lifecycle/initiative-virtual-card-lifecycle.md
  - _bmad-output/initiative-virtual-card-lifecycle/requirement-ownership.md
  - _bmad-output/initiative-virtual-card-lifecycle/srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md
---

# Virtual Card Lifecycle — Architecture Spine

## Table of Contents

- [Context and inherited invariants](#context-and-inherited-invariants): initiative, SRS bounds, INV-1 – INV-8, Processor facts
- [Coupling radar](#coupling-radar): the rails several epics share
- [Design paradigm and boundaries](#design-paradigm-and-boundaries): modular monolith, modules, dependency direction, telemetry
- [Invariants and decisions](#invariants-and-decisions): AD-1 – AD-24
  - [Platform](#platform): AD-1 – AD-4
  - [Processor connection and commit model](#processor-connection-and-commit-model): AD-5 – AD-12 — target state, restrictive / permissive, leases, idempotency
  - [Webhook intake and drift](#webhook-intake-and-drift): AD-13 – AD-16
  - [Audit hash chain](#audit-hash-chain): AD-17 – AD-22
  - [Durability and access](#durability-and-access): AD-23 – AD-24
- [Consistency conventions](#consistency-conventions): naming, money, time, errors, locking, logging
- [Stack](#stack): Python / FastAPI / PostgreSQL / RabbitMQ / Kubernetes
- [Structural seed and operations](#structural-seed-and-operations): workloads, envelope, gates, scaffold, ERD
- [Contract index](#contract-index): cross-epic contracts and owners
- [Capability map](#capability-map): epic → module → ADs
- [Explicitly deferred decisions](#explicitly-deferred-decisions): what waits for `arch-epic`
- [Open questions](#open-questions): incl. SRS change requests

## Context and inherited invariants

Derived from [the initiative ticket](../initiative-virtual-card-lifecycle.md) and [SRS v0.1 (draft)](../srs-virtual-card-lifecycle/srs-virtual-card-lifecycle.md); requirement ownership per [requirement-ownership.md](../requirement-ownership.md). No parent `arch-enterprise`. Greenfield: no application code exists yet; the stack below is the team's, adopted as given.

**OKRs.** None defined (initiative open question, owner Product). Until OKRs exist, the SRS proposals under assumption A-27 are the binding numeric bounds: reads ≤ 300 ms p95 (QR-1), mutation p95 ≤ 2 s incl. Processor call (QR-2), bank-hold block confirmed ≤ 60 s p99 (QR-3), transaction readable ≤ 10 s p95 (QR-4), 99.9 % monthly availability (QR-5), zero committed audit events lost in a single-zone failure (QR-6), 200 webhooks/s (QR-7), retry 1 s → 5 min backoff for ≤ 24 h (QR-9).

**Invariants inherited (by handle):** every change audited (INV-1), atomic audit (INV-2), PAN boundary (INV-3), exact money (INV-4), restrictive first (INV-5), permissive on confirmation (INV-6), least privilege (INV-7), idempotent mutations (INV-8).

**Processor facts (from the team).** Third-party issuer with a REST API (create / freeze / unfreeze / close card, set controls) and signed webhooks (authorizations, clearings, card status). It holds PAN and CVV; it returns card token, last four and expiry. Full card details reach the cardholder only through its PCI-compliant iframe / SDK (DC-2).

## Coupling radar

Signals come from the ownership map's cross-epic handoffs and the SRS.

| Rail | Built by | Reused by | Why it couples |
| --- | --- | --- | --- |
| Processor client + command record + dispatcher | E01 (ISSUE) | E02, E05, E07, E09 | Every command shares one idempotency, lease, retry, STUCK and matching path (FR-12 – FR-15). |
| Processor target state | E01 | E02, E05, E07, E09 | One definition of "what the Processor should enforce" drives re-blocks, issuance follow-ups and reconciliation. |
| Webhook intake + inbox | E01 | E02, E04, E07, E09 | One verified, sanitized, deduplicated entry point for card status, results and transactions. |
| Commit model (restrictive / permissive) | E02 | E05, E07, E09 | Close, limits and drift repair follow the same commit classes and cancellation rule. |
| Audit writer + hash chain | E01 | every epic; E08 verifies | One global `seq`; any second writer breaks the chain. |
| Idempotency middleware | E01 | every mutating endpoint | FR-128 – FR-130 on both APIs, interleaved with the two-transaction commit flow. |
| Staff auth, roles, permission matrix | E02 | E03, E04, E08 | One role source (CR-7), one role-conflict rule (CR-8). |
| Per-card serialization | E01 | everyone who mutates a Card | Webhook apply, API commands, dispatcher and reconciliation race on the same Card. |

## Design paradigm and boundaries

**Paradigm.** One modular monolith (one codebase, one image) run as several Kubernetes workloads, with PostgreSQL as the only system of record and the queue of record. Modules talk in-process through application services; only the `processor` module speaks HTTP to the Processor, and only the `audit` module writes audit rows.

| Module | Owns | Notes |
| --- | --- | --- |
| `api.cardholder`, `api.staff` | HTTP surface, auth, idempotency middleware | Thin; call application services. |
| `api.webhooks` | Processor webhook endpoint | Verify → sanitize → persist → ack (AD-13). |
| `cards` | Card, freeze holds, limits, lifecycle rules, Processor target state | Domain core; no I/O. |
| `commands` | Processor command record, commit classes, leases, dispatcher | AD-6 – AD-12. |
| `processor` | Processor REST client, webhook models, field allowlist | Anti-corruption layer (AD-3). |
| `transactions` | Transaction events and grouping | E04. |
| `audit` | Chain writer, canonical form, verifier, export, checkpoint job | AD-17 – AD-22. |
| `reconciliation` | Daily compare against target state | E09 (AD-16). |
| `integrations` | Core banking, identity provider, monitoring alerts, security log | Ports + adapters. |

```mermaid
flowchart TD
  API[api.cardholder / api.staff] --> APP[application services]
  WH[api.webhooks] --> INBOX[(webhook inbox)]
  WK[workers: dispatcher, inbox applier] --> APP
  INBOX --> WK
  JOBS[jobs: reconciliation, checkpoint] --> APP
  APP --> CARDS[cards domain]
  APP --> CMD[commands]
  APP --> AUD[audit writer]
  CMD --> PROC[processor client]
  APP --> INT[integrations: core banking, IdP, alerts, security log]
  PROC -.->|HTTPS| P[(Processor)]
  CARDS --> DB[(PostgreSQL)]
  CMD --> DB
  AUD --> DB
```

*Dependencies point down; the domain never imports an adapter. Only the dashed line leaves the bank.*

**Telemetry hooks** (Prometheus-style metrics [ASSUMPTION: bank standard not stated]): read and mutation latency by endpoint (QR-1, QR-2); hold-placed-to-block-confirmed duration (QR-3); webhook received-to-readable lag (QR-4); API availability (QR-5); webhook intake rate and rejects (QR-7, IR-15); chain-head lock wait and audit append rate (AD-17); open commands by type and state, retry count, `STUCK` count; quarantine size; reconciliation mismatch count; checkpoint last-success age (AD-22); synchronous-standby lag (AD-23).

## Invariants and decisions

### Platform

#### AD-1 — Modular monolith on PostgreSQL [ADOPTED]
- **Binds:** all
- **Prevents:** a service split that turns the atomic "change + audit + command" write (INV-2) into a distributed transaction.
- **Rule:** One codebase and image; PostgreSQL 16 is the single system of record for Cards, holds, limits, commands, inbox, idempotency and audit. Workloads are separate Deployments of the same image.
- **Why:** At 200 events/s one Postgres primary with synchronous standbys is ample, and one database is what makes atomic audit cheap.

#### AD-2 — PostgreSQL is the queue of record; RabbitMQ stays off the correctness path
- **Binds:** all
- **Prevents:** dual writes (DB commit + broker publish) that lose or duplicate a block command; broker-side delayed-retry plumbing for QR-9.
- **Rule:** Processor commands and inbound webhooks are durable rows claimed by workers under the lease protocol of AD-10, nudged by `LISTEN/NOTIFY`. RabbitMQ is used only to consume external bank feeds (core banking Account-closure events, IR-22); the consumer writes each message into the inbox, deduplicated on source + message id, before acking it. [ASSUMPTION: team had no preference; the closure feed is on the bank's RabbitMQ]

#### AD-3 — The `processor` module is the only door to the Processor, and it is allowlist-only
- **Binds:** E01, E02, E04, E05, E06, E07, E09
- **Prevents:** PAN, CVV or expiry leaking into storage, logs or audit through a pass-through payload (INV-3).
- **Rule:**
  - **Parsing:** Every Processor request, response and webhook is decoded into typed Pydantic models that declare only the fields the Card Service uses; unknown fields are dropped at parse time, never stored raw.
  - **Never modelled:** PAN, CVV and **expiry**; the cardholder sees expiry only in the Processor iframe.
  - **Raw bodies:** live only in memory for signature verification.
  - **Client surface:** issue, block, unblock, set controls, terminate, create secure display session (IR-10), plus **read card status / controls** and **look up by issuance key** for AD-8 and reconciliation (FR-23, FR-28).
  - **Logging:** method, path, status, latency and correlation ids only.
  - [ASSUMPTION: no screen outside the iframe needs expiry; Product + Compliance to confirm]
- **Why:** An allowlist fails safe when the vendor adds a field; a denylist (IR-20 literal) does not.

#### AD-4 — One transaction per state change, no network inside it, fixed lock order
- **Binds:** all
- **Prevents:** a Processor call holding row locks (blowing QR-2 and the chain lock); deadlocks between API, webhook applier, dispatcher and reconciliation.
- **Rule:** Each state change is one PostgreSQL transaction holding the domain change, its audit event(s), command-row changes and the idempotency record. Lock order is always **Card row (`FOR UPDATE`) → its holds / limits / commands → idempotency record → chain head last**. A change touching several Cards (Account cascade, FR-102) closes them one Card per transaction, in ascending card id. No HTTP, broker or IdP call happens while a transaction is open. Isolation is `READ COMMITTED` with explicit row locks. Every committed Card mutation increments its `version`.

### Processor connection and commit model

#### AD-5 — Every Card has a Processor target state, and anything looser is repaired
- **Binds:** E01, E02, E05, E07, E09
- **Prevents:** each epic inventing its own "when do we send a block" test — the source of the echo (a Processor status webhook reporting the effect of our own command), issuance and reconciliation races.
- **Rule:**
  - **Derivation:** The `cards` module derives the **target state** from the local record: `TERMINATED` if the Card is `CLOSED` or `FAILED` and has a card token; else `BLOCKED` if any active hold (any origin) remains after excluding the hold a pending `UNBLOCK` would end; else `UNBLOCKED`. Target controls are the requested limits while a `SET_LIMITS` is pending, else the effective limits.
  - **Repair:** Whenever the Card Service learns the Processor's state (command result, status webhook, issuance, AD-8 read, reconciliation) and that state is **less restrictive** than the target, the Card Service ensures a matching restrictive command is open (at most one open per type). When the Processor is **more restrictive** than the target and no open command explains it, the local record is not changed (FR-27); an operations alert asks staff to act (OQ-14).

#### AD-6 — Restrictive commands commit first and are never reverted
- **Binds:** E02, E07, E09 (and E01 for Processor-originated holds)
- **Prevents:** a freeze or close lost or delayed by a Processor fault (INV-5, FR-1, FR-2).
- **Rule:** One transaction adds the hold (or sets `CLOSED`), sets the status, writes the audit event with outcome `SUCCEEDED`, and — for an issued Card whose target becomes more restrictive — inserts a `BLOCK` / `TERMINATE` command. A `BLOCK` is inserted even when the Card is already `FROZEN` if an `UNBLOCK` is pending (FR-10); that `UNBLOCK` is cancelled (FR-11). Close cancels every open command except `ISSUE` (FR-99, AD-9). The response is 200 only when the inline attempt (AD-11) confirms; rejection or no answer returns 202 with the committed state and `pending_operation` (SRS bank-hold diagram). A definitive rejection keeps the local state, audits `REJECTED` and raises an operations alert (FR-3, FR-6).

#### AD-7 — Permissive commands are a pending command until the Processor confirms
- **Binds:** E02, E05
- **Prevents:** an unfreeze or limit raise taking effect locally while the Processor still enforces the old state (INV-6, FR-4).
- **Rule:** Transaction 1 (under the Card lock) checks state, `version` (FR-127) and "one permissive command at a time" (FR-8, counting `PENDING` and `STUCK`), then inserts the command row with the requested change and writes an audit event with outcome `PENDING`. The pending intent is projected onto the hold's `removal_pending` and the limits' `requested` set (SRS data model); the hold stays active and effective limits are unchanged. On a final success, transaction 2 re-takes the Card lock and applies the change; on definitive rejection it clears the projection, discards the change and, if the rejection arrives during the inline attempt, returns 502 `PROCESSOR_REJECTED` (FR-5, FR-6). Applying an `UNBLOCK` re-evaluates AD-5: if another hold is active by then, the Card stays `FROZEN`.

#### AD-8 — A block that cancelled an in-flight unblock is verified before it counts
- **Binds:** E02, E09
- **Prevents:** an `UNBLOCK` already on the wire landing after the `BLOCK`, leaving the card usable while `FROZEN` with no signal until daily reconciliation (INV-5, QR-3; SRS race test "bank hold during a pending unblock").
- **Rule:** When a `BLOCK` cancels an `UNBLOCK` with one or more attempts sent, the `BLOCK` reaches `CONFIRMED` only when a Processor status read, taken after (last `UNBLOCK` attempt time + `PROCESSOR_TIMEOUT`), shows the card blocked; otherwise the `BLOCK` is re-sent with a fresh key and verified again. With the 10 s timeout this closes within ~15 s, inside QR-3.

#### AD-9 — `ISSUE` is never cancelled; its result always lands, then the target state is enforced
- **Binds:** E01, E02, E07, E09
- **Prevents:** orphan cards for closed Accounts, bank holds placed before issuance never reaching the Processor, and later webhooks stuck in quarantine (FR-29, FR-40, QR-3; race test "Account closure of a PENDING Card followed by late issuance").
- **Rule:** `ISSUE` is its own class: never cancelled, retried to a final result even if the Card became `CLOSED` meanwhile. Its success is applied in one transaction: store token, last four and network; set `ACTIVE` / `FROZEN` only if still `PENDING`; re-queue quarantined webhooks for the token (AD-14); then apply AD-5 — inserting a `BLOCK` when a hold is active and a `TERMINATE` when the Card is `CLOSED`. Every other command for the Card waits until a token exists.

#### AD-10 — Command lifecycle, leases and per-card dispatch order
- **Binds:** E01, E02, E05, E07, E09
- **Prevents:** two workers sending the same command, a lock held across HTTP (AD-4), and opposing commands racing at the Processor.
- **Rule:**
  - States: `PENDING → CONFIRMED | REJECTED | CANCELLED | STUCK`; `STUCK → CONFIRMED | REJECTED` on a late result. Every transition is a guarded update under the Card lock.
  - Each command has a Processor idempotency key and command id fixed at creation and reused on every attempt (FR-12, IR-11).
  - **Claim:** a short transaction increments the attempt number and sets a lease of `PROCESSOR_TIMEOUT` + margin; the HTTP call runs after commit; the result is applied in a new transaction. An expired lease is reclaimable. A new command row is not claimable until its request's `INLINE_DEADLINE` (AD-11) has passed.
  - **Order per Card:** `ISSUE` first; `TERMINATE` supersedes everything else; a `BLOCK` may be sent while a permissive command is in flight (FR-10), never the reverse; at most one permissive command in flight.
  - **Results:** matched by idempotency key or command id (FR-15). The first final result wins; a duplicate is a no-op; a conflicting later result is audited as `PROCESSOR_RESULT`, raises an alert and triggers AD-5. A result for a `CANCELLED` command is audited and its change discarded; a late result for a `STUCK` command is applied normally (FR-28).
  - **Retries:** backoff 1 s → 5 min; after 24 h the command becomes `STUCK` with an alert (QR-9, FR-13, FR-14). Card sync state: `STUCK` if any command is `STUCK`, `RETRYING` if any open command has a failed attempt, else `IN_SYNC`.

#### AD-11 — One inline attempt bounded by the request deadline
- **Binds:** E01, E02, E05, E07
- **Prevents:** QR-2 breaches from waiting the full 10 s `PROCESSOR_TIMEOUT` in the request.
- **Rule:** After transaction 1 commits, the handler makes one attempt if no other attempt for the Card holds a lease, with a timeout equal to the time left until `INLINE_DEADLINE` (1.8 s from request start, config). A final result is applied at once (200 / 201, or per AD-6 / AD-7); otherwise the handler returns 202 with `pending_operation` (IR-8, IR-9) and the dispatcher continues with `PROCESSOR_TIMEOUT` per attempt (IR-12). If a webhook applies the command result before the handler does, the handler re-reads the Card and answers from its current state. [ASSUMPTION: team had no preference; needs the SRS change request below]

#### AD-12 — Idempotency records live inside the commit flow
- **Binds:** all mutating endpoints
- **Prevents:** a crash between change and key record causing double effects; undefined replies for in-flight duplicates (INV-8, FR-128 – FR-130).
- **Rule:** Transaction 1 reserves the key (actor + method + path) as in progress with the body hash. The response is stored when the handler answers (including a 202). A rejected mutation stores its error response in the post-rollback transaction that writes its rejected-attempt audit event (AD-20). A duplicate arriving while the key is in progress receives 409 `IDEMPOTENCY_KEY_IN_PROGRESS` (SRS change request). Records expire after `IDEMPOTENCY_TTL`.

```mermaid
sequenceDiagram
  participant C as Caller
  participant S as Card Service
  participant DB as PostgreSQL
  participant P as Processor
  Note over C,P: Restrictive (freeze / close) — AD-6
  C->>S: add hold
  S->>DB: tx: lock card, add hold, FROZEN, audit, BLOCK, cancel UNBLOCK, reserve key
  S->>P: BLOCK (inline, until 1.8 s deadline)
  alt confirmed
    S->>DB: tx: command CONFIRMED, PROCESSOR_RESULT
    S-->>C: 200 FROZEN
  else rejected or no answer
    S-->>C: 202 FROZEN, pending BLOCK
    Note over S,P: dispatcher retries under lease, same key; alert if rejected
  end
  Note over C,P: Permissive (unfreeze / limits) — AD-7
  C->>S: remove last hold
  S->>DB: tx: lock card, UNBLOCK, removal_pending, audit PENDING, reserve key
  S->>P: UNBLOCK (inline)
  P-->>S: confirmed
  S->>DB: tx: lock card, end hold, ACTIVE unless another hold, HOLD_REMOVED + PROCESSOR_RESULT
  S-->>C: 200 ACTIVE
```

*Processor calls always sit between transactions, never inside one.*

### Webhook intake and drift

#### AD-13 — Webhook intake: verify, sanitize, persist, acknowledge; apply asynchronously in a fixed routing order
- **Binds:** E01, E02, E04, E07, E09
- **Prevents:** Processor retry storms caused by slow synchronous processing (QR-7); unverified or PAN-bearing data reaching storage; our own echoes being read as unrequested changes.
- **Rule:**
  - **Intake** (own Deployment and ingress path): verify the signature over the raw body with the current or previous secret; reject signed timestamps older than `WEBHOOK_REPLAY_WINDOW`; on failure return 401 and write the security log (IR-13 – IR-15). Decode per AD-3, insert into the inbox keyed by Processor event id (`ON CONFLICT DO NOTHING`, FR-76), acknowledge 2xx (IR-16).
  - **Apply:** workers claim rows, take the Card lock, and apply one Card's rows in arrival order. Routing order: (1) match to a command by idempotency key, command id or issuance key — including `ISSUE` before any token lookup; (2) a card-status event that matches an open or cancelled command's expected effect is that command's result, not an unrequested change; (3) only an unmatched status event is unrequested (FR-18 – FR-22), and the stale rule compares its Processor timestamp with the Card's last applied status-event timestamp (FR-16, FR-17); (4) transaction events go to `transactions`; (5) an unknown token goes to quarantine (AD-14). After any status event, AD-5 runs.

#### AD-14 — Quarantine and replay serialize on the card token
- **Binds:** E01, E04, E09
- **Prevents:** a webhook quarantined just after its token's replay ran, and never replayed (IR-17 – IR-19).
- **Rule:** The quarantine insert and the token-storing transaction (AD-9) both take a transaction-scoped advisory lock on the card token; the quarantine path re-checks for the token under that lock. Quarantine raises an operations alert (IR-18); replay re-queues rows in Processor event-time order.

#### AD-15 — Processor-reported termination or expiry closes the Card and cancels its commands
- **Binds:** E01, E07
- **Prevents:** permissive or block commands sent to a terminated card.
- **Rule:** A termination or expiry event (applied even if stale, FR-17) sets `CLOSED` with `PROCESSOR_TERMINATED` / `EXPIRED` and cancels every open command; no `TERMINATE` is sent (FR-98 covers only Card Service decisions).

#### AD-16 — Reconciliation compares against target state and repairs only through commands
- **Binds:** E09
- **Prevents:** reconciliation re-blocking a Card mid-unfreeze and creating permanent "more restrictive" drift (FR-23, FR-24, FR-27).
- **Rule:** Per Card, under the Card lock, reconciliation compares the Processor's read state with the AD-5 target (which already accounts for open commands) and repairs only by ensuring a command per AD-5 — never a direct Processor call. Every mismatch is audited and alerted (FR-25, FR-26).

### Audit hash chain

#### AD-17 — The chain is extended inside the business transaction under a single chain-head lock
- **Binds:** all
- **Prevents:** gaps or forks in the global `seq`; any audited change committing without its event (INV-2, FR-112, FR-119).
- **Rule:** The `audit` module is the only writer. As the last statement of the business transaction it locks the single chain-head row, sets `seq = head.seq + 1` and `prev_hash = head.hash` (64 zeros for the first event, FR-121), computes `hash` (AD-18), inserts the event and updates the head; the commit releases the lock. A Postgres sequence is never used for `seq` (sequences skip on rollback). [ASSUMPTION: team had no preference]
- **Why:** Gap-free and atomic by construction, and easy to explain to an auditor. Cost: every audited write serializes on one row through its commit, including the synchronous-standby round trip (AD-23). Audited volume is Card, hold, limit and command changes, status webhooks, rejected attempts and staff reads — not transaction events (AD-21). E01's load gate measures the ceiling. The fallback (a single asynchronous chainer) is deferred until that gate fails (see Explicitly deferred decisions).

#### AD-18 — The stored canonical bytes are the authority; one event per change plus one per result
- **Binds:** E01, E03, E08
- **Prevents:** the writer and the verifier (different epics) canonicalizing differently; epics counting audit events differently (FR-111, FR-117).
- **Rule:**
  - The writer builds the event with every field from the SRS audit field table present (absent values as `null`), timestamps as RFC 3339 UTC with millisecond precision and `Z`, Money as `{amount_minor, currency}`, no floats. It serializes with RFC 8785 **excluding** `hash`, stores those exact bytes, and sets `hash = hex(SHA-256(bytes))` (FR-120). Searchable copies of a few fields are non-authoritative; the timeline (FR-108), export (FR-124) and chain check (FR-123) read the canonical bytes, and the check flags any copy that disagrees.
  - **Event mapping:** a command request writes its domain action (`PENDING` for permissive, `SUCCEEDED` for restrictive); a final result writes `PROCESSOR_RESULT` plus, when it changes state, the domain action (`HOLD_REMOVED`, `LIMITS_CHANGED`, `CARD_ACTIVATED`, …) in the same transaction; duplicate results write nothing; cancellation writes `COMMAND_CANCELLED` and a `STUCK` transition writes `SYNC_STUCK` (SRS change request).

#### AD-19 — Append-only enforced by the database, not by code discipline
- **Binds:** all; verified by E08
- **Prevents:** an update or delete path existing at all (FR-118).
- **Rule:** The application role may only insert and select audit rows and update the chain-head row; a trigger rejects `UPDATE` / `DELETE` / `TRUNCATE` on audit rows. Migrations run under a separate owner role. Tampering by a superuser is what the chain and checkpoints detect (CR-3).

#### AD-20 — Audit events that outlive a failed or read-only request get their own transaction
- **Binds:** E02 (rejected attempts), E03 (staff reads), E06 (reveals), E08 (export)
- **Prevents:** a rejected-attempt event vanishing with the rolled-back business transaction; staff data returned without its read event.
- **Rule:** Rejected mutations (FR-116) are audited in a separate short transaction after rollback, together with their idempotency response (AD-12). Staff reads (FR-109), `CARD_DETAILS_REVEALED` (FR-92) and `AUDIT_EXPORTED` (FR-125) are committed **before** the data or token is returned; if that commit fails, the request fails closed (FR-110).

#### AD-21 — Transaction events are not audit events
- **Binds:** E01, E04, E05
- **Prevents:** routing 200 webhooks/s through the chain lock (AD-17).
- **Rule:** Audit covers Card status, freeze holds, limits, command results, rejected attempts and sensitive access (CR-1, FR-111, FR-116, FR-117). Authorizations and clearings are stored in `transactions` with their Processor event id but not chained. [ASSUMPTION: CR-1 scope reads as Card, hold and limit changes only]

#### AD-22 — Checkpoints are signed by a non-exportable key and written once outside the service's control
- **Binds:** E08
- **Prevents:** an attacker with database access rewriting history and re-hashing the chain undetected (FR-122, CR-3).
- **Rule:** An hourly CronJob reads the chain head, signs `{seq, hash, signed_at}` with a KMS / HSM key (sign permission only, never exported), and writes it to write-once storage in a separate trust domain where the Card Service identity can create but not overwrite or delete objects. The chain check verifies every checkpoint in range. Truncation of events after the latest checkpoint is detectable only from the next checkpoint (≤ 1 h, the FR-122 cadence). Concrete store and KMS are deferred to E08.

### Durability and access

#### AD-23 — Zero audit loss and 99.9 %: two synchronous standbys, any one acknowledges
- **Binds:** all (operations)
- **Prevents:** losing committed changes and audit events when a zone fails (QR-6), and a single standby outage stalling every commit — including fail-closed staff reads (QR-5, FR-110).
- **Rule:** PostgreSQL runs a primary plus two standbys in two other zones with `synchronous_standby_names = 'ANY 1 (…)'` and point-in-time recovery backups. Failover promotes only a standby that acknowledged the latest commit. A zone-failover drill is a pre-ship gate.

#### AD-24 — A staff user in conflicting role groups is refused
- **Binds:** E02, E03, E08
- **Prevents:** IdP group configuration granting both bank-hold and export rights (CR-8, INV-7).
- **Rule:** If a staff token maps to Compliance Officer and to Support Agent or Fraud Analyst, every Staff API call is rejected with `FORBIDDEN` and a security-log entry. Other multi-role combinations take the union of permissions.

## Consistency conventions

| Concern | Convention |
| --- | --- |
| Identifiers | UUID (v4) generated by the application for cards, holds, commands, audit `event_id`; Processor ids kept verbatim as text. |
| Tables and columns | `snake_case`, plural table names; enums stored as `UPPER_SNAKE` text with a check constraint. |
| Audit actions, error codes, reason codes | `UPPER_SNAKE`, exactly as in the SRS; new values go into the SRS first. |
| Money | Integer minor units plus ISO 4217 code in storage, API and audit; Pydantic `StrictInt` in the API (QR-15); no `float` or `Decimal` holds Money (INV-4, DC-3). Exact column types are E01's. |
| Time | `timestamptz` in storage, RFC 3339 UTC in API and audit (IR-6); Processor timestamps stored separately from Card Service clock. |
| Errors | `{code, message, request_id}` with the SRS HTTP status (IR-7); one exception-to-response mapper shared by both APIs. |
| Mutations | `Idempotency-Key` required on both APIs (INV-8) per AD-12; optimistic `version` on permissive commands (FR-127). |
| Locking | AD-4 lock order; every Card mutation path starts with `SELECT … FOR UPDATE` on the Card. |
| Logging | Structured JSON, allowlisted fields only; a redaction filter masks 12–19 digit runs as defence in depth (QR-12); never log tokens or request bodies. |
| Config | `pydantic-settings` from environment; every DC-5 parameter plus `INLINE_DEADLINE`; secrets from Kubernetes secrets (or the bank vault). |
| Auth | Cardholder and staff JWTs verified against the IdP JWKS; staff token must carry MFA proof (IR-3); roles only from IdP groups (CR-7), conflicts per AD-24. |
| Transport and storage security | TLS 1.2+ at ingress and on every Postgres, RabbitMQ and Processor connection (QR-10); storage-level encryption at rest for Postgres volumes, backups and checkpoints (QR-11). |
| Migrations | Alembic, single linear history, expand-then-contract for any change to a live table. |

## Stack

Version lines are the team's, adopted as given; exact patch pins go in E01's lockfile. Versions are not yet web-verified; E01 verifies them when pinning.

| Name | Version |
| --- | --- |
| Python | 3.12 [ADOPTED] |
| FastAPI (+ Pydantic v2) | current release line [ADOPTED] |
| SQLAlchemy | 2.x, async [ADOPTED] |
| Alembic | current release line [ADOPTED] |
| PostgreSQL | 16 [ADOPTED] |
| RabbitMQ | bank's existing broker [ADOPTED] |
| pytest | current release line [ADOPTED] |
| Kubernetes | bank's existing platform [ADOPTED] |
| httpx | Processor HTTP client [ASSUMPTION: from memory, verify at scaffold] |
| rfc8785 | RFC 8785 canonical JSON for Python [ASSUMPTION: from memory, verify at scaffold] |
| aio-pika | RabbitMQ consumer [ASSUMPTION: from memory, verify at scaffold] |

## Structural seed and operations

**Workloads (one image).**

| Workload | Kind | Role |
| --- | --- | --- |
| `card-api` | Deployment | Cardholder and Staff APIs. |
| `card-webhook-intake` | Deployment | Processor webhook endpoint, own ingress path, scaled for QR-7. |
| `card-workers` | Deployment | Command dispatcher, inbox applier, quarantine replay, RabbitMQ feed consumer. |
| `audit-checkpoint` | CronJob, hourly | AD-22. |
| `reconciliation` | CronJob, daily | AD-16 (FR-23). |

**Environments.** CI (unit, contract, Postgres in a container); integration against the Processor sandbox; staging with the stub Processor that injects timeouts, rejections, unrequested blocks / unblocks, duplicate, stale and out-of-order webhooks, and late responses to cancelled commands (SRS Verification).

**Operational envelope.**
- Durability: AD-23; PITR backups; audit rows never pruned until `AUDIT_RETENTION` is set (OQ-3).
- Scaling: `card-api` and `card-webhook-intake` scale horizontally; workers scale by leasing rows; the chain head is the single serialization point by design.
- Pre-ship gates (staging):
  - the five SRS race tests, plus "late UNBLOCK after BLOCK" (AD-8) and "status echo before command result" (AD-13);
  - chain-check tamper tests (changed, deleted, inserted event);
  - load: QR-1 – QR-4 and QR-7; audit appends sustain ≥ 300/s with chain-head lock wait p95 < 50 ms, synchronous commit included [ASSUMPTION: gate values];
  - zone-failover drill with zero committed audit events lost (QR-6);
  - log and database scan finds no PAN, CVV or expiry pattern (INV-3).
- Cost: no metered dependency beyond the Processor's own pricing (out of scope) and KMS sign calls (24 a day).

**Scaffold.**

```
app/
  api/{cardholder,staff,webhooks}/
  cards/  commands/  processor/  transactions/  audit/  reconciliation/
  integrations/{core_banking,identity,alerts,security_log}/
  workers/  jobs/  config.py
migrations/
tests/{unit,contract,integration,race}/
```

**Core entities (names and relationships only).**

```mermaid
erDiagram
  CARD ||--o{ FREEZE_HOLD : has
  CARD ||--o{ PROCESSOR_COMMAND : has
  CARD ||--o{ TRANSACTION : has
  TRANSACTION ||--o{ TRANSACTION_EVENT : groups
  CARD ||--o{ AUDIT_EVENT : "subject of"
  AUDIT_CHAIN_HEAD ||--|| AUDIT_EVENT : "points to latest"
  WEBHOOK_INBOX }o--o| CARD : "applies to"
  QUARANTINED_WEBHOOK }o--o| CARD : "replays to"
  IDEMPOTENCY_RECORD }o--o| CARD : "may guard"
```

*Account lives in core banking and is referenced by id only; checkpoints live outside the database.*

## Contract index

| Contract | Status | Owning epic | Canonical path |
| --- | --- | --- | --- |
| Processor client port and typed allowlist models (AD-3) | planned | E01 | `epic-cardholder-creates-card/arch-epic-*` (not yet created) |
| Processor target state (AD-5) | planned | E01 | same; E02 extends with holds |
| Command record, lease and dispatch order (AD-10) | planned | E01 (ISSUE), extended by E02 | same; E02 adds commit classes |
| Webhook inbox envelope and routing order (AD-13) | planned | E01 | same |
| Audit writer API, canonical form and event mapping (AD-18) | planned | E01 | same; consumed by E08 verifier |
| Idempotency middleware (AD-12) | planned | E01 | same |
| Staff auth, permission matrix, role conflicts (AD-24) | planned | E02 | `epic-freeze-holds/arch-epic-*` (not yet created) |
| Checkpoint format and store (AD-22) | planned | E08 | `epic-audit-integrity/arch-epic-*` (not yet created) |

## Capability map

| Epic | Module(s) | Governing ADs (from each AD's Binds line) |
| --- | --- | --- |
| E01 cardholder-creates-card | `api.cardholder`, `api.webhooks`, `cards`, `commands`, `processor`, `audit`, `integrations` | AD-1 – AD-6, AD-9 – AD-15, AD-17 – AD-19, AD-21, AD-23; all conventions |
| E02 freeze-holds | `cards`, `commands`, `api.staff` | AD-1 – AD-13, AD-17, AD-19, AD-20, AD-23, AD-24 |
| E03 staff-lookup | `api.staff`, `audit` (reads) | AD-1, AD-2, AD-4, AD-12, AD-17 – AD-20, AD-23, AD-24 |
| E04 card-transactions | `transactions`, `api.webhooks` routing | AD-1 – AD-4, AD-12 – AD-14, AD-17, AD-19, AD-21, AD-23 |
| E05 spending-limits | `cards`, `commands` | AD-1 – AD-5, AD-7, AD-10 – AD-12, AD-17, AD-19, AD-21, AD-23 |
| E06 card-details | `processor` (secure display session), `api.cardholder` | AD-1 – AD-4, AD-12, AD-17, AD-19, AD-20, AD-23 |
| E07 close-card | `cards`, `commands`, `integrations.core_banking` | AD-1 – AD-6, AD-9 – AD-13, AD-15, AD-17, AD-19, AD-23 |
| E08 audit-integrity | `audit` (verifier, export, checkpoint) | AD-1, AD-2, AD-4, AD-12, AD-17 – AD-20, AD-22 – AD-24 |
| E09 reconciliation | `reconciliation`, `commands` | AD-1 – AD-6, AD-8 – AD-10, AD-12 – AD-14, AD-16, AD-17, AD-19, AD-23 |

## Explicitly deferred decisions

| Deferred | Owner | Revisit when |
| --- | --- | --- |
| Table columns, indexes, API payloads | each epic's `arch-epic` | epic refinement |
| Processor signature scheme, idempotency header, which errors are final vs indeterminate, whether status echoes carry the command id | E01 | Processor vendor docs in hand |
| Asynchronous chainer instead of AD-17 | E01 | load gate fails the ≥ 300/s or lock-wait bound |
| Checkpoint store product, KMS provider, key rotation | E08 | cloud / on-prem target confirmed |
| Audit table partitioning | E08 | retention (OQ-3) set or table passes ~100 M rows |
| Per-window spend controls vs authorization webhook | E05; **reopens this spine** if the answer is an authorization webhook (a synchronous decision path outside AD-13 / AD-21) | OQ-5 answered |
| Secure display token binding | E06 | OQ-15 answered |
| Staff action for `STUCK` Cards and for "more restrictive" drift (AD-5) | E02 | OQ-14 answered |
| Further RabbitMQ use (outbound domain events) | — | a consumer outside the Card Service asks for events |

## Open questions

- Confirm the expiry boundary assumption in AD-3 (expiry dropped at intake, shown only in the iframe); a change would amend INV-3. Owner: Product + Compliance; needed by E01.
- Confirm the AD-2 assumption that the core banking Account-closure feed is on RabbitMQ. Owner: core banking team; needed by E07.
- Which Processor vendor? Needed for signing, idempotency, error and echo semantics. Owner: Engineering; needed by E01.
- Target cloud / on-prem for write-once checkpoint storage and KMS? Owner: Platform; needed by E08.
- How do operations alerts and security-log entries leave the service (monitoring API, log stream)? Owner: Platform / Security; needed by E01.
- **SRS change requests** (owner: SRS author, before E01 refinement):
  - add `INLINE_DEADLINE` to DC-5, and note that the 201 / 202 decision uses it rather than `PROCESSOR_TIMEOUT` (AD-11);
  - add error code `IDEMPOTENCY_KEY_IN_PROGRESS` (409) (AD-12);
  - add audit actions `COMMAND_CANCELLED` and `SYNC_STUCK` (AD-18).
