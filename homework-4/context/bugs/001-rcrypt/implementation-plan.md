# Implementation Plan: 001-rcrypt

## Overview
1. `src/cipher.rs:15` (`decrypt`): index the key with `i % key.len()` instead of `(i + 1) % key.len()` (Symptom 1, garbled decrypt).
2. `src/cli.rs:32-34` (`run`): reject an empty key with an `Err` before dispatch (Symptom 2, panic on empty key, from `--key ""` or `RCRYPT_KEY=""`).

`src/cipher.rs:7` (`encrypt`) is not touched: `tests/baseline.rs:27` pins its indexing.

## Changes

### 1. Fix key indexing in decrypt
File: `src/cipher.rs:15`, function `decrypt`.

Before:
```rust
        .map(|(i, byte)| byte.wrapping_sub(key[(i + 1) % key.len()]))
```

After:
```rust
        .map(|(i, byte)| byte.wrapping_sub(key[i % key.len()]))
```

Why: `encrypt` adds `key[i % len]` to byte `i`. `decrypt` subtracted `key[(i + 1) % len]`, so every byte was shifted by the wrong key byte. With a one-byte key both indices are 0, which hides the bug. Using the same index makes `decrypt` the exact inverse of `encrypt`.

### 2. Reject an empty key before dispatch
File: `src/cli.rs:32-34`, function `run`.

Before:
```rust
    let key = flag_key.or(env_key).unwrap_or_else(|| DEFAULT_KEY.to_string());

    match command {
```

After:
```rust
    let key = flag_key.or(env_key).unwrap_or_else(|| DEFAULT_KEY.to_string());
    if key.is_empty() {
        return Err("key must not be empty".to_string());
    }

    match command {
```

Why: `--key ""` and `RCRYPT_KEY=""` resolve to `Some("")`, which is kept and reaches `key[i % key.len()]` with `key.len() == 0`, a remainder by zero. The check runs before `encrypt_command` and `decrypt_command`, so neither the cipher nor the tag-mismatch path (`src/cli.rs:73`) sees an empty key. `main` (`src/main.rs:11-14`) already prints `error: <msg>` to stderr and exits with code 2. No change to the CLI interface or output format.

## Test command
`cargo test`

## Manual verification
Symptom 1:
```
$ cargo run -q -- decrypt --key secret "dbcacfded494ead4d5dec9:a7f2ff2de0e0985f"
hello world
$ cargo run -q -- decrypt --key secret "$(cargo run -q -- encrypt --key secret 'hello world')"
hello world
$ cargo run -q -- decrypt --key k "$(cargo run -q -- encrypt --key k 'hello world')"
hello world
```

Symptom 2:
```
$ cargo run -q -- encrypt --key "" hi
error: key must not be empty
$ echo $?
2
$ RCRYPT_KEY="" cargo run -q -- encrypt hi
error: key must not be empty
$ cargo run -q -- decrypt --key "" "00:cbf29ce484222325"
error: key must not be empty
```
No panic message appears in any of these. Exit code is 2.
