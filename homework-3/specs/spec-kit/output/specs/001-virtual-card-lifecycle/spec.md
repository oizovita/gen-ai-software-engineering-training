# Feature Specification: Virtual Card Lifecycle

**Feature Branch**: `001-virtual-card-lifecycle`

**Created**: 2026-12-06

**Status**: Draft

**Input**: User description: "Read BRIEF.md and write the specification it asks for." (source: `BRIEF.md` —
self-service virtual card lifecycle for cardholders plus an operations/compliance view of the same cards)

## Clarifications

### Session 2026-12-06

- Q: Which actions may internal staff perform on a customer's card? → A: Support agent: view
  cards, freeze on customer request. Fraud analyst: freeze/unfreeze any card, view transactions.
  Compliance officer: read-only, full audit trail and exports. Nobody internal can create cards or
  raise limits for a customer.
- Q: How are full card details handled and shown to the cardholder? → A: A third-party card issuing
  processor issues and holds the full card number and security code; it accepts requests to create,
  freeze, unfreeze, and close cards and set spending controls, and sends signed event notifications
  (authorizations, clearings, card status). We receive only a card token, last four digits, and
  expiry. Full card details are shown to the cardholder only through the processor's
  PCI-compliant secure display component embedded in our app.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Create a virtual card (Priority: P1)

A cardholder opens the app, chooses one of their eligible accounts, optionally gives the card a
nickname and initial spending limits, and requests a new virtual card. Once the card issuing
processor confirms issuance, the card appears in their card list as Active, showing only its
masked number (last four digits), expiry month/year, nickname, linked account, and limits.

**Why this priority**: Without a card nothing else in the feature has a subject. Creating a card
alone already delivers value (the cardholder gets a spendable card).

**Independent Test**: Sign in as a cardholder with one open account, create a card, and verify it
is shown as Active, linked to that account, with an audit record of the creation.

**Acceptance Scenarios**:

1. **Given** a cardholder with an open account they own and fewer than the maximum number of
   non-closed cards on it, **When** they request a new virtual card for that account, **Then** a
   card is created in status Pending Issuance, and becomes Active once the processor confirms it.
2. **Given** a card creation request, **When** the processor rejects issuance, **Then** the card
   ends in status Issuance Failed, the cardholder sees a clear failure message, and no Active
   card exists.
3. **Given** a card creation request, **When** the client submits the same request twice (e.g.
   network retry), **Then** exactly one card is created.
4. **Given** an account that is not open or not owned by the cardholder, **When** they request a
   card for it, **Then** the request is rejected and the rejection is audited.
5. **Given** an account that already has the maximum number of non-closed cards, **When** the
   cardholder requests another card, **Then** the request is rejected with a message stating
   the limit.

---

### User Story 2 - See full card details securely (Priority: P1)

A cardholder wants to pay online with their new virtual card. They open the card, re-authenticate,
and the full card number, expiry, and security code are shown in a secure display provided by the
card issuing processor. Our bank's systems never receive or see those details.

**Why this priority**: A virtual card cannot be used for online purchases unless the cardholder
can see its details; without this story a created card has no practical value.

**Independent Test**: Create a card, request to view its details, re-authenticate, and verify the
details appear in the processor's secure display, that a reveal event is audited, and that no
full card number or security code appears anywhere in our records.

**Acceptance Scenarios**:

1. **Given** an Active card owned by the cardholder, **When** they request to view full details
   and pass re-authentication, **Then** the details are shown in the processor's secure display and
   the reveal is audited (who, which card, when — never the details themselves).
2. **Given** a failed or cancelled re-authentication, **When** the cardholder requests details,
   **Then** nothing is shown and the failed attempt is audited.
3. **Given** a card that is Frozen, Closed, Expired, Pending Issuance, or Issuance Failed,
   **When** the cardholder requests full details, **Then** the request is refused with the reason.
4. **Given** any staff role, **When** they view a card, **Then** no option to reveal full card
   details exists.
5. **Given** the details are on screen, **When** 60 seconds pass or the cardholder leaves the
   screen, **Then** the details are hidden and must be requested again.

---

### User Story 3 - Freeze and unfreeze a card (Priority: P1)

A cardholder who misplaced their device or sees an unfamiliar charge freezes their card
instantly. While frozen, new purchases are declined. Later they unfreeze it and it works again.

**Why this priority**: Freezing is the primary self-service safety control and the most common
reason customers would otherwise call support.

**Independent Test**: Freeze an Active card, attempt a purchase (declined), unfreeze, attempt a
purchase (approved, subject to limits); verify both changes are audited.

**Acceptance Scenarios**:

1. **Given** an Active card, **When** the cardholder freezes it, **Then** after processor
   confirmation the card shows as Frozen and new authorizations are declined.
2. **Given** a card frozen only by a cardholder hold, **When** the cardholder unfreezes it,
   **Then** after processor confirmation the card returns to Active.
3. **Given** a card that also has a bank hold, **When** the cardholder removes their own hold,
   **Then** the card stays Frozen and the cardholder is told the bank has frozen the card and how
   to contact support.
4. **Given** an Active card, **When** the cardholder requests a freeze and the processor does not
   respond in time, **Then** the card is shown as "Freeze in progress", the system keeps retrying,
   and the cardholder is never told the freeze succeeded until it is confirmed.
5. **Given** a Frozen card, **When** the cardholder requests a freeze again, **Then** no duplicate
   state change occurs (the request is still audited).

---

### User Story 4 - Fraud analyst freezes and unfreezes a card (Priority: P1)

A fraud analyst receives an alert about suspicious activity. They search for the card, see its
current state, holds, limits, and transactions, and place a bank hold with a mandatory reason.
The cardholder cannot lift a bank hold. Once the investigation is done, the analyst lifts it.

**Why this priority**: The brief names fraud response as a core operational need, and a regulated
bank must be able to stop a compromised card immediately.

**Independent Test**: As a fraud analyst, look up a card, place a bank hold with a reason, and
verify the card is Frozen, the cardholder cannot unfreeze it, and the audit trail shows the
analyst, the reason, and the time; then lift it and verify the card is Active again.

**Acceptance Scenarios**:

1. **Given** a fraud analyst, **When** they search by cardholder identifier, internal card
   identifier, linked account, or last four digits with cardholder name or identifier, **Then**
   they see the matching cards with masked numbers only.
2. **Given** an Active or Frozen card of any cardholder, **When** a fraud analyst places a bank
   hold with a reason, **Then** after processor confirmation the card is Frozen and the audit
   record names the analyst and the reason.
3. **Given** a card with a bank hold, **When** the cardholder tries to unfreeze it, **Then** the
   bank hold remains and the attempt is audited.
4. **Given** a card with a bank hold, **When** a fraud analyst lifts it with a reason, **Then** the
   card returns to Active unless a cardholder hold also exists.
5. **Given** a bank hold whose processor outcome is unknown, **When** retries are exhausted,
   **Then** the case is escalated to the fraud operations queue and the analyst sees it as
   unconfirmed — never as successful.
6. **Given** a fraud analyst, **When** they view a card, **Then** they can see its transactions
   but cannot create cards, change limits, or close the card.

---

### User Story 5 - Set and change spending limits (Priority: P2)

A cardholder sets a per-transaction limit, a daily limit, and a monthly limit on a card (e.g. a
low limit on a card used for subscriptions), and changes them later.

**Why this priority**: Limits are a key control the brief asks for, but a card is usable and
safe (via freeze) without custom limits.

**Independent Test**: Set limits on an Active card, attempt purchases just under and just over
each limit, and verify approvals/declines and audit records showing old and new values.

**Acceptance Scenarios**:

1. **Given** an Active or Frozen card, **When** the cardholder sets a daily limit of 150.00 in the
   card currency, **Then** after processor confirmation the new limit is shown and audited with
   the previous value.
2. **Given** a daily limit of 150.00 and 100.00 already spent today, **When** a 50.01 purchase is
   attempted, **Then** it is declined; a 50.00 purchase would be approved.
3. **Given** a limit input with more decimal places than the currency allows (e.g. 10.005 EUR),
   a zero or negative amount, or an amount above the product maximum, **When** submitted,
   **Then** it is rejected with a specific message and never rounded.
4. **Given** a per-transaction limit higher than the daily limit, **When** submitted, **Then** it
   is rejected as inconsistent.
5. **Given** a Closed card, **When** any limit change is attempted, **Then** it is rejected.
6. **Given** any staff role, **When** they view a card, **Then** no option to set, change, or
   remove limits exists.

---

### User Story 6 - View card transactions (Priority: P2)

A cardholder opens a card and sees its transactions, newest first, with date and time, merchant,
amount and currency, and status. They can filter by date range.

**Why this priority**: Needed to spot fraud and understand spending, but the card lifecycle
controls work without it.

**Independent Test**: Make purchases, a refund, and a declined attempt on a card; verify each
appears with the correct status and exact amounts.

**Acceptance Scenarios**:

1. **Given** a card with transactions, **When** the cardholder opens it, **Then** they see
   transactions newest first with timestamp, merchant name, amount, currency, and status
   (Pending, Settled, Declined, Reversed, Refunded).
2. **Given** an authorization later followed by a clearing, **When** displayed, **Then** it appears
   as one transaction that moves from Pending to Settled, showing the final cleared amount.
3. **Given** a transaction made in a foreign currency, **When** displayed, **Then** both the
   original amount/currency and the amount in the account currency are shown once known.
4. **Given** a declined transaction, **When** displayed, **Then** a cardholder-friendly decline
   category is shown (e.g. "Card frozen", "Limit exceeded").
5. **Given** a Closed card, **When** the cardholder views it, **Then** its past transactions are
   still visible for the retention period.
6. **Given** a card belonging to someone else, **When** a cardholder attempts to view its
   transactions, **Then** access is denied and audited.

---

### User Story 7 - Close a card permanently (Priority: P2)

A cardholder no longer needs a card and closes it. They are warned the action is permanent and
must confirm. The card can never be used, reopened, or changed again.

**Why this priority**: Required for a complete lifecycle and data hygiene, but less frequent than
freeze or limits.

**Independent Test**: Close an Active card, verify new authorizations are declined, it cannot be
unfrozen or changed, and it remains visible as Closed with its history.

**Acceptance Scenarios**:

1. **Given** an Active, Frozen (including bank-held), or Expired card, **When** the cardholder
   confirms closing it after a strong re-authentication, **Then** after processor confirmation the
   card is Closed.
2. **Given** a Closed card, **When** any freeze, unfreeze, limit change, detail reveal, or reopen is
   attempted, **Then** it is rejected.
3. **Given** a card with pending authorizations, **When** it is closed, **Then** the cardholder is
   told that pending transactions may still settle and refunds will still be credited to the
   linked account.
4. **Given** a close request whose processor outcome is unknown, **When** displayed, **Then** the
   card shows "Closing in progress" and is treated as unusable for new actions while the outcome
   is resolved.
5. **Given** any staff role, **When** they view a card, **Then** no option to close it exists.

---

### User Story 8 - Compliance reviews and exports a card's audit trail (Priority: P2)

A compliance officer looks up a card and reviews every change ever made to it — who, in which
role, on whose behalf, what changed from what to what, why, when, and whether it succeeded — as
well as which staff members viewed it and when full details were revealed to the cardholder. They
export the result for a regulator or internal review.

**Why this priority**: Mandatory for a regulated institution; depends on audit records produced
by the other stories.

**Independent Test**: Perform a sequence of cardholder and staff actions on a card, then verify
the compliance view shows each one in order with all required fields, the export contains the
same events, and no role can edit or delete any entry.

**Acceptance Scenarios**:

1. **Given** a card with history, **When** a compliance officer opens its audit trail, **Then**
   all events appear in chronological order with actor, role, on-behalf-of, action, previous
   value, new value, reason, timestamp (UTC), correlation identifier, and outcome.
2. **Given** an audit trail, **When** a compliance officer filters by card, cardholder, date range,
   actor, or action type, **Then** only matching events are shown.
3. **Given** a filtered audit trail, **When** a compliance officer exports it, **Then** they receive
   a file containing exactly the displayed events and fields, with no full card numbers or
   security codes, and the export itself is audited.
4. **Given** any user including administrators, **When** they attempt to modify or delete an audit
   record through the application, **Then** no such capability exists.
5. **Given** a compliance officer, **When** they view a card, **Then** no option to freeze,
   unfreeze, change limits, create, or close exists.

---

### User Story 9 - Support agent freezes a card on the customer's request (Priority: P3)

A cardholder calls support because they cannot access the app and want their card stopped. A
support agent verifies the caller, finds their cards, and freezes the requested card with a
reason. The cardholder can later unfreeze it themselves in the app.

**Why this priority**: Covers customers who cannot self-serve; the core flows exist without it.

**Independent Test**: As a support agent, find a cardholder's card, freeze it with a reason, and
verify the audit record names the agent and the cardholder on whose behalf they acted; verify the
agent has no unfreeze, limit, create, close, or transaction view options.

**Acceptance Scenarios**:

1. **Given** a support agent, **When** they look up a cardholder, **Then** they see that
   cardholder's cards with masked numbers, state, holds and their origin, limits, and nickname.
2. **Given** an Active card, **When** a support agent freezes it on the customer's request with a
   reason, **Then** a cardholder hold is placed, and the audit record names the agent, the
   cardholder on whose behalf they acted, and the reason.
3. **Given** a card frozen by a support agent on the customer's request, **When** the cardholder
   unfreezes it in the app, **Then** the card returns to Active (unless a bank hold exists).
4. **Given** a support agent, **When** they attempt to unfreeze, change limits, create, close a
   card, or view transactions, **Then** the action is unavailable and any direct attempt is
   rejected and audited.

---

### Edge Cases

- **Concurrent changes**: Two limit changes for the same card submitted at the same time — the
  system processes them one at a time; the second is evaluated against the result of the first
  and is rejected if it was based on a stale value, with a message to refresh.
- **Operation already in progress**: While a non-freeze operation (create, unfreeze, limit change,
  close) is awaiting processor confirmation, further non-freeze operations on that card are
  rejected with "operation in progress". A freeze (cardholder or bank hold) is always accepted.
- **Freeze vs. close race**: If a close and a freeze are both requested, the card ends Closed;
  both requests are audited.
- **Processor unreachable**: State-changing requests are not reported as successful; the card
  shows the confirmed state plus an in-progress indicator. Unresolved operations are reconciled
  and, if still unresolved after the reconciliation window, flagged to operations.
- **Processor reports a status change we did not request** (e.g. the processor itself suspends
  or closes a card): our card state is updated to match, the event is audited with the processor
  as actor, and the cardholder is notified.
- **Event notification fails authenticity check**: It is rejected, has no effect on any card or
  transaction, and is reported to operations as a security event.
- **Duplicate or out-of-order event notifications**: Each event affects state at most once; an
  older event never overwrites a newer state (e.g. a late "authorized" never reverts a "settled"
  transaction).
- **Local and processor state diverge** (e.g. processor reports Frozen, we show Active): the
  divergence is detected by reconciliation, reported to operations, and recorded in the audit
  trail; the more restrictive state is shown to the cardholder until resolved.
- **Linked account closed or blocked**: No new cards can be created on it; existing cards on it
  cannot be unfrozen or have limits raised.
- **Limit lowered below today's spend**: Allowed; it applies only to future authorizations.
- **Card expiry**: An expired card is shown as Expired and cannot be unfrozen, revealed, or have
  limits changed; it can still be closed. (Renewal is out of scope.)
- **Compromised card under bank hold**: Remains Frozen until a fraud analyst lifts the hold or the
  cardholder closes it; no internal role can close it.
- **Refund after close**: Refunds to a Closed card are credited to the linked account and appear
  in the closed card's transaction list.
- **Session or role change mid-action**: Permissions are evaluated at the moment the action is
  executed, not when the screen was loaded.
- **Bank hold while cardholder hold exists**: The card stays Frozen until both holds are lifted.

## Requirements *(mandatory)*

### Functional Requirements

**Card creation**

- **FR-001**: Cardholders MUST be able to request a virtual card linked to an account they own
  and that is open. No internal role may create a card.
- **FR-002**: The system MUST limit each account to a maximum number of non-closed virtual cards
  (default: 5, configurable by the bank) and reject requests beyond it.
- **FR-003**: Cardholders MAY give a card a nickname (up to 30 characters) and initial limits at
  creation; nicknames MUST NOT contain digit sequences that look like a card number (13 or more
  consecutive digits).
- **FR-004**: The system MUST treat a card as Active only after the card issuing processor confirms
  issuance; until then it is Pending Issuance; if the processor rejects issuance it is Issuance
  Failed (terminal).
- **FR-005**: Repeated submission of the same creation request MUST NOT create more than one card.
- **FR-006**: The card's currency MUST be the linked account's currency.

**Card lifecycle states**

- **FR-007**: A card MUST be in exactly one of: Pending Issuance, Active, Frozen, Closed,
  Issuance Failed, Expired. Allowed transitions are only:

  | From | To | Trigger |
  |------|----|---------|
  | Pending Issuance | Active | Processor confirms issuance |
  | Pending Issuance | Issuance Failed | Processor rejects issuance |
  | Active | Frozen | First freeze hold placed (cardholder or bank) |
  | Frozen | Active | Last freeze hold lifted |
  | Active, Frozen | Closed | Close confirmed by processor |
  | Active, Frozen | Expired | Card passes its expiry date |
  | Expired | Closed | Close confirmed by processor |

- **FR-008**: Closed and Issuance Failed MUST be terminal: no transition out of them is allowed.
- **FR-009**: Any request for a transition not in FR-007 MUST be rejected with a clear reason and
  audited.
- **FR-010**: A card MUST track freeze holds separately by origin (cardholder hold, bank hold); the
  card is Frozen while at least one hold exists.
- **FR-011**: The system MUST NOT report a state change as complete until the processor confirms
  it; while unconfirmed the card MUST show an in-progress indicator.
- **FR-012**: For freezes (cardholder or bank hold) with an unknown processor outcome, the system
  MUST keep retrying and, if not confirmed within 5 minutes, escalate to the fraud operations
  queue.

**Freeze / unfreeze**

- **FR-013**: Cardholders MUST be able to place and lift a cardholder hold on their own Active or
  Frozen cards.
- **FR-014**: Support agents MUST be able to place a cardholder hold on a cardholder's card at the
  cardholder's request, with a mandatory reason; support agents MUST NOT be able to lift any hold.
- **FR-015**: Fraud analysts MUST be able to place and lift bank holds on any card, with a
  mandatory reason. Fraud analysts MUST NOT lift a cardholder hold.
- **FR-016**: Cardholders MUST NOT be able to lift a bank hold; when a bank hold exists, the
  cardholder MUST see that the card is frozen by the bank and how to contact support, without
  disclosing the internal reason.
- **FR-017**: The cardholder MUST be notified whenever a hold is placed or lifted on their card by
  staff, and whenever the processor changes the card's status without a request from us.

**Spending limits**

- **FR-018**: Cardholders MUST be able to set, change, and remove a per-transaction limit, a daily
  limit, and a monthly limit on each of their Active or Frozen cards. No internal role may set,
  change, or remove limits.
- **FR-019**: Limit amounts MUST be exact amounts in the card currency, greater than zero, with no
  more decimal places than the currency allows, and not above the bank's product maximum for that
  limit type; invalid inputs MUST be rejected, never rounded.
- **FR-020**: A per-transaction limit MUST NOT exceed the daily limit, and a daily limit MUST NOT
  exceed the monthly limit, when both are set.
- **FR-021**: When a limit is removed, the bank's product maximum for that limit type applies.
- **FR-022**: Daily limits MUST reset at 00:00 and monthly limits on the 1st of the calendar month,
  both in the bank's reference time zone, which MUST be shown to the cardholder next to the limit.
- **FR-023**: A limit change MUST apply only to authorizations after the processor confirms it.

**Transactions**

- **FR-024**: Cardholders MUST be able to view the transactions of their own cards (including
  Closed ones), newest first, filterable by date range, showing timestamp, merchant name, amount,
  currency, status, and, for foreign-currency transactions, the original amount and currency.
- **FR-025**: Transactions MUST be built from the processor's authorization and clearing events;
  an authorization and its clearing MUST be shown as one transaction whose status moves from
  Pending to Settled, with the cleared amount as the final amount.
- **FR-026**: Declined attempts MUST be listed with a cardholder-friendly decline category.
- **FR-027**: Transaction amounts MUST be displayed exactly as received from the processor, with
  no recalculation that could introduce rounding.

**Closing**

- **FR-028**: Cardholders MUST be able to close their own Active, Frozen (including bank-held), or
  Expired cards after an explicit confirmation that the action is permanent and a strong
  re-authentication. No internal role may close a card.
- **FR-029**: After closure, refunds to the card MUST still be credited to the linked account and
  shown in the card's transaction list.

**Full card details**

- **FR-030**: Cardholders MUST be able to view the full card number, expiry, and security code of
  their own Active cards only through the processor's secure display component, after strong
  re-authentication.
- **FR-031**: Each reveal request (successful or not) MUST be audited without recording the
  revealed details; displayed details MUST be hidden after 60 seconds or when the cardholder leaves
  the screen.
- **FR-032**: No internal role may reveal full card details.

**Staff (operations and compliance) view**

- **FR-033**: Staff MUST be able to look up cards by cardholder identifier, internal card
  identifier, linked account, or last four digits combined with cardholder name or identifier.
- **FR-034**: The staff card view MUST show card state, freeze holds and their origin, limits,
  nickname, linked account, and expiry — with card numbers always masked. Transactions and audit
  trail are shown only to roles permitted in FR-036.
- **FR-035**: Every staff view of a card, its transactions, or its audit trail, and every export,
  MUST be recorded (who, when, which card or query) and be visible to compliance officers.

**Permissions (role × action)**

- **FR-036**: The system MUST enforce the following permissions; anything not listed as allowed
  is denied:

  | Action | Cardholder (own cards) | Support agent | Fraud analyst | Compliance officer |
  |--------|------------------------|---------------|---------------|--------------------|
  | Create card | Yes | No | No | No |
  | Reveal full card details | Yes (FR-030) | No | No | No |
  | Place cardholder hold | Yes | Yes, on request (FR-014) | No | No |
  | Lift cardholder hold | Yes | No | No | No |
  | Place / lift bank hold | No | No | Yes, any card | No |
  | Set / change / remove limits | Yes | No | No | No |
  | Close card | Yes | No | No | No |
  | Look up / view card summary | Yes | Yes | Yes | Yes |
  | View transactions | Yes | No | Yes | Yes |
  | View full audit trail & staff access log | No | No | No | Yes |
  | Export audit trail | No | No | No | Yes |

- **FR-037**: Cardholders MUST only be able to see and act on cards linked to accounts they own.
- **FR-038**: Every staff action on a card MUST require a reason (free text, 10–500 characters)
  and record the staff member and the cardholder on whose behalf or about whom it was taken.

**Audit**

- **FR-039**: Every state-changing request (successful, rejected, or denied) MUST produce an audit
  record in the same unit of work as the change, containing: actor identity, actor role,
  on-behalf-of (if any), action, card, previous value, new value, reason (when required),
  timestamp in UTC, correlation identifier, and outcome. A change without its audit record MUST
  NOT take effect.
- **FR-040**: Processor confirmations, processor failures, processor-initiated status changes,
  reconciliation corrections, escalations, and card-detail reveals MUST also be recorded in the
  card's audit trail.
- **FR-041**: Audit records MUST be append-only; no role may edit or delete them through the
  application.
- **FR-042**: Compliance officers MUST be able to filter audit records by card, cardholder, date
  range, actor, and action type, and export the filtered result as a file in a common
  machine-readable format containing the same fields shown on screen.

**Sensitive card data**

- **FR-043**: Our systems MUST NOT receive, store, log, or display the full card number or
  security code; cards are referenced by an internal identifier and the processor's card token,
  and only the last four digits and expiry month/year may be stored and shown.
- **FR-044**: Error messages, notifications, audit records, and exports MUST NOT contain full card
  numbers or security codes.

**Processor integration and reconciliation**

- **FR-045**: Each operation sent to the processor (create, freeze, unfreeze, close, set spending
  controls) MUST have a defined outcome for success, rejection, timeout, and unknown result, as
  described in FR-004, FR-011, and FR-012.
- **FR-046**: Event notifications from the processor (authorizations, clearings, card status) MUST
  be accepted only if their authenticity is verified; others MUST be rejected without effect and
  reported as security events.
- **FR-047**: Each processor event MUST affect state at most once, and an older event MUST NOT
  overwrite a newer state.
- **FR-048**: The system MUST reconcile card states and limits with the processor at least every
  hour and after every unknown outcome, report divergences to operations, and show the more
  restrictive state to the cardholder until resolved.

**Retention**

- **FR-049**: Card records, transaction history, staff access records, and audit records MUST be
  retained for at least 10 years after card closure (or longer if required by applicable
  regulation), and remain viewable and exportable by compliance officers for that period.

### Key Entities

- **Cardholder**: A bank customer who owns one or more accounts and can hold virtual cards on them.
- **Account**: An existing bank account owned by a cardholder; has a currency and a status (open,
  blocked, closed). Owned and managed outside this feature.
- **Virtual Card**: A card linked to exactly one account. Attributes: internal identifier,
  processor card token, last four digits, expiry month/year, nickname, currency, lifecycle state,
  freeze holds, limits, created at, closed at. Never holds the full card number or security code.
- **Freeze Hold**: A reason a card is frozen. Attributes: origin (cardholder or bank), placed by,
  on behalf of, reason, placed at, lifted at, lifted by.
- **Spending Limit**: Type (per-transaction, daily, monthly), exact amount, currency, effective
  from, set by.
- **Pending Operation**: A requested change awaiting processor confirmation. Attributes: type,
  requested by, requested at, status (in progress, confirmed, failed, unknown, escalated).
- **Processor Event**: An authenticated notification from the processor (authorization, clearing,
  card status) with a unique event identifier and the time it occurred.
- **Card Transaction**: Built from processor events. Attributes: timestamp, merchant, amount and
  currency, original amount and currency, status, decline category.
- **Audit Record**: Immutable record of a state-changing request, processor outcome, or detail
  reveal (fields per FR-039).
- **Staff Access Record**: Immutable record that a staff member viewed a card, its transactions,
  or its audit trail, or produced an export.
- **Staff Member**: An individually identified employee with one role: support agent, fraud
  analyst, or compliance officer.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: 95% of cardholders who start creating a card have an Active card within 1 minute.
- **SC-002**: 95% of cardholders can view their new card's full details within 30 seconds of
  requesting them (including re-authentication).
- **SC-003**: 99% of freezes (cardholder or bank hold) are confirmed and blocking new purchases
  within 10 seconds of the request; none is shown as confirmed before it actually is.
- **SC-004**: 100% of state changes in a sampled audit have a complete audit record with all
  fields from FR-039; 0 changes exist without one.
- **SC-005**: 0 occurrences of full card numbers or security codes in our logs, records, audit
  records, exports, notifications, or staff screens, verified by automated scanning.
- **SC-006**: 100% of limit and transaction amounts shown match the processor's values to the
  smallest currency unit.
- **SC-007**: A compliance officer can produce and export the complete change history of any card,
  including who viewed it, in under 5 minutes.
- **SC-008**: A fraud analyst can find a card and place a bank hold in under 1 minute.
- **SC-009**: At least 70% of card freeze and limit requests are completed by cardholders
  themselves without contacting support, within 3 months of launch.
- **SC-010**: 100% of local/processor state divergences are detected within one reconciliation
  cycle and reported to operations; 100% of unauthenticated event notifications are rejected.

## Assumptions

- **Card issuing processor (dependency)**: A third-party, PCI-compliant processor issues cards and
  holds the full card number and security code. It accepts requests to create, freeze, unfreeze,
  and close cards and to set spending controls (per-transaction, daily, monthly), and sends signed
  event notifications for authorizations, clearings, and card status changes. We receive only a
  card token, last four digits, and expiry. Full card details are shown to the cardholder through
  the processor's secure display component embedded in our app.
- Authorization decisions (approve/decline, limit enforcement at purchase time) are made by the
  processor, using the state and controls we send it.
- Cardholders and staff are authenticated by the bank's existing identity systems; staff have
  individual (non-shared) accounts with strong authentication, and roles are assigned by the bank.
- Support agents verify a caller's identity using the bank's existing procedures before acting.
- Accounts, their ownership and status are managed by existing systems; anyone recorded as an
  owner of an account may hold cards on it.
- One cardholder is the sole user of each virtual card (no additional/secondary cardholders).
- The bank's product maximums for each limit type and the reference time zone are configuration
  owned by the bank, not by this feature.
- Notifications use the bank's existing notification channels (push, email, in-app).
- Retention of 10 years is a conservative default pending confirmation from the bank's legal team.
- Out of scope: physical cards, PIN management, disputes/chargebacks, building the card
  processor, card renewal/reissue on expiry, adding cards to mobile wallets, and any staff ability
  to create, close, or change limits on cards.
