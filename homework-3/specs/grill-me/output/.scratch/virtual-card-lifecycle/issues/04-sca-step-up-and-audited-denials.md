# 04: SCA step-up and audited denials

**What to build:** Commands that increase risk require a recent PSD2 strong customer authentication. When a caller lacks it, or lacks permission, the request is rejected and the attempt is recorded in the audit trail. Applied to create card now; later tickets reuse it. See spec "Customer API" (SCA column) and "Audit".

**Blocked by:** 02

**Status:** ready-for-agent

- [ ] The access control module reads the time of the last SCA step-up from the verified token. A step-up within the last 5 minutes (fake clock) satisfies the check.
- [ ] Create card without a fresh step-up returns `403 SCA_REQUIRED` and writes an audit entry with outcome `DENIED`.
- [ ] Missing, stale (> 5 min) and fresh step-up are each covered by tests.
- [ ] A reusable permission-check path audits every access denial with the actor, the attempted action and the target card.
- [ ] Successful SCA-gated commands record the SCA time on their audit entry.
