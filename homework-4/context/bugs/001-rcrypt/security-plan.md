# Security Plan: 001-rcrypt

## Overview

1. Remove the hardcoded default key and require a key (`--key` or `RCRYPT_KEY`) — SEC-1 (HIGH).

Only SEC-1 is rated CRITICAL/HIGH/MEDIUM. SEC-2 and SEC-3 (LOW) and SEC-4..SEC-7 (INFO) are not planned.

## Changes

### Change 1: Require a key instead of falling back to a default (SEC-1)

All edits are in `src/cli.rs`. Apply 1a to 1d.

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

Why: `ok_or("...")?` converts `&str` into `String` through `From`, the same way `parse_options` already does with `ok_or("--key needs a value")?`, so the return type `Result<String, String>` still fits. With no default constant, a missing key now fails with a clear error and a non-zero exit. A user can no longer get output that looks protected but is encrypted with a key that is public in the source. The existing `key.is_empty()` check after it is kept, so `--key ""` and `RCRYPT_KEY=""` are still rejected. The `help` path returns before key resolution. The existing baseline tests pass `--key` explicitly, so they are unaffected. The CLI interface and the `<ciphertext-hex>:<tag-hex>` output format do not change.

## Deferred

None needed for the planned finding. Not planned, by rule (below MEDIUM):

- SEC-2 (LOW, non-constant-time tag compare): hardening only, not exploitable for a one-shot local CLI with a forgeable FNV tag.
- SEC-3 (LOW, library panic on empty key): defence in depth, the CLI path is guarded.
- SEC-4 to SEC-7 (INFO): accepted by constraints or observations only. SEC-4 is partly addressed by the `RCRYPT_KEY` recommendation in Change 1.

## Test command

`cargo test`

## Manual verification

```
$ env -u RCRYPT_KEY cargo run -q -- encrypt hi; echo "exit=$?"
no key: pass --key KEY or set RCRYPT_KEY
exit=1
```
(The error text is printed to stderr by `main`; the exit code is non-zero.)

```
$ env -u RCRYPT_KEY cargo run -q -- decrypt "00:00"; echo "exit=$?"
no key: pass --key KEY or set RCRYPT_KEY
exit=1
```

```
$ RCRYPT_KEY="" cargo run -q -- encrypt hi; echo "exit=$?"
key must not be empty
exit=1
```

```
$ RCRYPT_KEY=secret cargo run -q -- encrypt "hello world"
<hex>:<tag>        # output format unchanged
$ cargo run -q -- encrypt --key secret "hello world"
<hex>:<tag>        # same output as with RCRYPT_KEY=secret
```

```
$ cargo run -q -- help | tail -3
A key is required. It is read from --key, then from the RCRYPT_KEY environment variable.
Prefer RCRYPT_KEY: a --key value is visible to other local users.
```
