# Requirement ownership

Each SRS id has one owning epic. Ids keep their SRS numbering; epic refinement adopts the owned ids verbatim. Source: `srs-virtual-card-lifecycle.md` v0.1.

| Epic | Owns (SRS ids) |
| --- | --- |
| 1 epic-cardholder-creates-card | FR-6, FR-7, FR-12 – FR-16, FR-30 – FR-39, FR-41 – FR-43, FR-111 – FR-113, FR-115, FR-117 – FR-121, FR-128 – FR-130, IR-1, IR-2, IR-6 – IR-21, QR-2, QR-6, QR-8 – QR-12, CR-1, CR-2, CR-4, DC-1, DC-3, DC-5; list own cards (`GET /v1/cards`, SN-1) |
| 2 epic-freeze-holds | FR-1 – FR-5, FR-8, FR-9 – FR-11, FR-18 – FR-21, FR-40, FR-44 – FR-62, FR-114, FR-116, IR-3, IR-4, QR-3, CR-5, CR-7, CR-8 |
| 3 epic-staff-lookup | FR-104 – FR-110, CR-6 |
| 4 epic-card-transactions | FR-75 – FR-86, IR-5, QR-4, QR-7, QR-13, QR-14 |
| 5 epic-spending-limits | FR-63 – FR-74, FR-127, QR-15, DC-4; race test "bank hold during a pending limit change" |
| 6 epic-card-details | FR-89 – FR-93, DC-2 |
| 7 epic-close-card | FR-17, FR-22, FR-87, FR-88, FR-94 – FR-103, IR-22 |
| 8 epic-audit-integrity | FR-122 – FR-126, CR-3 |
| 9 epic-reconciliation | FR-23 – FR-29 |
| Initiative `Done when` | QR-1, QR-5 — measured across both APIs once epics 1–4 exist |
| Touch point (App team) | QR-16 — App team owns it; this initiative ships APIs only (decision 2026-12-06) |

Handoffs that cross epics:

- Epic 1 owns the shared mechanisms (audit on every change, idempotency on both APIs); each later epic proves them on its own commands.
- Epic 1 writes the hash chain from the first audit event (FR-119 – FR-121); epic 8 checkpoints, checks, and exports it.
- Epic 2 brings staff SSO, roles, and the permission matrix; epics 3, 4, and 8 reuse them for staff endpoints.
- Epic 4 ingests transaction events; epic 5 computes counted spend from them and epic 7 keeps them readable after closure.
- Epic 7 closes `PENDING` Cards on Account closure; epic 9 terminates a late-issued orphan card (FR-29).
