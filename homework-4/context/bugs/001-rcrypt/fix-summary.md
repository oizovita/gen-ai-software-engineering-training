# Fix Summary: 001-rcrypt

## Changes Made

### 1. Fix key indexing in decrypt
- **File:** `src/cipher.rs:15`, function `decrypt`
- **Before:**
  ```rust
          .map(|(i, byte)| byte.wrapping_sub(key[(i + 1) % key.len()]))
  ```
- **After:**
  ```rust
          .map(|(i, byte)| byte.wrapping_sub(key[i % key.len()]))
  ```
- **Test result (`cargo test`):** passed. 9 passed, 0 failed, 0 ignored (`tests/baseline.rs`); lib, bin and doc-test targets had 0 tests each.

### 2. Reject an empty key before dispatch
- **File:** `src/cli.rs:32-34`, function `run`
- **Before:**
  ```rust
      let key = flag_key.or(env_key).unwrap_or_else(|| DEFAULT_KEY.to_string());

      match command {
  ```
- **After:**
  ```rust
      let key = flag_key.or(env_key).unwrap_or_else(|| DEFAULT_KEY.to_string());
      if key.is_empty() {
          return Err("key must not be empty".to_string());
      }

      match command {
  ```
- **Test result (`cargo test`):** passed. 9 passed, 0 failed, 0 ignored (`tests/baseline.rs`).

## Overall Status

Overall Status: SUCCESS

## Manual Verification

Symptom 1 (garbled decrypt):

```
$ cargo run -q -- decrypt --key secret dbcacfded494ead4d5dec9:a7f2ff2de0e0985f
hello world

$ cargo run -q -- encrypt --key secret 'hello world'
dbcacfded494ead4d5dec9:a7f2ff2de0e0985f
# round trip with the same key (ciphertext above piped into decrypt) gives "hello world"

$ cargo run -q -- encrypt --key k 'hello world'
d3d0d7d7da8be2daddd7cf:9e59cbc4d6bee88d
$ cargo run -q -- decrypt --key k d3d0d7d7da8be2daddd7cf:9e59cbc4d6bee88d
hello world
```

Symptom 2 (panic on empty key):

```
$ cargo run -q -- encrypt --key "" hi
error: key must not be empty
exit=2

$ cargo run -q -- decrypt --key "" 00:cbf29ce484222325
error: key must not be empty
exit=2
```

No panic message appeared in any of these.

Not run: `RCRYPT_KEY="" cargo run -q -- encrypt hi`. The command was blocked by the sandbox as needing approval, so I did not execute it. The env-var path reaches the same `key.is_empty()` check, because `env_key` is `Some("")` and is resolved into `key` on the same line, but that path was verified by reading the code, not by running it.

Two plan commands were split into separate calls rather than run as written. The `$(...)` substitutions were blocked when chained in one shell command. The ciphertext was copied from the first command's output into the second, with the same inputs.

## Changed Files

- `src/cipher.rs`
- `src/cli.rs`

## References

- Plan: `context/bugs/001-rcrypt/implementation-plan.md`
- `src/cipher.rs:15` (decrypt key index)
- `src/cli.rs:32-35` (empty-key guard, inserted after the key resolution on line 32)
