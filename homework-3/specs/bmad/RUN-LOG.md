# Run log: bmad

> Filled in from the session transcripts (`~/.claude/projects/-Users-oizovita-spec-runs-hw3-bmad/`, 7
> sessions) and the `/cost` output of each. Rules: [comparison/PROTOCOL.md](../../comparison/PROTOCOL.md).

## Setup

- Date / start time: 2026-12-06, workspace created ~20:40, measured run started 20:46 (Europe/Kyiv)
- Tool version (exact): BMAD Method v7 (skills from `bmad-code-org/BMAD-METHOD` @ `c978bf8`), installed
  with `npx bmad-method@latest install`, modules: core + BMad Method (BMM) only
- Claude Code version (`claude --version`): 2.1.311
- Model shown in session: claude-opus-5-5 (plus small claude-haiku-5-5 calls by the harness)
- Install/init commands run:
  1. `npx bmad-method@latest install` → 26 skills in `.claude/skills/` (router `bmad`, agents analyst /
     pm / architect / po / ux-designer / dev, facilitate, build, review, …) + `skills-lock.json`
  2. `/bmad setup` in its own Claude session (20:44–20:45, "go ahead with defaults") → created `_bmad/`
     (config, scripts, method). **$0.32, ~4 min wall**; not counted in the run
  3. `run.sh mark-init bmad` after setup, so `_bmad/` is not in the collected output
- Setup problems: the installer only installs skills; the project folder `_bmad/` needs the separate
  `/bmad setup` step
- Setup time (min) [B1]: ~6 (install + setup session)

## Session

BMAD routes work through persona agents and asks for a **fresh chat** per agent, so the run spans
6 Claude sessions. Timestamps from the transcripts (local time).

| # | Session | Who | Message / command (short) | Notes |
|---|---------|-----|---------------------------|-------|
| 1 | 1 | me | `/bmad Read BRIEF.md and write the specification it asks for` | 20:46, kickoff via the router |
| 2 | 1 | tool | Router handed off to **John (PM)** → `bmad-facilitate`; John wrote an SRS (BMad's template for regulated work) | 20:47–20:51; asked me nothing |
| 3 | 1 | tool | Two review subagents (rubric reviewer; fresh reader + payments expert); John rewrote the SRS | 20:52–21:00 |
| 4 | 1 | tool | Summary: SRS `status: draft`, 31 assumptions, 17 open questions, "decisions to confirm"; next: Sofia in a fresh chat | 21:01; decisions not answered (same treatment as other tools) |
| 5 | 2 | me | `/bmad What's the next step?` | 21:04, let the router pick |
| 6 | 2 | me | `yes, set the active initiative` | 21:07, procedural |
| 7 | 2 | tool | Set active initiative; "start a fresh chat and ask for Sofia: slice the SRS into the initiative and its epics" | 21:07 |
| 8 | 3 | me | `/bmad-agent-po slice the SRS into the initiative and its epics.` | 21:08, tool's own wording |
| 9 | 3 | me | `yes` | 21:13, procedural |
| 10 | 3 | tool | **Sofia (PO)** wrote the initiative ticket, `requirement-ownership.md`, `tickets.toml` and 9 epic tickets; recommended Winston (arch), then John (success measure, screen scope), Sally only if screens are in scope, then refine epic 1 | 21:12–21:15 |
| 11 | 4 | me | `/bmad-agent-architect design the architecture: …` (tool's wording) | 21:16 |
| 12 | 4 | tool | **Winston (architect)** asked 3 questions (platform/processor, hash-chain write model, does the request wait for the processor) | 21:16–21:19 |
| 13 | 4 | me | `1: <D11> <D9> 2: fallback 3: fallback` | 21:19 |
| 14 | 4 | tool | 2 follow-ups: expiry vs PAN-boundary invariant; is the account-closure feed on RabbitMQ | ~21:22 |
| 15 | 4 | me | `1: fallback 2: fallback` | 21:23 |
| 16 | 4 | tool | Wrote the architecture spine; ran rubric walk + fresh-read reviewers in the background; raised 3 SRS change requests; "Should I make any changes? If not, I'll mark the spine final." | 21:23–21:34 |
| 17 | 4 | me | `No changes, mark it final` | 21:34 |
| 18 | 5 | me | `/bmad-agent-pm settle the missing success measure and whether the App and Ops Console screens are in scope.` | 21:35 |
| 19 | 5 | tool | **John** asked for the outcome signal and screen scope | 21:35–21:36 |
| 20 | 5 | me | fallback (via the question dialog) | ~21:36 |
| 21 | 5 | tool | Screens out of scope (APIs only); OKR-1 support deflection −30%, OKR-2 reconciliation guardrail, both assumptions; ticket now has 32 open questions | 21:37 |
| 22 | 6 | me | `/bmad-agent-po refine epic 1 (create card)` | 21:38 |
| 23 | 6 | tool | **Sofia** asked 3 questions about conflicts between the SRS and the spine (201 vs 202 timeout, `IDEMPOTENCY_KEY_IN_PROGRESS`, `SYNC_STUCK` audit action) | ~21:39–21:42 |
| 24 | 6 | me | fallback ×3 (via the question dialog) | ~21:39–21:42 |
| 25 | 6 | tool | Epic 1 refined (12 EARS requirements `E01-REQ-xx`); next: Winston `arch-epic` for epic 1 in a fresh chat, then stories | 21:43 |
| 26 | – | me | **Stopped the run** (my decision, ~21:45) | before arch-epic and before any stories |

## Questions the tool asked [B4]

| # | Agent | Question (short) | Answered with |
|---|-------|------------------|---------------|
| 1 | Winston | Platform (cloud, language, DB, broker) and which processor | D11 + D9 |
| 2 | Winston | Hash chain: lock chain head in the business transaction (A) or chain later (B)? | Fallback |
| 3 | Winston | Does the request wait for the processor (2 s budget, then 202 + worker)? | Fallback |
| 4 | Winston | Expiry conflicts with the PAN-boundary invariant: drop it at the boundary? | Fallback |
| 5 | Winston | Is the core-banking account-closure feed on RabbitMQ? | Fallback |
| 6 | John | Which outcome signal proves the initiative worked? | Fallback |
| 7 | John | Are the App and Ops Console screens in scope? | Fallback |
| 8 | Sofia | Create: when 201 vs 202 (10 s processor timeout vs 1.8 s inline deadline)? | Fallback |
| 9 | Sofia | Duplicate in-flight request: 409 `IDEMPOTENCY_KEY_IN_PROGRESS` not in the SRS | Fallback |
| 10 | Sofia | `SYNC_STUCK` audit action not in the SRS list | Fallback |
| – | various | Procedural: set active initiative, mark spine final, commit? | yes / no changes / not answered |

Domain questions: 10 (covered by the decision sheet: 1). Questions 8–10 were about conflicts between
two of its own documents (SRS vs architecture spine).

## End

- End time / wall-clock (min) [B2]: stopped ~21:45; **~59 min** from kickoff (sum of session walls ~57 min);
  time-box of 90 min **not** reached
- Human messages [B3]: ~16 across 6 sessions (6 commands + ~10 answers), plus `/cost` per session
- `/cost` [B6] per session:

  | Session | Agent / step | Cost | Wall |
  |---|---|---|---|
  | setup (not counted) | `/bmad setup` | $0.32 | 3m 52s |
  | 1 | John: SRS + 2 reviewers | $5.28 | 17m 32s |
  | 2 | Router: active initiative | $0.41 | 4m 14s |
  | 3 | Sofia: initiative + 9 epics | $2.73 | 7m 36s |
  | 4 | Winston: architecture spine + 2 reviewers | $6.66 | 18m 14s |
  | 5 | John: OKRs + screen scope | $0.71 | 3m 4s |
  | 6 | Sofia: refine epic 1 | $1.90 | 6m 48s |
  | **Total (run)** | | **$17.69** | ~57m |

  Opus 5.5 did nearly all the work; Haiku 5.5 calls were under $0.001 per session.
- Stopped at (step of the flow): epic 1 refined; Winston `arch-epic` for epic 1 and story slicing not
  started; epics 2–9 not refined
- Time-box hit? Session resumed? No (stopped manually at ~59 min) / no
- Deviations from protocol:
  - Run stopped early by my decision (see First impressions).
  - Sofia's "next step: Winston arch-epic" was not followed.
  - `run.sh collect` ran while the last Claude process was still open but idle.

## Automatic metrics (`run.sh metrics`)

| Metric | Value |
|---|---|
| Files / words | 15 / 24,235 (2,004 lines; the most words of all tools) |
| Headings | 173 |
| Checkbox items / task IDs / task headings | 0 / 0 / 0. **No tasks or stories yet**; the flow stopped before story slicing |
| Requirements | SRS: FR/IR/QR/CR/DC ids, each with a source and a verification method (130 FR, 22 IR, 16 QR, 8 CR, 5 DC per the tool); epic 1: 12 EARS `E01-REQ-xx` |
| Acceptance markers | 0 (it uses EARS "shall" + per-requirement verification, which the counter does not catch) |
| Numeric targets | 64 |
| Edge/failure mentions | 24 |
| Decision facts (of 15) | 6. FastAPI/PostgreSQL only because I pasted D11 to Winston. Missing: D1, D2, D3 GDPR, D4 EUR, D5, D10, D12, D17, D18 |
| Open questions [B8] | SRS: 17 (+31 assumptions); initiative ticket: 32 by the end. Of the 17 SRS ones, the sheet answers 4 (OQ-2 regulations → D3, OQ-3 retention → D17, OQ-5 processor controls vs authorization webhook → D10, OQ-6 support agent rights → D16) and partly 2 (OQ-4 SCA scope → D3, OQ-15 secure display → D9) |

## Observations (from the transcripts and the output)

- The most elaborate process: a router plus four persona agents, each in its own fresh chat, with
  independent review subagents at each major artifact.
- Strong on regulated-domain rigor: every SRS requirement has an id, a source and a verification
  method; it refused to invent regulations ("I didn't invent any regulatory clause"); the architecture
  spine names invariants, race scenarios and SRS change requests explicitly.
- Asked nothing while writing the SRS (the most important document), then asked 10 questions later,
  mostly design details, and 3 of them about conflicts between its own SRS and spine.
- Most expensive by far ($17.69, ~4.5× Spec Kit) and still incomplete after an hour: no stories or
  tasks; its flow continues epic by epic (arch-epic → stories → … for 9 epics).
- Heavy orchestration overhead: I had to relay the next agent's prompt into a new chat 5 times.

## First impressions (mine)

- Stopped it at ~59 min: "this method definitely doesn't work" for this task. It is an endless chain of
  agents and fresh chats (each one hands off to the next and asks me to start a new chat), and after an
  hour there are still no tasks.
