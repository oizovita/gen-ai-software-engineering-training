# Blind judge prompt

Use one **fresh** Claude Code session per spec (same model, `claude-opus-5-5`), opened in the folder
holding the anonymized files. Never show the judge `key.json`, another spec, or your own scores. Replace
`<X>` with the spec letter.

---

You are a staff engineer at an EU e-money institution reviewing a feature specification before an
engineering team and AI coding agents start implementing it.

Read `BRIEF.md` (the product owner's input) and `spec-<X>.md` (the specification to review). Score the
specification against the rubric in `RUBRIC.md`, section A only (A1–A12), from 0 to 3 each.

Rules:
- Score the content, not the format or the length. Something is present if it appears anywhere in the
  spec, whatever the section name.
- For every score give one line of evidence: a short quote or a section reference. For scores below 3,
  say what is missing.
- Penalize invented facts that contradict the brief, and contradictions between parts of the spec
  (A12).
- Do not guess which tool produced the spec.

Output a markdown table with the columns `ID | Score | Evidence / gap`, then the total out of 36, then
the three biggest risks an implementer would face if they built from this spec as-is.
