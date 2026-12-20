# 13: Staff freeze, lift and close

**What to build:** Support agents can freeze a card on the customer's request. Fraud analysts can freeze any card for fraud, lift bank freezes once resolved, and close cards for fraud. Every staff action requires a reason and a note, follows the permission matrix, and is audited, including denied attempts. See spec "Staff API" and ADR-0003.

**Blocked by:** 05, 10, 12

**Status:** ready-for-agent

- [ ] Staff freeze adds a `BANK` freeze hold, with the same processor-sync and `PENDING_SYNC` behaviour as 05. `reason_code` and a non-empty `note` (≤ 1000 chars) are required.
- [ ] A support agent may freeze only with `CUSTOMER_REQUEST`. A fraud analyst may also use `SUSPECTED_FRAUD` / `CONFIRMED_FRAUD`. A compliance officer may not freeze.
- [ ] A fraud analyst lifts a specific `BANK` hold by hold id, with lift reason `FALSE_POSITIVE` / `CUSTOMER_VERIFIED` / `OTHER` and a note. No staff role can lift a `CARDHOLDER` hold.
- [ ] A fraud analyst can close a card with reason `FRAUD`, reusing the close path from 10.
- [ ] Every combination in the permission matrix is tested. Denials return 403 and write `DENIED` audit entries.
- [ ] The cardholder sees `frozen_by: [BANK]` and cannot unfreeze it. The customer API never shows bank reason codes or notes.
- [ ] Audit entries record staff id, role and on-behalf-of customer. Events carry the hold source and reason code.
- [ ] Staff can never create cards or change limits: no such staff routes exist.
