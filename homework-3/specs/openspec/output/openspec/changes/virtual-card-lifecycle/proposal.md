## Why

Cardholders of our digital bank cannot manage virtual payment cards themselves today, and operations/compliance staff have no dedicated, auditable way to inspect or intervene on cards. As a regulated institution we need self-service card management that is exact with money, least-privilege by design, keeps sensitive card data out of our systems, and records every state change in a trustworthy audit trail.

## What Changes

- Cardholders can create a virtual card linked to one of their own accounts; the card number is issued and stored by the external card issuing processor, never by us.
- Cardholders can securely view their card details (PAN/CVV/expiry) through a processor-hosted secure display, without that data passing through our backend.
- Cardholders can freeze and unfreeze a card; staff can freeze a card on the customer's behalf (e.g. suspected fraud) with a hold the cardholder cannot lift.
- Cardholders can set, change and remove spending limits (per-transaction, daily, monthly) using exact decimal money.
- Cardholders can view a card's transactions (authorizations, clearings, reversals, refunds, declines) received from the processor.
- Cardholders can permanently close a card; closure is irreversible.
- Operations and compliance staff get an internal console API to look up cards, view card and transaction history, and see a complete "who changed what and when" audit trail.
- A role-based, least-privilege permission model covers cardholders, support agents, compliance officers and fraud analysts.
- An append-only, tamper-evident audit log records every card state change, every staff access to card data, and every denied privileged attempt.
- A processor integration layer (adapter, signed webhooks, idempotent event processing, reconciliation) keeps our card records consistent with the processor.

## Capabilities

### New Capabilities
- `card-issuance`: Creating a virtual card on a cardholder's account via the processor, including eligibility rules, idempotency and handling of asynchronous/failed issuance.
- `card-lifecycle`: The card state machine — freeze/unfreeze via holds, closing (termination), and the rules for which transitions are allowed by whom.
- `card-spending-limits`: Setting, changing and removing per-transaction, daily and monthly limits with exact money semantics and processor enforcement.
- `card-transactions`: Ingesting card transactions from the processor and exposing them to cardholders and staff with pagination and filtering.
- `card-sensitive-data`: Boundaries for sensitive card data — what we store, masking rules, and the secure-display reveal flow for cardholders.
- `card-access-control`: Actor types, roles, permission matrix, authentication requirements and ownership checks for every card operation.
- `card-audit-trail`: Append-only, tamper-evident audit events for state changes, privileged access and denials, plus retention and query rules.
- `card-operations-console`: Staff-facing lookup, history, audit view and on-behalf actions (freeze/unfreeze operational holds) with mandatory reasons.
- `card-processor-integration`: Processor adapter contract, outbound command handling, inbound webhook verification and idempotency, and reconciliation.

### Modified Capabilities
<!-- None: no existing specs in openspec/specs/. -->

## Impact

- **New service/module**: card management domain (cards, holds, limits, transactions, audit events) with its own persistence.
- **New public API** (cardholder app, mobile/web) under `/v1/cards` and **new internal API** (operations console) under `/internal/v1/cards`.
- **New external dependency**: card issuing processor (API client + inbound webhook endpoint); requires credentials, webhook signing secret and network allow-listing.
- **Dependencies on existing systems**: customer identity/authentication (incl. step-up auth), accounts service (ownership and account status), staff SSO/IdP (roles), notification service.
- **Compliance/security**: PCI DSS scope is kept minimal (no PAN/CVV storage or transit through our backend); audit retention and tamper-evidence requirements apply; security review required before launch.
