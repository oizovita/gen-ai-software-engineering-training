# 01: Walking skeleton: create and view a card (happy path)

**What to build:** A cardholder can create a virtual card on one of their EUR accounts and see it in their card list. This is the first end-to-end path through the Card Service: the service runs against PostgreSQL with migrations, checks the caller's customer token, checks the account through the ledger, issues the card at the processor, and pushes the default limits as controls. This ticket also sets up the test harness that every later ticket uses. The harness drives the public interface against a real Postgres, with scriptable, call-recording fakes for every outbound adapter (processor client, ledger client, customer directory, token verifier, clock). See spec sections "Platform", "Modules", "Card model", "Customer API" and "Testing Decisions".

**Blocked by:** None (can start immediately)

**Status:** ready-for-agent

- [ ] The service runs on Python 3.12 / FastAPI. Alembic migrations create the schema in PostgreSQL 16. There are separate customer, staff and processor-webhook routers (staff and webhook can be empty).
- [ ] The test harness runs the app against Postgres from testcontainers, with the real migrations and fake adapters that can be scripted (succeed / fail / time out / stall) and record calls. Tests can mint customer identities.
- [ ] `POST /v1/cards` {account_id, nickname?} creates a card. It checks that the caller owns the account, the account is `ACTIVE` and the account is EUR. Otherwise it returns `403 NOT_ACCOUNT_OWNER` / `422 ACCOUNT_NOT_ELIGIBLE` as problem+json.
- [ ] When the processor succeeds, the card is stored `ACTIVE` with processor card token, last 4 and expiry month/year. Default limits from configuration are stored and pushed to the processor as controls. The response is 201.
- [ ] The processor is called with our card id as idempotency key and the cardholder's legal name from the customer directory.
- [ ] `GET /v1/cards` (?account_id, ?include_closed) and `GET /v1/cards/{id}` return the card representation from the spec. A card the caller doesn't own returns 404.
- [ ] `PATCH /v1/cards/{id}` updates the nickname (≤ 40 chars).
- [ ] All amounts are integer cents with a `_cents` suffix. No floats in the schema or API.
- [ ] No PAN or CVV field exists anywhere in the schema, API or logs.
