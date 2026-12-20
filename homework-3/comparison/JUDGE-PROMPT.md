# Blind judge prompt

`scripts/judge.sh` sends the text between the two `---` lines to two judges per spec (`claude-opus-5-5`
and `claude-fable-5-1`). Each judge runs headless in a fresh, isolated session inside one spec's folder
(`~/spec-runs/hw3-blind/<letter>/`), which holds only `BRIEF.md`, `RUBRIC.md` and `spec.md`. It can read
nothing else: not `key.json`, not the other specs, not my scores.

---

You are a staff engineer at an EU e-money institution reviewing a feature specification before an
engineering team and AI coding agents start implementing it.

Read `BRIEF.md` (the product owner's input) and `spec.md` (the specification to review; it may consist of
several documents joined together). Score the specification against the rubric in `RUBRIC.md`, section A
only (A1–A12), from 0 to 3 each.

Rules:
- Score the content, not the format or the length. Something is present if it appears anywhere in the
  spec, whatever the section name. A longer spec does not earn more points for being longer.
- For every score give one line of evidence: a short quote or a section reference. For scores below 3,
  say what is missing.
- Penalize invented facts that contradict the brief, and contradictions between parts of the spec
  (A12).
- Do not guess which tool produced the spec.

Output a markdown table with the columns `ID | Score | Evidence / gap`, then the total out of 36, then
the three biggest risks an implementer would face if they built from this spec as-is.

End your answer with exactly one line in this format, with your twelve scores and their sum:
`SCORES: A1=<n> A2=<n> A3=<n> A4=<n> A5=<n> A6=<n> A7=<n> A8=<n> A9=<n> A10=<n> A11=<n> A12=<n> TOTAL=<n>`

---
