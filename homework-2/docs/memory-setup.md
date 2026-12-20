# Memory plugin setup — claude-mem

> 📝 Written by **Claude Opus 5.5** (`claude-opus-5-5`) — the model that installed and used the plugin while building this homework.

Homework 2 was built with [claude-mem](https://github.com/thedotmack/claude-mem). It is a Claude Code plugin that keeps project context between chat sessions.

## How it works

- **Automatic capture.** Hooks watch tool calls during a session. A background worker compresses what happened into *observations* (feature, bugfix, decision, discovery, …) using a small model (Haiku by default).
- **Explicit notes.** The agent can save durable notes itself with the `save_memory` MCP tool. It tracks to-do state with `work_state_write`.
- **Recall.** A new session starts with open work state and recent observations injected into context. The agent can then search memory in three steps: `search` → `timeline` → `get_observations`.
- **Storage.** Everything stays local: SQLite at `~/.claude-mem/claude-mem.db`, with the worker on `127.0.0.1:37701`. Nothing is stored in the repository. That is why this repo commits a sanitized export instead: [`docs/memory/memory-export.md`](memory/memory-export.md).

## Install (reproduce on another machine)

1. Install the **Bun** runtime. The worker uses `bun:sqlite` and does not start without it:
   ```bash
   brew install oven-sh/bun/bun        # or: curl -fsSL https://bun.sh/install | bash
   ```
2. In Claude Code, run both commands. Adding the marketplace alone does **not** install the plugin.
   ```
   /plugin marketplace add thedotmack/claude-mem
   /plugin install claude-mem@thedotmack
   ```
3. Restart the session (`/exit`, then `claude --continue`). Hooks only attach at session start; `/reload-plugins` is not enough.
4. Check that it is active:
   ```bash
   curl -s http://127.0.0.1:37701/health     # worker answers
   ls ~/.claude-mem/claude-mem.db            # database exists
   test ! -f ~/.claude-mem/CAPTURE_BROKEN && echo "capture OK"
   ```
   In Claude Code, the `mcp__plugin_claude-mem_mcp-search__*` tools appear and `save_memory` returns `Saved memory #N`.

### Pitfalls we hit

| Symptom | Cause | Fix |
|---|---|---|
| Every MCP call fails with “The worker could not complete this request” | Bun missing; the worker could not spawn. The reason is written to `~/.claude-mem/CAPTURE_BROKEN` | Install Bun, delete `CAPTURE_BROKEN` |
| Plugin listed but no tools or hooks | Only `marketplace add` was run | `/plugin install claude-mem@thedotmack` + restart |
| On the first restart, the SessionStart hook was reported as skipped | Another security plugin (`cc-plugin-sec-default`) runs its hooks first | Explicit `save_memory`/`search` still worked; auto-capture started once the worker was up |

## What was stored for this homework

There are **6 explicit entries**, saved with `save_memory`:

| # | Entry |
|---|---|
| 1 | Stack decisions: Clojure CLI, Reitit, Malli, atom store, vanilla UI, Kaocha + Cloverage |
| 2 | Classification and API behaviour: keyword weights, confidence, manual override, filters, import status codes |
| 3 | Docs, data and git workflow: model per doc, fixtures, one commit per task, screenshots by the user |
| 4 | Pitfall: claude-mem needs Bun |
| 27 | Pitfall: Reitit/Muuntaja middleware order and default 404/405 handlers + architecture map |
| 54 | Test results, coverage and benchmark numbers + how to run them |

Around **60 observations were captured automatically**, among them decisions such as XXE hardening and the task-order change, plus bugfixes such as the malformed-JSON 500 and the `demo/run.sh` seed script. There is also a `homework-2` work-state list tracking Tasks 1–7 with commit hashes.

The full sanitized text of these entries is in [`docs/memory/memory-export.md`](memory/memory-export.md).

## Using memory in a later session

1. Open a **new** session in this repository (plain `claude`, not `--continue`).
2. claude-mem injects the open `homework-2` work state and recent observations at start.
3. Ask, for example: *“Where are we on homework 2 and how do I run the tests?”* The agent runs a memory `search` (e.g. `homework-2 test results benchmark`) and answers from entries #54 and #1, without the project being pasted again.
4. Optional: open the memory viewer at http://127.0.0.1:37701 to browse entries.

## Regenerating the export

```bash
sqlite3 -header ~/.claude-mem/claude-mem.db \
  "select id, type, title, created_at from observations
   where project = 'gen-ai-software-engineering-training'
     and (id in (1,2,3,4,27,54) or type in ('decision','bugfix'))
   order by id"
```

Before committing, replace absolute paths and personal data. Never commit `~/.claude-mem/` itself: it holds the whole local history, including other projects.

## Evidence (screenshots, added by the author)

- `docs/screenshots/memory_plugin_active.png` — plugin installed/active (`/plugin` list or worker health)
- `docs/screenshots/memory_entries.png` — ≥5 homework entries (memory viewer or `search` result)
- `docs/screenshots/memory_recall.png` — a new session recalling the project from memory
