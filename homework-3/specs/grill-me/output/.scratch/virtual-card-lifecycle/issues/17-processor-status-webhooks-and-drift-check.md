# 17: Processor status webhooks and drift check

**What to build:** When the processor changes a card's status on its own, the Card Service follows the change only if it makes the card more restrictive. A periodic drift check compares our card state and controls with the processor's, fixes our side's pushes and alerts on anything else. See spec "Lifecycle rules: Processor status webhooks, Drift check".

**Blocked by:** 05, 10

**Status:** ready-for-agent

- [ ] Signed, deduplicated card-status webhooks are handled as follows. Processor `BLOCKED` → `BANK` hold with reason `PROCESSOR`. Processor `CLOSED` → close with `PROCESSOR`. Processor `EXPIRED` → close with `EXPIRED`.
- [ ] Processor `ACTIVE` while we hold freezes, or any other mismatch, → no state change, audit entry `PROCESSOR_STATUS_RECEIVED`, and an alert.
- [ ] Actor is `system:processor`.
- [ ] The hourly drift check (triggerable) compares status and controls. If our side is more restrictive, it re-pushes; otherwise it alerts. Each mismatch writes `DRIFT_DETECTED`.
- [ ] A metric counts drift detections.
