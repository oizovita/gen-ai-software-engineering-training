# 20: Observability and authorisation load test

**What to build:** On-call engineers can see the health of the Card Service and get alerts before customers are affected. The authorisation path is proven to meet its latency target at peak load before go-live. See spec "Non-functional targets".

**Blocked by:** 08

**Status:** ready-for-agent

- [ ] Metrics: authorisation latency histogram, decisions that hit the cutoff, decline reasons, stand-in rate and stand-in breaches, outbox lag (events and audit), freezes pending sync older than 5 min, pending-issuance cards, drift detections, processor and ledger error rates and latency.
- [ ] An alert rule exists for each condition the spec names.
- [ ] Logs are structured JSON with request and correlation ids. Notes, legal names, display tokens and secrets are excluded.
- [ ] A load test drives the authorisation endpoint at 1,000 req/s (with a ledger stub at realistic latency) and checks p99 ≤ 800 ms and no decisions hitting the cutoff.
- [ ] A load test drives card-management endpoints at 300 req/s and checks p95 ≤ 300 ms excluding processor calls.
