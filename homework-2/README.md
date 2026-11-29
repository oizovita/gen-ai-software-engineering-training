# 🎫 Homework 2: Customer Support Ticket System

> 📝 Written by **Claude Sonnet 5.5** (`claude-sonnet-5-5`) — one of several models used for the documentation set.

> **Student Name**: Oles Izovita
> **Date Submitted**: 2026-11-29
> **AI Tools Used**: Claude Code (Opus 5.5 for code; Sonnet 5.5, Haiku 5.5, Opus 5.5 for docs)
> **Memory plugin**: claude-mem

---

## 📋 Project Overview

An in-memory customer-support ticket system written in Clojure. It exposes a REST API, imports tickets in bulk from CSV, JSON and XML files, classifies tickets automatically, and ships a small web UI served by the same Jetty server. The task statement is in [TASKS.md](TASKS.md); agreed design decisions are in [docs/PLAN.md](docs/PLAN.md).

### Features

- **REST API**: create, list (with filters), get, update and delete tickets, plus bulk import and classification endpoints (`/tickets`, `/tickets/:id`, `/tickets/import`, `/tickets/:id/auto-classify`, `/tickets/:id/classification-log`). Details in [docs/API_REFERENCE.md](docs/API_REFERENCE.md).
- **Validation**: a single Malli schema (`support.model`) is used by HTTP create/update and by every importer.
- **Auto-classification**: a deterministic, weighted keyword classifier assigns a category (`account_access`, `technical_issue`, `billing_question`, `feature_request`, `bug_report`, `other`) and a priority (`urgent`, `high`, `medium`, `low`), with a confidence score, reasoning and matched keywords. Every decision is stored in a per-ticket classification log. A manual classification is protected unless `?force=true` is passed.
- **Multi-format import**: CSV, JSON and XML via multipart upload; format is detected from the filename or content type, or given explicitly. Each import returns a total / successful / failed summary with per-record errors. Malformed files are rejected with 400, and the XML parser is hardened against XXE.
- **Web UI**: vanilla HTML/CSS/JS (no build step) for browsing, filtering, creating, editing, importing and classifying tickets.

## 🏗️ Architecture

```mermaid
flowchart LR
    Browser["Browser<br/>web UI (resources/public)"] -->|HTTP / JSON| Jetty["Jetty<br/>support.main"]
    Client["curl / .http client"] -->|HTTP / JSON| Jetty
    Jetty --> Handler["Reitit handler<br/>support.handler"]
    Handler -->|static files| Browser
    Handler --> Service["Service layer<br/>support.service"]
    Service --> Model["Malli model<br/>support.model"]
    Service --> Classifier["Keyword classifier<br/>support.classifier"]
    Service --> Importers["Importers<br/>csv / json / xml"]
    Service --> Store["In-memory store<br/>support.store (atom)"]
    Importers --> Model
```

The handler only deals with HTTP; use cases and the classification decision log live in the service; all persistence goes through the store. See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## 🚀 Installation & Setup

### Prerequisites

- Java 21+
- Clojure CLI: `brew install clojure/tools/clojure`

### Run the API and UI

```bash
./demo/run.sh              # start the server on http://localhost:3000
SEED=1 ./demo/run.sh       # same, and import the sample CSV/JSON/XML files
PORT=8080 ./demo/run.sh    # use another port
clojure -M:run             # start directly (PORT env var, default 3000)
```

Then open <http://localhost:3000>. The `demo/run.sh` script waits until the API responds and, with `SEED=1`, uploads `tests/fixtures/sample_tickets.{csv,json,xml}` with auto-classification enabled. Ready-made API calls are in [demo/requests.http](demo/requests.http).

### Using the web UI

The UI is served from the same Jetty process at `/`, so there is nothing extra to build or start.

1. **Browse and filter**: the table lists all tickets. Use the filter bar (search text plus Category, Priority and Status dropdowns); **Clear** resets it.
2. **Create**: click **New ticket**, fill in the form and save. "Auto-classify on create" is checked by default.
3. **Inspect**: click a row to open the detail drawer.
4. **Classify, edit, delete**: use **Auto-classify**, **Edit** and **Delete** in the drawer.
5. **Import**: click **Import**, choose a `.csv`, `.json` or `.xml` file and upload; the dialog shows how many records succeeded and which failed and why.

Validation errors from the API are shown as toasts and inline in the forms. Data is held in memory, so it is lost when the server stops (use `SEED=1` to reload samples).

## 🧪 Running Tests

```bash
clojure -M:test                                        # all suites
clojure -M:test --focus support.ticket-api-test        # a single suite
clojure -M:test --no-capture-output                    # show performance test output
clojure -M:coverage                                    # tests + Cloverage
```

The coverage HTML report is written to `target/coverage/index.html`.

**Current results**: 56 tests, 240 assertions, 0 failures. Coverage: 95.08% forms / 97.76% lines (fail threshold 85%, configured in `tests.edn`).

See [docs/TESTING_GUIDE.md](docs/TESTING_GUIDE.md) for the test pyramid and sample data.

## 📁 Project Structure

```
homework-2/
├── deps.edn                 # deps + aliases :run, :test, :coverage
├── tests.edn                # Kaocha + Cloverage config
├── TASKS.md                 # task statement
├── src/support/
│   ├── main.clj             # Jetty entry point (PORT, default 3000)
│   ├── handler.clj          # Reitit routes, HTTP only
│   ├── service.clj          # use cases + classification decision log
│   ├── model.clj            # Malli schema and validation
│   ├── store.clj            # in-memory atom store
│   ├── classifier.clj       # keyword classifier
│   ├── importers.clj        # format detection + dispatch
│   └── importers/           # csv.clj, json.clj, xml.clj
├── resources/public/        # web UI: index.html, styles.css, app.js
├── tests/
│   ├── support/             # *_test.clj suites (API, model, classifier, importers, integration, performance)
│   └── fixtures/            # sample and invalid CSV/JSON/XML files
├── demo/                    # run.sh, requests.http
└── docs/                    # PLAN.md, API_REFERENCE.md, ARCHITECTURE.md, TESTING_GUIDE.md, memory-setup.md, screenshots/
```

## 📚 Documentation

- [docs/API_REFERENCE.md](docs/API_REFERENCE.md): endpoints, payloads, error codes
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md): layers, data flow, design decisions
- [docs/TESTING_GUIDE.md](docs/TESTING_GUIDE.md): test suites, fixtures, coverage
- [docs/memory-setup.md](docs/memory-setup.md): claude-mem setup
- [docs/PLAN.md](docs/PLAN.md): agreed design plan

## 🧠 Memory plugin

This homework was built with [claude-mem](https://github.com/thedotmack/claude-mem), a Claude Code plugin that keeps project context across sessions.

- **Install:** `brew install oven-sh/bun/bun`, then in Claude Code run `/plugin marketplace add thedotmack/claude-mem` and `/plugin install claude-mem@thedotmack`, then restart the session. Bun is required; without it the worker never starts.
- **Workflow:** key decisions, pitfalls and results were saved with `save_memory` (6 entries). About 60 more observations were captured automatically by the plugin's hooks. A `homework-2` work-state list tracked Tasks 1–7. A later session can pick up the work by searching memory (`search` → `timeline` → `get_observations`), without the project being pasted again.
- **What is committed:** memory lives in the local SQLite database `~/.claude-mem/claude-mem.db`, which is not part of the repo. The repo has a sanitized export in [docs/memory/memory-export.md](docs/memory/memory-export.md) and full setup notes in [docs/memory-setup.md](docs/memory-setup.md).

## 🖼️ Screenshots

**Web UI**

![Web UI](docs/screenshots/ui.png)

| Ticket detail with classification | New ticket |
|---|---|
| ![Ticket detail](docs/screenshots/ui_ticket_detail.png) | ![New ticket](docs/screenshots/ui_new_ticket.png) |
| **Edit ticket** | **Client-side validation** |
| ![Edit ticket](docs/screenshots/ui_edit_ticket.png) | ![Validation](docs/screenshots/ui_validation.png) |
| **Bulk import** | |
| ![Import](docs/screenshots/ui_import.png) | |

**Test coverage report**

![Test coverage](docs/screenshots/test_coverage.png)

---

<div align="center">

*This project was completed as part of the AI-Assisted Development course.*

</div>
