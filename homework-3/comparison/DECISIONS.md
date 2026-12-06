# Decision sheet (canonical answers)

> **Never copy this file into a run workspace.** It is the product owner's head knowledge. Paste an
> answer from here only when a tool *asks* a question it covers, using the exact wording below. Whether a
> tool manages to surface these facts is itself one of the things being compared.
>
> If a tool asks something this sheet does not cover, reply exactly:
> **"No preference — use your recommended option and record it as an assumption."**
> and log the question in the run log.

## Product and scale

| ID | Question it answers | Canonical answer |
|----|---------------------|------------------|
| D1 | Who are the users / how many? | Retail cardholders. Assume 500,000 active customers and up to 2,000,000 virtual cards. |
| D2 | Traffic / load? | Peak 300 requests/second across card-management endpoints; authorization webhooks from the processor peak at 1,000/second. |
| D3 | Which market / regulation? | EU (Ireland-licensed e-money institution). Applies: PSD2 (incl. SCA), GDPR, PCI DSS, EBA guidelines, AML rules. |
| D4 | Currency? | EUR only. Multi-currency is out of scope. |
| D5 | Card scheme / product? | Visa virtual debit cards, drawing on the linked account balance (no credit). |
| D6 | How many cards per customer? | Up to 5 active virtual cards per customer. |
| D7 | Which limit types? | Per-transaction, daily and monthly limits, in EUR. Merchant category blocking is a nice-to-have. |

## Existing systems

| ID | Question it answers | Canonical answer |
|----|---------------------|------------------|
| D8 | What exists already? | Customer/identity service (OIDC login, SCA step-up available), core accounts/ledger service (balances, holds), notification service (push/email), central audit log store (append-only). No card functionality exists yet. |
| D9 | Card processor integration? | A third-party issuer processor with a REST API (create/freeze/unfreeze/close card, set controls) and signed webhooks (authorizations, clearings, card status). It holds PAN/CVV; we only get a card token, last 4 digits and expiry. Showing full card details to the user is done through the processor's PCI-compliant iframe/SDK. |
| D10 | Who decides on authorizations? | The processor calls our webhook in real time and we approve/decline; we must answer within 1.5 s or the processor applies its stand-in rules. |

## Engineering preferences

| ID | Question it answers | Canonical answer |
|----|---------------------|------------------|
| D11 | Tech stack? | Python 3.12, FastAPI, PostgreSQL 16, SQLAlchemy 2, Alembic, pytest. Async message bus: RabbitMQ. Runs on Kubernetes. |
| D12 | API style? | REST + JSON, OpenAPI 3.1 documented. Clients: our own mobile/web apps and an internal ops back-office UI. |
| D13 | Engineering principles (for a constitution / steering file)? | Test-first for business rules; money as integer minor units or Decimal, never float; every state change idempotent and audited; no PAN/CVV ever stored or logged; least privilege with role-based access; prefer simple, boring technology. |
| D14 | Team? | One backend squad of 4 engineers plus AI coding agents. |
| D15 | Deadline / phasing? | No hard deadline. A first release with create, freeze/unfreeze, limits, transaction view and ops view; closing a card can be in the same release. |

## Ops and compliance

| ID | Question it answers | Canonical answer |
|----|---------------------|------------------|
| D16 | Ops roles and permissions? | Support agent: view cards, freeze on customer request. Fraud analyst: freeze/unfreeze any card, view transactions. Compliance officer: read-only, full audit trail and exports. Nobody internal can create cards or raise limits for a customer. |
| D17 | Audit retention? | Audit records kept 7 years, immutable. |
| D18 | Data residency? | All data stored in the EU. |
