# 16: Account event cascades

**What to build:** Cards follow their linked account's lifecycle. When the account is closed, its cards close. When it is blocked, its cards are bank-frozen, and when it is unblocked those freezes are lifted again. See spec "Lifecycle rules: Account events".

**Blocked by:** 05, 10

**Status:** ready-for-agent

- [ ] `account.closed` from RabbitMQ closes every non-closed card on the account with reason `ACCOUNT_CLOSED`.
- [ ] `account.blocked` adds a `BANK` hold with reason `ACCOUNT_BLOCKED` to every non-closed card (following the processor sync and `PENDING_SYNC` rules).
- [ ] `account.unblocked` lifts only holds with reason `ACCOUNT_BLOCKED`. Other bank and cardholder holds stay.
- [ ] Handling is idempotent: redelivered messages change nothing.
- [ ] Actor is `system:account-events`, with audit entries and events as for the equivalent manual actions.
