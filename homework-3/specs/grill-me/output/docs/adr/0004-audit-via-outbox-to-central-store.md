# 0004. Audit entries go through a transactional outbox to the central audit store

Status: accepted

## Context

Every state change must be auditable. Records must be immutable and kept for 7 years. The organisation already runs a central append-only audit log store. Writing to it directly from a request can lose entries, or record changes that later roll back.

## Decision

Audit entries and domain events are written to an outbox table in the same DB transaction as the change. A relay delivers them at least once to the central audit store and to RabbitMQ, using the entry or event id as the dedup key. The central store is the system of record. The Card Service keeps a local audit read model for staff screens and compliance exports, and the application role cannot update or delete it. Authorisation decisions are kept in the authorisation log, not in the audit trail.

## Consequences

- No audit entry is lost and none is recorded for a rolled-back change.
- The central store receives entries after a short delay, and an alert fires if the lag exceeds 5 minutes.
- The local read model must be purged according to retention (7 years per entry).
