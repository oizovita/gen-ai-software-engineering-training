---
title: "Virtual Card Lifecycle — Software Requirements Specification"
template: srs
version: 1.5.0
status: draft
created: "2026-12-06"
updated: "2026-12-06"
sources:
  - BRIEF.md
---

# Virtual Card Lifecycle — Software Requirements Specification

## Table of Contents

- [Introduction](#introduction): purpose, scope, readers, how to read the requirement tables
- [Definitions](#definitions): shared nouns, roles, states, command classes, money and sync terms
- [References](#references): the brief and the source ids drawn from it
- [Overall description](#overall-description): context diagram, functions, user classes, card lifecycle, permission matrix
- [Functional requirements](#functional-requirements): commit and sync rules, reconciliation, create, freeze holds, limits, transactions, card details, close, staff view, audit, idempotency
- [Interface requirements](#interface-requirements): cardholder API, staff API, processor commands and webhooks, error codes
- [Quality requirements](#quality-requirements): performance, reliability, security, money exactness
- [Compliance requirements](#compliance-requirements): auditability, data boundaries, least privilege
- [Design constraints](#design-constraints): processor ownership of card numbers, money representation, configuration
- [Verification](#verification): environments, evidence, acceptance
- [Open questions](#open-questions): unresolved obligations and decisions with resolvers
- [Assumptions](#assumptions): every inferred decision, cited by requirement id
- [Revision history](#revision-history)

## Introduction

**Purpose.** This document is the requirements baseline for the Virtual Card Lifecycle feature of the digital bank. An engineering team, an AI coding agent, and an auditor use it to build and verify delivery. It states system behavior only; it contains no implementation code.

**Scope — the system does:**

- let a cardholder create a virtual card linked to one of the cardholder's accounts;
- let a cardholder freeze and unfreeze a card;
- let a cardholder set and change spending limits on a card;
- let a cardholder view a card's transactions;
- let a cardholder close a card permanently;
- let a cardholder see the card's number, CVV and expiry, so the card can be used (A-30);
- give support agents, fraud analysts and compliance officers a staff view: card lookup, card history, a full audit trail, and freezing a card on the customer's behalf;
- integrate with the external card issuing processor, which issues and stores card numbers.

**Scope — the system does not:** physical cards, PIN management, disputes and chargebacks, building the card processor (BR-14), customer notifications (OQ-9), and card renewal on expiry (OQ-8).

**Readers.** Backend and client engineers, AI coding agents, QA, security, compliance officers, and the baseline approver (OQ-1).

**How to read requirement tables.** Each row holds one atomic EARS clause with one `shall`, led by a bold handle. *Source* cites a brief item (`BR-n`), a stakeholder need (`SN-n`), and, when the brief does not fix the detail, an assumption (`A-n`) listed in [Assumptions](#assumptions). A row that cites an `A-n` is binding for this baseline, but the approver must confirm the assumption. *Verif.* is Test (T), Demonstration (D), Inspection (I), or Analysis (A).

## Definitions

| Term | Meaning |
|---|---|
| **Card Service** | The system this SRS specifies. It owns card lifecycle state, limits, freeze holds, the transaction view, and the audit trail. In every requirement, "the Card Service" is the acting system. |
| **Processor** | The external card issuing processor. It issues card numbers, stores PAN and CVV, authorizes transactions at the card network, and sends events to the Card Service. |
| **Core banking** | The bank's system of record for Accounts: owners, status, and currency. |
| **Identity provider** | The bank's authentication service for cardholders (login, step-up authentication) and staff (SSO with MFA, role groups). |
| **App** | The bank's mobile and web cardholder application. It calls the Cardholder API. |
| **Ops Console** | The internal staff application. It calls the Staff API. |
| **Card** | A virtual payment card record in the Card Service, linked to one Account and, after issuance, to one Processor card token. |
| **Account** | A bank account in core banking. A Card draws funds from its linked Account. |
| **Cardholder** | An authenticated end customer who owns the Card. |
| **Staff user** | An authenticated bank employee with one of the roles Support Agent, Fraud Analyst, or Compliance Officer. |
| **Card status** | One of `PENDING`, `ACTIVE`, `FROZEN`, `CLOSED`, `FAILED`. See [Card lifecycle](#card-lifecycle). |
| **Non-terminal Card** | A Card in status `PENDING`, `ACTIVE`, or `FROZEN`. `CLOSED` and `FAILED` are terminal. |
| **Freeze hold** | A record that blocks a Card. A Card with at least one active freeze hold is `FROZEN` (or stays `PENDING` until issuance). Each hold has an origin: `CARDHOLDER`, `BANK`, or `PROCESSOR`. |
| **Bank hold** | A freeze hold with origin `BANK`, placed by a Staff user. |
| **Processor hold** | A freeze hold with origin `PROCESSOR`, created when the Processor blocks a card without a Card Service request. |
| **Restrictive command** | A command that reduces what the card can do: add a freeze hold, close a Card. |
| **Permissive command** | A command that can widen what the card can do: remove the last freeze hold (unblock), change spending limits. |
| **Final result** | A Processor response that states success or a definitive rejection for a command. |
| **Indeterminate result** | A timeout, a transport error, or a Processor 5xx response. The command may or may not have taken effect. |
| **Pending operation** | The unconfirmed Processor command of a Card: `ISSUE`, `BLOCK`, `UNBLOCK`, `SET_LIMITS`, or `TERMINATE`. |
| **Sync state** | `IN_SYNC`, `RETRYING`, or `STUCK` (retries exhausted). |
| **Less restrictive** | The Processor allows more than the Card record: card unblocked while the Card is `FROZEN`; card usable while the Card is `CLOSED`; spend controls absent or higher than the effective limits. |
| **Spending limit** | A maximum spend for one window: `PER_TRANSACTION`, `DAILY`, `MONTHLY`. Null means no card-level limit. |
| **Effective limits** | The limits the Processor has confirmed. Requested limits that are not yet confirmed are not effective. |
| **Limit window** | A calendar day or calendar month in the IANA time zone `LIMIT_TIMEZONE`. |
| **Counted spend** | The spend in a limit window per the [spend counting rules](#spend-counting-rules). |
| **Money** | An exact amount: integer `amount_minor` in minor units plus an ISO 4217 `currency` code. |
| **PAN / CVV** | Full card number / card verification value. The Card Service never receives or stores either one. |
| **Card token** | The Processor's opaque identifier for a card. |
| **Secure display** | A Processor-hosted UI component that shows PAN, CVV and expiry to the cardholder directly from the Processor. |
| **Transaction** | A group of Processor events with one Processor transaction id. Type `PURCHASE` or `REFUND`. |
| **Decline category** | The cardholder-facing decline reason: `INSUFFICIENT_FUNDS`, `LIMIT_EXCEEDED`, `CARD_FROZEN`, `CARD_CLOSED`, `OTHER`. |
| **Audit event** | An append-only record of a state change, a rejected attempt, or sensitive data access. |
| **Operations alert** | A notification to the bank's on-call operations team through the bank's monitoring system. |
| **Quarantine list** | A store of valid Processor webhooks that name an unknown card token, kept for later processing. |
| **Security log** | The bank's security event log, monitored by the security team. |
| **Idempotency key** | A client-supplied unique string that makes a repeated mutating request return the first result without repeating the effect. |
| **Step-up authentication** | A fresh strong re-authentication of the cardholder by the identity provider. |
| **EARS** | Easy Approach to Requirements Syntax. |
| **MCC** | Merchant Category Code. |
| **p95 / p99** | 95th / 99th percentile over the measurement period. |

## References

| Id | Document | Version / date |
|---|---|---|
| REF-1 | [Feature brief: Virtual Card Lifecycle](../../../BRIEF.md) | As supplied, read 2026-12-06 |

No regulation, standard or contract was supplied. Applicable obligations are open questions OQ-2 to OQ-4. This baseline invents no regulatory clause.

**Source ids drawn from REF-1.**

| Id | Handle | Brief statement (paraphrased) |
|---|---|---|
| BR-1 | Create card | Cardholder creates a virtual card linked to one of the cardholder's accounts. |
| BR-2 | Freeze / unfreeze | Cardholder freezes and unfreezes a card. |
| BR-3 | Spending limits | Cardholder sets and changes spending limits on a card. |
| BR-4 | View transactions | Cardholder views the card's transactions. |
| BR-5 | Close card | Cardholder closes (terminates) a card for good. |
| BR-6 | Staff lookup | Operations and compliance staff look up a card and its history. |
| BR-7 | Who changed what | Staff see who changed what and when. |
| BR-8 | Freeze on behalf | Staff freeze a card on the customer's behalf, for example on suspected fraud. |
| BR-9 | Auditable changes | Every state change is auditable. |
| BR-10 | Data boundaries | Sensitive card data has clear boundaries. |
| BR-11 | Least privilege | Access follows least privilege. |
| BR-12 | Processor owns numbers | Card numbers are issued and stored by the external Processor; the bank integrates with it. |
| BR-13 | Exact money | Money amounts and limits are exact, with no floating-point rounding. |
| BR-14 | Out of scope | Physical cards, PIN management, disputes/chargebacks, and the processor itself are out of scope. |
| SN-1 | Cardholder self-service | Cardholders manage their own virtual cards in the App. |
| SN-2 | Support acts on behalf | Support agents help cardholders and act on their behalf. |
| SN-3 | Trustworthy audit | Compliance officers review activity and need a complete, trustworthy audit trail. |
| SN-4 | Fraud reaction | Fraud analysts react to suspicious activity on cards. |

## Overall description

### Context and boundaries

```mermaid
flowchart LR
  CH[Cardholder] --> APP[App]
  ST[Staff user] --> OPS[Ops Console]
  APP -->|Cardholder API| CS[Card Service]
  OPS -->|Staff API| CS
  CS -->|card commands, spend controls| PR[Processor]
  PR -->|webhooks: card status, transactions| CS
  APP -.->|secure display session: PAN, CVV, expiry| PR
  CB[Core banking] -->|Account owner, status, currency, closure events| CS
  APP -->|login, step-up| IDP[Identity provider]
  OPS -->|SSO + MFA| IDP
  CS --> AUD[(Audit store, append-only)]
  CS -->|hourly signed checkpoints| CHK[(Checkpoint store, not writable by Card Service)]
```

*The Card Service sits between the bank's apps and the Processor. Only the dotted line carries PAN or CVV, and that line bypasses the Card Service.*

### Functions in summary

| Function | Actor | Requirements |
|---|---|---|
| Command commit and Processor sync | System | FR-1 – FR-22 |
| Reconciliation | System | FR-23 – FR-29 |
| Create card | Cardholder | FR-30 – FR-43 |
| Freeze / unfreeze (freeze holds) | Cardholder, Support Agent, Fraud Analyst | FR-44 – FR-62 |
| Spending limits | Cardholder | FR-63 – FR-74 |
| View transactions | Cardholder, all staff roles | FR-75 – FR-88 |
| Card details (secure display) | Cardholder | FR-89 – FR-93 |
| Close card | Cardholder, System | FR-94 – FR-103 |
| Staff lookup and history | All staff roles | FR-104 – FR-110 |
| Audit trail | System, Compliance Officer | FR-111 – FR-126 |
| Concurrency and idempotency | System | FR-127 – FR-130 |

### User classes

| Class | Channel | Scope of access |
|---|---|---|
| Cardholder | App | Own cards only. |
| Support Agent | Ops Console | Read cards, transactions and audit events; place bank holds; remove bank holds placed with reason `CUSTOMER_REQUEST`. |
| Fraud Analyst | Ops Console | Read cards, transactions and audit events; place and remove any bank hold. |
| Compliance Officer | Ops Console | Read cards, transactions and audit events; export audit events; run the audit chain check. No mutation. |
| System | Internal | Processor sync, reconciliation, cascades from Account closure. |

### Card lifecycle

```mermaid
stateDiagram-v2
  [*] --> PENDING: cardholder creates card
  PENDING --> ACTIVE: issuance confirmed, no hold
  PENDING --> FROZEN: issuance confirmed, hold active
  PENDING --> FAILED: Processor rejects issuance
  PENDING --> CLOSED: Account closed
  ACTIVE --> FROZEN: first freeze hold added
  FROZEN --> ACTIVE: unblock confirmed for last hold
  ACTIVE --> CLOSED: close
  FROZEN --> CLOSED: close
  FAILED --> [*]
  CLOSED --> [*]
```

| From | To | Trigger | Actor |
|---|---|---|---|
| — | `PENDING` | Create request accepted | Cardholder |
| `PENDING` | `ACTIVE` | Processor confirms issuance; no active freeze hold | System |
| `PENDING` | `FROZEN` | Processor confirms issuance; a bank hold is active | System |
| `PENDING` | `FAILED` | Processor definitively rejects issuance | System |
| `PENDING` | `CLOSED` | Account closed | System |
| `ACTIVE` | `FROZEN` | First freeze hold added (restrictive; commits at once) | Cardholder, Support Agent, Fraud Analyst, Processor |
| `FROZEN` | `FROZEN` | A hold is added, or a hold is removed while another hold stays active | As for the hold |
| `FROZEN` | `ACTIVE` | Processor confirms the unblock for the last active hold (permissive) | As for the hold |
| `ACTIVE`, `FROZEN` | `CLOSED` | Cardholder close, Account closure, expiry, or Processor termination (restrictive; commits at once) | Cardholder, System, Processor |
| any other pair | — | — | Rejected with `INVALID_STATE_TRANSITION` |

### Permission matrix

| Action | Cardholder (own card) | Support Agent | Fraud Analyst | Compliance Officer |
|---|---|---|---|---|
| Create card | ✔ | ✘ | ✘ | ✘ |
| List own cards | ✔ | ✘ | ✘ | ✘ |
| Search cards | ✘ | ✔ | ✔ | ✔ |
| View card (masked) | ✔ | ✔ | ✔ | ✔ |
| Reveal PAN / CVV / expiry | ✔ via secure display | ✘ | ✘ | ✘ |
| Add / remove `CARDHOLDER` hold | ✔ | ✘ | ✘ | ✘ |
| Add bank hold | ✘ | ✔ | ✔ | ✘ |
| Remove bank hold placed with reason `CUSTOMER_REQUEST` | ✘ | ✔ | ✔ | ✘ |
| Remove bank hold placed with any other reason | ✘ | ✘ | ✔ | ✘ |
| Remove `PROCESSOR` hold | ✘ | ✘ | ✘ | ✘ |
| Set / change limits | ✔ | ✘ | ✘ | ✘ |
| View transactions | ✔ | ✔ | ✔ | ✔ |
| Close card | ✔ | ✘ | ✘ | ✘ |
| View audit events of a card | ✘ | ✔ | ✔ | ✔ |
| Export audit events / run chain check | ✘ | ✘ | ✘ | ✔ |

A Staff user may not change a Card that the Staff user owns as a customer (FR-59). Sources: BR-6, BR-8, BR-10, BR-11, SN-2 – SN-4, A-6, A-7, A-29. Staff create, limit change and close are open question OQ-6.

### Constraints, assumptions and dependencies

- The Processor issues and stores card numbers (BR-12). The Card Service depends on the Processor for issuance, blocking, spend controls, termination, secure display, and transaction events.
- The Card Service depends on core banking for Account data and closure events, and on the identity provider for cardholder and staff authentication.
- **Commit model (A-10).** Restrictive commands take effect in the Card record at once and are never reverted; the Card Service pushes them to the Processor until confirmed. Permissive commands take effect only after the Processor confirms them. This keeps a freeze or close from being lost or delayed by a Processor fault.
- All inferred decisions are in [Assumptions](#assumptions); unresolved items are in [Open questions](#open-questions).

## Functional requirements

### Command commit and Processor sync

| Id | Requirement | Source | Verif. |
|---|---|---|---|
| FR-1 | **Restrictive commit:** WHEN the Card Service accepts a restrictive command, the Card Service shall commit the local change before the Processor call. | BR-8, SN-4, A-10 | T |
| FR-2 | **Restrictive kept:** IF the Processor rejects or does not confirm a restrictive command, THEN the Card Service shall keep the local change. | BR-8, SN-4, A-10 | T |
| FR-3 | **Restrictive rejection alert:** IF the Processor definitively rejects a restrictive command, THEN the Card Service shall raise an operations alert. | SN-4, A-10 | T |
| FR-4 | **Permissive commit:** WHEN the Card Service accepts a permissive command, the Card Service shall commit the local change only after the Processor confirms the command. | BR-2, BR-3, A-10 | T |
| FR-5 | **Permissive rejection:** IF the Processor definitively rejects a permissive command, THEN the Card Service shall discard the requested change. | BR-12, A-10 | T |
| FR-6 | **Rejection audited:** WHEN the Processor definitively rejects any command, the Card Service shall write an audit event with outcome `REJECTED` and the Processor reason code. | BR-9 | T |
| FR-7 | **Pending marker:** WHILE a Processor command for a Card is unconfirmed, the Card Service shall show that command in the Card `pending_operation` field. | BR-12, A-10 | T |
| FR-8 | **One permissive command:** IF a permissive command arrives while another permissive command for the Card is unconfirmed, THEN the Card Service shall reject the command with `CARD_OPERATION_IN_PROGRESS`. | A-10 | T |
| FR-9 | **Restrictive always accepted:** WHILE a non-terminal Card has an unconfirmed command, the Card Service shall accept restrictive commands for that Card. | BR-8, SN-4, A-10 | T |
| FR-10 | **Block not queued:** WHEN a block command is due while an `UNBLOCK` command is unconfirmed, the Card Service shall send the block command at once. | SN-4, A-10 | T |
| FR-11 | **Unblock cancelled:** WHEN the Card Service sends a block command, the Card Service shall stop all retries of an unconfirmed `UNBLOCK` command for that Card. | SN-4, A-10 | T |
| FR-12 | **Retry:** WHILE a command has an indeterminate result, the Card Service shall retry the command per QR-9 with the same Processor idempotency key. | BR-12, A-10 | T |
| FR-13 | **Stuck state:** IF retries of a command reach the QR-9 limit, THEN the Card Service shall set the Card sync state to `STUCK`. | BR-12, A-10 | T |
| FR-14 | **Stuck alert:** WHEN a Card sync state becomes `STUCK`, the Card Service shall raise an operations alert. | BR-12, A-10 | T |
| FR-15 | **Command matching:** The Card Service shall match each Processor result and webhook to its command by the Processor idempotency key or command id. | BR-12, A-10 | T |
| FR-16 | **Stale status event:** IF a Processor card-status event is older than the last applied card-status event for the Card, THEN the Card Service shall ignore the event. | BR-12, A-10 | T |
| FR-17 | **Terminal event wins:** IF a stale Processor event reports termination or expiry, THEN the Card Service shall apply the event. | BR-5, A-10 | T |
| FR-18 | **Processor block:** WHEN the Processor reports a block that the Card Service did not request, the Card Service shall add a freeze hold with origin `PROCESSOR`. | BR-9, BR-12 | T |
| FR-19 | **Processor unblock:** WHEN the Processor reports an unblock that the Card Service did not request, the Card Service shall remove only holds with origin `PROCESSOR`. | BR-8, BR-12, A-10 | T |
| FR-20 | **Re-block:** IF the Processor reports an unrequested unblock while a `CARDHOLDER` or `BANK` hold is active, THEN the Card Service shall send a block command. | BR-8, SN-4 | T |
| FR-21 | **Re-block alert:** IF the Processor reports an unrequested unblock while a `CARDHOLDER` or `BANK` hold is active, THEN the Card Service shall raise an operations alert. | SN-4 | T |
| FR-22 | **Processor termination:** WHEN the Processor reports a card as terminated, the Card Service shall set status `CLOSED` with reason `PROCESSOR_TERMINATED`. | BR-5, BR-12 | T |

### Reconciliation

| Id | Requirement | Source | Verif. |
|---|---|---|---|
| FR-23 | **Daily reconciliation:** Every 24 hours, the Card Service shall compare status and spend controls with the Processor for each non-terminal Card or Card with an unconfirmed command. | BR-9, BR-12, A-22 | T |
| FR-24 | **Resend:** IF reconciliation finds the Processor less restrictive than the Card record, THEN the Card Service shall resend the matching restrictive command or spend controls. | BR-8, SN-4, A-22 | T |
| FR-25 | **Mismatch audit:** IF reconciliation finds any mismatch, THEN the Card Service shall write an audit event `RECONCILIATION_MISMATCH`. | BR-9, A-22 | T |
| FR-26 | **Mismatch alert:** IF reconciliation finds any mismatch, THEN the Card Service shall raise an operations alert. | BR-9, A-22 | T |
| FR-27 | **No loosening:** IF reconciliation finds the Processor more restrictive than the Card record, THEN the Card Service shall not change the Card record. | BR-9, A-22 | T |
| FR-28 | **Issuance lookup:** WHEN reconciliation finds a Processor card for the issuance key of a `PENDING` Card, the Card Service shall apply the issuance result per FR-38 – FR-40. | BR-1, A-22 | T |
| FR-29 | **Orphan card:** IF the Processor reports an issued card for a `FAILED` Card or a `CLOSED` Card, THEN the Card Service shall send a terminate command. | BR-5, BR-12, A-22 | T |

### Create card

| Id | Requirement | Source | Verif. |
|---|---|---|---|
| FR-30 | **Create request:** WHEN a cardholder submits a valid create request with an `account_id`, the Card Service shall create a Card in status `PENDING`. | BR-1 | T |
| FR-31 | **Account ownership:** IF the cardholder is not an owner of the Account, THEN the Card Service shall reject the request with `ACCOUNT_NOT_ELIGIBLE`. | BR-1, BR-11 | T |
| FR-32 | **Account status:** IF the Account status in core banking is not open and active, THEN the Card Service shall reject the request with `ACCOUNT_NOT_ELIGIBLE`. | BR-1, A-1 | T |
| FR-33 | **Card count cap:** IF the Account has `MAX_CARDS_PER_ACCOUNT` non-terminal Cards, THEN the Card Service shall reject the request with `CARD_LIMIT_REACHED`. | BR-1, A-2 | T |
| FR-34 | **Nickname length:** IF a nickname is present and not 1 to 30 Unicode characters, THEN the Card Service shall reject the request with `NICKNAME_INVALID`. | SN-1, A-3 | T |
| FR-35 | **Nickname digits:** IF a nickname contains 12 or more digits, THEN the Card Service shall reject the request with `NICKNAME_INVALID`. | BR-10, A-3 | T |
| FR-36 | **Card currency:** The Card Service shall set the Card currency equal to the Account currency at creation. | BR-1, BR-13 | T |
| FR-37 | **Issue at Processor:** WHEN the Card Service creates a Card, the Card Service shall send an issue-card command to the Processor. | BR-12 | T |
| FR-38 | **Store issuance data:** WHEN the Processor confirms issuance, the Card Service shall store the card token, last four digits, and card network. | BR-1, BR-12 | T |
| FR-39 | **Activate:** WHEN the Processor confirms issuance for a Card with no active freeze hold, the Card Service shall set status `ACTIVE`. | BR-1 | T |
| FR-40 | **Activate frozen:** WHEN the Processor confirms issuance for a Card with an active bank hold, the Card Service shall set status `FROZEN`. | BR-8, A-6 | T |
| FR-41 | **Issuance rejection:** IF the Processor definitively rejects issuance, THEN the Card Service shall set status `FAILED` with the Processor reason code. | BR-1 | T |
| FR-42 | **Issuance unknown:** IF the issue-card command has an indeterminate result, THEN the Card Service shall keep status `PENDING`. | BR-12, A-10 | T |
| FR-43 | **Initial limits:** The Card Service shall create every Card with all three spending limits set to null. | BR-3, A-4 | T |

### Freeze and unfreeze (freeze holds)

| Id | Requirement | Source | Verif. |
|---|---|---|---|
| FR-44 | **Hold model:** The Card Service shall represent every freeze as a freeze hold with an origin, reason code, creating actor, and creation time. | BR-2, BR-8, A-5 | I |
| FR-45 | **Frozen definition:** WHILE an issued, non-terminal Card has at least one active freeze hold, the Card Service shall keep the Card in status `FROZEN`. | BR-2, A-5 | T |
| FR-46 | **Cardholder freeze:** WHEN a cardholder freezes an `ACTIVE` or `FROZEN` Card without a `CARDHOLDER` hold, the Card Service shall add a `CARDHOLDER` hold. | BR-2 | T |
| FR-47 | **Repeated freeze:** IF a cardholder freezes a Card that has an active `CARDHOLDER` hold, THEN the Card Service shall return the current Card state. | BR-2, A-5 | T |
| FR-48 | **Freeze before issuance:** IF a cardholder freezes a `PENDING` Card, THEN the Card Service shall reject the request with `INVALID_STATE_TRANSITION`. | BR-2, A-5 | T |
| FR-49 | **Cardholder unfreeze:** WHEN a cardholder unfreezes a Card whose only active hold is the `CARDHOLDER` hold, the Card Service shall remove that hold. | BR-2 | T |
| FR-50 | **Bank hold blocks unfreeze:** IF a cardholder unfreezes a Card with an active `BANK` or `PROCESSOR` hold, THEN the Card Service shall reject the request with `BANK_HOLD_ACTIVE`. | BR-8, A-5 | T |
| FR-51 | **Unfreeze not frozen:** IF a cardholder unfreezes a Card without an active `CARDHOLDER` hold, THEN the Card Service shall return the current Card state. | BR-2, A-5 | T |
| FR-52 | **Hidden bank reason:** The Card Service shall not show a bank hold or processor hold reason code to the cardholder. | SN-4, A-8 | T |
| FR-53 | **Staff bank hold:** WHEN a Support Agent or Fraud Analyst places a bank hold on a non-terminal Card, the Card Service shall add a `BANK` hold. | BR-8, SN-2, SN-4 | T |
| FR-54 | **Bank hold reason:** IF a bank hold request has no reason code from `SUSPECTED_FRAUD`, `CUSTOMER_REQUEST`, `OTHER`, THEN the Card Service shall reject the request with `REASON_REQUIRED`. | BR-9, A-6 | T |
| FR-55 | **Bank hold note:** IF a bank hold request has no note of 10 to 500 characters, THEN the Card Service shall reject the request with `REASON_REQUIRED`. | BR-9, SN-3, A-6 | T |
| FR-56 | **Remove bank hold:** WHEN a permitted Staff user removes a bank hold, the Card Service shall end that hold with the removal note. | BR-8, A-6 | T |
| FR-57 | **Removal rights:** IF a Support Agent removes a bank hold not placed with reason `CUSTOMER_REQUEST`, THEN the Card Service shall reject the request with `FORBIDDEN`. | BR-11, A-6 | T |
| FR-58 | **Removal note:** IF a bank hold removal request has no note of 10 to 500 characters, THEN the Card Service shall reject the request with `REASON_REQUIRED`. | BR-9, SN-3, A-6 | T |
| FR-59 | **Own card:** IF a Staff user changes a Card that the Staff user owns, THEN the Card Service shall reject the request with `FORBIDDEN`. | BR-11, A-29 | T |
| FR-60 | **First hold blocks:** WHEN an issued Card gains its first active freeze hold, the Card Service shall send a block command to the Processor. | BR-2, BR-12 | T |
| FR-61 | **Other hold remains:** WHEN a freeze hold is removed while another freeze hold stays active, the Card Service shall end the removed hold without a Processor call. | BR-2, A-5 | T |
| FR-62 | **Last hold unblocks:** WHEN the last active freeze hold of a Card is removed, the Card Service shall handle the removal as a permissive `UNBLOCK` command. | BR-2, A-10 | T |

### Spending limits

| Id | Requirement | Source | Verif. |
|---|---|---|---|
| FR-63 | **Limit set:** WHEN a cardholder submits valid limits for an `ACTIVE` or `FROZEN` Card, the Card Service shall handle the change as a permissive `SET_LIMITS` command. | BR-3, A-4 | T |
| FR-64 | **Whole set:** The Card Service shall replace the `PER_TRANSACTION`, `DAILY` and `MONTHLY` limits together in one limit change. | BR-3, A-4 | T |
| FR-65 | **Positive amount:** IF a submitted limit `amount_minor` is not an integer from 1 to 9007199254740991, THEN the Card Service shall reject the request with `LIMIT_INVALID`. | BR-3, BR-13 | T |
| FR-66 | **Currency match:** IF a submitted limit currency differs from the Card currency, THEN the Card Service shall reject the request with `CURRENCY_MISMATCH`. | BR-13 | T |
| FR-67 | **Product maximum:** IF a submitted limit exceeds the product maximum for that window and currency, THEN the Card Service shall reject the request with `LIMIT_INVALID`. | BR-3, A-4 | T |
| FR-68 | **Per-transaction ≤ daily:** IF both limits are set and `PER_TRANSACTION` exceeds `DAILY`, THEN the Card Service shall reject the request with `LIMIT_INVALID`. | BR-3, A-4 | T |
| FR-69 | **Daily ≤ monthly:** IF both limits are set and `DAILY` exceeds `MONTHLY`, THEN the Card Service shall reject the request with `LIMIT_INVALID`. | BR-3, A-4 | T |
| FR-70 | **Send spend controls:** WHEN the Card Service accepts a limit change, the Card Service shall send the new spend controls to the Processor. | BR-3, BR-12, A-9 | T |
| FR-71 | **Controls match limits:** The Card Service shall keep Processor spend controls equal to the effective limits of every issued non-terminal Card. | BR-3, A-9 | T |
| FR-72 | **Lowered limit:** WHEN a cardholder lowers a limit below the counted spend of the current window, the Card Service shall accept the change. | BR-3, A-4 | T |
| FR-73 | **Remaining amount:** For each set limit, the Card Service shall return counted spend and remaining amount, where remaining is max(0, limit − counted spend). | BR-3, BR-13, A-4 | T |
| FR-74 | **Counting rules:** The Card Service shall compute counted spend per the spend counting rules table. | BR-3, A-4, OQ-5 | T |

#### Spend counting rules

The Processor enforces limits at authorization (DC-4). The Card Service computes counted spend for display and for reconciliation with these rules (A-4); OQ-5 decides which rule wins if the Processor counts differently.

| Event | Effect on counted spend |
|---|---|
| Approved authorization | Add the billing amount in Card currency, in the window of the authorization time. |
| Incremental authorization | Add the increment, in the window of the original authorization. |
| Full or partial reversal | Subtract the reversed amount, from the window of the original authorization. |
| Authorization expired by the Processor | Subtract the remaining authorized amount, from the window of the original authorization. |
| Settlement equal to the authorized amount | No change. |
| Settlement different from the authorized amount | Replace the Transaction's counted amount with the settled amount, in the window of the original authorization. |
| Settlement without a prior authorization (force post) | Add the settled amount, in the window of the settlement time. |
| Refund | No change. |
| Declined authorization | No change. |

The window of a timestamp is its local calendar date (or month) in `LIMIT_TIMEZONE` under IANA rules, which covers daylight-saving changes. The billing amount in Card currency is the Processor-reported amount; the Card Service does no currency conversion.

### View transactions

| Id | Requirement | Source | Verif. |
|---|---|---|---|
| FR-75 | **Ingest events:** WHEN the Processor sends a transaction event, the Card Service shall store the event against the Card identified by the card token. | BR-4, BR-12 | T |
| FR-76 | **Idempotent ingest:** IF the Card Service receives a Processor event id that it already stored, THEN the Card Service shall acknowledge the event without a second effect. | BR-4, A-10 | T |
| FR-77 | **Grouping:** The Card Service shall group authorization, incremental, reversal, expiry and settlement events into one Transaction by Processor transaction id. | BR-4 | T |
| FR-78 | **Transaction status:** The Card Service shall derive Transaction status as one of `PENDING`, `SETTLED`, `DECLINED`, `REVERSED`, `EXPIRED`. | BR-4, A-11 | T |
| FR-79 | **Out-of-order events:** IF events for one Transaction arrive out of order, THEN the Card Service shall derive status by Processor event timestamp. | BR-4, A-11 | T |
| FR-80 | **Partial reversal:** WHEN a partial reversal arrives for a `PENDING` Transaction, the Card Service shall keep status `PENDING` with the reduced amount. | BR-4, A-11 | T |
| FR-81 | **Amount fields:** The Card Service shall return `amount` as the current billing amount, plus `authorized_amount` and `original_amount` in merchant currency when different. | BR-4, BR-13, A-11 | T |
| FR-82 | **Other fields:** The Card Service shall return for each Transaction its id, type, status, merchant name, MCC, and event timestamps. | BR-4 | T |
| FR-83 | **Order and paging:** The Card Service shall return Transactions newest first, in cursor-paged sets of 1 to 100 items, default 25. | BR-4, A-12 | T |
| FR-84 | **Filters:** WHEN a request contains a date range or status filter, the Card Service shall return only matching Transactions. | BR-4, A-12 | T |
| FR-85 | **Cardholder decline text:** WHEN the Card Service returns a `DECLINED` Transaction to a cardholder, the Card Service shall show the decline category only. | BR-10, A-11 | T |
| FR-86 | **Staff decline code:** WHEN the Card Service returns a `DECLINED` Transaction to a Staff user, the Card Service shall show the raw Processor decline code. | BR-6, SN-4 | T |
| FR-87 | **Closed card history:** WHILE a Card is `CLOSED`, the Card Service shall keep the Card and its Transactions readable to the cardholder and to Staff users. | BR-4, BR-6, A-13 | T |
| FR-88 | **Late events:** WHILE a Card is `CLOSED`, the Card Service shall ingest Transaction events for authorizations made before closure. | BR-4, BR-5, A-13 | T |

`amount` is the settled amount for a `SETTLED` Transaction, and the authorized amount minus reversals otherwise. A refund arrives as its own Transaction of type `REFUND` (A-11).

### Card details (secure display)

| Id | Requirement | Source | Verif. |
|---|---|---|---|
| FR-89 | **Display session:** WHEN a cardholder requests card details for an `ACTIVE` or `FROZEN` Card, the Card Service shall return a Processor secure display session token. | BR-10, BR-12, A-30 | T |
| FR-90 | **Session binding:** The Card Service shall request each session token bound to one Card and one cardholder, single-use, and valid for at most 60 seconds. | BR-10, A-30, OQ-15 | T |
| FR-91 | **Step-up:** IF the cardholder has not passed step-up authentication within `STEP_UP_WINDOW`, THEN the Card Service shall reject the request with `STEP_UP_REQUIRED`. | BR-10, A-14 | T |
| FR-92 | **Reveal audited:** WHEN the Card Service issues a secure display session token, the Card Service shall write an audit event `CARD_DETAILS_REVEALED`. | BR-9, BR-10 | T |
| FR-93 | **No staff reveal:** The Card Service shall not issue a secure display session token to any Staff user. | BR-10, BR-11, A-7 | T |

### Close card

| Id | Requirement | Source | Verif. |
|---|---|---|---|
| FR-94 | **Cardholder close:** WHEN a cardholder closes an `ACTIVE` or `FROZEN` Card with `confirm` set to true, the Card Service shall set status `CLOSED`. | BR-5 | T |
| FR-95 | **Confirm flag:** IF a close request does not have `confirm` set to true, THEN the Card Service shall reject the request with `CONFIRMATION_REQUIRED`. | BR-5, A-15 | T |
| FR-96 | **Close under bank hold:** WHILE a Card has an active bank hold, the Card Service shall accept a valid cardholder close request. | BR-5, A-15 | T |
| FR-97 | **Close before issuance:** IF a cardholder closes a `PENDING` Card, THEN the Card Service shall reject the request with `INVALID_STATE_TRANSITION`. | BR-5, A-15 | T |
| FR-98 | **Terminate at Processor:** WHEN an issued Card becomes `CLOSED` by a Card Service decision, the Card Service shall send a terminate command to the Processor. | BR-5, BR-12 | T |
| FR-99 | **Cancel permissive:** WHEN a Card becomes `CLOSED`, the Card Service shall cancel every unconfirmed permissive command for that Card. | BR-5, A-10 | T |
| FR-100 | **Close reasons:** The Card Service shall record the close reason as one of `CARDHOLDER_REQUEST`, `ACCOUNT_CLOSED`, `EXPIRED`, `PROCESSOR_TERMINATED`. | BR-5, BR-9, A-16, A-17 | I |
| FR-101 | **Terminal state:** IF any actor requests a mutation on a `CLOSED` or `FAILED` Card, THEN the Card Service shall reject the request with `INVALID_STATE_TRANSITION`. | BR-5 | T |
| FR-102 | **Account cascade:** WHEN core banking reports an Account as closed, the Card Service shall set every non-terminal Card on that Account to `CLOSED`. | BR-5, A-16 | T |
| FR-103 | **Expiry:** WHEN the Processor reports a Card as expired, the Card Service shall set status `CLOSED` with reason `EXPIRED`. | BR-5, A-17 | T |

A `PENDING` Card closed by the Account cascade (FR-102) has no card token yet. If the Processor later confirms its issuance, FR-29 terminates the orphan card.

### Staff lookup and history

| Id | Requirement | Source | Verif. |
|---|---|---|---|
| FR-104 | **Search keys:** The Card Service shall let a Staff user search Cards by card id, customer id, account id, or customer id plus last four digits. | BR-6, A-18 | T |
| FR-105 | **No PAN search:** The Card Service shall not accept a full PAN as a search key. | BR-10, BR-12 | T |
| FR-106 | **Card detail:** The Card Service shall return to a Staff user the Card status, holds, limits, pending operation, sync state, Account id, owner, and status history. | BR-6 | T |
| FR-107 | **Masked display:** The Card Service shall identify a Card to Staff users only by card id, network, and last four digits. | BR-10, BR-11 | T |
| FR-108 | **Audit timeline:** The Card Service shall return to a Staff user the audit events of one Card in sequence order. | BR-6, BR-7 | T |
| FR-109 | **Staff reads audited:** WHEN a Staff user reads any Staff API resource, the Card Service shall write an audit event `STAFF_DATA_VIEWED`. | BR-11, SN-3, A-19 | T |
| FR-110 | **Fail closed:** IF the Card Service cannot write the audit event for a Staff read, THEN the Card Service shall return an error without the data. | BR-11, SN-3, A-19 | T |

### Audit trail

| Id | Requirement | Source | Verif. |
|---|---|---|---|
| FR-111 | **Audit every change:** WHEN any Card status, freeze hold, or limit changes, the Card Service shall write one audit event. | BR-7, BR-9 | T |
| FR-112 | **Atomic audit:** IF the Card Service cannot write the audit event for a change, THEN the Card Service shall not commit the change. | BR-9, SN-3 | T |
| FR-113 | **Audit fields:** The Card Service shall record in every audit event the fields in the audit event fields table. | BR-7, SN-3 | I |
| FR-114 | **On behalf of:** WHEN a Staff user changes a Card, the Card Service shall record the card owner customer id in `on_behalf_of`. | BR-7, BR-8, SN-2 | T |
| FR-115 | **Before and after:** The Card Service shall record the before value and the after value of every changed field in the audit event. | BR-7 | T |
| FR-116 | **Rejected attempts:** WHEN the Card Service rejects a mutation for permission or state reasons, the Card Service shall write an audit event with outcome `REJECTED`. | BR-9, SN-3, A-19 | T |
| FR-117 | **Processor results:** WHEN the Card Service receives a final result for a Processor command, the Card Service shall write an audit event with that result. | BR-9, BR-12 | T |
| FR-118 | **Append-only:** The Card Service shall not offer any operation that updates or deletes an audit event. | BR-9, SN-3 | I, T |
| FR-119 | **Sequence:** The Card Service shall give each audit event a gap-free, increasing sequence number `seq` across the whole audit store. | SN-3, A-20 | T |
| FR-120 | **Hash chain:** The Card Service shall set each event `hash` to SHA-256 of the RFC 8785 canonical JSON of the event without `hash`. | SN-3, A-20 | T |
| FR-121 | **Chain start:** The Card Service shall set `prev_hash` of the first audit event to 64 zero characters. | SN-3, A-20 | T |
| FR-122 | **Checkpoint:** The Card Service shall write a signed checkpoint of the latest `seq` and `hash` every hour to a store that the Card Service cannot modify. | SN-3, A-20 | T, I |
| FR-123 | **Chain check:** WHEN a Compliance Officer requests a chain check for a `seq` range, the Card Service shall report every gap, hash mismatch, and checkpoint mismatch. | SN-3, A-20 | T |
| FR-124 | **Audit export:** WHEN a Compliance Officer requests an export for a time range, the Card Service shall return all matching audit events as JSON Lines. | SN-3, A-21 | T |
| FR-125 | **Export audited:** WHEN the Card Service produces an audit export, the Card Service shall write an audit event `AUDIT_EXPORTED`. | BR-9, BR-11 | T |
| FR-126 | **Audit retention:** The Card Service shall retain every audit event for at least `AUDIT_RETENTION`. | BR-9, OQ-3 | I |

#### Audit event fields

| Field | Content |
|---|---|
| `event_id` | Unique id (UUID). |
| `seq` | Gap-free sequence number (FR-119). |
| `occurred_at` | UTC timestamp, millisecond precision, from the Card Service clock. |
| `processor_event_at` | Processor event timestamp, when the event comes from the Processor; otherwise null. |
| `actor_type` | `CARDHOLDER`, `SUPPORT_AGENT`, `FRAUD_ANALYST`, `COMPLIANCE_OFFICER`, `SYSTEM`, `PROCESSOR`. |
| `actor_id` | Customer id, staff id, or system component name. |
| `on_behalf_of` | Card owner customer id when the actor is staff; otherwise null. |
| `action` | For example `CARD_CREATED`, `CARD_ACTIVATED`, `CARD_FAILED`, `HOLD_ADDED`, `HOLD_REMOVED`, `LIMITS_CHANGED`, `CARD_CLOSED`, `PROCESSOR_RESULT`, `CARD_DETAILS_REVEALED`, `STAFF_DATA_VIEWED`, `AUDIT_EXPORTED`, `RECONCILIATION_MISMATCH`. |
| `outcome` | `SUCCEEDED`, `REJECTED`, `PENDING`. |
| `card_id`, `account_id` | Subject identifiers. |
| `before`, `after` | Changed fields and values. Never PAN, CVV or expiry. |
| `reason_code`, `note` | When the action needs a reason. |
| `channel` | `APP`, `OPS_CONSOLE`, `PROCESSOR_WEBHOOK`, `SYSTEM_JOB`. |
| `request_id`, `idempotency_key` | Correlation identifiers. |
| `client_ip`, `user_agent` | For cardholder and staff requests (A-19). |
| `prev_hash`, `hash` | Hash chain (FR-120, FR-121). |

### Concurrency and idempotency

| Id | Requirement | Source | Verif. |
|---|---|---|---|
| FR-127 | **Optimistic concurrency:** IF a mutating request carries a Card `version` that differs from the stored version, THEN the Card Service shall reject the request with `VERSION_CONFLICT`. | BR-9, A-23 | T |
| FR-128 | **Key required:** IF a mutating request on either API has no `Idempotency-Key` header, THEN the Card Service shall reject the request with `IDEMPOTENCY_KEY_REQUIRED`. | A-23 | T |
| FR-129 | **Idempotent replay:** WHEN the same actor repeats a method and path with a key seen within `IDEMPOTENCY_TTL`, the Card Service shall return the first response. | BR-12, A-23 | T |
| FR-130 | **Key reuse mismatch:** IF a reused idempotency key arrives with a different request body, THEN the Card Service shall reject the request with `IDEMPOTENCY_KEY_REUSED`. | A-23 | T |

Restrictive commands carry no `version` check (A-23), so a stale client can always freeze or close.

### Data requirements

| Entity | Fields (minimum) |
|---|---|
| Card | `card_id` (UUID), `owner_customer_id`, `account_id`, `processor_card_token`, `issuance_idempotency_key`, `network`, `last4`, `nickname`, `currency`, `status`, `close_reason`, `pending_operation`, `sync_state`, `last_operation_error`, `version` (integer), `created_at`, `updated_at`, `closed_at`. Never PAN, CVV or expiry. |
| FreezeHold | `hold_id`, `card_id`, `origin` (`CARDHOLDER`, `BANK`, `PROCESSOR`), `reason_code`, `note`, `created_by`, `created_at`, `removal_pending`, `removed_by`, `removed_at`, `removal_note`. |
| CardLimits | `card_id`, effective `per_transaction`, `daily`, `monthly` (each Money or null), `requested` set while `SET_LIMITS` is pending, `effective_at`. |
| Transaction | `transaction_id`, `card_id`, `processor_transaction_id`, `type`, `status`, `amount`, `authorized_amount`, `original_amount` (Money), `merchant_name`, `mcc`, `decline_code`, `authorized_at`, `settled_at`, events list. |
| AuditEvent | See [Audit event fields](#audit-event-fields). |

## Interface requirements

### Cardholder API (App → Card Service)

REST over HTTPS, JSON bodies, version prefix `/v1` (A-24). Every mutating request carries an `Idempotency-Key` header. Every request runs as the authenticated cardholder.

| Method and path | Purpose | Requirements |
|---|---|---|
| `POST /v1/cards` `{account_id, nickname?}` | Create card | FR-30 – FR-43 |
| `GET /v1/cards?account_id&status` | List own cards | SN-1 |
| `GET /v1/cards/{card_id}` | Card detail with effective and requested limits, remaining amounts, `pending_operation`, freeze state | FR-7, FR-73 |
| `POST /v1/cards/{card_id}/freeze` | Add `CARDHOLDER` hold | FR-46 – FR-48 |
| `POST /v1/cards/{card_id}/unfreeze` | Remove `CARDHOLDER` hold | FR-49 – FR-51 |
| `PUT /v1/cards/{card_id}/limits` `{per_transaction, daily, monthly, version}` | Replace limits | FR-63 – FR-74 |
| `GET /v1/cards/{card_id}/transactions?cursor&limit&from&to&status` | Transaction list | FR-77 – FR-85 |
| `POST /v1/cards/{card_id}/secure-display-session` | Reveal details through the Processor | FR-89 – FR-92 |
| `POST /v1/cards/{card_id}/close` `{confirm}` | Close card | FR-94 – FR-97 |

### Staff API (Ops Console → Card Service)

| Method and path | Purpose | Roles |
|---|---|---|
| `GET /v1/ops/cards?card_id|customer_id|account_id|customer_id+last4` | Search | All staff |
| `GET /v1/ops/cards/{card_id}` | Card detail and status history | All staff |
| `GET /v1/ops/cards/{card_id}/transactions` | Transactions with raw decline codes | All staff |
| `GET /v1/ops/cards/{card_id}/audit-events` | Audit timeline | All staff |
| `POST /v1/ops/cards/{card_id}/holds` `{reason_code, note}` | Place bank hold | Support Agent, Fraud Analyst |
| `POST /v1/ops/cards/{card_id}/holds/{hold_id}/remove` `{note}` | Remove bank hold | Per permission matrix |
| `GET /v1/ops/audit-events/export?from&to&card_id?` | Audit export (JSON Lines) | Compliance Officer |
| `POST /v1/ops/audit-events/chain-check` `{from_seq, to_seq}` | Hash chain check | Compliance Officer |

| Id | Requirement | Source | Verif. |
|---|---|---|---|
| IR-1 | **Cardholder auth:** The Card Service shall accept Cardholder API requests only with a valid access token from the identity provider. | BR-11 | T |
| IR-2 | **Ownership check:** IF a cardholder requests a Card that the cardholder does not own, THEN the Card Service shall return `CARD_NOT_FOUND`. | BR-10, BR-11, A-25 | T |
| IR-3 | **Staff auth:** The Card Service shall accept Staff API requests only with a valid staff SSO token that proves MFA. | BR-11, A-26 | T |
| IR-4 | **Role check:** IF a Staff user calls an operation outside the user's role per the permission matrix, THEN the Card Service shall return `FORBIDDEN`. | BR-11 | T |
| IR-5 | **Money format:** The Card Service shall encode every Money value as `{"amount_minor": <integer>, "currency": "<ISO 4217>"}`. | BR-13 | T |
| IR-6 | **Timestamps:** The Card Service shall encode every timestamp as RFC 3339 in UTC. | BR-7, A-24 | T |
| IR-7 | **Error body:** The Card Service shall return every error as `{code, message, request_id}` with the HTTP status in the error code table. | A-24 | T |
| IR-8 | **Effective response:** WHEN a command takes full effect before the response, the Card Service shall return HTTP 200, or HTTP 201 for create. | A-24 | T |
| IR-9 | **Pending response:** WHEN a command waits for Processor confirmation, the Card Service shall return HTTP 202 with the Card and its `pending_operation`. | A-10, A-24 | T |

### Processor interface (Card Service ↔ Processor)

| Id | Requirement | Source | Verif. |
|---|---|---|---|
| IR-10 | **Outbound commands:** The Card Service shall call the Processor for issue card, block, unblock, set spend controls, terminate, and create secure display session. | BR-12 | T |
| IR-11 | **Outbound idempotency:** The Card Service shall send a unique idempotency key with every Processor command that changes state. | BR-12, A-10 | T |
| IR-12 | **Outbound timeout:** IF a Processor call has no response within `PROCESSOR_TIMEOUT`, THEN the Card Service shall treat the result as indeterminate. | BR-12, A-10 | T |
| IR-13 | **Webhook signature:** IF a Processor webhook fails signature verification, THEN the Card Service shall reject the webhook with HTTP 401. | BR-10, BR-12, A-31 | T |
| IR-14 | **Webhook replay:** IF a Processor webhook signed timestamp is older than `WEBHOOK_REPLAY_WINDOW`, THEN the Card Service shall reject the webhook with HTTP 401. | BR-10, A-31 | T |
| IR-15 | **Security log:** WHEN the Card Service rejects a Processor webhook, the Card Service shall write an entry to the security log. | BR-10, A-31 | T |
| IR-16 | **Webhook ack:** WHEN the Card Service stores a valid Processor webhook, the Card Service shall acknowledge the webhook with HTTP 2xx. | BR-12 | T |
| IR-17 | **Unknown card token:** IF a valid Processor webhook names an unknown card token, THEN the Card Service shall store the webhook in the quarantine list. | BR-9, BR-12, A-31 | T |
| IR-18 | **Quarantine alert:** WHEN the Card Service stores a webhook in the quarantine list, the Card Service shall raise an operations alert. | BR-9, A-31 | T |
| IR-19 | **Quarantine replay:** WHEN the Card Service stores a new card token, the Card Service shall process the quarantined webhooks for that token. | BR-4, A-31 | T |
| IR-20 | **No PAN in payloads:** IF a Processor payload contains a PAN or CVV field, THEN the Card Service shall discard that field before any storage or logging. | BR-10 | T |
| IR-21 | **Core banking read:** The Card Service shall read Account ownership, status and currency from core banking for each create request. | BR-1 | T |
| IR-22 | **Account closure feed:** The Card Service shall consume Account closure events from core banking. | BR-5, A-16 | T |

Create card exchange:

```mermaid
sequenceDiagram
  participant App
  participant CS as Card Service
  participant CB as Core banking
  participant PR as Processor
  App->>CS: POST /v1/cards (Idempotency-Key)
  CS->>CB: get Account owner, status, currency
  CB-->>CS: eligible
  CS->>CS: Card PENDING + audit CARD_CREATED
  CS->>PR: issue card (issuance idempotency key)
  alt confirmed within PROCESSOR_TIMEOUT
    PR-->>CS: card token, last4, network
    CS->>CS: Card ACTIVE + audit CARD_ACTIVATED
    CS-->>App: 201 Card ACTIVE
  else indeterminate
    CS-->>App: 202 Card PENDING, pending_operation ISSUE
    CS->>PR: retry with same key (FR-12)
  end
```

Bank hold on suspected fraud (restrictive, commits at once):

```mermaid
sequenceDiagram
  participant FA as Fraud Analyst
  participant OPS as Ops Console
  participant CS as Card Service
  participant PR as Processor
  FA->>OPS: freeze card, SUSPECTED_FRAUD, note
  OPS->>CS: POST /v1/ops/cards/{id}/holds (Idempotency-Key)
  CS->>CS: add BANK hold, status FROZEN, audit HOLD_ADDED
  CS->>PR: block card (sent at once, FR-10)
  alt confirmed
    PR-->>CS: confirmed
    CS-->>OPS: 200 Card FROZEN
  else rejected or indeterminate
    CS-->>OPS: 202 Card FROZEN, pending_operation BLOCK
    Note over CS: hold kept (FR-2), retry, alert (FR-3)
  end
  Note over CS: cardholder unfreeze now returns BANK_HOLD_ACTIVE
```

### Error codes

| Code | HTTP | Meaning |
|---|---|---|
| `CARD_NOT_FOUND` | 404 | Card does not exist or the caller does not own it. |
| `ACCOUNT_NOT_ELIGIBLE` | 422 | Account not owned, not open, or not active. |
| `CARD_LIMIT_REACHED` | 422 | Account has `MAX_CARDS_PER_ACCOUNT` non-terminal Cards. |
| `NICKNAME_INVALID` | 422 | Nickname length or digit rule failed. |
| `INVALID_STATE_TRANSITION` | 409 | Transition not in the lifecycle table. |
| `CARD_OPERATION_IN_PROGRESS` | 409 | A permissive command is unconfirmed. |
| `VERSION_CONFLICT` | 409 | Stale `version`. |
| `BANK_HOLD_ACTIVE` | 409 | Cardholder unfreeze blocked by a bank or processor hold. |
| `LIMIT_INVALID` | 422 | Limit value, range, or ordering rule failed. |
| `CURRENCY_MISMATCH` | 422 | Limit currency differs from Card currency. |
| `REASON_REQUIRED` | 422 | Missing or invalid reason code or note. |
| `CONFIRMATION_REQUIRED` | 422 | Close without `confirm: true`. |
| `IDEMPOTENCY_KEY_REQUIRED` | 400 | Mutating request without `Idempotency-Key`. |
| `IDEMPOTENCY_KEY_REUSED` | 422 | Same key, different body. |
| `STEP_UP_REQUIRED` | 401 | Fresh step-up authentication needed. |
| `FORBIDDEN` | 403 | Role or ownership rule forbids the action. |
| `PROCESSOR_REJECTED` | 502 | Processor definitively refused a permissive command within the request. |

## Quality requirements

All numeric bounds and protocol versions below are proposals (A-27) until the approver confirms them.

| Id | Requirement | Source | Verif. |
|---|---|---|---|
| QR-1 | **Read latency:** The Card Service shall answer read requests within 300 ms at p95, measured at the API gateway over 24 hours. | SN-1, A-27 | T |
| QR-2 | **Mutation latency:** The Card Service shall answer mutating requests, including the Processor call, within 2 s at p95 over 24 hours. | SN-1, A-27 | T |
| QR-3 | **Bank hold effect:** WHEN a Staff user places a bank hold, the Card Service shall obtain Processor block confirmation within 60 s at p99. | SN-4, A-27 | T |
| QR-4 | **Transaction freshness:** WHEN the Card Service receives a Processor transaction event, the Card Service shall make the Transaction readable within 10 s at p95. | BR-4, A-27 | T |
| QR-5 | **Availability:** The Card Service shall have monthly availability of at least 99.9% for the Cardholder API and the Staff API. | SN-1, A-27 | A |
| QR-6 | **Audit durability:** The Card Service shall lose zero committed audit events in a single-zone failure. | BR-9, SN-3, A-27 | A, T |
| QR-7 | **Throughput:** The Card Service shall process 200 Processor webhook events per second within the QR-4 bound. | BR-4, A-27 | T |
| QR-8 | **Clock:** The Card Service shall keep server clocks within 100 ms of UTC by NTP. | BR-7, A-27 | I |
| QR-9 | **Retry policy:** The Card Service shall retry indeterminate Processor commands with exponential backoff from 1 s to 5 min, for at most 24 hours. | BR-12, A-27 | T |
| QR-10 | **Transport security:** The Card Service shall accept connections only over TLS 1.2 or later. | BR-10, A-27 | T |
| QR-11 | **Encryption at rest:** The Card Service shall encrypt every data store, including the audit store, at rest. | BR-10 | I |
| QR-12 | **Log hygiene:** The Card Service shall not write PAN, CVV, expiry, access tokens, or secure display tokens to any log. | BR-10 | T, I |
| QR-13 | **Exact arithmetic:** The Card Service shall do all Money arithmetic in integer minor units. | BR-13 | I, T |
| QR-14 | **Currency exponent:** The Card Service shall use the ISO 4217 minor-unit exponent of each currency to validate and display amounts. | BR-13 | T |
| QR-15 | **No float in API:** IF a request contains a Money amount that is not a JSON integer, THEN the Card Service shall reject the request with `LIMIT_INVALID`. | BR-13 | T |
| QR-16 | **Accessibility:** The App shall meet WCAG 2.2 AA on every card management screen. | SN-1, A-28 | T |

## Compliance requirements

The brief names no regulation (OQ-2 – OQ-4). Each row below traces to the brief's own constraints, not to an invented clause.

| Id | Requirement | Source | Verif. |
|---|---|---|---|
| CR-1 | **Complete audit:** The Card Service shall write an audit event for every state change of a Card, freeze hold, or limit. | BR-9 | T, A |
| CR-2 | **Attributable audit:** The Card Service shall attribute every audit event to one authenticated actor or to a named system component. | BR-7, BR-9 | T |
| CR-3 | **Tamper-evident audit:** The Card Service shall detect any change, deletion, or insertion of audit events by chain and checkpoint verification. | SN-3, A-20 | T |
| CR-4 | **PAN boundary:** The Card Service shall not store, log, or transmit PAN or CVV. | BR-10, BR-12 | I, A |
| CR-5 | **Role-based access:** The Card Service shall grant each role only the operations in the permission matrix. | BR-11 | T |
| CR-6 | **Access reviewable:** The Card Service shall record every Staff user read of card data as an audit event. | BR-11, SN-3, A-19 | T |
| CR-7 | **Role assignment source:** The Card Service shall read staff roles only from identity provider group membership. | BR-11, A-26 | I |
| CR-8 | **Separation of duties:** The Card Service shall not grant any staff role both audit export and bank hold permissions. | BR-11, A-7 | I |

## Design constraints

| Id | Constraint | Source | Verif. |
|---|---|---|---|
| DC-1 | **Processor owns PAN:** Card numbers come from the Processor. The Card Service stores only the card token, network and last four digits. | BR-12, BR-10 | I |
| DC-2 | **Secure display:** Cardholder PAN, CVV and expiry reach the App only through the Processor secure display component. | BR-10, BR-12 | I |
| DC-3 | **Money type:** Money is integer minor units plus ISO 4217 currency in storage, API, and events. No floating-point type holds a Money value. | BR-13 | I |
| DC-4 | **Processor enforces spend:** Authorization-time limit enforcement happens at the Processor through its spend controls. | A-9, OQ-5 | I, T |
| DC-5 | **Configuration:** The parameters below are configuration, not code constants. | A-2, A-4, A-10, A-14, A-23, A-31 | I |

| Parameter | Proposed default | Source |
|---|---|---|
| `MAX_CARDS_PER_ACCOUNT` | 5 | A-2 |
| `PRODUCT_MAX_PER_TRANSACTION` / `_DAILY` / `_MONTHLY` | Set by product per currency; no default | A-4, OQ-7 |
| `LIMIT_TIMEZONE` | The bank's home time zone (IANA name) | A-4, OQ-7 |
| `STEP_UP_WINDOW` | 5 minutes | A-14 |
| `PROCESSOR_TIMEOUT` | 10 s | A-10 |
| `WEBHOOK_REPLAY_WINDOW` | 5 minutes | A-31 |
| `IDEMPOTENCY_TTL` | 24 hours | A-23 |
| `AUDIT_RETENTION` | No deletion until OQ-3 resolves | OQ-3 |

## Verification

| Item | Baseline |
|---|---|
| Environments | Unit and contract tests in CI; integration tests against the Processor sandbox; a staging environment with a stub Processor that can inject timeouts, rejections, unrequested blocks and unblocks, duplicate, stale, and out-of-order webhooks. |
| Method per requirement | The *Verif.* column of each table. Each Test (T) maps to at least one automated test named by requirement id. |
| Mandatory negative tests | Every `IF … THEN` row; every error code; every forbidden cell of the permission matrix; every rejected lifecycle transition. |
| Race tests | Bank hold during a pending unblock; bank hold during a pending limit change; close during a pending limit change; Processor unblock during a bank hold; Account closure of a `PENDING` Card followed by late issuance. |
| Money tests | Boundary tests at 0, 1, product maximum, product maximum + 1, and 9007199254740991 minor units, for currencies with exponent 0, 2 and 3; every row of the spend counting rules. |
| Data boundary evidence | A log and database scan in staging, after a full test run, that finds no PAN, CVV or expiry pattern (CR-4, QR-12). |
| Audit evidence | A test report that shows one audit event per state change across the full lifecycle, plus chain checks that pass on intact data and fail on a changed, deleted, and inserted event (FR-119 – FR-123). |
| Traceability evidence | A matrix from requirement id to test id and latest result, kept with the release record. |
| Performance evidence | Load test reports for QR-1 – QR-4 and QR-7. |
| Acceptance | The approver named in OQ-1 accepts the release against this baseline. Evidence location is open (OQ-10). |

## Open questions

Each question is deferred to the named resolver; revisit before the baseline moves to `final`.

| Id | Question | Resolver | Blocks |
|---|---|---|---|
| OQ-1 | Who approves this baseline and accepts delivery? | Product owner | Final status |
| OQ-2 | Which regulations and standards apply (for example card-data security standards, payment services rules, data protection law)? | Compliance, with versions | Compliance requirements |
| OQ-3 | What is the required retention period for audit events and transactions? | Compliance, with its source | FR-126 |
| OQ-4 | Does strong customer authentication apply to freeze, unfreeze, limit change, close, or card details? | Compliance | FR-91 scope |
| OQ-5 | Does the Processor support per-window spend controls with the spend counting rules, or does it need an authorization webhook? | Engineering, from Processor documentation | FR-70 – FR-74, DC-4 |
| OQ-6 | May support agents create cards, change limits, or close cards on a customer's behalf? | Product and compliance | Permission matrix |
| OQ-7 | What are the product maximum limits per currency, and which time zone defines limit windows? | Product | FR-67, A-4 |
| OQ-8 | Should an expiring card renew automatically? | Product | FR-103 |
| OQ-9 | Which card events notify the cardholder, and must a fraud bank hold notify the cardholder? | Product and fraud | Scope |
| OQ-10 | Where is verification evidence kept, and what does the auditor ask to see? | Compliance | Verification |
| OQ-11 | Do joint accounts or authorized users exist, and may a non-primary holder create or see cards? | Product | FR-31, IR-2 |
| OQ-12 | How does the Processor treat refunds and settlements on frozen or closed cards, and where does the money go? | Engineering and finance | FR-88 |
| OQ-13 | Does a four-eyes rule apply to removing a `SUSPECTED_FRAUD` bank hold? | Fraud and compliance | FR-56 |
| OQ-14 | Which staff action resolves a Card whose sync state is `STUCK` (for example a `PENDING` Card after 24 hours of retries)? | Operations and engineering | FR-13, FR-14 |
| OQ-15 | Can the Processor bind secure display tokens to card and cardholder with a 60-second single-use lifetime? | Engineering, from Processor documentation | FR-90 |
| OQ-16 | May support agents see the reason code of a `SUSPECTED_FRAUD` bank hold (tipping-off risk)? | Fraud and compliance | FR-106 |
| OQ-17 | What happens to cards when an Account is blocked or restricted but not closed? | Product and compliance | FR-102 |

## Assumptions

Each assumption is binding for this baseline until the approver confirms or replaces it.

| Id | Assumption | Affects |
|---|---|---|
| A-1 | Only an open, active Account is eligible for a new card. | FR-32 |
| A-2 | Up to 5 non-terminal cards per Account. | FR-33, DC-5 |
| A-3 | Cards carry an optional 1–30 character nickname with fewer than 12 digits, so a nickname cannot hold a card number. | FR-34, FR-35 |
| A-4 | Three limit windows (per transaction, calendar day, calendar month); null means no card-level limit; ordering rules; product maximums; the spend counting rules; limit changes are permissive. | FR-43, FR-63 – FR-74 |
| A-5 | Freeze is modelled as holds with origins; a bank or processor hold blocks cardholder unfreeze; repeated freeze and unfreeze are no-ops; no cardholder freeze before issuance. | FR-44 – FR-51, FR-61 |
| A-6 | Bank hold reason codes, a mandatory 10–500 character note, removal rights tied to the placement reason, and bank holds on `PENDING` Cards. | FR-40, FR-53 – FR-58, permission matrix |
| A-7 | No staff role sees PAN, CVV or expiry; Compliance Officer is read-only, which separates audit export from bank hold duties. | FR-93, CR-8 |
| A-8 | The cardholder sees that a bank hold exists, not its reason. | FR-52 |
| A-9 | The Processor enforces limits through spend controls. | FR-70, FR-71, DC-4 |
| A-10 | The commit model (restrictive at once, permissive on confirmation); Processor commands are idempotent, time out after 10 s, retry on indeterminate results; one permissive command at a time; stale status events ignored. | FR-1 – FR-22, FR-42, FR-62, FR-99, IR-9, IR-11, IR-12 |
| A-11 | Transaction status set, partial reversal handling, amount fields, refunds as separate Transactions, and decline categories mapped from Processor codes by configuration. | FR-78 – FR-81, FR-85 |
| A-12 | Paging and filter defaults. | FR-83, FR-84 |
| A-13 | Closed cards and their transactions stay readable; late events are ingested. | FR-87, FR-88 |
| A-14 | Revealing card details needs step-up authentication within 5 minutes. | FR-91 |
| A-15 | Close needs an explicit confirm flag, is allowed under a bank hold, and is not allowed before issuance. | FR-95 – FR-97 |
| A-16 | Account closure closes its non-terminal cards, fed by core banking closure events. | FR-100, FR-102, IR-22 |
| A-17 | Card expiry closes the card; no renewal. | FR-100, FR-103 |
| A-18 | Staff search keys. | FR-104 |
| A-19 | All staff reads and all rejected attempts are audited, staff reads fail closed, and client IP and user agent are recorded. | FR-109, FR-110, FR-116, CR-6 |
| A-20 | Tamper evidence: one global gap-free sequence, SHA-256 over RFC 8785 canonical JSON, a zero genesis hash, hourly signed checkpoints outside Card Service write access. | FR-119 – FR-123, CR-3 |
| A-21 | Audit export format is JSON Lines. | FR-124 |
| A-22 | Reconciliation runs every 24 hours, resends restrictive state when the Processor is less restrictive, and otherwise only reports. | FR-23 – FR-29 |
| A-23 | Optimistic concurrency by `version` on permissive commands only; idempotency keys required on both APIs, scoped per actor, method and path, kept 24 hours. | FR-127 – FR-130 |
| A-24 | REST/JSON API style, `/v1` prefix, RFC 3339 timestamps, error body shape, HTTP 200/201/202 semantics. | Interface requirements |
| A-25 | Not-owned cards return not found, to prevent card enumeration. | IR-2 |
| A-26 | Staff authenticate through SSO with MFA; roles come from identity provider groups. | IR-3, CR-7 |
| A-27 | All numeric performance, durability, availability, retry and clock bounds, and the TLS version. | QR-1 – QR-10 |
| A-28 | WCAG 2.2 AA applies to the App. | QR-16 |
| A-29 | Staff may not change cards they own as customers; the identity provider links staff ids to customer ids. | FR-59 |
| A-30 | Cardholders must see card number, CVV and expiry to use a virtual card, through Processor secure display with a bound, short-lived token. | Scope, FR-89 – FR-90 |
| A-31 | Webhook rejection with HTTP 401, a 5-minute replay window, security logging, and a quarantine list replayed when the card token becomes known. | IR-13 – IR-19 |

## Revision history

| Version | Date | Change | Approver |
|---|---|---|---|
| 0.1 | 2026-12-06 | First draft from REF-1, produced headless; assumptions and open questions listed; revised after rubric, fresh-reader and domain reviews. | Pending (OQ-1) |
