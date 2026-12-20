---
name: research-quality-measurement
description: Defines research quality levels and how to assign one when verifying a codebase research document, so verified-research.md always reports quality in the same format
---

# Research Quality Measurement

Use this skill when checking a codebase research document (for example `research/codebase-research.md`) against the source code. It tells you what to count, which quality level to assign and how to report it.

## What to count

Go through every claim in the research that points at code: a `file:line` reference, a quoted snippet, or a statement about what a function does. Mark each claim with one of these labels:

- **Verified**: the file exists, the line range is correct (±2 lines), and any quoted snippet matches the source apart from whitespace.
- **Drifted**: the code exists and the claim is right, but the line numbers are off by more than 2 or the snippet is slightly out of date.
- **Wrong**: the file or code does not exist, the snippet does not match, or the statement about behaviour is false.
- **Unverifiable**: the claim has no reference that you can check.

Then count:

- `accuracy = verified / (verified + drifted + wrong)`, as a percentage. Leave out unverifiable claims.
- `root causes covered`: how many of the reported symptoms in `bug-context.md` the research explains with a verified root cause.

## Quality levels

Assign the highest level whose conditions all hold.

| Level | Label | Conditions |
|---|---|---|
| 4 | **EXCELLENT** | accuracy ≥ 95%, no Wrong claims, every symptom has a verified root cause, and the research names the change location for each one |
| 3 | **GOOD** | accuracy ≥ 85%, no Wrong claim about a root cause, every symptom has a verified root cause |
| 2 | **ADEQUATE** | accuracy ≥ 70%, at least one symptom has a verified root cause; gaps are listed so a planner can close them |
| 1 | **POOR** | accuracy < 70%, or a root cause rests on a Wrong claim, or no symptom has a verified root cause |

Status:

- **PASS** for EXCELLENT and GOOD: the Bug Planner can use the research as is.
- **PASS WITH NOTES** for ADEQUATE: the planner can use it, but must read the Discrepancies section first.
- **FAIL** for POOR: the research has to be redone before planning.

## Report format

`verified-research.md` must contain these sections in this order:

```markdown
# Verified Research: <bug folder name>

## Verification Summary
- Status: PASS | PASS WITH NOTES | FAIL
- Research Quality: <level number> - <LABEL>
- Claims checked: <n> (Verified <n>, Drifted <n>, Wrong <n>, Unverifiable <n>)
- Accuracy: <percent>
- Root causes covered: <n> of <n> symptoms

## Verified Claims
| # | Claim | Reference | Result |
(one row per Verified or Drifted claim; for Drifted, give the correct lines)

## Discrepancies Found
(one entry per Drifted, Wrong or Unverifiable claim: what the research says, what the code says, the correct file:line; write "None" if there are none)

## Research Quality Assessment
- Level: <level number> - <LABEL>
- Reasoning: <which conditions from the table hold and which do not>
- Notes for the Bug Planner: <corrected references or gaps to close>

## References
(every file:line you opened, as a list)
```

Keep the report factual. Do not add new root causes of your own. If you find one the research missed, list it under Discrepancies as a gap.
