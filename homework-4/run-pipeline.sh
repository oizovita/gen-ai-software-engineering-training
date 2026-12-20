#!/usr/bin/env bash
# Runs the agent pipeline for one bug folder with a single command:
#   research -> verify -> plan -> fix -> security -> (security plan -> fix -> re-check) -> unit tests
#
# Each agent is a file in agents/<name>.agent.md. Its frontmatter sets the model, the allowed
# tools and the skills; the script loads the skills from skills/<name>.md into the agent's
# system prompt and runs it with `claude -p`. Agents hand work to each other only through
# files in the bug folder. The script stops when an expected output file is missing or a
# step reports failure.
#
# Usage: ./run-pipeline.sh [bug folder]      (default: context/bugs/001-rcrypt)
# Env:   CLAUDE_BIN  claude executable (default: claude)
set -euo pipefail

HW_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$HW_DIR"

BUG_DIR="${1:-context/bugs/001-rcrypt}"
LOG_DIR="$BUG_DIR/pipeline-logs"
CLAUDE_BIN="${CLAUDE_BIN:-claude}"
STEP=0

bold() { printf '\033[1m%s\033[0m\n' "$*"; }
fail() { printf '\033[31mPIPELINE FAILED: %s\033[0m\n' "$*" >&2; exit 1; }

# frontmatter <file> <key>: prints the value of one frontmatter key.
frontmatter() {
  awk -v key="$2" '
    NR == 1 && $0 == "---" { inside = 1; next }
    inside && $0 == "---"  { exit }
    inside && index($0, key ":") == 1 { sub("^[^:]*:[ ]*", ""); print; exit }
  ' "$1"
}

# body <file>: prints the file without its frontmatter.
body() {
  awk 'NR == 1 && $0 == "---" { state = 1; next }
       state == 1 && $0 == "---" { state = 2; next }
       state != 1' "$1"
}

# run_agent <agent> <expected output file> <task message>
run_agent() {
  local agent="$1" output="$2" task="$3"
  local file="agents/$agent.agent.md"
  [ -f "$file" ] || fail "agent file $file not found"

  local model tools skills prompt skill log
  model="$(frontmatter "$file" model)"
  tools="$(frontmatter "$file" tools)"
  skills="$(frontmatter "$file" skills)"
  prompt="$(body "$file")"
  for skill in $(echo "$skills" | tr ',' ' '); do
    [ -f "skills/$skill.md" ] || fail "skill skills/$skill.md (used by $agent) not found"
    prompt="$prompt

---

# Loaded skill: $skill (from skills/$skill.md)

$(body "skills/$skill.md")"
  done

  STEP=$((STEP + 1))
  log="$LOG_DIR/$(printf '%02d' "$STEP")-$agent.txt"
  echo
  bold "=== Step $STEP: $agent  (model: $model, skills: ${skills:-none}) ==="
  echo "Output: $output"
  rm -f "$output"

  local started=$SECONDS
  {
    echo "# Step $STEP: $agent"
    echo "model: $model"
    echo "skills: ${skills:-none}"
    echo "tools: $tools"
    echo "task: $task"
    echo
  } > "$log"
  ENABLE_CLAUDEAI_MCP_SERVERS=false "$CLAUDE_BIN" -p "$task" \
    --model "$model" \
    --append-system-prompt "$prompt" \
    --allowedTools "$tools" \
    --permission-mode acceptEdits \
    --setting-sources project \
    --no-session-persistence \
    --output-format text 2>&1 | tee -a "$log"

  [ -s "$output" ] || fail "$agent did not write $output (log: $log)"
  bold "Step $STEP done in $((SECONDS - started))s -> $output"
}

# record_changes: writes the diff of the app source since the pipeline started.
record_changes() {
  git diff "$BASE_COMMIT" -- src tests > "$BUG_DIR/changes.diff"
  git diff --name-only "$BASE_COMMIT" -- src tests | sed "s|^homework-4/||" > "$BUG_DIR/changed-files.txt"
  [ -s "$BUG_DIR/changed-files.txt" ] || fail "no source files changed"
}

[ -f "$BUG_DIR/bug-context.md" ] || fail "$BUG_DIR/bug-context.md not found"
command -v "$CLAUDE_BIN" > /dev/null || fail "$CLAUDE_BIN not found in PATH"
command -v cargo > /dev/null || fail "cargo not found in PATH"
mkdir -p "$LOG_DIR" "$BUG_DIR/research"
BASE_COMMIT="$(git rev-parse HEAD)"
# The diff for the security and test steps is taken against HEAD, so the app must be committed first.
git diff --quiet HEAD -- src tests && [ -z "$(git ls-files --others --exclude-standard -- src tests)" ] \
  || fail "src/ or tests/ has uncommitted changes; commit the starting state first"

bold "Pipeline for $BUG_DIR (base commit ${BASE_COMMIT:0:7})"
bold "Baseline tests:"
cargo test -q 2>&1 | grep -E '^test result' || true

B="$BUG_DIR"

run_agent bug-researcher "$B/research/codebase-research.md" \
  "Bug folder: $B. Read $B/bug-context.md, research the root cause of every symptom and write $B/research/codebase-research.md."

run_agent research-verifier "$B/research/verified-research.md" \
  "Bug folder: $B. Verify $B/research/codebase-research.md against the source and write $B/research/verified-research.md."
grep -q 'Status: FAIL' "$B/research/verified-research.md" \
  && fail "research quality is POOR, see $B/research/verified-research.md"

run_agent bug-planner "$B/implementation-plan.md" \
  "Bug folder: $B. Bug mode. Input: $B/research/verified-research.md. Write the plan to $B/implementation-plan.md."

run_agent bug-fixer "$B/fix-summary.md" \
  "Bug folder: $B. Apply the plan $B/implementation-plan.md and write the summary to $B/fix-summary.md."
grep -q 'Overall Status: SUCCESS' "$B/fix-summary.md" || fail "bug fix failed, see $B/fix-summary.md"

record_changes
run_agent security-verifier "$B/security-report.md" \
  "Bug folder: $B. Review the changed code. Fix summary: $B/fix-summary.md. Write $B/security-report.md."

SUMMARIES="$B/fix-summary.md"
if grep -q 'Remediation required: yes' "$B/security-report.md"; then
  bold "Security findings need remediation: running the security fix loop once"
  cp "$B/security-report.md" "$B/security-report.initial.md"

  run_agent bug-planner "$B/security-plan.md" \
    "Bug folder: $B. Security mode. Input: $B/security-report.md. Write the plan to $B/security-plan.md."

  run_agent bug-fixer "$B/security-fix-summary.md" \
    "Bug folder: $B. Apply the plan $B/security-plan.md and write the summary to $B/security-fix-summary.md."
  grep -q 'Overall Status: SUCCESS' "$B/security-fix-summary.md" \
    || fail "security fix failed, see $B/security-fix-summary.md"

  SUMMARIES="$B/fix-summary.md and $B/security-fix-summary.md"
  record_changes
  run_agent security-verifier "$B/security-report.md" \
    "Bug folder: $B. Re-check after remediation. The first report is $B/security-report.initial.md; mark each of its findings as fixed or still open. Fix summaries: $SUMMARIES. Write $B/security-report.md."
fi

run_agent unit-test-generator "$B/test-report.md" \
  "Bug folder: $B. Fix summaries: $SUMMARIES. Changes: $B/changes.diff. Generate tests for the changed code only, run them and write $B/test-report.md."

echo
bold "=== Final check: cargo test ==="
cargo test -q 2>&1 | grep -E '^test result|FAILED|panicked' || true
cargo test -q > /dev/null 2>&1 || fail "cargo test fails after the pipeline"

echo
bold "Pipeline finished. Artifacts in $B:"
ls -1 "$B" "$B/research"
