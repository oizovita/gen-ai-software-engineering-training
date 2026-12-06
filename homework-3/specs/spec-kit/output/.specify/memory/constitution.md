<!--
Sync Impact Report
==================
Version change: (unversioned template) → 1.0.0
Bump rationale: Initial ratification; all placeholders replaced with concrete governance.

Modified principles (template slot → new title):
- [PRINCIPLE_1_NAME] → I. Every State Change Is Audited (NON-NEGOTIABLE)
- [PRINCIPLE_2_NAME] → II. Least Privilege & Role Separation
- [PRINCIPLE_3_NAME] → III. Sensitive Card Data Boundaries
- [PRINCIPLE_4_NAME] → IV. Exact Money Arithmetic
- [PRINCIPLE_5_NAME] → V. Explicit Card Lifecycle State Machine

Added principles:
- VI. External Processor Is the Source of Truth for Issuance
- VII. Specifications Are Unambiguous and Testable

Added sections:
- Regulatory & Security Constraints (was [SECTION_2_NAME])
- Development Workflow & Quality Gates (was [SECTION_3_NAME])

Removed sections: none

Templates reviewed (not modified by this command; they read the constitution at runtime):
- .specify/templates/plan-template.md — "Constitution Check" gate picks up principles I–VII ✅
- .specify/templates/spec-template.md — no change required ✅
- .specify/templates/tasks-template.md — no change required ✅

Follow-up TODOs: none
-->

# Virtual Card Lifecycle Constitution

## Core Principles

### I. Every State Change Is Audited (NON-NEGOTIABLE)

- Every operation that changes a card, its limits, or its status (create, freeze, unfreeze,
  limit set/change, close) MUST produce an audit record in the same logical unit of work as
  the change. A change without its audit record MUST NOT be committed.
- Each audit record MUST capture: actor identity, actor role, acting-on-behalf-of (if any),
  action, target card, previous value, new value, reason/justification where required,
  timestamp (UTC), request/correlation ID, and the outcome (success or rejection).
- Audit records MUST be append-only and immutable; no role, including administrators, may
  edit or delete them through the application.
- Rejected and denied attempts on state-changing operations MUST also be audited.

Rationale: We are a regulated institution; compliance officers require a complete and
trustworthy history of who changed what and when.

### II. Least Privilege & Role Separation

- Access MUST be granted per role (cardholder, support agent, compliance officer, fraud
  analyst) with the minimum permissions each role needs; anything not explicitly allowed is
  denied.
- Cardholders MUST only see and act on cards linked to accounts they own.
- Staff actions on a customer's card MUST record the staff identity and a stated reason;
  staff MUST NOT be able to act anonymously or as the cardholder.
- Compliance roles are read-only with respect to card state unless a specific capability
  (e.g., fraud freeze) is explicitly granted.
- Every specification MUST include a permission matrix (role × action) for the feature.

Rationale: Least privilege is a regulatory constraint and limits blast radius of misuse.

### III. Sensitive Card Data Boundaries

- Full card numbers (PAN), CVV/CVC, and equivalent secrets MUST NOT be stored, logged,
  cached, or persisted by our systems; they remain with the external card issuing processor.
- Our systems MUST reference cards by an internal identifier and/or processor token, and
  MAY store only masked data (e.g., last four digits) and non-sensitive metadata.
- Logs, audit records, error messages, analytics, and staff views MUST NOT contain full
  sensitive card data. Any flow that reveals full card details to the cardholder MUST be
  specified explicitly as a separate, audited, and strongly authenticated capability.

Rationale: Clear data boundaries minimise compliance scope and breach impact.

### IV. Exact Money Arithmetic

- Monetary amounts and limits MUST be represented as exact values (integer minor units or a
  fixed-point decimal type) together with an explicit ISO 4217 currency code.
- Binary floating-point types MUST NOT be used for money anywhere: storage, computation,
  APIs, or serialization.
- Rounding rules, if any, MUST be stated explicitly in the specification; amounts in
  different currencies MUST NOT be combined without a specified conversion rule.

Rationale: Limits and transactions must be exact; rounding errors are financial and
regulatory defects.

### V. Explicit Card Lifecycle State Machine

- Card status MUST be modelled as an explicit state machine with enumerated states and
  allowed transitions (e.g., active ↔ frozen, any non-terminal → closed).
- Closed is terminal: a closed card MUST NOT be reopened, unfrozen, or have limits changed.
- Every transition MUST define who may trigger it, its preconditions, and its behaviour on
  invalid requests (rejected with a clear error, never silently ignored).
- Operations MUST be idempotent with respect to client retries (e.g., via idempotency keys)
  so duplicate requests never create duplicate cards or duplicate transitions.
- Concurrent conflicting changes MUST be resolved deterministically and documented.

Rationale: Ambiguous lifecycle rules are the main source of inconsistent card states.

### VI. External Processor Is the Source of Truth for Issuance

- Card issuance, card numbers, and authorization-time enforcement are owned by the external
  card issuing processor; our system MUST NOT assume a change is effective until the
  processor confirms it.
- Every processor interaction MUST define behaviour for success, failure, timeout, and
  unknown outcome, including how local state is reconciled with the processor.
- Divergence between local state and processor state MUST be detectable and reported.
- Security-protective actions (e.g., freeze on suspected fraud) MUST fail safe: if the
  outcome is uncertain, the system MUST retry or escalate, never report success falsely.

Rationale: We integrate with, but do not build, the processor; correctness depends on
honest handling of the integration boundary.

### VII. Specifications Are Unambiguous and Testable

- Specifications describe WHAT and WHY, not implementation. Every functional requirement
  MUST be testable and have explicit acceptance criteria.
- Unresolved questions MUST be marked `[NEEDS CLARIFICATION]` and resolved before planning;
  guessing is not permitted.
- Each feature MUST state explicit out-of-scope items (for this project: physical cards,
  PIN management, disputes/chargebacks, and building the processor itself).

Rationale: The specification must be implementable by an engineering team or an AI coding
agent without guessing.

## Regulatory & Security Constraints

- All access MUST be authenticated; staff access MUST use strong authentication and be
  attributable to an individual (no shared accounts).
- Data in transit MUST be encrypted; data at rest containing personal or card-related data
  MUST be encrypted.
- Audit and transaction records MUST be retained for the period required by applicable
  regulation; retention periods MUST be stated in the specification or plan.
- Personal data exposure in staff views MUST be limited to what the role needs (Principle II).
- Security-relevant events (failed authorization, repeated denied actions, fraud freezes)
  MUST be observable for monitoring and alerting.

## Development Workflow & Quality Gates

- Work follows the Spec Kit flow: specify → clarify → plan → tasks → implement. No plan is
  produced while `[NEEDS CLARIFICATION]` markers remain in the spec.
- Every plan MUST pass the Constitution Check against Principles I–VII before design work
  and again after design; violations MUST be justified in the plan's Complexity Tracking
  section or the design MUST change.
- Tests for state transitions, permission checks, audit emission, money arithmetic, and
  processor failure handling are mandatory and MUST be written before or alongside the
  implementation they cover.
- Code review MUST verify: no sensitive card data in logs or storage, no floating-point
  money, audit records emitted for every state change, and permission checks on every
  endpoint.

## Governance

- This constitution supersedes other project practices. Where a conflict exists, the
  constitution wins until amended.
- Amendments MUST be proposed in writing with rationale, reviewed by the project owner and a
  compliance stakeholder, and recorded with a Sync Impact Report and version bump.
- Versioning follows semantic versioning: MAJOR for removing or redefining a principle,
  MINOR for adding a principle/section or materially expanding guidance, PATCH for
  clarifications and wording fixes.
- Every spec, plan, and review MUST check compliance with this constitution; any deviation
  MUST be explicitly justified and approved, never silently accepted.

**Version**: 1.0.0 | **Ratified**: 2026-12-06 | **Last Amended**: 2026-12-06
