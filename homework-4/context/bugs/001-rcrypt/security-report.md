# Security Report: 001-rcrypt (re-check after remediation)

## Summary

This is a re-check of `security-report.initial.md` after the remediation in `security-fix-summary.md` (plan: `security-plan.md`).

Files reviewed (full current content):

- `src/cli.rs`: changed by the bug fix (empty-key guard) and by the security fix (SEC-1)
- `src/cipher.rs`: changed by the bug fix (decrypt key index)
- `src/hex.rs`, `src/lib.rs`, `src/mac.rs`, `src/main.rs`, `tests/baseline.rs`: listed in `changed-files.txt` because the whole tree is a new staged addition. The fixes did not modify them.
- `Cargo.toml`: checked for dependencies

Inputs: `fix-summary.md`, `security-fix-summary.md`, `security-plan.md`, `changes.diff`, `changed-files.txt`, `bug-context.md`, `security-report.initial.md`.

Verification method: I read the code. Building and running the binary was blocked by the approval gate in this session, so I ran no commands. As `security-fix-summary.md` says, five of its six manual checks were also blocked and never ran. The no-key and `RCRYPT_KEY=""` paths have therefore been checked by reading the code only. They have not been run.

### Status of initial findings

| ID | Severity | Title | Status |
|----|----------|-------|--------|
| SEC-1 | HIGH | Hardcoded default key used as a silent fallback | **Fixed** |
| SEC-2 | LOW | Tag comparison is not constant-time | Still open (deferred by plan) |
| SEC-3 | LOW | Public library functions still panic on an empty key | Still open (deferred by plan) |
| SEC-4 | INFO | Key on the command line is visible to other local users | Still open, accepted; partly mitigated (docs now recommend `RCRYPT_KEY`) |
| SEC-5 | INFO | Stray positional arguments are echoed to stderr | Still open |
| SEC-6 | INFO | Teaching-grade cipher and tag | Still open, accepted by constraints |
| SEC-7 | INFO | No minimum key strength | Still open |

### Open findings by severity (after re-check)

| Severity | Count |
|----------|-------|
| CRITICAL | 0 |
| HIGH     | 0 |
| MEDIUM   | 0 |
| LOW      | 2 (SEC-2, SEC-3) |
| INFO     | 5 (SEC-4, SEC-5, SEC-6, SEC-7, SEC-8) |

Fixed: 1 (SEC-1, HIGH).

Remediation required: no

## Findings

### SEC-1: Hardcoded default key used as a silent fallback (FIXED)

- **Severity:** HIGH (initial), now **Fixed**
- **Location:** `src/cli.rs:32-34` (was `src/cli.rs:12` and `src/cli.rs:32`)
- **Description:** The constant `DEFAULT_KEY` has been removed. A grep for `DEFAULT_KEY` over `src/` and `tests/` finds nothing. Key resolution now fails closed. If neither `--key` nor `RCRYPT_KEY` is given, `run` returns `Err("no key: pass --key KEY or set RCRYPT_KEY")`, and `main` prints it to stderr and exits with code 2 (`src/main.rs:11-13`). The `key.is_empty()` guard right after it (`src/cli.rs:35-37`) still rejects `--key ""` and `RCRYPT_KEY=""`. `help` returns before key resolution (`src/cli.rs:27-29`). The `?` on `ok_or(&str)` converts into `String` through `From`, which is the same pattern as `src/cli.rs:53`. The CLI interface and the output format are unchanged. The module doc (`src/cli.rs:8-9`) and `USAGE` (`src/cli.rs:18-19`) now say a key is required.
- **Code (current):**
  ```rust
      let key = flag_key
          .or(env_key)
          .ok_or("no key: pass --key KEY or set RCRYPT_KEY")?;
      if key.is_empty() {
          return Err("key must not be empty".to_string());
      }
  ```
- **Remediation:** None further. One note: `security-plan.md` and `security-fix-summary.md` give the expected exit code as `exit=1`, but `src/main.rs:13` returns `ExitCode::from(2)`. This does not affect security, because the exit is non-zero either way. When someone runs the pending manual checks by hand, they should expect `exit=2`. A unit test such as `cli::run(&args(&["encrypt", "hi"]), None).is_err()` would cover the no-key path without needing the approval gate.

### SEC-2: Tag comparison is not constant-time (STILL OPEN)

- **Severity:** LOW
- **Location:** `src/mac.rs:21`
- **Description:** This has not changed since the initial report, and `security-plan.md` deferred it because it is below MEDIUM. `verify` compares tags with slice `==`, which can return early. In a one-shot local CLI with a forgeable FNV tag (SEC-6), this is hardening, not an exploitable path.
- **Code:**
  ```rust
      tag(key, data).as_slice() == expected
  ```
- **Remediation:** Use a length check plus an accumulate-XOR comparison (std only):
  ```rust
  let computed = tag(key, data);
  computed.len() == expected.len()
      && computed.iter().zip(expected).fold(0u8, |acc, (a, b)| acc | (a ^ b)) == 0
  ```

### SEC-3: Public library functions still panic on an empty key (STILL OPEN)

- **Severity:** LOW
- **Location:** `src/cipher.rs:7`, `src/cipher.rs:15`
- **Description:** This has not changed and was deferred by the plan. `cipher::encrypt` and `cipher::decrypt` are `pub` (`src/lib.rs:6`) and evaluate `i % key.len()`, so a library caller who passes an empty key with non-empty data gets a divide-by-zero panic. The CLI path is guarded at `src/cli.rs:35-37` and cannot reach this.
- **Code:**
  ```rust
          .map(|(i, byte)| byte.wrapping_add(key[i % key.len()]))
  ```
  ```rust
          .map(|(i, byte)| byte.wrapping_sub(key[i % key.len()]))
  ```
- **Remediation:** Add `assert!(!key.is_empty(), "key must not be empty")` and a `# Panics` doc section to both functions, or return `Result`. Returning `Result` changes the library API and the baseline tests.

### SEC-4: Key on the command line is visible to other local users (STILL OPEN, ACCEPTED)

- **Severity:** INFO (accepted by the constraint "Keep the CLI interface")
- **Location:** `src/cli.rs:52-54`
- **Description:** `--key KEY` still puts the secret in the process argument list and in shell history. The module doc (`src/cli.rs:9`) and `USAGE` (`src/cli.rs:19`) now recommend `RCRYPT_KEY` instead, which is the documentation remediation suggested in the initial report.
- **Code:**
  ```rust
          if arg == "--key" {
              let value = iter.next().ok_or("--key needs a value")?;
              key = Some(value.clone());
  ```
- **Remediation:** None required within the current constraints. A future interface change could read the key from stdin or a file.

### SEC-5: Stray positional arguments are echoed to stderr (STILL OPEN)

- **Severity:** INFO
- **Location:** `src/cli.rs:58`
- **Description:** This has not changed. If a user types `rcrypt encrypt hi secret`, meaning `secret` to be the key, `secret` is printed to stderr.
- **Code:**
  ```rust
              return Err(format!("unexpected argument {arg:?}"));
  ```
- **Remediation:** Optional: report the position of the argument instead of its value.

### SEC-6: Teaching-grade cipher and tag (ACCEPTED)

- **Severity:** INFO (accepted by `bug-context.md` constraints)
- **Location:** `src/cipher.rs:7`, `src/mac.rs:10-17`
- **Description:** This has not changed. The repeating-key byte cipher and the 64-bit FNV-1a tag over `key || data` are not secure. `bug-context.md` says replacing the algorithms is out of scope.
- **Code:**
  ```rust
      for byte in key.iter().chain(data) {
          hash ^= u64::from(*byte);
          hash = hash.wrapping_mul(FNV_PRIME);
      }
  ```
- **Remediation:** None in scope. Keep the teaching-grade disclaimer at `src/lib.rs:3-4`.

### SEC-7: No minimum key strength (STILL OPEN)

- **Severity:** INFO
- **Location:** `src/cli.rs:35`
- **Description:** This has not changed. Only the empty string is rejected, and keys of one byte or only whitespace are accepted. Because of SEC-6, key length does not materially change security.
- **Code:**
  ```rust
      if key.is_empty() {
  ```
- **Remediation:** None required. Optionally warn about very short keys.

### SEC-8: Non-UTF-8 `RCRYPT_KEY` is reported as "no key" (NEW, observation)

- **Severity:** INFO
- **Location:** `src/main.rs:5`, `src/cli.rs:32-34`
- **Description:** `std::env::var(...).ok()` turns a `RCRYPT_KEY` that is set but is not valid UTF-8 into `None`. Before the remediation, this silently fell back to the public default key. Now it fails closed with `no key: pass --key KEY or set RCRYPT_KEY`. That is safe, but the message can mislead a user who did set the variable. The remediation did not introduce a new weakness here: it made this path safe.
- **Code:**
  ```rust
      let env_key = std::env::var("RCRYPT_KEY").ok();
  ```
- **Remediation:** Optional: match `Err(VarError::NotUnicode(_))` and return a specific error such as `RCRYPT_KEY is not valid UTF-8`.

## Checks with no findings

- **Command injection:** Clean. No process is spawned anywhere. `std::process` is used only for `ExitCode` (`src/main.rs:1`).
- **Path injection:** Clean. There is no filesystem access in `src/`.
- **Format-string injection:** Clean. Every `format!` and `eprintln!` call uses a literal format string and passes user data as arguments (`src/cli.rs:42`, `src/cli.rs:58`, `src/cli.rs:61`, `src/hex.rs:11`, `src/hex.rs:17`, `src/main.rs:12`).
- **Hardcoded secrets:** Clean. `DEFAULT_KEY` has been removed (see SEC-1). No other keys, passwords, tokens, or fallback secrets exist in `src/`. The test keys in `tests/baseline.rs` are fixtures.
- **Missing validation and panics an attacker can trigger on the CLI path:** Clean. A missing key is rejected (`src/cli.rs:32-34`) and so is an empty key (`src/cli.rs:35-37`). `hex::decode` rejects odd lengths and non-hex or non-ASCII input without panicking (`src/hex.rs:9-19`). A tag of the wrong length makes `verify` return false (`src/mac.rs:21`). A missing `:` returns an error (`src/cli.rs:72-74`). Plaintext that is not UTF-8 is handled with `from_utf8_lossy` (`src/cli.rs:81`).
- **Unsafe dependencies:** Clean. `[dependencies]` is empty (`Cargo.toml:7`), and `src/` and `tests/` contain no `unsafe` blocks.
- **Secret leakage through logs or errors:** Clean apart from SEC-5. The new no-key error and the empty-key error do not include any key material (`src/cli.rs:34`, `src/cli.rs:36`). The tag-mismatch message does not say which part failed (`src/cli.rs:78`).
- **XSS / CSRF:** Not applicable. This is a local CLI that serves no web content.

## References

- `src/cli.rs:8-9`
- `src/cli.rs:18-19`
- `src/cli.rs:27-29`
- `src/cli.rs:32-34`
- `src/cli.rs:35-37`
- `src/cli.rs:42`
- `src/cli.rs:52-54`
- `src/cli.rs:58`
- `src/cli.rs:61`
- `src/cli.rs:72-74`
- `src/cli.rs:78`
- `src/cli.rs:81`
- `src/cipher.rs:7`
- `src/cipher.rs:15`
- `src/hex.rs:9-19`
- `src/hex.rs:11`
- `src/hex.rs:17`
- `src/lib.rs:3-4`
- `src/lib.rs:6`
- `src/mac.rs:10-17`
- `src/mac.rs:21`
- `src/main.rs:1`
- `src/main.rs:5`
- `src/main.rs:11-13`
- `Cargo.toml:7`
- `context/bugs/001-rcrypt/bug-context.md` (Constraints section)
- `context/bugs/001-rcrypt/security-report.initial.md`
- `context/bugs/001-rcrypt/security-plan.md`
- `context/bugs/001-rcrypt/fix-summary.md`
- `context/bugs/001-rcrypt/security-fix-summary.md`
