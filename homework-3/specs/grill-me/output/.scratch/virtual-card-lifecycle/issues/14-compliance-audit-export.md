# 14: Compliance audit export

**What to build:** A compliance officer can export audit entries for a regulator or auditor request, filtered by time range, card, customer or actor. The export itself is audited. See spec "Staff API: Audit export".

**Blocked by:** 12

**Status:** ready-for-agent

- [ ] The export endpoint is available to `compliance_officer` only. Other roles get 403 and a `DENIED` audit entry.
- [ ] Filters are time range (required), card id, customer id and actor id. The response streams JSON Lines or CSV (chosen by Accept header or parameter).
- [ ] Each exported entry includes all audit fields.
- [ ] Large exports stream without loading everything into memory.
- [ ] Each export writes an `AUDIT_EXPORTED` audit entry with the filters used.
