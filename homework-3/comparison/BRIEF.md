# Feature brief: Virtual Card Lifecycle

> This is the only project input every tool receives. It is written the way a product owner would hand
> it over: goals and constraints, no solution design. Do not edit it between runs.

## What we want

Cardholders of our digital bank should be able to manage **virtual payment cards** themselves in the
mobile/web app:

- create a virtual card linked to one of their accounts;
- freeze and unfreeze a card;
- set and change spending limits on a card;
- view the card's transactions;
- close (terminate) a card for good.

Internal **operations and compliance** staff need their own view of the same cards: look up a card and
its history, see who changed what and when, and freeze a card on the customer's behalf (for example on
suspected fraud).

## Stakeholders

- **Cardholders** (end-users of the app).
- **Support agents**: help cardholders, act on their behalf.
- **Compliance officers**: review activity, need a complete and trustworthy audit trail.
- **Fraud analysts**: react to suspicious activity on cards.

## Constraints

- We are a **regulated** financial institution. Every state change must be auditable, sensitive card
  data must have clear boundaries, and access must follow least privilege.
- Card numbers are issued and stored by an external **card issuing processor**; we integrate with it.
- Money amounts and limits must be exact (no floating-point rounding).

## Out of scope

Physical cards, card PIN management, disputes/chargebacks, and building the card processor itself.

## What we need from you

A **specification** of this feature that an engineering team (and an AI coding agent) could implement
without guessing. Do not write implementation code.
