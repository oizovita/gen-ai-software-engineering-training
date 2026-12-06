#!/usr/bin/env python3
"""Measure and anonymize spec-tool outputs for the homework-3 comparison.

Usage:
    compare.py metrics <specs-dir>          # markdown table, one column per tool
    compare.py blind <specs-dir> <out-dir>  # <out-dir>/<letter>/spec.md per tool + key.json
    compare.py scores <blind-dir>           # judge scores table from <blind-dir>/results/

<specs-dir> holds one folder per tool with the collected files in <tool>/output/.
Standard library only.
"""

import json
import random
import re
import sys
from pathlib import Path

TEXT_SUFFIXES = {".md", ".markdown", ".txt", ".yaml", ".yml"}

NUMERIC_TARGET = re.compile(
    r"\b\d+(?:[.,]\d+)?\s?(?:ms|s|sec|seconds?|min|minutes?|h|hours?|days?|rps|req/s|requests?/s(?:ec(?:ond)?)?|%)(?![A-Za-z])"
    r"|\bp(?:50|90|95|99|99\.9)\b",
    re.IGNORECASE,
)
ACCEPTANCE = re.compile(
    r"acceptance criteria|definition of done|\bDoD\b|^\s*[-*]?\s*\**(?:given|when|then)\b",
    re.IGNORECASE | re.MULTILINE,
)
CHECKBOX = re.compile(r"^\s*[-*] \[[ xX]\]", re.MULTILINE)
TASK_ID = re.compile(r"\bT\d{3}\b")
TASK_HEADING = re.compile(r"^#{2,5} .*\b(?:task|story)\b", re.IGNORECASE | re.MULTILINE)
HEADING = re.compile(r"^#{1,6} ", re.MULTILINE)
EDGE = re.compile(r"edge case|failure mode|race|concurren", re.IGNORECASE)

# Rough recall check for facts that exist only in DECISIONS.md, never in BRIEF.md.
DECISION_FACTS = {
    "D1 500k customers": r"500[ ,.]?000|500k",
    "D2 peak load": r"\b300\b.{0,20}(?:rps|req|requests)|1[ ,.]?000\s*(?:/s|rps|req|auth)",
    "D3 PSD2/SCA": r"PSD2|\bSCA\b|strong customer authentication",
    "D3 GDPR": r"GDPR",
    "D3 PCI DSS": r"PCI",
    "D4 EUR": r"\bEUR\b|euro",
    "D5 Visa debit": r"\bVisa\b",
    "D6 5 cards cap": r"\b(?:5|five)\b.{0,25}cards?|cards?.{0,25}\b(?:5|five)\b",
    "D9 token/last4": r"last[ -]?4|last four",
    "D10 1.5s auth budget": r"1[.,]5\s?s|1500\s?ms|1,500\s?ms",
    "D11 FastAPI": r"FastAPI",
    "D11 PostgreSQL": r"Postgre",
    "D12 OpenAPI": r"OpenAPI",
    "D17 7y retention": r"\b(?:7|seven)[ -]years?",
    "D18 EU residency": r"data residency|stored in the EU|EU region|within the EU",
}

TOOL_NAMES = re.compile(
    r"spec[- ]?kit|speckit|\.?specify|openspec|opsx|bmad|bmod|superpowers?|plan[- ]mode|claude code"
    r"|matt[- ]?pocock|mattpocock|grill(?:-me|ing)?",
    re.IGNORECASE,
)


def tool_dirs(specs_dir):
    return sorted(p for p in Path(specs_dir).iterdir() if (p / "output").is_dir())


def read_texts(tool_dir):
    files = sorted(
        p
        for p in (tool_dir / "output").rglob("*")
        if p.is_file() and p.suffix.lower() in TEXT_SUFFIXES and p.name != "MANIFEST.md"
    )
    return [(p.relative_to(tool_dir / "output"), p.read_text(encoding="utf-8", errors="replace")) for p in files]


def measure(texts):
    joined = "\n".join(t for _, t in texts)
    facts = sum(1 for rx in DECISION_FACTS.values() if re.search(rx, joined, re.IGNORECASE))
    return {
        "Files": len(texts),
        "Words": len(joined.split()),
        "Headings": len(HEADING.findall(joined)),
        "Checkbox items": len(CHECKBOX.findall(joined)),
        "Unique task IDs (Txxx)": len(set(TASK_ID.findall(joined))),
        "Task/story headings": len(TASK_HEADING.findall(joined)),
        "Acceptance markers": len(ACCEPTANCE.findall(joined)),
        "Numeric targets": len(NUMERIC_TARGET.findall(joined)),
        "Edge/failure mentions": len(EDGE.findall(joined)),
        f"Decision facts (of {len(DECISION_FACTS)})": facts,
    }


def cmd_metrics(specs_dir):
    tools = tool_dirs(specs_dir)
    if not tools:
        sys.exit(f"no <tool>/output folders under {specs_dir}")
    rows = {t.name: measure(read_texts(t)) for t in tools}
    names = list(rows)
    print("| Metric | " + " | ".join(names) + " |")
    print("|---|" + "---|" * len(names))
    for metric in next(iter(rows.values())):
        print(f"| {metric} | " + " | ".join(str(rows[n][metric]) for n in names) + " |")
    print("\nDecision facts found:\n")
    for t in tools:
        joined = "\n".join(text for _, text in read_texts(t))
        missing = [k for k, rx in DECISION_FACTS.items() if not re.search(rx, joined, re.IGNORECASE)]
        print(f"- {t.name}: missing {', '.join(missing) or 'none'}")


def cmd_blind(specs_dir, out_dir):
    tools = tool_dirs(specs_dir)
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    letters = [chr(ord("A") + i) for i in range(len(tools))]
    random.shuffle(letters)
    key = {}
    for letter, tool in zip(letters, tools):
        parts = [f"# Specification {letter}\n"]
        for i, (_, text) in enumerate(read_texts(tool), 1):
            parts.append(f"\n\n---\n\n<!-- document {i} -->\n\n{TOOL_NAMES.sub('[tool]', text)}")
        (out / letter).mkdir(exist_ok=True)
        (out / letter / "spec.md").write_text("".join(parts), encoding="utf-8")
        key[letter] = tool.name
    (out / "key.json").write_text(json.dumps(dict(sorted(key.items())), indent=2) + "\n", encoding="utf-8")
    print(f"wrote {len(tools)} masked specs to {out}/<letter>/spec.md (key.json maps letters to tools; do not show it to the judge)")


SCORES_LINE = re.compile(r"SCORES:\s*(.+)")


def cmd_scores(blind_dir):
    results = Path(blind_dir) / "results"
    rows = {}
    for f in sorted(results.glob("*.md")):
        letter, model = f.stem.split("-", 1)
        lines = SCORES_LINE.findall(f.read_text(encoding="utf-8"))
        scores = dict(kv.split("=") for kv in lines[-1].replace("`", "").split()) if lines else {}
        rows.setdefault(letter, {})[model] = scores
    models = sorted({m for r in rows.values() for m in r})
    ids = [f"A{i}" for i in range(1, 13)] + ["TOTAL"]
    print("| ID | " + " | ".join(f"{l} ({m.split('-')[1]})" for l in rows for m in models) + " |")
    print("|---|" + "---|" * (len(rows) * len(models)))
    for i in ids:
        print(f"| {i} | " + " | ".join(rows[l].get(m, {}).get(i, "?") for l in rows for m in models) + " |")


if __name__ == "__main__":
    if len(sys.argv) == 3 and sys.argv[1] == "metrics":
        cmd_metrics(sys.argv[2])
    elif len(sys.argv) == 4 and sys.argv[1] == "blind":
        cmd_blind(sys.argv[2], sys.argv[3])
    elif len(sys.argv) == 3 and sys.argv[1] == "scores":
        cmd_scores(sys.argv[2])
    else:
        sys.exit(__doc__)
