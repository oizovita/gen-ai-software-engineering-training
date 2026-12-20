# Security Fix Summary: 001-rcrypt

## Changes Made

### Change 1: Require a key instead of falling back to a default (SEC-1)

Applied sub-steps 1a to 1d in one pass, then ran the tests once. 1b and 1d depend on each other (the constant is removed and its only use is replaced), so they were not tested separately.

#### 1a. Module doc, `src/cli.rs:8`

Before:
```rust
//! The key comes from `--key`, then from the `RCRYPT_KEY` environment variable.
```

After:
```rust
//! A key is required. It comes from `--key`, then from the `RCRYPT_KEY` environment variable.
//! Prefer `RCRYPT_KEY`: a `--key` value is visible in the process list and shell history.
```

#### 1b. Remove the constant, `src/cli.rs:12-13`

Before:
```rust
const DEFAULT_KEY: &str = "rcrypt-default-key-2026";

pub const USAGE: &str = "usage:
```

After:
```rust
pub const USAGE: &str = "usage:
```

#### 1c. `USAGE` text, `src/cli.rs:19`

Before:
```rust
The key is read from --key, then from the RCRYPT_KEY environment variable.";
```

After:
```rust
A key is required. It is read from --key, then from the RCRYPT_KEY environment variable.
Prefer RCRYPT_KEY: a --key value is visible to other local users.";
```

#### 1d. Key resolution, `src/cli.rs:32`

Before:
```rust
    let key = flag_key.or(env_key).unwrap_or_else(|| DEFAULT_KEY.to_string());
```

After:
```rust
    let key = flag_key
        .or(env_key)
        .ok_or("no key: pass --key KEY or set RCRYPT_KEY")?;
```

Test result (`cargo test`, run once after 1a to 1d): **passed**. Compiled cleanly. Counts: `tests/baseline.rs` 9 passed, 0 failed; lib, bin and doc-tests 0 tests each.

## Overall Status

Overall Status: SUCCESS

All planned changes are applied and `cargo test` passes. Five of the six manual verification commands were blocked by the sandbox approval gate and did not run (see Manual Verification). The help check did run.

## Manual Verification

Only the `help` check ran. The other five were blocked because the commands required approval, and I could not get approval in this session. I did not substitute other evidence for them.

```
$ cargo run -q -- help | tail -3
A key is required. It is read from --key, then from the RCRYPT_KEY environment variable.
Prefer RCRYPT_KEY: a --key value is visible to other local users.
```
Matches the plan's expected output.

Not run (blocked by approval gate):

- `env -u RCRYPT_KEY cargo run -q -- encrypt hi; echo "exit=$?"`: expected `no key: pass --key KEY or set RCRYPT_KEY`, `exit=1`
- `env -u RCRYPT_KEY cargo run -q -- decrypt "00:00"; echo "exit=$?"`: expected the same message, `exit=1`
- `RCRYPT_KEY="" cargo run -q -- encrypt hi; echo "exit=$?"`: expected `key must not be empty`, `exit=1`
- `RCRYPT_KEY=secret cargo run -q -- encrypt "hello world"` and `cargo run -q -- encrypt --key secret "hello world"`: expected identical `<hex>:<tag>` output

These still need to be run by hand to confirm the exit codes and the no-key error path.

## Changed Files

- `src/cli.rs`

## References

- Plan: `context/bugs/001-rcrypt/security-plan.md`
- Changed lines: `src/cli.rs:8` (module doc), `src/cli.rs:12-13` (removed `DEFAULT_KEY`), `src/cli.rs:19` (USAGE text), `src/cli.rs:32` (key resolution)
