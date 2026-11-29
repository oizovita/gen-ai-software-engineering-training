# claude-mem export — Homework 2

Sanitized export of the homework-related entries in the local claude-mem database
(`~/.claude-mem/claude-mem.db`, project `gen-ai-software-engineering-training`).
Absolute paths were replaced with repo-relative ones. Regenerate with the query in `docs/memory-setup.md`.

| # | Type | Origin | Title |
|---|------|--------|-------|
| 1 | discovery | save_memory | HW2 stack decisions (Clojure) |
| 2 | discovery | save_memory | HW2 classification & API behavior decisions |
| 3 | discovery | save_memory | HW2 docs, data, git workflow decisions |
| 4 | discovery | save_memory | claude-mem setup pitfall: Bun required |
| 13 | decision | auto-captured | XML importer disables DTD and external entity support to block XXE |
| 18 | bugfix | auto-captured | Malformed JSON bodies now return 400 malformed_json via middleware reordering |
| 21 | bugfix | auto-captured | Default 404 and 405 handlers now return JSON bodies via raw-json helper |
| 27 | discovery | save_memory | HW2 pitfall: reitit/muuntaja middleware order and default handlers |
| 47 | decision | auto-captured | Homework-2 task order changed: docs moved after UI and benchmarks |
| 54 | discovery | save_memory | HW2 test results and benchmark numbers |
| 57 | bugfix | auto-captured | demo/run.sh seed step fails with Python SyntaxError from broken escaping |
| 58 | bugfix | auto-captured | demo/run.sh seed step fixed by switching to %-formatted print; all sample imports seed successfully |

## #1 — HW2 stack decisions (Clojure)

*discovery · 2026-11-29 14:54 UTC · saved explicitly with save_memory*

Homework 2 (support ticket system, homework-2/TASKS.md) is built in Clojure on branch homework-2 (from fork main 127acfc). Stack: Clojure CLI + deps.edn (aliases :run :test :coverage), Ring + Jetty + Reitit routing, Muuntaja/jsonista JSON, Malli validation, clojure.data.csv, clojure.data.xml. Storage: in-memory atom {id -> ticket}. Front-end: vanilla HTML/CSS/JS in resources/public served by same Jetty (no CORS, no build). Tests: clojure.test + Kaocha + kaocha-cloverage (>85%) in homework-2/tests/, counts per spec 11/9/6/5/5/10/5/5; ring-mock for handler tests, real Jetty on random port for concurrency/e2e. Full plan: homework-2/docs/PLAN.md.

## #2 — HW2 classification & API behavior decisions

*discovery · 2026-11-29 14:54 UTC · saved explicitly with save_memory*

Classification: deterministic weighted keywords over subject+description (case-insensitive, multi-word phrases weigh more); winner = max score; confidence = winner share adjusted by match count; no matches -> other, confidence 0.2. Priority rules in order urgent -> high -> low -> else medium. Stored as ticket.classification {category priority confidence reasoning keywords classified_at manual_override}. PUT changing category/priority sets manual_override; auto-classify overwrites manual only with ?force=true. ?auto_classify=true on POST /tickets and /tickets/import (default off). Decisions logged to stdout + journal at GET /tickets/:id/classification-log. GET /tickets filters: category priority status assigned_to customer_id q; sort created_at desc. Import: unparseable/unsupported -> 400; parsed -> 201 with {total successful failed errors[]}.

## #3 — HW2 docs, data, git workflow decisions

*discovery · 2026-11-29 14:54 UTC · saved explicitly with save_memory*

Docs via subagents with different models (noted in each header): README Sonnet, API_REFERENCE Haiku, ARCHITECTURE Opus, TESTING_GUIDE Sonnet, + docs/memory-setup.md; >=3 Mermaid diagrams. Sample data sample_tickets.csv/json/xml (50/20/30) + invalid files in tests/fixtures/; demo/ has run script + requests.http. 5 benchmarks with generous thresholds, real numbers in TESTING_GUIDE. User takes ALL screenshots. Git: one commit per Task 1..7, author <personal email>; push/PR only on user's command (SSH push needs ssh-add of personal key; HTTPS fetch works).

## #4 — claude-mem setup pitfall: Bun required

*discovery · 2026-11-29 14:54 UTC · saved explicitly with save_memory*

claude-mem worker daemon (port 37701) needs the Bun runtime (uses bun:sqlite). Without Bun it writes ~/.claude-mem/CAPTURE_BROKEN and every MCP call fails with "worker could not complete this request". Fix: brew install oven-sh/bun/bun (1.4.5 installed 2026-11-29). Also: /plugin marketplace add alone does not install it; need /plugin install claude-mem@thedotmack and a session restart for hooks. On this machine the cc-plugin-sec-default plugin runs first and skips claude-mem's SessionStart/session.append hooks, so automatic capture is blocked; explicit save_memory/search via MCP still work.

## #13 — XML importer disables DTD and external entity support to block XXE

*decision · 2026-11-29 14:56 UTC · captured automatically by claude-mem hooks*

The XML importer accepts user-uploaded files, so it disables DTD processing and external entity resolution to prevent XML external entity attacks. Because parse-str is lazy, the code forces the full tree with tree-seq inside the try block so that syntax errors are caught at parse time rather than later during traversal.

- support.importers.xml/parse calls clojure.data.xml/parse-str with :support-dtd false and :supporting-external-entities false.
- The xml.clj namespace docstring states that DTDs and external entities are disabled to rule out XXE.
- Malformed XML or a root element other than <tickets> raises an ex-info with :type :parse-error.

## #18 — Malformed JSON bodies now return 400 malformed_json via middleware reordering

*bugfix · 2026-11-29 14:57 UTC · captured automatically by claude-mem hooks*

The homework-2 support API returned 500 instead of the intended 400 malformed_json when a request body was not valid JSON. The cause was that the combined rrmm/format-middleware performed request decoding outside the exception-middleware scope, so Muuntaja decode exceptions were never routed to the :muuntaja/decode handler. The fix splits format handling into negotiate, response, and request stages and places exception-middleware between response encoding and request decoding. Decode errors raised by format-request-middleware now pass through exception-middleware, which returns a JSON 400 with error malformed_json and message "Request body is not valid JSON". This is the same handler already defined for :muuntaja/decode, so the error contract is unchanged for clients. The edit was applied to the router :data map in the app function, and the userModified flag was false. Verification was not visible in this tool use.

- In homework-2/src/support/handler.clj, the single rrmm/format-middleware was replaced by rrmm/format-negotiate-middleware, rrmm/format-response-middleware, and rrmm/format-request-middleware.
- exception-middleware now sits between rrmm/format-response-middleware and rrmm/format-request-middleware in the router :middleware vector.
- The router middleware order is parameters-middleware, format-negotiate, format-response, exception-middleware, format-request.
- The :muuntaja/decode exception handler in exception-middleware maps malformed request bodies to HTTP 400 with error code malformed_json.
- Before the fix, request decoding ran inside the combined format middleware, outside exception-middleware, so decode errors bypassed the 400 mapping and produced a 500.
- A code comment in the router config explains that exception sits between response encoding and request decoding so malformed JSON becomes a JSON 400.

## #21 — Default 404 and 405 handlers now return JSON bodies via raw-json helper

*bugfix · 2026-11-29 14:57 UTC · captured automatically by claude-mem hooks*

The earlier PATCH /tickets 500 came from the ring default method-not-allowed handler returning a plain Clojure map that the Jetty servlet adapter could not stream. The fix adds raw-json, which manually encodes the body with jsonista and sets the JSON content type. Both :not-found and :method-not-allowed default handlers now pass their responses through this helper. After restarting the server and retesting, PATCH on /tickets correctly returns 405 method_not_allowed with a JSON body, and an unknown route returns 404 not_found with a JSON body. This resolves the open issue from the earlier PATCH test. The approach encodes bodies manually rather than moving the default handlers into the router middleware chain, which keeps the change local to the default handler wiring.

- Added a private raw-json function in homework-2/src/support/handler.clj that serializes the :body with jsonista.core/write-value-as-string and sets Content-Type to application/json; charset=utf-8.
- Added the require [jsonista.core :as json] to the support.handler ns form.
- The :not-found and :method-not-allowed default handlers in ring/create-default-handler now wrap their error-response maps with raw-json.
- After the change, PATCH localhost:3911/tickets returns HTTP 405 with body {"error":"method_not_allowed","message":"Method not allowed"} instead of the previous empty 500.
- After the change, GET localhost:3911/nope returns HTTP 404 with body {"error":"not_found","message":"Route not found"}.
- The default handlers sit in ring/routes outside the router :data :middleware chain, so Muuntaja response encoding never applied to them, which is why the raw map bodies failed.

## #27 — HW2 pitfall: reitit/muuntaja middleware order and default handlers

*discovery · 2026-11-29 14:59 UTC · saved explicitly with save_memory*

In homework-2 (Clojure, reitit 0.7.2 + muuntaja): using rrmm/format-middleware before the exception middleware made malformed JSON bodies return 500, because decode errors are thrown outside the exception middleware. Fix: order [parameters, format-negotiate, format-response, exception, format-request]. Second pitfall: ring/create-default-handler (404/405) runs outside router middleware, so map bodies are not encoded and Jetty throws 'No implementation of write-body-to-stream for PersistentArrayMap' -> encode those bodies manually with jsonista (raw-json helper in support.handler). Architecture: support.model (Malli), support.store (atom), support.importers.{csv,json,xml}, support.classifier (pure), support.service (use cases + decision log), support.handler (HTTP only), support.main (Jetty; PORT env, default 3000; start {:port 0} for tests).

## #47 — Homework-2 task order changed: docs moved after UI and benchmarks

*decision · 2026-11-29 15:04 UTC · captured automatically by claude-mem hooks*

The homework-2 plan was reordered so that the front-end (Task 5) and the benchmark work (Task 6) finish before Task 4, which is documentation. Writing docs last means they reflect the shipped UI and measured benchmark results rather than planned or placeholder values. The work-state entry for the homework-2 list was updated to mark Task 5 done and record the new ordering.

- Homework-2 Task 5 (web front-end) is marked done in the homework-2 work-state list.
- The homework-2 task order was changed so Tasks 5 and 6 run before Task 4.
- The reason for the reorder is that Task 4's documentation must describe the final UI and use real benchmark numbers.

## #54 — HW2 test results and benchmark numbers

*discovery · 2026-11-29 15:05 UTC · saved explicitly with save_memory*

homework-2 test suite: 56 tests / 240 assertions, all green. Counts: ticket-api 11, ticket-model 9, import-csv 6, import-json 5, import-xml 5, categorization 10, integration 5, performance 5. Coverage (clojure -M:coverage, HTML at target/coverage/index.html): 95.08% forms / 97.76% lines; fail threshold 85. Benchmarks on Apple Silicon, 3 runs: create 1000 tickets w/ auto-classify ~50ms; import sample csv ~29ms, json ~6ms, xml ~24ms; classify 1000 ~45-57ms; 10 filtered queries over 10k tickets ~22-29ms total; 100 concurrent HTTP requests ~200ms. Ceilings: 3000/1000/1500/300 per query/10000 ms. Kaocha hides test stdout; use --no-capture-output to see [perf] lines. Run single suites with --focus support.<ns>-test.

## #57 — demo/run.sh seed step fails with Python SyntaxError from broken escaping

*bugfix · 2026-11-29 15:07 UTC · captured automatically by claude-mem hooks*

The new demo/run.sh was verified by launching it on port 3912 with SEED=1. The API and UI came up as expected, but the seeding branch failed. The python3 -c one-liner used to print the per-format success counts contains backslash-escaped double quotes inside an f-string. The escapes survive into the Python source and produce a SyntaxError, so the print statement never runs. Because the script runs with set -euo pipefail, the failure also terminates the script. The fix is to move the parsing into a separate Python file or use single-quoted keys so no escaping is needed inside the f-string. The demo script is not yet correct for SEED=1, though the server-start path works.

- Running SEED=1 ./demo/run.sh starts the API successfully and prints "API and UI running on http://localhost:3912" before the seed step fails.
- The seed step fails with SyntaxError: unexpected character after line continuation character in the inline python3 -c expression.
- The failing expression is an f-string that uses escaped double quotes inside d[...] keys, which the shell and Python both parse incorrectly.
- The script exits with code 1 under set -euo pipefail, and the import request's response is not parsed for any seeded format.
- The observer's verification command grepped for "seeded xml" with a 90-second wait, and the Bash call returned an error exit code without reaching that marker.

## #58 — demo/run.sh seed step fixed by switching to %-formatted print; all sample imports seed successfully

*bugfix · 2026-11-29 15:07 UTC · captured automatically by claude-mem hooks*

The seed-step bug in demo/run.sh was fixed by replacing the f-string with a %-formatted print call. The shell single quotes now wrap a plain Python expression with no internal escaping. After the change, the full SEED=1 path ran end to end on port 3912: the server came up, and each of the three sample fixture files was imported through the bulk endpoint with classification enabled, reporting every ticket as successful. This confirms the demo runner works for both server startup and data seeding. The change is still uncommitted.

- The inline python3 -c expression in demo/run.sh now uses print("seeded %s: %s/%s" % (d["format"], d["successful"], d["total"])) with no backslash-escaped quotes.
- Rerunning SEED=1 PORT=3912 ./demo/run.sh printed "seeded csv: 50/50", "seeded json: 20/20", and "seeded xml: 30/30".
- All 100 sample tickets (50 CSV, 20 JSON, 30 XML) imported successfully with auto_classify=true during the seed run.
- The earlier failure was caused by an f-string containing escaped double quotes inside a single-quoted shell argument.
