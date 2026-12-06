# Homework 3: Specification-Driven Design (Virtual Card Lifecycle)

> **Student:** Oles Izovita
> **Date:** 2026-12-06
> **AI tools:** Claude Code (Opus 5.5) running six spec-driven methods: GitHub Spec Kit, OpenSpec,
> BMAD Method, Superpowers, Claude Code plan mode and Matt Pocock's grill-me skills. The blind judges
> were Opus 5.5 and Fable 5.1.

## 1. Task summary

The task ([TASKS.md](TASKS.md)) is to write a layered, implementable specification for a regulated
finance feature, plus agent guidelines, editor rules and this README. No code is required.

I chose **virtual card lifecycle**: create, freeze/unfreeze, limits, transactions, close, and an ops
and compliance view. Instead of writing one spec directly, I generated it with **six different
spec-driven tools** under controlled conditions, scored the results blind, and then built the final
spec from the best parts.

| Deliverable | File |
|---|---|
| Specification | [specification.md](specification.md) |
| Agent guidelines | [agents.md](agents.md) |
| Editor / AI rules (Claude Code) | [.claude/CLAUDE.md](.claude/CLAUDE.md) |
| This README | [README.md](README.md) |
| Tool comparison: protocol, inputs, scores | [comparison/](comparison/) |
| Raw output and run log of each tool | [specs/](specs/) (`<tool>/output/`, `<tool>/RUN-LOG.md`) |
| Scripts used for the comparison | [scripts/run.sh](scripts/run.sh), [scripts/judge.sh](scripts/judge.sh), [scripts/compare.py](scripts/compare.py) |

## 2. Rationale

### 2.1 Why compare tools first

A spec is only as good as the questions asked while writing it. To see which tool asks the right ones,
I gave all six the same input and kept everything else fixed ([comparison/PROTOCOL.md](comparison/PROTOCOL.md)):

- **Same input.** Every tool got a product-owner-style brief ([comparison/BRIEF.md](comparison/BRIEF.md)).
  Facts the brief leaves out live in a decision sheet ([comparison/DECISIONS.md](comparison/DECISIONS.md),
  D1–D18). I pasted a row verbatim only when a tool asked for it; otherwise I answered "No preference —
  use your recommended option".
- **Same model and isolation.** Each tool ran in its own git workspace outside this repo. Every run used
  `claude-opus-5-5`, had all other plugins off, auto-memory off and the claude.ai connectors off. Deny
  rules blocked reads of the repo, the other runs and the global plan and memory stores. Settings were
  passed with `--settings` so the run could not read them. The first plan-mode attempt leaked that
  config and was redone (see the Incidents section of PROTOCOL.md).
- **Same rules during a run.** Only neutral nudges were allowed: "continue", accepting the tool's own
  recommendation, running its next command. I made no manual edits, and the time-box was 90 min.
- **Blind scoring.** Each tool's output was concatenated, tool names were masked, and two judges per
  spec (Opus 5.5 and Fable 5.1) scored it against a rubric derived from TASKS.md
  ([comparison/RUBRIC.md](comparison/RUBRIC.md)). Each judge ran in a fresh headless session that could
  read only its own spec.

### 2.2 How the final spec was built

[specification.md](specification.md) §11 records where each part came from:

- **Skeleton from Superpowers** (top judge score, 32/32): goals and anti-goals, the freeze-hold model,
  the safety direction (risk-reducing changes commit first, risk-increasing ones fail closed),
  reconciliation.
- **Authorisation engine from grill-me.** It was the only tool that designed for D10 ("we approve or
  decline within 1.5 s"). The other tools assumed the processor enforces limits, which contradicts the
  product owner.
- **Edge-case catalogue from Spec Kit**, extended to 34 rows, each with its user-visible outcome and
  its audit implication.
- **Every fact checked against DECISIONS.md.** The raw outputs disagreed with it in places: Kotlin
  instead of Python, 10-year retention instead of 7, 1M customers instead of 500k. The final spec uses
  the product owner's values.
- **The judges' risk lists turned into fixes:** one concurrency model (spec §4.5), one error
  catalogue (§4.8), an explicit SCA list (§3.1), GDPR erasure vs retention (§3.2), an ordering table for
  post-authorisation events (§4.6), and a one-audit-record-per-command rule (§4.7).

### 2.3 Layering choices

| Layer (TASKS.md) | Where | Choice |
|---|---|---|
| High-level objective | §1 | One outcome sentence plus one scope sentence. |
| Mid-level objectives | §2 | Ten objectives (MO-1…MO-10), each phrased as something observable and tagged with its source (brief or D-row). |
| Non-functional & policy | §3 | Security, privacy, audit, reliability and performance as targets, with the reasons in §3.6. |
| Implementation notes | §4 | Rules an agent must not break: money, ids, idempotency, concurrency, processor integration, audit, errors, API, retention, events. |
| Context | §6 | Existing services before the work, and the file tree, deployments, workers and data stores after it. |
| Low-level tasks | §7 | 24 tasks in the template's prompt/file/function/details shape, each with "Serves MO-x", "Blocked by" and a DoD checklist. |
| Cross-cutting | §5, §8, §9 | Edge-case table, per-objective verification, and an objective → task traceability matrix. |

### 2.4 How performance targets were chosen

Throughput and the authorisation deadline come from the product owner (D2: 1,000 auth/s and 300 req/s;
D10: 1.5 s). Everything else is marked **(assumed)** and justified in spec §3.6:

- **1.2 s internal cutoff, p99 ≤ 800 ms.** Deciding by 1.2 s leaves about 300 ms of network margin
  before the processor's stand-in takes over.
- **400 ms ledger timeout.** It keeps the worst case under the cutoff.
- **p95 300 ms reads / 500 ms writes.** Common mobile-banking budgets, with processor time excluded
  because we do not control it.
- **Freeze pushed in ≤ 10 s.** Our own decisions apply the freeze immediately, so the push only covers
  rare stand-in decisions.
- **Rate limits at about 10× human use.** They block reveal harvesting and creation churn without
  affecting real users.

### 2.5 How deep verification goes

- **Every task ends in a DoD checklist** that a reviewer can tick off from test names.
- **Every objective has a row in §8.1** with test categories and a human checkpoint (security review,
  fraud walkthrough, compliance export).
- **Tests run at the service's public seam.** PostgreSQL is real; external systems are scriptable
  fakes. This catches the failures that matter here (races, timeouts, out-of-order webhooks) without
  depending on a vendor that is not chosen yet.
- **A contract suite is the go-live gate for the real processor**, and the load test checks the
  authorisation budget.

## 3. Industry best practices and where they appear

| Practice | Where |
|---|---|
| PCI DSS scope reduction: the processor holds PAN and CVV, we keep only token, last 4 and expiry; details shown through the processor's iframe/SDK | spec §3.1, §4.2, MO-2, T14, T22; agents.md rule 1 |
| PSD2 strong customer authentication on risk-increasing actions only | spec §3.1 (SCA table), T05; E13 |
| GDPR: EU residency, data minimisation in logs, erasure vs legal-obligation retention | spec §3.2, §4.10; T20 |
| Immutable, atomic audit trail (same transaction, append-only, central store, 7 years) | spec §3.3, §4.7, MO-9, T04, T20; agents.md rule 3 |
| Least privilege: role matrix, separate DB roles, internal-only staff API, MFA | spec §3.1, §4.9, T03, T05, T16–T17 |
| Reason codes and notes on every staff action; audited staff reads | spec §4.9, T16, T17; E10 |
| No tipping-off: bank hold reasons hidden from the cardholder | spec §3.2, §4.3, E7; agents.md rule 10 |
| Exact money: integer minor units, no floats | spec §4.2, T02; agents.md rule 2; .claude/CLAUDE.md |
| Idempotency keys for clients, processor and ledger; webhook dedup | spec §4.4, T06, T11–T12 |
| Transactional outbox for events and audit delivery | spec §3.4, §4.11, T04 |
| Fail-safe direction: freezes never blocked by an outage, loosening is fail-closed | spec §3.4, §4.6, T09–T10; E5–E6 |
| Webhook security: HMAC signature, timestamp skew, secret rotation | spec §3.1, T11; E21 |
| Reconciliation and drift detection against the processor | spec §4.6, MO-10, T19 |
| Real-time authorisation within the scheme deadline, with stand-in mirroring | spec §4.6, MO-5, T11–T12 |
| Contract tests for third-party integrations; load test for the hot path | spec §8, T07, T24 |
| Observability with runbooks for every alert | spec §3.5, T23 |
| Tracer-bullet decomposition with explicit dependencies | spec §7 ("Blocked by"), §9 |

## 4. Tool comparison

Full numbers: [comparison/RESULTS.md](comparison/RESULTS.md). Each run log is in `specs/<tool>/RUN-LOG.md`.

| | Spec Kit | OpenSpec | BMAD | Superpowers | Plan mode | Grill-me |
|---|---|---|---|---|---|---|
| Blind score, Opus / Fable (of 36) | 30 / 31 | 28 / 31 | 29 / 32 | **32 / 32** | 27 / 29 | 31 / 32 |
| Wall-clock | ~32 min | ~6.5 min | ~59 min (stopped) | 24 min | ~10 min | ~15 min |
| Cost | $3.77 | $1.40 | $17.69 | $3.92 | $1.91 | $1.90 |
| My messages | 6 | 1 | ~16 | 3 | 2 | 8 |
| Questions asked (answered from DECISIONS) | 2 (2) | 0 | 10 (1) | 1 (1) | 0 | **36 (13)** |
| PO facts in output (of 15) | 7 | 4 | 6 | 7 | 9 | **12** |
| Tasks | 126 | 50 | 0 | 19 | 0 | 21 tickets |

What I learned:

- **The brief set the floor.** All six scored 3/3 on the objectives and implementation notes, because
  the brief's goals, stakeholders and constraints mapped straight onto them. The differences came from
  what the brief did not say.
- **Asking beats assuming.** Tools that asked nothing (plan mode, OpenSpec) filled the gaps with
  plausible but wrong facts. Grill-me asked 36 questions with recommended answers, recovered 12 of 15
  product-owner facts, and was the only spec scored 3/3 on regulated-domain realism by both judges.
- **Superpowers produced the best single document.** It asked one high-impact question (PCI scope) and
  had a fresh subagent review its design as an implementer would. It also produced a test-first plan
  with a spec-coverage map.
- **Spec Kit has the structure closest to TASKS.md:** prioritised user stories, measurable success
  criteria, 126 traceable tasks and a cross-artifact `analyze` step. Its specify step allows at most
  3 clarification questions, so facts it never asked about drifted.
- **BMAD was rigorous but did not fit one feature.** It ran a chain of persona agents, each wanting a
  new chat, and cost $17.69. I stopped it after an hour with no tasks yet.
- **Without a brief I would start with grill-me** for discovery, then use Spec Kit or Superpowers to
  structure the result into tasks.

Limits of the comparison: one run per tool, an LLM judge with a ceiling effect (27–32 of 36), partial
blindness (formats reveal some tools), and one person answering all questions. These are written up in
PROTOCOL.md.
