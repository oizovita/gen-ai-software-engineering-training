# 0001. The Card Service decides authorisations in real time

Status: accepted

## Context

The card issuing processor offers a real-time authorisation webhook. It must be answered within 1.5 s, or the processor applies its own stand-in rules. Card state, freeze holds, limits and the account balance are ours.

## Decision

The Card Service answers every authorisation. It checks card state, freeze holds, expiry, amount and limits, then places a funds hold in the core ledger. It has an internal cutoff of 1.2 s, after which it declines with `SYSTEM_ERROR`.

We also mirror card status and limits to the processor as controls, so that stand-in decisions match ours. Stand-in approvals are counted towards usage and funds holds after the fact, even if they breach a limit.

## Consequences

- A freeze takes effect on our side immediately, even if the processor is unreachable. That is why freezes alone may commit locally and sync later.
- The authorisation path is latency-critical, with its own Deployment, scaling and SLOs (1,000 req/s at peak).
- Authorisations on the same card are serialised with a row lock, so concurrent payments can't jointly exceed a limit.
- We depend on the ledger answering hold requests within 400 ms.
