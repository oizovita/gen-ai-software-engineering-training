#!/usr/bin/env bash
# Prepare, snapshot and collect isolated spec-tool runs for the homework-3 comparison.
#
#   run.sh new <tool>                 create a clean workspace outside the repo
#   run.sh mark-init <tool>           snapshot the workspace after the tool's own init
#   run.sh collect <tool> [file...]   copy everything generated since mark-init into specs/<tool>/output
#   run.sh archive <tool>             move a workspace and its Claude transcripts aside to re-run
#   run.sh metrics                    print the metrics table for all collected tools
#   run.sh blind [out-dir]            write anonymized specs for blind judging (one folder each)
#
# Tools: spec-kit openspec bmad superpowers plan-mode grill-me
# Workspaces live in $SPEC_RUNS_DIR (default ~/spec-runs) so no tool sees the repo, its git history,
# the other tools' output or DECISIONS.md. A workspace holds only BRIEF.md: the isolation settings
# and snapshot markers live in $SPEC_RUNS_DIR/.state, which the run cannot read.
set -euo pipefail

HW_DIR="$(cd "$(dirname "$0")/.." && pwd)"
RUNS_DIR="${SPEC_RUNS_DIR:-$HOME/spec-runs}"
STATE_DIR="$RUNS_DIR/.state"
ARCHIVE_DIR="$RUNS_DIR/.archive"
TOOLS=(spec-kit openspec bmad superpowers plan-mode grill-me)
MODEL="claude-opus-5-5"
KICKOFF="Read BRIEF.md and write the specification it asks for."

die() { echo "error: $*" >&2; exit 1; }
git_ws() { git -C "$WS" -c commit.gpgsign=false "$@"; }

set_tool() {
  TOOL="${1:-}"
  [[ " ${TOOLS[*]} " == *" $TOOL "* ]] || die "tool must be one of: ${TOOLS[*]}"
  WS="$RUNS_DIR/hw3-$TOOL"
  SETTINGS="$STATE_DIR/hw3-$TOOL.settings.json"
  # claude.ai connectors are switched off by this env var; it has no effect from a settings file.
  CLAUDE_CMD="ENABLE_CLAUDEAI_MCP_SERVERS=false claude --settings $SETTINGS"
}

# Claude Code keeps a project's transcripts under ~/.claude/projects/<path with non-alphanumerics as ->.
transcripts_dir() {
  echo "$HOME/.claude/projects/$(python3 -c 'import re, sys; print(re.sub(r"[^A-Za-z0-9]", "-", sys.argv[1]))' "$WS")"
}

# Settings passed with --settings, kept outside the workspace so the run cannot read them:
# - pin the model and switch off every user-level plugin, so skills such as grilling or
#   domain-modeling cannot join uninvited (only the superpowers and grill-me runs get their plugin);
# - no auto-memory, so nothing carries over between sessions;
# - plans go to <workspace>/plans instead of the shared ~/.claude/plans, and get collected;
# - deny reads of the repo, the other runs, this state dir and Claude's global history/plan/memory.
write_settings() {
  mkdir -p "$STATE_DIR"
  python3 - "$HOME" "$TOOL" "$MODEL" "$HW_DIR" "$RUNS_DIR" "${TOOLS[@]}" > "$SETTINGS" <<'PY'
import json, os, sys
home, tool, model, hw_dir, runs_dir, *tools = sys.argv[1:]
try:
    enabled = json.load(open(f"{home}/.claude/settings.json")).get("enabledPlugins", {})
except FileNotFoundError:
    enabled = {}
plugins = {name: False for name in enabled}
plugins["superpowers@claude-plugins-official"] = tool == "superpowers"
plugins["mattpocock-skills@claude-plugins-official"] = tool == "grill-me"

repo = os.path.dirname(os.path.realpath(hw_dir))
blocked = [repo, f"{home}/.claude/plans", f"{home}/.claude/projects", f"{home}/.claude-mem"]
blocked += [f"{runs_dir}/{d}" for d in (".state", ".archive", "hw3-blind")]
blocked += [f"{runs_dir}/hw3-{t}" for t in tools if t != tool]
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
      echo "  specify init --here --integration claude --script sh --force"
      echo "  $RUN mark-init $TOOL"
      echo "  $CLAUDE_CMD"
      echo "    # then the constitution command, then the specify command with: $KICKOFF (exact names: see .claude after init)"
      echo "    # then follow the tool's own next-step suggestions up to and including tasks" ;;
    openspec)
      echo "  openspec init --tools claude"
      echo "  $RUN mark-init $TOOL"
      echo "  $CLAUDE_CMD"
      echo "    # then the propose/new-change command init installed, with: $KICKOFF"
      echo "    # stop before apply" ;;
    bmad)
      echo "  npx bmad-method@latest install   # choose Claude Code + the BMad Method module"
      echo "  $RUN mark-init $TOOL"
      echo "  $CLAUDE_CMD"
      echo "    # analyst (product brief) -> PM (PRD) -> architect (architecture) -> epics & stories"
      echo "    # first message to the first agent: $KICKOFF; stop before implementation" ;;
    superpowers)
      echo "  $RUN mark-init $TOOL   # nothing to install: the settings enable the plugin"
      echo "  $CLAUDE_CMD"
      echo "    # check /plugin shows superpowers enabled, then: $KICKOFF"
      echo "    # brainstorming -> design doc -> writing-plans; stop before executing the plan" ;;
    plan-mode)
      echo "  $RUN mark-init $TOOL   # nothing to install"
      echo "  $CLAUDE_CMD --permission-mode plan"
      echo "    # then: $KICKOFF"
      echo "    # approve the plan and let it write the spec; the plan file lands in ./plans" ;;
    grill-me)
      echo "  $CLAUDE_CMD   # init session: /mattpocock-skills:setup-matt-pocock-skills"
      echo "    # Local markdown tracker, defaults elsewhere, create CLAUDE.md when asked; then /cost, /exit"
      echo "  $RUN mark-init $TOOL"
      echo "  $CLAUDE_CMD"
      echo "    # then: /mattpocock-skills:grill-me $KICKOFF"
      echo "    # answer each round per question (D-row, or yes = its recommended answer), confirm shared understanding"
      echo "    # then /mattpocock-skills:to-spec, then /mattpocock-skills:to-tickets; stop once tickets are written" ;;
  esac
}

cmd_new() {
  set_tool "$1"
  [[ -e "$WS" ]] && die "$WS already exists; run: $0 archive $TOOL"
  local repo
  repo="$(cd "$HW_DIR/.." && pwd -P)"
  mkdir -p "$RUNS_DIR"
  [[ "$(cd "$RUNS_DIR" && pwd -P)/" == "$repo/"* ]] && die "SPEC_RUNS_DIR must be outside the repository ($repo)"
  [[ -e "$(transcripts_dir)" ]] && die "old transcripts in $(transcripts_dir); run: $0 archive $TOOL"
  mkdir -p "$WS"
  cp "$HW_DIR/comparison/BRIEF.md" "$WS/BRIEF.md"
  write_settings
  git init -q "$WS"
  git_ws add -A
  git_ws commit -qm "Initial commit"
  git_ws rev-parse HEAD > "$STATE_DIR/hw3-$TOOL.base"
  rm -f "$STATE_DIR/hw3-$TOOL.init"
  next_steps
}

cmd_mark_init() {
  set_tool "$1"
  [[ -d "$WS/.git" ]] || die "no workspace at $WS; run: $0 new $TOOL"
  git_ws add -A
  git_ws commit -qm "Add tooling" --allow-empty
  git_ws rev-parse HEAD > "$STATE_DIR/hw3-$TOOL.init"
  echo "Snapshot taken. Only files changed after this point are collected."
}

cmd_collect() {
  set_tool "$1"; shift
  [[ -d "$WS/.git" ]] || die "no workspace at $WS"
  local out="$HW_DIR/specs/$TOOL/output"
  [[ -e "$out" ]] && die "$out already exists; delete it to collect again"
  local base
  base="$(cat "$STATE_DIR/hw3-$TOOL.init" 2>/dev/null || cat "$STATE_DIR/hw3-$TOOL.base")"

  git_ws add -A
  git_ws commit -qm "Snapshot" --allow-empty

  mkdir -p "$out"
  local f
  while IFS= read -r f; do
    [[ "$f" == .claude/* ]] && continue
    mkdir -p "$out/$(dirname "$f")"
    cp "$WS/$f" "$out/$f"
  done < <(git_ws diff --name-only --diff-filter=AMR "$base" HEAD)
  for f in "$@"; do
    [[ -f "$f" ]] || die "extra file not found: $f"
    mkdir -p "$out/_extra"
    cp "$f" "$out/_extra/"
  done

  {
    echo "# Collected files: $TOOL"
    echo
    echo "- Collected: $(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo "- Workspace: $WS (diff ${base:0:7}..HEAD)"
    echo "- Commits in workspace:"
    git_ws log --reverse --format='  - %h %s (%ad)' --date=iso
    echo
    echo "## Files"
    (cd "$out" && find . -type f ! -name MANIFEST.md | sort | sed 's|^\./|- |')
  } > "$out/MANIFEST.md"
  echo "Collected $(find "$out" -type f ! -name MANIFEST.md | wc -l | tr -d ' ') files into $out"
}

cmd_archive() {
  set_tool "$1"
  local dest="$ARCHIVE_DIR/hw3-$TOOL-$(date +%Y%m%d-%H%M%S)" tr
  tr="$(transcripts_dir)"
  [[ -e "$WS" || -e "$tr" ]] || die "nothing to archive for $TOOL"
  mkdir -p "$dest"
  [[ -e "$WS" ]] && mv "$WS" "$dest/workspace"
  [[ -e "$tr" ]] && mv "$tr" "$dest/transcripts"
  mv "$STATE_DIR/hw3-$TOOL".* "$dest/" 2>/dev/null || true
  echo "Archived to $dest"
}

case "${1:-}" in
  new)       cmd_new "${2:-}" ;;
  mark-init) cmd_mark_init "${2:-}" ;;
  collect)   shift; cmd_collect "$@" ;;
  archive)   cmd_archive "${2:-}" ;;
  metrics)   python3 "$HW_DIR/scripts/compare.py" metrics "$HW_DIR/specs" ;;
  blind)
    out="${2:-$RUNS_DIR/hw3-blind}"
    [[ -e "$out" ]] && die "$out already exists; delete it to anonymize again"
    python3 "$HW_DIR/scripts/compare.py" blind "$HW_DIR/specs" "$out"
    for d in "$out"/*/; do cp "$HW_DIR/comparison/BRIEF.md" "$HW_DIR/comparison/RUBRIC.md" "$d"; done ;;
  *)         sed -n '2,14p' "$0" | sed 's/^# \{0,1\}//'; exit 1 ;;
esac
