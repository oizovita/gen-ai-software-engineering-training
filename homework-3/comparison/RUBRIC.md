# Scoring rubric

Every criterion comes from [TASKS.md](../TASKS.md). Score each tool's **raw output** (before any manual
editing) from 0 to 3:

| Score | Meaning |
|-------|---------|
| 0 | Missing |
| 1 | Present but vague or generic: an implementer would still have to guess |
| 2 | Concrete and usable, with gaps |
| 3 | Concrete, complete, and specific to virtual cards: an implementer could work from it without asking |

Score the content, not the format. A tool that puts edge cases in `design.md` instead of `spec.md`
still earns the points.

## A. Spec quality (from TASKS.md)

| ID | Criterion | What a 3 looks like |
|----|-----------|---------------------|
| A1 | High-level objective | One crisp outcome statement plus a one-sentence scope boundary |
| A2 | Mid-level objectives | Several objectives, each **observable** ("what changes in the world") |
| A3 | Non-functional & policy | Security, privacy, audit, reliability and performance given as targets or ranges |
| A4 | Implementation notes | Data handling, idempotency, error semantics, money/ID formats, rules an agent must not break |
| A5 | Context: beginning / ending | Specific files, services and data stores before and after |
| A6 | Low-level tasks | Many small tasks, not a few generic bullets |
| A7 | Traceability | Every task points to the mid-level objective(s) it serves; no orphan objectives |
| A8 | Edge cases & failure modes | A table or list scoped to card lifecycle (concurrency, stale data, invalid limits, permissions, fraud patterns) with expected behavior and audit implications |
| A9 | Verification | Per-objective verification approach and test categories; several tasks carry checkable acceptance criteria / DoD |
| A10 | Expected performance | Measurable targets (latency percentiles, rate limits, pagination, consistency time), labeled as assumptions, with a reason given |
| A11 | Regulated-domain realism | PCI scope, PSD2/SCA, GDPR and audit concerns placed in the right layer, not a generic security essay |
| A12 | Correctness & consistency | No contradictions between files, no invented facts that conflict with the brief or the decision sheet |

**Spec quality score** = sum of A1–A12 (max 36).

## B. Process (record during the run)

| ID | Metric | How to measure |
|----|--------|----------------|
| B1 | Setup friction | Minutes from nothing to the first tool command, plus any problems |
| B2 | Wall-clock time | Minutes from the first prompt to the final artifact |
| B3 | Human messages | Number of messages you typed (answers, "continue", commands) |
| B4 | Clarifying questions | How many questions the tool asked; how many the decision sheet covered |
| B5 | Decision-sheet recall | Share of D1–D18 facts that appear in the final output (facts it never asked about can only come from assumptions) |
| B6 | Cost / tokens | From `/cost` or `/usage` at the end of each Claude Code session, if available |
| B7 | Artifacts | Number of files and words (from `run.sh metrics`) |
| B8 | Open questions identified | Questions the output lists as open (not asked during the run), and how many of them the decision sheet would have answered. Never answered during the run: the tool spotted the gap but did not ask |

## C. Subjective (after all runs)

| ID | Question |
|----|----------|
| C1 | Would I hand this to an AI agent as-is to implement? (yes / with edits / no) |
| C2 | What did this tool make me think about that the others did not? |
| C3 | What did it get wrong or over-engineer? |
