# Homework 4: Agent Pipeline for Bug Fixing, Security Review and Unit Tests

> **Student:** Oles Izovita
> **Date:** 2026-12-20
> **AI tools:** Claude Code 2.1.311 in headless mode (`claude -p`), with Opus 5.5, Sonnet 5.5 and Haiku 5.5 as agent models

## 1. Summary

This homework builds an agent pipeline that takes a bug report and fixes it. The pipeline researches the bug, checks the research, plans the fix, applies it, reviews the changed code for security problems, fixes those, and writes unit tests. All of this runs with **one command**: `./run-pipeline.sh`.

The pipeline works on `rcrypt`, a small Rust command-line tool for simple text encryption that I wrote for this task. It has two seeded bugs and two seeded security issues. In the recorded run the agents fixed both bugs and the HIGH security issue, and added 18 tests. All 27 tests pass.

| Deliverable | Where |
|---|---|
| The 4 required agents | [agents/research-verifier.agent.md](agents/research-verifier.agent.md), [agents/bug-fixer.agent.md](agents/bug-fixer.agent.md), [agents/security-verifier.agent.md](agents/security-verifier.agent.md), [agents/unit-test-generator.agent.md](agents/unit-test-generator.agent.md) |
| 2 supporting agents for the run order | [agents/bug-researcher.agent.md](agents/bug-researcher.agent.md), [agents/bug-planner.agent.md](agents/bug-planner.agent.md) |
| Skills | [skills/research-quality-measurement.md](skills/research-quality-measurement.md) (Task 1.2), [skills/unit-tests-FIRST.md](skills/unit-tests-FIRST.md) + [examples](skills/unit-tests-FIRST-examples.md) (Task 4.2) |
| Pipeline runner | [run-pipeline.sh](run-pipeline.sh) |
| Sample app | [src/](src/), [tests/](tests/), [Cargo.toml](Cargo.toml) |
| Bug context and agent outputs | [context/bugs/001-rcrypt/](context/bugs/001-rcrypt/) |
| Screenshots | [docs/screenshots/](docs/screenshots/) |
| How to run | [HOWTORUN.md](HOWTORUN.md) |

## 2. The sample app: rcrypt

`rcrypt` encrypts text with a repeating-key byte cipher (Vigenère over bytes) and adds a keyed FNV-1a tag (encrypt-then-MAC). It uses only the Rust standard library. The algorithms are teaching-grade on purpose; `bug-context.md` puts replacing them out of scope.

```
rcrypt encrypt [--key KEY] <TEXT>      -> <ciphertext-hex>:<tag-hex>
rcrypt decrypt [--key KEY] <HEX:TAG>   -> checks the tag, prints the text
```

### Seeded problems

| # | Kind | Where (before) | Symptom | Told to the pipeline? |
|---|---|---|---|---|
| B1 | Bug | `src/cipher.rs:15`: decrypt uses `key[(i + 1) % key.len()]` | decrypt returns garbled text with keys longer than one byte | Symptom only, in `bug-context.md` |
| B2 | Bug | `src/cipher.rs:7,15`: `i % key.len()` with an empty key | panic "remainder with a divisor of zero" | Symptom only |
| S1 | Security | `src/cli.rs:12,32`: hardcoded `DEFAULT_KEY` used silently when no key is given | anyone with the source can decrypt and forge | Not mentioned |
| S2 | Security | `src/mac.rs:21`: tag compared with slice `==` (not constant-time) | timing side channel on tag check | Not mentioned |

`bug-context.md` describes only the two symptoms, so the Bug Researcher has to find the causes. The Security Verifier has to find the security issues on its own.

## 3. The pipeline

```mermaid
flowchart LR
  R["1 Bug Researcher<br/>Opus"] --> V["2 Research Verifier<br/>Opus + quality skill"]
  V --> P["3 Bug Planner<br/>Sonnet"]
  P --> F["4 Bug Fixer<br/>Haiku"]
  F --> S["5 Security Verifier<br/>Opus"]
  S -- "Remediation required: yes" --> SP["6 Bug Planner<br/>security mode"]
  SP --> SF["7 Bug Fixer"]
  SF --> SR["8 Security Verifier<br/>re-check"]
  SR --> T["9 Unit Test Generator<br/>Sonnet + FIRST skill"]
  S -- "no" --> T
```

### How `run-pipeline.sh` works

1. It checks that `src/` and `tests/` are committed and records `HEAD` as the base commit. The security and test steps need a diff that contains only the agents' changes.
2. For each step it reads `agents/<name>.agent.md`. The frontmatter gives the `model`, the allowed `tools` and the `skills`. The script appends the text of each listed skill from `skills/<skill>.md` to the agent's system prompt, so skills are always loaded.
3. It runs the agent with `claude -p "<task>" --model <model> --append-system-prompt <agent + skills> --allowedTools <tools> --permission-mode acceptEdits`. The task message names the bug folder and the input and output files.
4. Agents pass work to each other only through files in `context/bugs/<id>/`. Each step's console output is also saved in `pipeline-logs/NN-<agent>.txt`.
5. Gates stop the run when:
   - an expected output file is missing;
   - the research gets `Status: FAIL`;
   - a fix summary does not say `Overall Status: SUCCESS`;
   - the final `cargo test` fails.
6. After the bug fix, the script writes `changes.diff` and `changed-files.txt`, the input for the Security Verifier and the Unit Test Generator.
7. If the security report says `Remediation required: yes` (any CRITICAL, HIGH or MEDIUM finding), the script runs one security fix loop: the planner in security mode, then the fixer, then a re-check. The first report is kept as `security-report.initial.md`. The task says the Security Verifier only writes a report, but also that the security issue must be resolved after the run. This loop does both.

I chose a script over a Claude Code orchestrator session with subagents. With a script, the order and the stop conditions are code, not model decisions. Each agent runs in a fresh process with only the files it needs. Each step also gets its own log.

### Tool permissions per agent

Only the fixer and the test generator have `Edit`. The researcher, verifier, planner and security verifier can read code but not change it. The Security Verifier can write only its report, which matches "report only".

| Agent | Tools |
|---|---|
| bug-researcher | Read, Grep, Glob, Write, `cargo test/run/build` |
| research-verifier | Read, Grep, Glob, Write |
| bug-planner | Read, Grep, Glob, Write |
| bug-fixer | Read, Grep, Glob, Edit, Write, `cargo test/build/run` |
| security-verifier | Read, Grep, Glob, Write, `git diff/status` |
| unit-test-generator | Read, Grep, Glob, Edit, Write, `cargo test`, `git diff` |

## 4. Model per agent

| Agent | Model | Why |
|---|---|---|
| Bug Researcher | `claude-opus-5-5` | Traces symptoms to root causes across files. This is open-ended reasoning, and every later step depends on it. |
| Research Verifier | `claude-opus-5-5` | Has to check every claim carefully and resist agreeing with the research. In the run it found a wrong column number and a missed error path. |
| Bug Planner | `claude-sonnet-5-5` | The causes are already verified. Writing exact before/after code is a well-defined task, and Sonnet does it well at lower cost. |
| Bug Fixer | `claude-haiku-5-5` | The plan has exact before/after blocks, so the work is mechanical: find, replace, run tests. Haiku is the fastest and cheapest. |
| Security Verifier | `claude-opus-5-5` | Security review needs judgement about exploitability and severity. A wrong severity either misses a real issue or starts an unneeded fix loop. |
| Unit Test Generator | `claude-sonnet-5-5` | Needs to read the diff, pick edge cases and follow FIRST. That is more than scaffolding but less than open research. |

## 5. Results of the recorded run

Total agent time was about 7.7 minutes for 9 steps (80, 84, 16, 40, 65, 25, 37, 67 and 49 seconds).

| Step | Output | Result |
|---|---|---|
| 1 Researcher | [codebase-research.md](context/bugs/001-rcrypt/research/codebase-research.md) | Found both root causes, with fix locations. |
| 2 Verifier | [verified-research.md](context/bugs/001-rcrypt/research/verified-research.md) | **PASS, quality level 3 (GOOD)**: 38 claims, 32 verified, 1 drifted, 1 wrong (a column number), 4 unverifiable; 94.1% accuracy. |
| 3 Planner | [implementation-plan.md](context/bugs/001-rcrypt/implementation-plan.md) | 2 changes: fix the key index in `decrypt`, reject an empty key in `cli::run`. |
| 4 Fixer | [fix-summary.md](context/bugs/001-rcrypt/fix-summary.md) | Both applied, 9/9 tests pass, SUCCESS. |
| 5 Security | [security-report.initial.md](context/bugs/001-rcrypt/security-report.initial.md) | Found the seeded issues: **SEC-1 hardcoded default key (HIGH)** and **SEC-2 non-constant-time tag compare (LOW)**. Also SEC-3 (LOW) and four INFO findings. Remediation required: yes. |
| 6 Planner | [security-plan.md](context/bugs/001-rcrypt/security-plan.md) | Planned SEC-1. SEC-2 and SEC-3 are below MEDIUM, so not planned. |
| 7 Fixer | [security-fix-summary.md](context/bugs/001-rcrypt/security-fix-summary.md) | `DEFAULT_KEY` removed; a missing key is now an error. Tests pass, SUCCESS. |
| 8 Security | [security-report.md](context/bugs/001-rcrypt/security-report.md) | SEC-1 fixed. No open finding at MEDIUM or above. Remediation required: no. |
| 9 Tests | [test-report.md](context/bugs/001-rcrypt/test-report.md) | 18 new tests in [tests/generated_cipher.rs](tests/generated_cipher.rs) and [tests/generated_cli.rs](tests/generated_cli.rs), FIRST checklist filled, **27/27 pass**. |

The final code change is small: one line in `src/cipher.rs` and the key handling in `src/cli.rs`. To see it, run `git diff hw4-before-pipeline -- src` locally, or compare the "seeded bugs" commit with the next one.

## 6. Notes and limitations

- **SEC-2 stayed open.** The Security Verifier rated the non-constant-time tag compare LOW. Its reasons: a one-shot local CLI hides timing differences in process start-up, and the FNV tag can be forged anyway. I agree with the rating. Because only MEDIUM and above go into the fix loop, it was not fixed. Lowering the loop threshold to LOW would fix it.
- **The recorded run used the wrong diff base.** The run started before the "before" state was committed, so the base commit was the Homework 3 commit and `changes.diff` lists the whole app as new. The agents noticed this. The Test Generator limited its scope to what the fix summaries changed, and `hex.rs`, `mac.rs` and `main.rs` got no tests. The script now refuses to start when `src/` or `tests/` have uncommitted changes.
- **Some manual checks were not run by the agents.** Commands such as `RCRYPT_KEY="" cargo run ...` or `$(...)` chains do not match the allowed tool patterns, so headless mode denied them. The agents said so in their summaries instead of claiming success. I ran these checks by hand after the pipeline (see HOWTORUN), and they behave as planned. Exit codes are 2, not the 1 that the security plan expected. The Security Verifier and the Test Generator both noticed this.
- **Cost.** One run makes 7 to 9 `claude` calls, 3 or 4 of them on Opus.

## 7. Screenshots

| File | Shows |
|---|---|
| [01-app-before.png](docs/screenshots/01-app-before.png) | Both bugs before the pipeline: garbled decrypt, panic on an empty key |
| [02-pipeline-start-bug-researcher.png](docs/screenshots/02-pipeline-start-bug-researcher.png) | One-command start, baseline tests, step 1 |
| [03-research-verifier.png](docs/screenshots/03-research-verifier.png) | Step 2: research quality GOOD from the skill |
| [04-bug-planner.png](docs/screenshots/04-bug-planner.png) | Step 3: the plan |
| [05-bug-fixer.png](docs/screenshots/05-bug-fixer.png) | Step 4: fixes applied, tests pass |
| [06-security-scan.png](docs/screenshots/06-security-scan.png) | Step 5: security scan, HIGH finding, fix loop starts |
| [07-security-plan.png](docs/screenshots/07-security-plan.png) | Step 6: security plan |
| [08-security-fix.png](docs/screenshots/08-security-fix.png) | Step 7: security fix applied |
| [09-security-recheck.png](docs/screenshots/09-security-recheck.png) | Step 8: re-check, SEC-1 fixed |
| [10-unit-tests-and-final-check.png](docs/screenshots/10-unit-tests-and-final-check.png) | Step 9: 18 generated tests, final `cargo test`, artifacts |
