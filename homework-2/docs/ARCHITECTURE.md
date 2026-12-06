# Architecture — Customer Support Ticket System

> 📝 Written by **Claude Opus 5.5** (`claude-opus-5-5`) — one of several models used for the documentation set.

A single-process Clojure service that stores support tickets in memory, imports them in bulk from CSV, JSON and XML, and classifies them with a deterministic keyword classifier. One Jetty server hosts both the JSON API and a static, build-free web UI.

**Audience:** technical leads who need to review the design, judge its limits, or extend it.

---

## 1. High-level architecture

```mermaid
flowchart TB
    Browser["Browser<br/>resources/public (index.html, app.js, styles.css)"]
    Client["API clients<br/>curl, demo/requests.http, tests"]

    subgraph JVM["Single JVM process"]
        Main["support.main<br/>Jetty, PORT env (default 3000)"]
        Handler["support.handler<br/>Reitit routes, Muuntaja JSON,<br/>multipart, exception mapping"]
        Static["Reitit resource handler<br/>serves /public on the same origin"]
        Service["support.service<br/>create, update, import, auto-classify,<br/>decision log"]
        Model["support.model<br/>Malli schemas, validation,<br/>ticket construction"]
        Classifier["support.classifier<br/>pure weighted-keyword classifier"]
        Importers["support.importers<br/>format detection, per-record validation"]
        Parsers["importers.csv / .json / .xml<br/>text to raw maps"]
        Store[("support.store<br/>atom {:tickets {} :log {}}")]
    end

    Browser -->|fetch, same origin| Main
    Client -->|HTTP JSON / multipart| Main
    Main --> Handler
    Handler --> Static
    Handler --> Service
    Handler -->|validate input| Model
    Handler -->|detect format| Importers
    Handler -->|reads: get, list, log| Store
    Service --> Model
    Service --> Classifier
    Service --> Importers
    Service -->|writes: swap! / swap-vals!| Store
    Importers --> Parsers
    Importers --> Model
```

Dependencies point downwards only. `support.classifier` and the three parsers depend on nothing in the project. `support.model` depends only on Malli. Reads go straight from the handler to the store (no use-case logic is involved). Writes always go through `support.service`, except `DELETE`, which has no business rules and calls `store/delete-ticket!` directly.

---

## 2. Components

| Namespace | Responsibility | Key functions | Depends on |
|---|---|---|---|
| `support.main` | Process entry point. Reads `PORT` (default `3000`), builds the store, starts Jetty with `:join? false`. `start` with `:port 0` picks a free port, which the integration tests use. | `-main`, `start`, `port-of` | handler, store, ring-jetty |
| `support.handler` | HTTP only: routing, body and query decoding, multipart upload, mapping results and errors to status codes and a uniform `{error, message, details?}` body. Has no business rules. | `app`, `routes`, `create-ticket`, `list-tickets`, `get-ticket`, `update-ticket`, `delete-ticket`, `import-tickets`, `auto-classify`, `classification-log` | service, model, importers, store, Reitit, Muuntaja, jsonista |
| `support.service` | Use cases. Builds tickets, applies auto-classification, detects manual overrides, enforces the `force` rule, writes the decision log (stdout through `tools.logging`, plus the in-memory journal). | `create-ticket!`, `update-ticket!`, `import-tickets!`, `auto-classify!` | model, classifier, importers, store |
| `support.model` | The one place that holds ticket rules: enums, Malli schemas `TicketInput` / `TicketUpdate` (all fields optional, without `created_at`/`updated_at`), turning Malli errors into `[{field, message}]`, defaults, and update merging. | `validate`, `build-ticket`, `apply-update`, `now` | Malli |
| `support.classifier` | Pure function from `{subject, description}` to `{category, priority, confidence, reasoning, keywords}`. No I/O, no clock, no state. | `classify`, `category-keywords`, `priority-rules` | `clojure.string` |
| `support.importers` | Picks the format (explicit `format` field, then file extension, then Content-Type). Runs the parser, validates each record against `TicketInput`, builds tickets, and returns `{summary, tickets}`. | `detect-format`, `import-text`, `parsers` | parsers, model |
| `support.importers.csv` | RFC 4180 parsing through `data.csv`. Strips the BOM. Header row with any column order; unknown columns are ignored. `tags` is `;`-separated; `metadata_*` columns are flattened. A wrong column count is a record error, not a file error. | `parse` | `data.csv` |
| `support.importers.json` | Accepts a top-level array or `{"tickets": [...]}`. A non-object element is a record error. | `parse` | jsonista |
| `support.importers.xml` | `<tickets><ticket>…</ticket></tickets>` with nested `<tags><tag>` and `<metadata>`. DTD support and external entities are off. The lazy tree is fully read inside the `try` block, so syntax errors become parse errors. | `parse` | `data.xml` |
| `support.store` | Repository over one atom `{:tickets {id → ticket} :log {id → [entry …]}}`. All writes use `swap!` or `swap-vals!`. Listing applies exact-match filters and a case-insensitive `q` substring search, then sorts by `created_at` descending. | `create-store`, `get-ticket`, `put-ticket!`, `put-tickets!`, `update-ticket!`, `delete-ticket!`, `list-tickets`, `append-log!`, `get-log` | `clojure.string` |
| `resources/public` | Vanilla JS single-page UI: list with filters, detail drawer, create/edit form with client-side checks, import dialog, auto-classify button (on a 409 it asks for confirmation and retries with `?force=true`), classification log. | `api`, `loadTickets`, `renderDetail`, `classifyCurrent`, `submitImport`, `esc` | the API only |

### Routes

| Method & path | Handler → use case |
|---|---|
| `GET /tickets` | `list-tickets` → `store/list-tickets` |
| `POST /tickets[?auto_classify=true]` | `create-ticket` → `service/create-ticket!` |
| `POST /tickets/import[?auto_classify=true]` (multipart `file`, optional `format`, `auto_classify`) | `import-tickets` → `service/import-tickets!` |
| `GET / PUT / DELETE /tickets/:id` | `get-ticket` / `update-ticket` → `service/update-ticket!` / `delete-ticket` → `store/delete-ticket!` |
| `POST /tickets/:id/auto-classify[?force=true]` | `auto-classify` → `service/auto-classify!` |
| `GET /tickets/:id/classification-log` | `classification-log` → `store/get-log` |
| `GET /`, `/app.js`, … | Reitit resource handler (`public/` on the classpath) |

---

## 3. Data flows

### 3a. Bulk import with `auto_classify=true`

```mermaid
sequenceDiagram
    autonumber
    actor C as Client / UI
    participant H as support.handler
    participant I as support.importers
    participant P as importers.csv / json / xml
    participant M as support.model
    participant S as support.service
    participant K as support.classifier
    participant DB as support.store (atom)

    C->>H: POST /tickets/import?auto_classify=true (multipart file)
    alt no "file" field
        H-->>C: 400 missing_file
    end
    H->>I: detect-format {format, filename, content-type}
    alt format is nil
        H-->>C: 400 unsupported_format
    end
    H->>S: import-tickets! store fmt (slurp tempfile) true
    S->>I: import-text fmt text
    I->>P: parse text
    alt file cannot be read (bad syntax, empty CSV, no header, wrong root, wrong JSON shape)
        P--)H: throw ex-info {:type :parse-error}
        H-->>C: 400 malformed_file {message}
    else file parsed
        P-->>I: [{:record n, :data map} | {:record n, :errors [...]}]
        loop each record
            alt parser already flagged it (column count, non-object, wrong element)
                I->>I: keep record error
            else
                I->>M: validate TicketInput data
                alt invalid
                    M-->>I: [{field, message}]
                    I->>I: record error {record, line?, errors}
                else valid
                    I->>M: build-ticket (id, defaults, timestamps)
                end
            end
        end
        I-->>S: {tickets, summary {total successful failed errors}}
        loop each valid ticket
            S->>K: classify ticket
            K-->>S: {category priority confidence reasoning keywords}
            S->>DB: append-log! id {type "auto", ...} (swap!)
        end
        S->>DB: put-tickets! (one swap! for the whole batch)
        S-->>H: summary + stored tickets
        H-->>C: 201 {format total successful failed errors[] tickets[]}
    end
```

Notes:
- Valid records are stored even when others fail. The batch is written in **one** `swap!`, so readers see either none or all of the valid records from this file.
- Classification runs **outside** the atom, before the write, so the expensive work never runs inside a CAS retry.
- `auto_classify` is accepted as a query parameter or as a multipart field (the UI sends the field).

### 3b. Manual override, then auto-classify with and without `force`

```mermaid
sequenceDiagram
    autonumber
    actor A as Agent (UI / client)
    participant H as support.handler
    participant M as support.model
    participant S as support.service
    participant K as support.classifier
    participant DB as support.store (atom)

    A->>H: PUT /tickets/:id {"category":"billing_question"}
    H->>DB: get-ticket id (404 if missing)
    H->>M: validate TicketUpdate body
    M-->>H: nil (valid)
    H->>S: update-ticket! id changes
    S->>S: manual-change? (category/priority differs from stored)
    S->>DB: update-ticket! (swap-vals!) apply-update + classification{confidence 1.0, manual_override true}
    S->>DB: append-log! {type "manual"}
    H-->>A: 200 ticket (classification.manual_override = true)

    A->>H: POST /tickets/:id/auto-classify
    H->>S: auto-classify! id force=false
    S->>DB: get-ticket id
    S-->>H: {:status :manual-override}
    H-->>A: 409 manual_override {details.classification}

    Note over A: UI shows confirm() and retries with force
    A->>H: POST /tickets/:id/auto-classify?force=true
    H->>S: auto-classify! id force=true
    S->>DB: get-ticket id
    S->>K: classify ticket
    K-->>S: result
    S->>DB: append-log! {type "auto"}
    S->>DB: update-ticket! merge category, priority, classification{manual_override false}
    H-->>A: 200 {category priority confidence reasoning keywords classified_at ticket}
```

After this flow, `GET /tickets/:id/classification-log` returns two entries: `manual`, then `auto`. A refused (409) attempt writes nothing to the ticket or the log.

---

## 4. Design decisions and trade-offs

### Clojure + Ring/Jetty + Reitit + Malli
- **Reitit** gives data-driven routes and per-route middleware (multipart only on `/tickets/import`). Route conflicts are disabled (`:conflicts nil`) because `/tickets/import` and `/tickets/:id` overlap on purpose; Reitit matches the static segment first.
- **Malli** schemas are plain data. `TicketUpdate` is derived from `TicketInput` with `mu/optional-keys` and `mu/dissoc`, so create and update can never disagree on a field rule. Errors are flattened into `[{field, message}]` with dotted or indexed paths (`metadata.source`, `tags[1]`) and sorted, so responses are stable and easy to test.
- **Immutable data plus one atom** makes concurrency safe without locks (see §6).
- Trade-off: a smaller hiring pool than Java/TypeScript, and JVM startup time. Neither matters at this scope.

### In-memory atom instead of a database
- **Pros:** no infrastructure, instant tests (each test builds its own store through `create-store`), atomic multi-key updates for free.
- **Cons:** no persistence across restarts; one process only (no horizontal scaling, because each instance would have its own data); memory grows without limit; no indexes.
- **Swapping in a DB:** the handler and service only call the `support.store` functions (`get-ticket`, `put-ticket!`, `put-tickets!`, `update-ticket!`, `delete-ticket!`, `list-tickets`, `append-log!`, `get-log`). Re-implement them over JDBC (`next.jdbc`) or turn them into a protocol with atom and SQL implementations. `update-ticket!` takes a function `f`; in SQL it becomes `SELECT … FOR UPDATE` + `f` + `UPDATE` in one transaction. `put-tickets!` becomes a batch insert in one transaction. Filters map to `WHERE` clauses with indexes on the filter columns, and `q` maps to full-text search.

### Deterministic weighted-keyword classifier instead of ML
- **Explainable:** every decision includes `reasoning` (matched keywords, score, losing candidates) and `keywords`, and is written to the decision log.
- **Testable:** a pure function with no I/O. The same input always gives the same output, so tests can assert exact categories and confidences.
- **Algorithm** (`classifier.clj`): the text (`subject + "\n" + description`) is lower-cased and curly apostrophes are normalised. Each category has weighted keywords (multi-word phrases weigh more, e.g. `"steps to reproduce"` = 4, `"bug"` = 2), matched with regexes that use word boundaries only at word-character edges, so `2fa` and `can't access` still match. The highest total wins; ties go to the category listed first. Priority uses ordered rules urgent → high → low, otherwise `medium`.
- **Confidence formula:**

  ```
  share      = winner.score / Σ scores of all matching categories
  confidence = round2( min(1.0, 0.3 + 0.5·share + 0.05·min(4, |winner.hits|)) )
  no match   → category "other", confidence 0.2
  ```

  One clear hit gives 0.85. An even two-way split with one hit each gives 0.6. Four or more hits with no competitor gives 1.0.
- **Trade-off:** no understanding of meaning (negation, synonyms, typos, other languages). Keywords need manual tuning. An ML or LLM classifier can later sit behind the same `classify` contract, with the keyword model kept as a fallback or baseline.

### Manual override protection
A `PUT` that changes `category` or `priority` to a value different from the stored one records `classification.manual_override = true` (confidence 1.0) and logs a `manual` entry. `auto-classify` refuses with **409** unless `?force=true`. This stops an automatic re-run from silently overwriting a human decision. Auto-classify on create/import is opt-in (`auto_classify=true`); without it, tickets keep the defaults `other`/`medium` or the values the client sent.

### Partial-update `PUT`
`PUT /tickets/:id` behaves like `PATCH`. Only the fields present are validated (`TicketUpdate`) and merged. `metadata` is merged deeply one level, so sending `{"metadata":{"browser":"x"}}` keeps `source`. Server-owned fields (`id`, `created_at`, `updated_at`, `classification`) cannot be set. Moving to `resolved`/`closed` sets `resolved_at` unless the client sent one or it was already set. Trade-off: not strict REST `PUT` semantics, but simpler and safer for a UI that edits a few fields.

### Import status codes: 201 with per-record errors, 400 only for unreadable files
- **400** means the request itself is unusable: no file, unknown format, or a file that cannot be parsed as a whole (`missing_file`, `unsupported_format`, `malformed_file`).
- **201** means the file was processed. The body reports `total / successful / failed` and `errors[{record, line?, errors[{field, message}]}]`, **even when every record failed**.
- Reasoning: bulk imports are mostly valid with a few bad rows. Rejecting the whole file for one bad row is costly, and a 4xx for a partly successful import would mislead clients. Trade-off: a client must check `failed`, not only the status code. Imports are not all-or-nothing; there is no "validate only" or transactional mode.

### Vanilla JS UI on the same origin
No bundler, no framework, no `node_modules`. Jetty serves `resources/public` through Reitit's resource handler, so the UI and API share an origin and **no CORS** configuration is needed. Enum lists are duplicated in `app.js` (the comment there points to `support.model`). This is a known drift risk, which could be removed by adding a `GET /meta/enums` endpoint.

### Middleware ordering and error encoding
Router-level middleware, outermost first:

```
parameters → format-negotiate → format-response → exception → format-request → handler
```

- `exception` sits **between** `format-response` and `format-request`. A malformed JSON body throws inside `format-request`, the exception middleware maps it (`:muuntaja/decode`) to `400 malformed_json`, and `format-response` (outside) still encodes that map as JSON. If `exception` sat outside `format-response`, the error body would not be encoded.
- Unknown exceptions are logged and become `500 internal_error` without a stack trace in the body.
- The default `not-found` / `method-not-allowed` handlers run **outside** the router, so the Muuntaja middleware never sees them. `raw-json` encodes their bodies by hand with jsonista and sets `Content-Type`, so every error from the service, including 404/405, is JSON.
- A body that is valid JSON but not an object (e.g. `[]`) gives `400 invalid_body` before validation runs.

---

## 5. Security considerations

| Topic | Current state | Recommendation |
|---|---|---|
| **XXE / entity expansion** | `data.xml/parse-str` is called with `:support-dtd false :supporting-external-entities false`, so DOCTYPE-based external entities and "billion laughs" expansion are rejected. | Keep a regression test with a malicious DTD. Re-check if the XML library changes. |
| **Input validation** | Every write path (create, update, and each imported record) passes through `support.model/validate`: types, enums, email regex, length bounds (subject 1–200, description 10–2000), ISO-8601 timestamps. Unknown keys are dropped through `select-keys`. Path ids are only used as map keys. | Add length limits for currently unbounded strings (`customer_name`, `assigned_to`, tags, `browser`) and a maximum number of tags. |
| **XSS in the UI** | Ticket data is rendered through `esc()` (escapes `& < > " '`) or `textContent` before going into `innerHTML`. | Add a strict `Content-Security-Policy` header (`default-src 'self'`) as a second layer. |
| **Authentication / authorisation** | **None.** Anyone who can reach the port can read, change, delete and import tickets. Out of scope for the homework. | Put the service behind an authenticating proxy or add middleware (OIDC/JWT or API keys), role checks (agent vs admin for delete/import/force), and audit identity in the decision log (`actor` field). Add CSRF protection if cookie sessions are used. Add TLS. |
| **Upload size / DoS** | **Not enforced.** Ring's multipart middleware writes the upload to a temp file, then `slurp` reads it fully into memory, and every parsed record is kept. A large file can exhaust the heap. `GET /tickets` has no pagination either. | Limit request size at Jetty or the reverse proxy (e.g. 5 MB) and limit the record count in `import-text`. Stream CSV parsing. Add pagination and rate limiting. |
| **Error leakage** | 500s return a generic message; details only go to the server log. Parse errors echo the parser message (e.g. line/column), which is useful and harmless. | — |
| **Data at rest** | PII (emails, names) lives only in process memory and disappears on restart. | With a database: encryption at rest, a retention policy, and PII masking in logs (the decision log currently prints only ids and classification fields). |

---

## 6. Performance considerations

### Measured numbers
Apple Silicon laptop, 3 runs of the `performance-test` suite:

| Scenario | Time |
|---|---|
| Create 1 000 tickets with auto-classify | ≈ 50 ms |
| Import sample CSV (50 records) | ≈ 29 ms |
| Import sample JSON (20 records) | ≈ 6 ms |
| Import sample XML (30 records) | ≈ 24 ms |
| Classify 1 000 tickets | ≈ 45–57 ms |
| 10 filtered queries over 10 000 tickets (total) | ≈ 22–29 ms |
| 100 concurrent HTTP requests (real Jetty) | ≈ 200 ms |

Classification costs about 50 µs per ticket and is the main cost of create and import. CSV and XML imports cost more than JSON per record because of parser setup and XML tree building, but all are far below anything a user would notice.

### List filtering is a linear scan
`store/list-tickets` reads every ticket from the snapshot, applies exact-match filters and a lower-cased substring `q`, then sorts by `(created_at, id)` descending. That is O(n log n) per request with no indexes and no pagination. About 2–3 ms per query at 10k tickets is fine. At around 10⁵–10⁶ tickets, or with heavy read traffic, it will not be. Options: secondary indexes kept in the same `swap!` (e.g. `{:by-status {status #{id}}}`), a sorted map by `created_at`, pagination with `limit`/cursor, or a move to a database (§4).

### Memoised regex patterns
`classifier/pattern` is `(memoize keyword-pattern)`. Each keyword's regex is compiled once and reused for every later ticket, so classification only runs `re-find` over the text (61 category keywords plus 11 priority keywords per ticket). The cache is bounded by the fixed keyword set, so the unbounded growth of `memoize` is not a risk here.

### Contention on the single atom
- Reads (`@store`) are lock-free snapshots and never block or get blocked.
- Writes are compare-and-set with retry. Under many concurrent writers, the swap function can re-run, so it must stay cheap and pure. That holds here: classification, validation and parsing all run **before** the swap, and only `assoc`/`update`/`into` run inside it. An import is a single swap for the whole batch.
- The 100-concurrent-request benchmark finishes in about 200 ms.
- Limits: all writes go through one memory location, so throughput is capped by CAS retries on very hot write paths. Ticket and log updates are separate swaps, so they are not atomic together (a crash cannot happen between them in memory, but a reader can briefly see a log entry before its ticket). `auto-classify!` and `update-ticket!` make their decisions inside the swap function: the `manual_override` check and the manual-change detection see the same ticket version that is written. So a manual `PUT` racing a non-forced auto-classify is never silently overwritten. The auto-classify then reports `409 manual_override`. The classifier itself runs on the snapshot read before the swap. If the description changes in that window, the result reflects the previous text. That is harmless, and the next classification corrects it.

### Other notes
- No pagination on `GET /tickets`, so response size grows linearly. The UI fetches the full filtered list.
- Every decision is logged to stdout with `slf4j-simple` (synchronous). At high import volume, switch to an async appender or lower the level.
- The JVM's first requests are slower because of JIT warm-up, so single cold measurements will be higher than the table.
