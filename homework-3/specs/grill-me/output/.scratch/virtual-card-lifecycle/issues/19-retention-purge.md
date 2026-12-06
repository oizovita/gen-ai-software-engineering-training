# 19: Retention purge

**What to build:** Data the Card Service holds is deleted once its retention period ends, meeting AML retention obligations and GDPR data minimisation. See spec "Data protection and retention".

**Blocked by:** 02, 08

**Status:** ready-for-agent

- [ ] A monthly purge job (triggerable) runs under a dedicated DB role, the only one allowed to delete from the audit read model.
- [ ] Cards and their authorisation and transaction records are deleted 7 years after card closure. Non-closed cards are never purged.
- [ ] Audit read-model entries are deleted 7 years after each entry. The central audit store is not touched.
- [ ] Idempotency keys older than 24 h and webhook dedup records older than 30 days are deleted.
- [ ] GDPR erasure does not trigger deletion within retention (documented; no erasure endpoint).
- [ ] Fake-clock tests cover the boundary on each side of every retention period.
