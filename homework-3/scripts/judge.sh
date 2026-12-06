#!/usr/bin/env bash
# Blind-judge every anonymized spec with two models, each in a fresh, isolated, headless Claude session.
#
#   judge.sh [blind-dir]   default: $SPEC_RUNS_DIR/hw3-blind (created by `run.sh blind`)
#
# Each judge runs inside <blind-dir>/<letter>/ (BRIEF.md, RUBRIC.md, spec.md), may only use Read, and is
# denied the repo, the run workspaces, key.json and the other letters. Results go to
# <blind-dir>/results/<letter>-<model>.md; existing non-empty results are kept, so a rerun resumes.
set -euo pipefail

HW_DIR="$(cd "$(dirname "$0")/.." && pwd)"
RUNS_DIR="${SPEC_RUNS_DIR:-$HOME/spec-runs}"
BLIND="$(cd "${1:-$RUNS_DIR/hw3-blind}" && pwd -P)"
MODELS=(claude-opus-5-5 claude-fable-5-1)
PARALLEL="${JUDGE_PARALLEL:-4}"

# The prompt is the text between the two `---` lines of JUDGE-PROMPT.md.
PROMPT="$(awk '/^---$/ { n++; next } n == 1' "$HW_DIR/comparison/JUDGE-PROMPT.md")"
[[ -n "$PROMPT" ]] || { echo "error: empty judge prompt" >&2; exit 1; }

mkdir -p "$BLIND/results" "$BLIND/.settings"

# Same isolation as the tool runs: no plugins, no auto-memory, nothing readable outside the letter folder.
for dir in "$BLIND"/[A-Z]; do
  letter="$(basename "$dir")"
  python3 - "$HOME" "$HW_DIR" "$RUNS_DIR" "$BLIND" "$letter" > "$BLIND/.settings/$letter.json" <<'PY'
import json, os, sys
from pathlib import Path
home, hw_dir, runs_dir, blind, letter = sys.argv[1:]
try:
    enabled = json.load(open(f"{home}/.claude/settings.json")).get("enabledPlugins", {})
except FileNotFoundError:
    enabled = {}
real = os.path.realpath
blocked = [os.path.dirname(real(hw_dir)), f"{home}/.claude/plans", f"{home}/.claude/projects",
           f"{home}/.claude-mem", f"{blind}/results", f"{blind}/.settings"]
blocked += [str(p) for p in Path(runs_dir).glob("*") if p.is_dir() and real(p) != real(blind)]
blocked += [str(p) for p in Path(blind).iterdir() if p.is_dir() and p.name not in (letter, "results", ".settings")]
deny = [f"{op}(/{real(p)}/**)" for p in blocked for op in ("Read", "Edit")]
deny += [f"Read(/{real(blind)}/key.json)", "Bash", "Write", "Edit", "WebFetch", "WebSearch", "Agent"]
print(json.dumps({
    "enabledPlugins": {name: False for name in enabled},
    "autoMemoryEnabled": False,
    "permissions": {"deny": deny},
}, indent=2))
PY
done

judge_one() {
  local letter="$1" model="$2"
  local out="$BLIND/results/$letter-$model.md"
  [[ -s "$out" ]] && { echo "skip $letter $model (exists)"; return 0; }
  echo "start $letter $model"
  if (cd "$BLIND/$letter" && ENABLE_CLAUDEAI_MCP_SERVERS=false claude -p "$PROMPT" \
        --model "$model" --settings "$BLIND/.settings/$letter.json" --allowedTools Read \
        < /dev/null > "$out.tmp" 2> "$BLIND/results/$letter-$model.err"); then
    mv "$out.tmp" "$out"
    echo "done  $letter $model"
  else
    echo "FAIL  $letter $model (see $letter-$model.err)"
  fi
}
export -f judge_one
export BLIND PROMPT

for dir in "$BLIND"/[A-Z]; do
  for model in "${MODELS[@]}"; do
    echo "$(basename "$dir") $model"
  done
done | xargs -P "$PARALLEL" -L 1 bash -c 'judge_one "$@"' _

echo
python3 "$HW_DIR/scripts/compare.py" scores "$BLIND"
