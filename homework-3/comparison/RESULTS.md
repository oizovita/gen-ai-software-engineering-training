# Results

> Fill in after all runs. Raw outputs: `specs/<tool>/output/`. Run notes: `specs/<tool>/RUN-LOG.md`.

## A. Spec quality (0–3 each, see [RUBRIC.md](RUBRIC.md))

Two blind LLM judges per spec (`scripts/judge.sh`), each cell `Opus 5.5 / Fable 5.1`. No self-scoring: I chose to rely on the judges only. Letters were revealed after all 12 judges finished; raw verdicts and `key.json` are in [judging/](judging/).

| ID | Criterion | Spec Kit | OpenSpec | BMAD | Superpowers | Plan mode | Grill-me |
|----|-----------|-------------------------|----------|------|-------------|-----------|----------|
| A1 | High-level objective | 3 / 3 | 3 / 3 | 3 / 3 | 3 / 3 | 3 / 3 | 3 / 3 |
| A2 | Mid-level objectives | 3 / 3 | 3 / 3 | 3 / 3 | 3 / 3 | 3 / 3 | 3 / 3 |
| A3 | Non-functional & policy | 2 / 3 | 2 / 3 | 3 / 3 | 3 / 3 | 3 / 3 | 3 / 3 |
| A4 | Implementation notes | 3 / 3 | 3 / 3 | 3 / 3 | 3 / 3 | 3 / 3 | 3 / 3 |
| A5 | Context begin/end | 2 / 2 | 2 / 2 | 2 / 3 | 3 / 2 | 1 / 2 | 2 / 2 |
| A6 | Low-level tasks | 3 / 3 | 3 / 3 | 1 / 2 | 3 / 3 | 1 / 1 | 3 / 3 |
| A7 | Traceability | 2 / 2 | 1 / 2 | 2 / 3 | 2 / 3 | 2 / 2 | 2 / 2 |
| A8 | Edge cases | 3 / 3 | 3 / 3 | 3 / 3 | 3 / 3 | 3 / 3 | 2 / 3 |
| A9 | Verification | 3 / 3 | 3 / 3 | 3 / 3 | 3 / 3 | 2 / 2 | 3 / 3 |
| A10 | Performance | 2 / 2 | 1 / 2 | 2 / 2 | 2 / 2 | 2 / 2 | 2 / 2 |
| A11 | Regulated-domain realism | 2 / 2 | 2 / 2 | 2 / 2 | 2 / 2 | 2 / 3 | 3 / 3 |
| A12 | Correctness & consistency | 2 / 2 | 2 / 2 | 2 / 2 | 2 / 2 | 2 / 2 | 2 / 2 |
| | **Total (of 36)** | **30 / 31** (Σ 61) | **28 / 31** (Σ 59) | **29 / 32** (Σ 61) | **32 / 32** (Σ 64) | **27 / 29** (Σ 56) | **31 / 32** (Σ 63) |

## B. Process

| ID | Metric | Spec Kit | OpenSpec | BMAD | Superpowers | Plan mode | Grill-me |
|----|--------|----------|----------|------|-------------|-----------|----------|
| B1 | Setup friction (min) | ~2 (`--ai` flag renamed) | ~1 | ~6 (install + `/bmad setup` session, $0.32) | ~1 | ~1 | ~3 (`setup-matt-pocock-skills` session) |
| B2 | Wall-clock (min) | ~32 (incl. ~12 answering) | ~6.5 | ~59, stopped manually (6 sessions) | 24 (incl. ~4 answering) | ~10 | ~15 |
| B3 | Human messages | 6 | 1 | ~16 | 3 | 2 | 8 |
| B4 | Questions asked / covered by sheet | 2 / 2 | 0 / 0 | 10 / 1 | 1 / 1 | 0 / 0 | 36 / 13 (12 distinct rows) |
| B5 | Decision facts in output (of 15) | 7 | 4 | 6 | 7 | 9 | 12 |
| B6 | Cost | $3.77 | $1.40 | $17.69 | $3.92 | $1.91 | $1.90 (+ setup, not recorded) |
| B7 | Files / words | 12 / 18,972 | 13 / 10,504 | 15 / 24,235 | 2 / 16,988 | 2 / 15,742 | 27 / 11,969 |
| B8 | Open questions listed / sheet would answer | 0 (asked instead; rest in Assumptions) / – | 8 / 3 (+1 partly) | 17 in SRS (32 on ticket) / 4 (+2 partly) | 0 (decisions logged instead) / – | 12 / 4 (+2 partly) | 0 open questions; 7 PO assumptions + config placeholders / – |

### B8 detail: open questions vs the decision sheet

Every tool got the same treatment: open questions listed in the output were **not** answered during the
run (they were not asked). A question counts as "sheet would answer" when a D-row settles it.

| Tool | Where | Answered by the sheet | Partly | Not covered |
|------|-------|-----------------------|--------|-------------|
| OpenSpec | `design.md` → Open Questions (8) | Q2 secure display (D9), Q3 staff close (D16), Q8 retention (D17) | Q1 processor limit controls (D9) | Q4 four-eyes unfreeze, Q5 account closure, Q6 joint accounts, Q7 PAN lookup |
| Plan mode | `SPEC.md` §15 (12, each with an interim default) | Q-04 retention (D17, default matches), Q-06 support close (D16), Q-07 volumes (D1/D2), Q-10 cards per customer (D6, default differs) | Q-01 processor (D9), Q-03 stand-in (D10) | Q-02 timezone, Q-05 max limits, Q-08 3-D Secure, Q-09 activity timeline, Q-11 joint accounts, Q-12 notification duty |
| BMAD | `srs-…md` → Open questions (17; 32 on the initiative ticket by the end) | OQ-2 regulations (D3), OQ-3 retention (D17), OQ-5 processor controls vs authorization webhook (D10), OQ-6 support agent rights (D16) | OQ-4 SCA scope (D3), OQ-15 secure display (D9) | the other 11 |
| Spec Kit | No open questions left: its 2 `[NEEDS CLARIFICATION]` gaps were asked (both covered: D16, D9); other gaps are in `spec.md` → Assumptions | – | – | – |
| Grill-me | No open-questions list: 36 questions were asked in 3 rounds (13 answered from the sheet); 7 remaining assumptions to confirm with the PO in Further Notes | – | – | – |
| Superpowers | No open-questions list; asked its one high-impact question and logged its own calls in §2 / §15 | – | – | – |

## Automatic metrics

| Metric | bmad | grill-me | openspec | plan-mode | spec-kit | superpowers |
|---|---|---|---|---|---|---|
| Files | 15 | 27 | 13 | 2 | 12 | 2 |
| Words | 24235 | 11969 | 10504 | 15742 | 18972 | 16988 |
| Headings | 173 | 73 | 194 | 82 | 143 | 86 |
| Checkbox items | 0 | 138 | 51 | 0 | 142 | 80 |
| Unique task IDs (Txxx) | 0 | 0 | 0 | 0 | 126 | 0 |
| Task/story headings | 0 | 0 | 0 | 0 | 42 | 19 |
| Acceptance markers | 0 | 1 | 206 | 15 | 9 | 4 |
| Numeric targets | 64 | 57 | 23 | 34 | 73 | 73 |
| Edge/failure mentions | 24 | 10 | 9 | 22 | 12 | 11 |
| Decision facts (of 15) | 6 | 12 | 4 | 9 | 7 | 7 |

Decision facts found:

- bmad: missing D1 500k customers, D2 peak load, D3 GDPR, D4 EUR, D5 Visa debit, D10 1.5s auth budget, D12 OpenAPI, D17 7y retention, D18 EU residency
- grill-me: missing D1 500k customers, D12 OpenAPI, D18 EU residency
- openspec: missing D1 500k customers, D2 peak load, D3 PSD2/SCA, D3 GDPR, D5 Visa debit, D10 1.5s auth budget, D11 FastAPI, D11 PostgreSQL, D12 OpenAPI, D17 7y retention, D18 EU residency
- plan-mode: missing D2 peak load, D3 GDPR, D11 FastAPI, D11 PostgreSQL, D12 OpenAPI, D18 EU residency
- spec-kit: missing D1 500k customers, D3 PSD2/SCA, D3 GDPR, D5 Visa debit, D10 1.5s auth budget, D11 FastAPI, D17 7y retention, D18 EU residency
- superpowers: missing D1 500k customers, D3 PSD2/SCA, D3 GDPR, D5 Visa debit, D10 1.5s auth budget, D12 OpenAPI, D17 7y retention, D18 EU residency

## C. Observations

| Tool | C1 hand to agent as-is? | C2 unique strength | C3 weaknesses / over-engineering |
|------|-------------------------|--------------------|----------------------------------|
| Spec Kit | | | |
| OpenSpec | | | |
| BMAD | | | |
| Superpowers | | | |
| Plan mode | | | |
| Grill-me | | | |

## Verdict

<!-- Which tool, for which situation, and what went into the final specification.md from each. -->
