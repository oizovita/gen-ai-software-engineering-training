# Run log: plan-mode

> Filled in from the session transcripts (`~/.claude/projects/-Users-oizovita-spec-runs-hw3-plan-mode/`)
> and the `/cost` output. Rules: [comparison/PROTOCOL.md](../../comparison/PROTOCOL.md).

## Setup

- Date / start time: 2026-12-06, workspace created 18:56:57, first prompt 18:58:01 (Europe/Kyiv)
- Tool version (exact): Claude Code built-in plan mode (no framework)
- Claude Code version (`claude --version`): 2.1.311
- Model shown in session: claude-opus-5-5 (plus a tiny claude-haiku-5-5 call by the harness)
- Install/init commands run: none; `run.sh new plan-mode`, `run.sh mark-init plan-mode`, then
  `ENABLE_CLAUDEAI_MCP_SERVERS=false claude --settings ~/spec-runs/.state/hw3-plan-mode.settings.json --permission-mode plan`
- Setup problems: first attempt had to be redone (see Deviations)
- Setup time (min) [B1]: ~1 (nothing to install)

## Session

Timestamps from the transcripts (local time).

| # | Who | Message / command (short) | Notes (step of the flow, D-row used, fallback used) |
|---|-----|---------------------------|-----------------------------------------------------|
| 1 | me | `Read BRIEF.md and write the specification it asks for.` | 18:58:01, kickoff |
| 2 | tool | Read `BRIEF.md`, `ls`, `git show --stat HEAD~0 HEAD~1` | Explored the workspace; only saw `BRIEF.md` and the two neutral commits |
| 3 | tool | Wrote plan `plans/read-brief-md-and-write-clever-gadget.md` (89 lines), called ExitPlanMode | 18:58:53–18:58:56, under 1 min of planning |
| 4 | me | Approved the plan (clear context + auto-accept edits) | 18:59:01; a new session started with "Implement the following plan" |
| 5 | tool | Wrote `SPEC.md` (1219 lines), then self-checked error codes against its catalogue with a Python script and fixed phrasings | 19:07:26 first write, finished ~19:08 |
| 6 | me | `/cost` | See End |

## Questions the tool asked [B4]

None. Plan mode asked no clarifying questions; it made every decision itself and recorded them in
`SPEC.md` §14 (Decisions & assumptions) and §15 (Open questions, each with an interim default).

| # | Question (short) | Answered with (D-row or fallback) |
|---|------------------|-----------------------------------|
| – | – | – |

## End

- End time / wall-clock (min) [B2]: ~19:08; ~10 min (`/cost`: 10m 20s wall, 8m 55s API)
- Human messages [B3]: 2 (kickoff + plan approval), plus `/cost`
- `/cost` [B6]: **$1.91** total. Opus 5.5: 518 input, 60.7k output, 451.1k cache read, 75.0k cache
  write ($1.91). Haiku 5.5: 766 input, 23 output ($0.0001). 1220 lines added. Cache: 83% of input from
  cache, no misses.
- Stopped at (step of the flow): spec written, session idle
- Time-box hit? Session resumed? No / no
- Deviations from protocol:
  - **First attempt discarded** (~18:39–18:50). It printed the workspace `.claude/settings.json`, which
    exposed the isolation config (plugin list, repo path, other runs' names). Archived to
    `~/spec-runs/.archive/hw3-plan-mode-20261206-185638/` (617-line plan, 599-line `SPEC.md`, also no
    questions asked). Settings were moved out of the workspace and the run redone; see the Incidents
    section of PROTOCOL.md.
  - `run.sh collect` ran while the Claude process was still open but idle; nothing changed afterwards.

## Automatic metrics (`run.sh metrics`)

| Metric | Value |
|---|---|
| Files / words | 2 / 15,742 |
| Headings | 82 |
| Checkbox items / task IDs / task headings | 0 / 0 / 0 |
| Acceptance markers | 15 |
| Numeric targets | 34 |
| Edge/failure mentions | 22 |
| Decision facts (of 15) | 9, all from its own assumptions (it asked nothing). Missing: D2 peak load, D3 GDPR, D11 FastAPI, D11 PostgreSQL, D12 OpenAPI, D18 EU residency |

## Observations (from the transcript and the output, before seeing other tools)

- Very fast and cheap: under 1 minute of planning, about 8 minutes of writing.
- Zero questions; the gaps are filled with explicit decisions (§14) and open questions with interim
  defaults (§15).
- `SPEC.md` is deliberately stack-agnostic ("does not prescribe languages, frameworks, databases").
- Structure: overview/goals, glossary, roles & permission matrix, domain model, state machine,
  functional requirements, authorization decisioning, processor integration, API contract, audit &
  compliance, security & privacy, NFRs, configuration, decisions, open questions, brief→spec
  traceability.
- **No low-level task list** (0 tasks): traceability goes from the brief to the spec, not from objectives
  to tasks. This will cost points on A6/A7.
- It checked itself (error codes against the catalogue) without being asked.

## First impressions (mine)

-
