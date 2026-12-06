#!/usr/bin/env bash
# Prepare, snapshot and collect isolated spec-tool runs for the homework-3 comparison.
#
#   run.sh new <tool>                 create a clean workspace outside the repo
#   run.sh mark-init <tool>           snapshot the workspace after the tool's own init
#   run.sh collect <tool> [file...]   copy everything generated since mark-init into specs/<tool>/output
#   run.sh metrics                    print the metrics table for all collected tools
#   run.sh blind [out-dir]            write anonymized specs for blind judging
#
# Tools: spec-kit openspec bmad superpowers plan-mode
# Workspaces live in $SPEC_RUNS_DIR (default ~/spec-runs) so no tool sees the repo, its git history,
# the other tools' output or DECISIONS.md.
set -euo pipefail

HW_DIR="$(cd "$(dirname "$0")/.." && pwd)"
RUNS_DIR="${SPEC_RUNS_DIR:-$HOME/spec-runs}"
TOOLS=(spec-kit openspec bmad superpowers plan-mode)
MODEL="claude-opus-5-5"
KICKOFF="Read BRIEF.md and write the specification it asks for."
CLAUDE_CMD="ENABLE_CLAUDEAI_MCP_SERVERS=false claude"

die() { echo "error: $*" >&2; exit 1; }
git_ws() { git -C "$WS" -c commit.gpgsign=false -c tag.gpgsign=false "$@"; }

set_tool() {
  TOOL="${1:-}"
  [[ " ${TOOLS[*]} " == *" $TOOL "* ]] || die "tool must be one of: ${TOOLS[*]}"
  WS="$RUNS_DIR/hw3-$TOOL"
}

# Project settings that isolate a run:
# - pin the model and switch off every user-level plugin, so skills such as grilling or
#   domain-modeling cannot join uninvited (only the superpowers run gets its plugin);
# - no auto-memory, so nothing carries over between sessions (claude.ai connectors are switched off
#   by launching with ENABLE_CLAUDEAI_MCP_SERVERS=false: the env var has no effect from settings.json);
# - plans go to <workspace>/plans instead of the shared ~/.claude/plans, and get collected;
# - deny reads of the repo, the other runs and Claude's global history/plan/memory stores.
write_settings() {
  mkdir -p "$WS/.claude"
  python3 - "$HOME" "$TOOL" "$MODEL" "$HW_DIR" "$RUNS_DIR" "${TOOLS[@]}" > "$WS/.claude/settings.json" <<'PY'
import json, os, sys
home, tool, model, hw_dir, runs_dir, *tools = sys.argv[1:]
try:
    enabled = json.load(open(f"{home}/.claude/settings.json")).get("enabledPlugins", {})
except FileNotFoundError:
    enabled = {}
plugins = {name: False for name in enabled}
plugins["superpowers@claude-plugins-official"] = tool == "superpowers"

repo = os.path.dirname(os.path.realpath(hw_dir))
blocked = [repo, f"{home}/.claude/plans", f"{home}/.claude/projects", f"{home}/.claude-mem"]
blocked += [f"{runs_dir}/hw3-{t}" for t in tools if t != tool] + [f"{runs_dir}/hw3-blind"]
deny = [f"{op}(/{os.path.realpath(p)}/**)" for p in blocked for op in ("Read", "Edit")]

print(json.dumps({
    "model": model,
    "enabledPlugins": plugins,
    "autoMemoryEnabled": False,
    "plansDirectory": "plans",
    "permissions": {"deny": deny},
}, indent=2))
PY
}

next_steps() {
  local RUN="$HW_DIR/scripts/run.sh"
  echo
  echo "Workspace ready: $WS"
  echo "Run log to fill in: $HW_DIR/specs/$TOOL/RUN-LOG.md"
  echo
  echo "Next steps (see comparison/PROTOCOL.md for the full rules):"
  echo "  cd $WS"
  case "$TOOL" in
    spec-kit)
      echo "  specify init --here --ai claude --script sh --force"
      echo "  $RUN mark-init $TOOL"
      echo "  $CLAUDE_CMD   # then: /speckit.constitution, then /speckit.specify $KICKOFF"
      echo "           # then follow the tool's own next-step suggestions up to and including tasks" ;;
    openspec)
      echo "  openspec init --tools claude"
      echo "  $RUN mark-init $TOOL"
      echo "  $CLAUDE_CMD   # then the propose/new-change command init installed, with: $KICKOFF"
      echo "           # stop before apply" ;;
    bmad)
      echo "  npx bmad-method@latest install   # choose Claude Code + the BMad Method module"
      echo "  $RUN mark-init $TOOL"
      echo "  $CLAUDE_CMD   # analyst (product brief) -> PM (PRD) -> architect (architecture) -> epics & stories"
      echo "           # first message to the first agent: $KICKOFF; stop before implementation" ;;
    superpowers)
      echo "  $RUN mark-init $TOOL   # nothing to install: the workspace settings enable the plugin"
      echo "  $CLAUDE_CMD   # check /plugin shows superpowers enabled, then: $KICKOFF"
      echo "           # brainstorming -> design doc -> writing-plans; stop before executing the plan" ;;
    plan-mode)
      echo "  $RUN mark-init $TOOL   # nothing to install"
      echo "  $CLAUDE_CMD --permission-mode plan   # then: $KICKOFF"
      echo "           # approve the plan and let it write the spec; the plan file lands in ./plans" ;;
  esac
}

cmd_new() {
  set_tool "$1"
  [[ -e "$WS" ]] && die "$WS already exists; delete it to start over"
  local repo
  repo="$(cd "$HW_DIR/.." && pwd -P)"
  mkdir -p "$RUNS_DIR"
  [[ "$(cd "$RUNS_DIR" && pwd -P)/" == "$repo/"* ]] && die "SPEC_RUNS_DIR must be outside the repository ($repo)"
  mkdir -p "$WS"
  cp "$HW_DIR/comparison/BRIEF.md" "$WS/BRIEF.md"
  write_settings
  git init -q "$WS"
  git_ws add -A
  git_ws commit -qm "baseline: brief only"
  git_ws tag baseline
  next_steps
}

cmd_mark_init() {
  set_tool "$1"
  [[ -d "$WS/.git" ]] || die "no workspace at $WS; run: $0 new $TOOL"
  git_ws add -A
  git_ws commit -qm "tool init" --allow-empty
  git_ws tag -f tool-init >/dev/null
  echo "Snapshot taken. Only files changed after this point are collected."
}

cmd_collect() {
  set_tool "$1"; shift
  [[ -d "$WS/.git" ]] || die "no workspace at $WS"
  local out="$HW_DIR/specs/$TOOL/output"
  [[ -e "$out" ]] && die "$out already exists; delete it to collect again"
  local base=baseline
  git_ws rev-parse -q --verify tool-init >/dev/null && base=tool-init

  git_ws add -A
  git_ws commit -qm "run end" --allow-empty
  git_ws tag -f run-end >/dev/null

  mkdir -p "$out"
  local f
  while IFS= read -r f; do
    [[ "$f" == .claude/* ]] && continue
    mkdir -p "$out/$(dirname "$f")"
    cp "$WS/$f" "$out/$f"
  done < <(git_ws diff --name-only --diff-filter=AMR "$base" run-end)
  for f in "$@"; do
    [[ -f "$f" ]] || die "extra file not found: $f"
    mkdir -p "$out/_extra"
    cp "$f" "$out/_extra/"
  done

  {
    echo "# Collected files: $TOOL"
    echo
    echo "- Collected: $(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo "- Workspace: $WS (diff $base..run-end)"
    echo "- Commits in workspace:"
    git_ws log --reverse --format='  - %h %s (%ad)' --date=iso
    echo
    echo "## Files"
    (cd "$out" && find . -type f ! -name MANIFEST.md | sort | sed 's|^\./|- |')
  } > "$out/MANIFEST.md"
  echo "Collected $(find "$out" -type f ! -name MANIFEST.md | wc -l | tr -d ' ') files into $out"
}

case "${1:-}" in
  new)       cmd_new "${2:-}" ;;
  mark-init) cmd_mark_init "${2:-}" ;;
  collect)   shift; cmd_collect "$@" ;;
  metrics)   python3 "$HW_DIR/scripts/compare.py" metrics "$HW_DIR/specs" ;;
  blind)
    out="${2:-$RUNS_DIR/hw3-blind}"
    python3 "$HW_DIR/scripts/compare.py" blind "$HW_DIR/specs" "$out"
    cp "$HW_DIR/comparison/BRIEF.md" "$HW_DIR/comparison/RUBRIC.md" "$out/" ;;
  *)         sed -n '2,12p' "$0" | sed 's/^# \{0,1\}//'; exit 1 ;;
esac
