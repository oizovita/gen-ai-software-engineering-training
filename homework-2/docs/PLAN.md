# Homework 2 — Implementation Plan

Agreed decisions for `homework-2/TASKS.md`. Branch `homework-2`, based on fork `main` (`127acfc`, synced with upstream `98320f5`).

## Stack
- **Backend:** Clojure, Clojure CLI + `deps.edn` (aliases `:run`, `:test`, `:coverage`)
- **HTTP:** Ring + Jetty + Reitit, Muuntaja/jsonista for JSON, Malli for validation
- **Parsers:** `clojure.data.csv`, `clojure.data.xml`, jsonista; import accepts a multipart file, format detected by extension / Content-Type
- **Storage:** in-memory `atom` `{id -> ticket}`
- **Front-end:** vanilla HTML/CSS/JS in `resources/public`, served by the same Jetty (no build, no CORS)

## Behaviour
- **Classification:** deterministic weighted keywords over `subject` + `description` (case-insensitive, multi-word phrases weigh more). Winner = highest score; `confidence` = winner's share of all matches, adjusted by match count; no matches → `other`, confidence `0.2`.
- **Priority:** spec rules in order urgent → high → low → otherwise medium.
- **Stored result:** `classification {category priority confidence reasoning keywords classified_at manual_override}` on the ticket.
- **Manual override:** `PUT` changing `category`/`priority` sets `manual_override: true`; `POST /tickets/:id/auto-classify` overwrites a manual decision only with `?force=true`.
- **Auto-classify on create:** `?auto_classify=true` on `POST /tickets` and `POST /tickets/import`, off by default.
- **Decision log:** stdout via `clojure.tools.logging` + in-memory journal at `GET /tickets/:id/classification-log`.
- **List filters:** `category`, `priority`, `status`, `assigned_to`, `customer_id`, `q` (subject/description search); sorted `created_at desc`, no pagination.
- **Import status codes:** unsupported or unparseable file → `400`; parsed file → `201` with `{total successful failed errors[{record/row field message}]}`, even when every record fails.

## Tests
- `clojure.test` + Kaocha + `kaocha-cloverage` (>85%), located in `homework-2/tests/`
- Namespaces `ticket-api-test`, `ticket-model-test`, `import-csv-test`, `import-json-test`, `import-xml-test`, `categorization-test`, `integration-test`, `performance-test` with 11/9/6/5/5/10/5/5 tests
- `ring-mock` for handler tests; real Jetty on a random port for concurrency (20+) and e2e tests
- Benchmarks: create 1000 tickets, import 50/20/30, classify 1000, filter over 10k, 100 concurrent HTTP requests; generous thresholds, measured numbers go into the `TESTING_GUIDE.md` table

## Data & demo
- `tests/fixtures/sample_tickets.csv` (50), `.json` (20), `.xml` (30) + invalid files for negative tests
- `demo/`: run script + `requests.http`

## Documentation (one model per doc, model noted in each header)
- `README.md` — Sonnet
- `docs/API_REFERENCE.md` — Haiku
- `docs/ARCHITECTURE.md` — Opus
- `docs/TESTING_GUIDE.md` — Sonnet
- `docs/memory-setup.md` — Task 7
- At least 3 Mermaid diagrams in total

## Memory plugin (Task 7)
- claude-mem installed; record ≥5 homework memory entries, demonstrate search, recall them in a new session
- Commit `docs/memory-setup.md` + a sanitized export (no absolute paths or secrets); README gets a **Memory plugin** section

## Screenshots
The user takes all screenshots (UI, coverage, claude-mem).

## Git
- One commit per Task (1 → 7), author `oizovita@yahoo.com`
- Push / PR only on the user's command (SSH needs `ssh-add` of the personal key first)

## Progress
- [x] Branch `homework-2` created, Clojure CLI 1.12.7 installed, claude-mem installed (+ Bun)
- [x] Decisions saved to claude-mem
- [x] Task 1 — API + importers
- [x] Task 2 — auto-classification
- [x] Task 3 — test suite
- [x] Task 4 — documentation
- [x] Task 5 — front-end
- [x] Task 6 — integration & performance tests
- [x] Task 7 — memory plugin setup, export and docs
- [ ] Screenshots (user): `ui.png`, `test_coverage.png`, `memory_plugin_active.png`, `memory_entries.png`, `memory_recall.png`
- [ ] Recall demo in a new session (user)
- [ ] Push + PR (after `ssh-add` of the personal key)
