# 09: Customer transaction history

**What to build:** A cardholder can browse their card's transactions in the app: purchases and refunds, newest first, with merchant, amount, status and a friendly reason for declines. Other services get a `card.transaction_recorded` event for every transaction change. See spec "Customer API: Transaction representation", "Events".

**Blocked by:** 08

**Status:** ready-for-agent

- [ ] `GET /v1/cards/{id}/transactions` uses cursor pagination (page_size ≤ 100), newest first, limited to the last 13 months.
- [ ] Each item has type (`PURCHASE`/`REFUND`), status (`PENDING`/`SETTLED`/`REVERSED`/`DECLINED`), amount in cents, currency, merchant name, MCC, country, created/settled times.
- [ ] Declines show a customer-friendly message, mapped from every decline code. The raw code is not exposed.
- [ ] Transactions remain visible on closed cards.
- [ ] `card.transaction_recorded` is emitted for decisions, clearings, reversals, expiries and refunds, with amount, status, MCC, decline reason and stand-in flag.
- [ ] Pagination is stable while new transactions arrive.
