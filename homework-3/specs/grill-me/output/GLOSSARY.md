# Glossary

## Cards

- **Card**: a Visa virtual debit card issued through the Processor and linked to exactly one Account for its whole life. Avoid: "virtual account", "token".
- **Cardholder**: the customer a Card belongs to. They must be an owner of the linked Account.
- **Account**: an EUR e-money account held in the core ledger. A Card spends its balance directly; nothing is held on the Card.
- **Card state**: `PENDING` (issuance requested, not yet confirmed by the Processor), `ACTIVE`, or `CLOSED` (terminal). "Frozen" is *not* a state.
- **Freeze hold**: a record that freezes a Card. Its source is `CARDHOLDER` or `BANK`. A Card is **frozen** while it has at least one active Freeze hold. A Cardholder can lift only `CARDHOLDER` holds. Avoid: "block" and "suspend". Use those only for Account status or Processor status.
- **Close reason**: why a Card was closed: `CARDHOLDER_REQUEST`, `FRAUD`, `EXPIRED`, `ACCOUNT_CLOSED`, `ISSUE_FAILED`, `PROCESSOR`.
- **Card cap**: the maximum of 5 non-closed Cards per customer, across all of their Accounts.

## Limits

- **Limit**: a per-transaction, daily or monthly spending maximum on a Card, in euro cents.
- **Limit ceiling**: the bank-configured maximum a Cardholder may set a Limit to.
- **Limit window**: the calendar day or calendar month in Europe/Dublin time that a daily or monthly Limit applies to.
- **Limit usage**: the sum counted against a Limit window. Approved Authorisations add to it. Reversals and expiries give it back. Clearing differences adjust it. Refunds don't change it.

## Payments

- **Processor**: the external card issuing processor. It stores PAN and CVV and calls our webhooks.
- **Card token**: the Processor's identifier for a Card. It is the only card identifier we exchange with the Processor. It is not a PAN.
- **Authorisation**: a real-time request from the Processor asking us to approve or decline a payment attempt.
- **Authorisation decision**: our `APPROVE` or `DECLINE` (with a decline reason) answer to an Authorisation.
- **Authorisation hold**: the funds reservation placed in the ledger for an approved Authorisation. Not to be confused with a Freeze hold.
- **Clearing**: the Processor's notice that a merchant captured an Authorisation, possibly for a different amount. It settles the Authorisation hold.
- **Force-post**: a Clearing with no prior Authorisation.
- **Reversal**: a full or partial cancellation of an Authorisation before Clearing.
- **Refund**: money returned by a merchant to the Card's Account.
- **Stand-in**: the Processor deciding an Authorisation alone, using pushed Controls, when we don't answer within 1.5 s.
- **Controls**: the Card status and Limits we mirror to the Processor for Stand-in.
- **Display session**: a short-lived Processor token that lets the Processor's iframe/SDK show full card details to the Cardholder.

## Access and audit

- **Actor**: who performed an action: a Cardholder, a Staff member (support agent, fraud analyst, compliance officer), or a System component (e.g. `system:processor`).
- **Step-up (SCA)**: a fresh PSD2 strong customer authentication, required within the last 5 minutes for actions that increase risk.
- **Audit entry**: an immutable record of a state-changing command, an access denial, a staff read or a card-details reveal. Audit entries are delivered to the central audit store.
- **Outbox**: the table in which Audit entries and domain events are written in the same transaction as a change, before being relayed.
