# 12: Staff API: authentication, search and read views

**What to build:** Support agents, fraud analysts and compliance officers can sign in to the back-office API and look up cards, their transactions and their audit history, seeing masked data only. Every staff read is itself audited. See spec "Staff API" and the permission matrix.

**Blocked by:** 02, 09

**Status:** ready-for-agent

- [ ] Staff-realm JWTs with role claims `support_agent`, `fraud_analyst` and `compliance_officer` are accepted on `/internal/v1` only. Customer tokens are rejected there, and staff tokens on `/v1`.
- [ ] Search accepts card id, customer id, processor card token, or last 4 + customer id. Last 4 alone returns 400. There is no PAN search.
- [ ] The card view shows state, all freeze holds with source/reason/note/actor/times, limits, usage, last 4 and expiry. It never shows PAN or CVV.
- [ ] Transactions view: full history (not limited to 13 months) with raw decline codes and the stand-in flag.
- [ ] Card audit history comes from the local read model.
- [ ] All three roles can use these reads. Staff reads write `CARD_VIEWED` / `TRANSACTIONS_VIEWED` / `AUDIT_VIEWED` audit entries with channel `BACKOFFICE`.
- [ ] The staff router is deployable behind a separate internal ingress.
