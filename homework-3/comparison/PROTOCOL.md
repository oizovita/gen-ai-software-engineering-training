# Comparison protocol

Goal: produce the homework-3 specification with six spec-driven tools (the sixth, grill-me, added after the first five runs) from **identical input** and
compare the results fairly. The only thing that should differ between runs is the tool.

| Tool | Version | Native flow (stop point) |
|------|---------|--------------------------|
| GitHub Spec Kit | specify CLI 1.4.5 | constitution → specify → clarify → plan → tasks (stop before implement) |
| OpenSpec | 1.2.0 | propose a change → proposal / specs / design / tasks (stop before apply) |
| BMAD Method | record at install (`npx bmad-method@latest`) | analyst brief → PRD → architecture → epics & stories (stop before dev) |
| Superpowers | plugin 7.0.2 | brainstorming → design doc → writing-plans (stop before executing the plan) |
| Claude Code plan mode | Claude Code built-in | plan → approve → Claude writes the spec (baseline, no framework) |
| Matt Pocock skills (grill-me) | `mattpocock-skills` plugin 1.3.1 | init: `setup-matt-pocock-skills` (local tracker) → grill-me interview rounds → to-spec → to-tickets (stop once tickets are written) |

## Controlled variables

| Variable | Fixed to | Enforced by |
|----------|----------|-------------|
| Input | [BRIEF.md](BRIEF.md), unchanged | `run.sh new` copies it; it is the only project file |
| Model | `claude-opus-5-5` | Settings file passed with `claude --settings` (printed by `run.sh new`) |
| Agent harness | Claude Code CLI for every tool | All tools installed with their Claude Code integration |
| Plugins & skills | All user plugins off; superpowers / mattpocock-skills on only for their own run. User-level skills (`~/.claude/skills`) and built-in skills stay on, the same in every run | `enabledPlugins` in the `--settings` file; checked headlessly on 2026-12-06 |
| Workspace | Fresh git repo outside this repository holding **only `BRIEF.md`**, with neutral commit messages | `run.sh new` creates `~/spec-runs/hw3-<tool>`; settings and snapshot markers live in `~/spec-runs/.state`, which the run cannot read |
| Memory | Auto-memory off; claude-mem off; new session per run | `autoMemoryEnabled: false`, plugin disabled, no `--resume`/`--continue` across tools |
| Plans | Written into the workspace (`./plans`), not the shared `~/.claude/plans` | `plansDirectory: "plans"`; collected with the rest |
| Cross-run reads | The repo, other runs, `~/.claude/{plans,projects}`, `~/.claude-mem` are unreadable | `permissions.deny` Read/Edit rules (checked: reading a sibling run fails) |
| claude.ai connectors | Off (Docs, Slack, Meetings…) | Launch as `ENABLE_CLAUDEAI_MCP_SERVERS=false claude` (printed by `run.sh new`) |
| First message | `Read BRIEF.md and write the specification it asks for.` | Same text everywhere; tools that need a slash command get it as the argument |
| Answers to questions | Exact wording from [DECISIONS.md](DECISIONS.md), or the fixed fallback | Rule 2 below |
| Collected output | Only files the tool created after its own init | `run.sh mark-init` + `run.sh collect` (git diff) |

## Rules during a run

1. **Follow the tool's own flow.** Run the steps the tool documents or suggests as "next", up to its
   stop point above. Optional quality steps (e.g. `/speckit.analyze`, `/speckit.checklist`) count only
   if the tool itself suggests them, and they go in the run log.
2. **Answer questions only from the decision sheet.** Paste the matching row's answer verbatim. If no row
   covers the question, reply: *"No preference — use your recommended option and record it as an
   assumption."* Never volunteer facts the tool did not ask for.
3. **Neutral nudges only.** Allowed: "continue", "yes", "approve", choosing the option the tool
   recommends, and running the next command. Not allowed: "add more edge cases", "make it more
   detailed", pointing at TASKS.md or the rubric. The tool never sees TASKS.md.
4. **No manual edits** to generated files before `collect`.
5. **Approve permission prompts** for file writes inside the workspace. Deny anything that reaches
   outside it.
6. **Time-box: 90 minutes** of wall-clock per tool. If it runs out, collect what exists and note it.
7. **One session per tool, in one sitting**, if possible. If you must resume, note it in the run log.
8. **Before quitting Claude Code**, run `/cost` (or `/usage`) and copy the numbers into the run log.
9. Leave at least an hour between runs, or run them in random order, so your own learning from earlier
   runs does not leak into how you answer later ones. Suggested order: plan-mode, superpowers, openspec,
   spec-kit, bmad (from lightest to heaviest flow).

## Step by step

```bash
cd homework-3
scripts/run.sh new <tool>          # prints the exact next commands for that tool
#   ... install/init the tool in the workspace as printed ...
scripts/run.sh mark-init <tool>
#   ... run the tool in Claude Code following the rules above, fill specs/<tool>/RUN-LOG.md ...
scripts/run.sh collect <tool>
#   to redo a run: scripts/run.sh archive <tool>  (moves workspace + transcripts to ~/spec-runs/.archive)
```

After all runs:

```bash
scripts/run.sh metrics             # paste the table into RESULTS.md
scripts/run.sh blind               # anonymized spec-A.md … spec-E.md + key.json in ~/spec-runs/hw3-blind
```

Then score each blind spec with [JUDGE-PROMPT.md](JUDGE-PROMPT.md), each in a **separate fresh** Claude
session so one spec does not anchor the next. Score them yourself against [RUBRIC.md](RUBRIC.md) as
well, and only then open `key.json`.

## After the comparison (homework deliverables)

These are written **after** all runs, so none of them can leak into a tool's input:

- `homework-3/specification.md`: built from the best-scoring output, with gaps filled from the others,
  in the layered shape TASKS.md requires. Each tool's raw output stays in `specs/<tool>/output/`.
- `homework-3/agents.md` and the editor rules (`homework-3/.claude/` or `.cursor/rules/`).
- `homework-3/README.md`: student summary, rationale, best-practice references, and the tool comparison
  (scores, metrics, observations).

## Incidents

- **plan-mode, first attempt (2026-12-06):** the session ran `git show` and printed the workspace
  `.claude/settings.json`, which then held the isolation config (plugin list, repo path, names of the
  other runs). No content leaked, but the model could tell it was part of a comparison. Fix: settings
  moved out of the workspace into `--settings`, neutral commit messages. The run was archived and
  redone; the first attempt is kept in `~/spec-runs/.archive` as an extra observation.

## Known limits of this comparison

- One run per tool (n=1). LLM output varies, so small score differences mean little.
- The same person answers questions in every run and learns along the way (rule 9 reduces this).
- Blind judging is partial: file layout and section names still give away some tools.
- Tools that ask more questions get more facts from the decision sheet. That is intended: asking good
  questions is part of what a spec tool is for.
