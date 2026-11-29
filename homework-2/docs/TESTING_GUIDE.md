# Testing Guide — Customer Support Ticket System

> 📝 Written by **Claude Sonnet 5.5** (`claude-sonnet-5-5`) — one of several models used for the documentation set.

Audience: QA engineers. This guide explains how the automated suite is organised, how to run it, which sample data exists, how to test the web UI and API by hand, what performance to expect, and how coverage is measured.

**At a glance:** 56 tests, 240 assertions, 0 failures. Coverage 95.08% forms / 97.76% lines (fail threshold 85%).

## 1. Test pyramid

```mermaid
flowchart TB
    subgraph TOP["Top: system-level (10 tests)"]
        direction LR
        INT["support.integration-test<br/>5 tests, real Jetty"]
        PERF["support.performance-test<br/>5 tests, benchmarks"]
    end
    subgraph MID["Middle: API handler tests (11 tests)"]
        API["support.ticket-api-test<br/>11 tests, in-process ring-mock"]
    end
    subgraph BASE["Base: unit-level (35 tests)"]
        direction LR
        MODEL["ticket-model-test<br/>9"]
        CSV["import-csv-test<br/>6"]
        JSON["import-json-test<br/>5"]
        XML["import-xml-test<br/>5"]
        CAT["categorization-test<br/>10"]
    end
    BASE --> MID --> TOP
```

| Layer | Suites | Tests | Speed | Server |
|---|---|---|---|---|
| Base | model 9, CSV 6, JSON 5, XML 5, categorization 10 | 35 | milliseconds | none |
| Middle | ticket-api 11 | 11 | fast | in-process Ring handler (`ring-mock`) |
| Top | integration 5, performance 5 | 10 | slower | real Jetty on a random port |

Total: 35 + 11 + 10 = 56 tests.

## 2. How to run the tests

Run all commands from `homework-2/`.

| Goal | Command |
|---|---|
| Whole suite | `clojure -M:test` |
| One suite | `clojure -M:test --focus support.import-csv-test` |
| One test | `clojure -M:test --focus support.import-csv-test/quoted-fields-follow-rfc-4180` |
| Suite with coverage | `clojure -M:coverage` (HTML report: `target/coverage/index.html`) |
| Show `[perf]` timing lines | `clojure -M:test --focus support.performance-test --no-capture-output` |

Notes:

- Kaocha captures stdout by default, so `[perf]` timings only appear with `--no-capture-output`.
- Integration and performance tests start Jetty via `support.main/start {:port 0}` (random free port). No port needs to be free and no manual server is required.
- Config lives in `tests.edn` (test path `tests`, namespaces matching `-test$`, documentation reporter) and `deps.edn` (`:test` and `:coverage` aliases).

### Test helpers (`tests/support/`)

| File | Purpose |
|---|---|
| `test_helpers.clj` | `valid-ticket` payload builder, `fixture` / `fixture-file` loaders, `new-app` (handler plus fresh store), `call` / `call-raw` (in-process requests through `ring-mock`), `upload` (multipart builder) |
| `http_client.clj` | `with-server` (real Jetty on a random port, always stopped afterwards), `request` (JSON), `upload` (multipart) over `java.net.http` |

## 3. What each suite covers

| Suite | Tests | Covered behaviour (from test names) |
|---|---|---|
| `support.ticket-model-test` | 9 | valid ticket passes; missing required fields reported; email format; subject length bounds (1–200); description length bounds (10–2000); enum fields reject unknown values; nested metadata and types validated; `build-ticket` applies defaults; `apply-update` merges and stamps resolution |
| `support.import-csv-test` | 6 | sample file imports all 50; quoted fields follow RFC 4180; invalid rows reported, valid rows kept; wrong column count fails per row; unreadable files raise parse errors; blank cells, BOM, unknown columns |
| `support.import-json-test` | 5 | sample file imports all 20; object with `tickets` array accepted; invalid records reported per record; malformed JSON raises parse error; unexpected top-level shape raises parse error |
| `support.import-xml-test` | 5 | sample file imports all 30; invalid records and foreign elements reported; malformed XML raises parse error; wrong root element raises parse error; external entities are never resolved (benign DOCTYPE ignored) |
| `support.categorization-test` | 10 | account access, technical, billing, feature request categories; bug report wins over technical; unmatched text falls back to `other`; urgent priority rules; high/low rules and precedence; confidence, reasoning, whole-word matching; manual override protected and every decision logged |
| `support.ticket-api-test` | 11 | create returns 201 with defaults; rejects invalid data; rejects malformed and non-object bodies; create with auto-classify flag; list with filters; get by id; partial update; update errors; delete; import endpoint; auto-classify endpoint, log and routing |
| `support.integration-test` | 5 | complete ticket lifecycle; bulk import with auto-classification; concurrent operations; combined category + priority filtering; UI served next to the API |
| `support.performance-test` | 5 | create 1000 tickets; import sample files; classify 1000 tickets; filter over 10k tickets; 100 concurrent HTTP requests |

## 4. Sample test data (`tests/fixtures/`)

### Valid samples

| File | Contents | Expected import result |
|---|---|---|
| `sample_tickets.csv` | 50 tickets, CSV with header, flattened `metadata_*` columns | total 50, successful 50, failed 0 |
| `sample_tickets.json` | 20 tickets, JSON array | total 20, successful 20, failed 0 |
| `sample_tickets.xml` | 30 tickets, `<tickets><ticket>…` | total 30, successful 30, failed 0 |

These are also what `SEED=1 ./demo/run.sh` imports (100 tickets in total).

### Partially invalid (per-record errors)

| File | Problems it contains | Expected |
|---|---|---|
| `invalid_tickets.csv` | bad email, description too short, bad enum values, missing required fields, extra column | import succeeds with errors summary; valid rows kept (1 valid row) |
| `invalid_tickets.json` | bad email, subject over 200 chars, `tags` not an array, bad `metadata.device_type`, a non-object element | per-record errors; valid record kept |
| `invalid_tickets.xml` | invalid records and foreign elements | per-record errors; valid records kept |

### Malformed / whole-file failures (HTTP 400 `malformed_file`)

| File | What it is | Why it fails |
|---|---|---|
| `empty.csv` | 0 bytes | nothing to parse |
| `no_header.csv` | plain text, no ticket header | header row missing |
| `malformed.csv` | unclosed quote | CSV parse error |
| `malformed.json` | truncated JSON | JSON parse error |
| `wrong_shape.json` | `{"data": [...]}` | top level is neither an array nor an object with `tickets` |
| `malformed.xml` | unclosed elements | XML parse error |
| `wrong_root.xml` | `<orders>` root | root must be `<tickets>` |
| `xxe.xml` | DOCTYPE with `file:///etc/passwd` external entity | External entity is never resolved (DTD processing off) → `malformed_file`; nothing is read from disk |

Unsupported extensions (for example `.txt`) return 400 `unsupported_format` unless `format=csv|json|xml` is supplied.

## 5. Manual testing checklist

Setup: `SEED=1 ./demo/run.sh`, then open http://localhost:3000. `SEED=1` imports the three sample files with auto-classify on. Omit `SEED` for an empty store. `demo/requests.http` contains ready-made API requests.

### 5.1 Web UI

**List and filtering**
- [ ] With seed data, the list shows tickets and the counter shows the matching count.
- [ ] Search box filters by subject/description text (results update after a short debounce, about 250 ms).
- [ ] Category, priority and status dropdowns each filter correctly.
- [ ] Combining category + priority narrows results (AND semantics).
- [ ] "Clear" resets all filters and reloads the full list.
- [ ] A filter combination with no matches shows "No tickets match. Create one or import a file."
- [ ] Clicking a row opens the detail drawer with all fields, classification confidence and keywords.

**Create**
- [ ] "New ticket" opens the form with "Auto-classify on create" checked.
- [ ] Submit an empty form: required fields are flagged and no ticket is created.
- [ ] Invalid email (`not-an-email`) shows an error on the email field.
- [ ] Subject longer than 200 or description shorter than 10 characters shows a field error.
- [ ] Valid ticket with auto-classify on: toast "Ticket created", ticket appears with a category and priority.
- [ ] Valid ticket with auto-classify off: defaults applied (category `other`, priority `medium`, status `new`).
- [ ] Tags entered as `a, b, c` are stored as three tags.

**Edit and manual override**
- [ ] "Edit" opens the form pre-filled; the auto-classify checkbox is not shown for edits.
- [ ] Change status or assignee: toast "Ticket updated"; list refreshes.
- [ ] Setting status to `resolved` or `closed` stamps a resolution time.
- [ ] Change category or priority manually: ticket is marked as manually classified.
- [ ] Click "Auto-classify" on a manually classified ticket: confirm dialog "This ticket was classified manually. Overwrite with the automatic result?" appears.
- [ ] Cancel the dialog: category and priority stay unchanged.
- [ ] Accept the dialog: category and priority are replaced; toast shows category, priority and confidence percentage.
- [ ] "Auto-classify" on a ticket without a manual override runs immediately with no confirm dialog.
- [ ] Classification log (`GET /tickets/{id}/classification-log`) lists every auto and manual decision in order with timestamps.

**Import**
- [ ] "Import" opens the dialog; "Upload" without a file shows "Choose a file first".
- [ ] `sample_tickets.csv` / `.json` / `.xml`: result shows 50/20/30 imported, 0 failed; toast "Imported N of N tickets".
- [ ] `invalid_tickets.csv` / `.json` / `.xml`: result shows an errors summary with row/record and field messages; valid rows still appear in the list.
- [ ] `malformed.*`, `wrong_root.xml`, `wrong_shape.json`, `no_header.csv`, `empty.csv`: error toast, no tickets added.
- [ ] `xxe.xml`: rejected with an error; no file contents appear anywhere.
- [ ] Auto-classify checkbox unchecked: imported tickets keep default category `other`.
- [ ] Pick a `.txt` file: the file picker restricts to csv/json/xml; if forced, the server returns an unsupported-format error.

**Delete**
- [ ] "Delete" asks for confirmation naming the ticket subject.
- [ ] Cancel keeps the ticket; confirm removes it, shows "Ticket deleted" and refreshes the list.
- [ ] Deleting a ticket already deleted in another tab shows an error toast (404).

**Responsive layout and accessibility**
- [ ] At widths of 720 px and below, filters collapse to two columns with the search box full width.
- [ ] Table and dialogs remain usable at about 375 px width with no horizontal page scroll.
- [ ] Dark mode (OS setting) renders legibly.
- [ ] Keyboard: Tab reaches filters, rows and dialog buttons; Esc closes dialogs; the count and toasts are announced (aria-live).

**Failure handling**
- [ ] Stop the server (Ctrl+C in the terminal running `run.sh`), then change a filter: an error toast appears and the page does not crash.
- [ ] With the server stopped, try create, edit, delete, import and auto-classify: each shows an error toast.
- [ ] Restart the server and confirm the UI recovers on the next action. Note the store is in memory, so data is lost on restart.

### 5.2 API

Base URL `http://localhost:3000`.

- [ ] `POST /tickets` with a valid body returns 201 with an `id`; with `?auto_classify=true` the response includes classification.
- [ ] `POST /tickets` with missing or invalid fields returns 400 with per-field validation details.
- [ ] `POST /tickets` with malformed JSON or a non-object body (for example `[]`) returns 400.
- [ ] `GET /tickets` returns `{count, tickets}`; filters `category`, `priority`, `status` and `q` work alone and combined; blank values are ignored.
- [ ] `GET /tickets/{id}` returns the ticket; an unknown id returns 404.
- [ ] `PUT /tickets/{id}` applies a partial update; invalid values return 400; unknown id returns 404.
- [ ] `DELETE /tickets/{id}` removes the ticket; a second delete returns 404.
- [ ] `POST /tickets/import` (multipart field `file`) works for csv, json and xml; the `format` field overrides detection.
- [ ] `POST /tickets/import` without a file returns 400 `missing_file`; unsupported extension returns 400 `unsupported_format`; malformed file returns 400 `malformed_file`.
- [ ] `POST /tickets/{id}/auto-classify` returns 409 for a manually classified ticket; `?force=true` overrides.
- [ ] `GET /tickets/{id}/classification-log` returns entries in order with `type` (`auto` or `manual`) and `at`.

## 6. Performance benchmarks

Measured on an Apple Silicon laptop, 3 runs. Test ceilings are deliberately generous so the suite is not flaky; measured values are far below them.

| Benchmark | Measured | Test ceiling |
|---|---|---|
| Create 1000 tickets (auto-classify on) | 50–52 ms | 3000 ms |
| Import `sample_tickets.csv` (50) | 28–30 ms | 1000 ms |
| Import `sample_tickets.json` (20) | ~6 ms | 1000 ms |
| Import `sample_tickets.xml` (30) | 23–26 ms | 1000 ms |
| Classify 1000 tickets | 45–57 ms | 1500 ms |
| 10 filtered queries over 10k tickets | 22–29 ms total | 300 ms avg per query |
| 100 concurrent HTTP requests | 200–206 ms | 10000 ms |

**Reproduce:**

```bash
clojure -M:test --focus support.performance-test --no-capture-output
```

Look for the `[perf]` lines in the output. Repeat 3 times and compare against the table. Results vary with hardware and load, so a slower CI machine is fine as long as it stays under the ceilings. A failure means a ceiling was exceeded, which indicates a real regression or a heavily loaded machine; rerun on an idle machine before filing a defect.

## 7. Coverage

Cloverage runs through `kaocha-cloverage` (`:coverage` alias) with `:fail-threshold 85`, limited to namespaces matching `support\..*` under `src`.

```bash
clojure -M:coverage
open target/coverage/index.html
```

| Metric | Result | Threshold |
|---|---|---|
| Forms | 95.08% | 85% |
| Lines | 97.76% | 85% |

The run fails if coverage drops below 85%. The HTML report lets you drill down per namespace and see uncovered forms highlighted.

**Screenshot:** save a capture of the Cloverage summary (`target/coverage/index.html`) and the passing test run as `docs/screenshots/test_coverage.png`.

![Test coverage report](screenshots/test_coverage.png)
