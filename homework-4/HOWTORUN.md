# How to Run

All commands run from the `homework-4/` folder.

## Requirements

- Rust 1.70 or later (`cargo`). The app has no dependencies.
- For the pipeline: [Claude Code](https://claude.com/claude-code) installed as `claude` and logged in, plus `git`.

## The app

```bash
cargo build
cargo test                                   # baseline + generated tests

# encrypt, then decrypt
t=$(cargo run -q -- encrypt --key secret "hello world"); echo "$t"
cargo run -q -- decrypt --key secret "$t"    # hello world

# the key can also come from the environment (preferred: not visible in the process list)
RCRYPT_KEY=secret cargo run -q -- encrypt "hello world"

# error cases after the fixes (exit code 2, no panic)
cargo run -q -- encrypt --key "" hi          # error: key must not be empty
RCRYPT_KEY= cargo run -q -- encrypt hi       # error: key must not be empty
cargo run -q -- encrypt hi                   # error: no key: pass --key KEY or set RCRYPT_KEY
```

## The pipeline

```bash
./run-pipeline.sh                            # default bug folder: context/bugs/001-rcrypt
./run-pipeline.sh context/bugs/<id>          # another bug folder with a bug-context.md
```

The script needs `src/` and `tests/` to be committed. It stops otherwise, because the security and test steps use the diff against `HEAD`. Outputs go to the bug folder, and per-step logs go to `<bug folder>/pipeline-logs/`.

### Running it again from the buggy state

The fixes are already applied, so a new run would find no bugs. To replay the pipeline from the seeded state:

```bash
git switch -c hw4-replay <seeded-bugs-commit>   # the "rcrypt app with seeded bugs" commit
./run-pipeline.sh
```

The script overwrites the agent outputs in the bug folder. Before the run it deletes each step's output file, so old results cannot pass a gate.

## Adding a new bug

1. Create `context/bugs/<id>/bug-context.md` with the app, the symptoms (not the causes) and the constraints.
2. Commit the app state.
3. Run `./run-pipeline.sh context/bugs/<id>`.
