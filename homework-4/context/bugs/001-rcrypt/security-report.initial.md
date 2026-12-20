# Security Report: 001-rcrypt

## Summary

Files reviewed (full current content):

- `src/cipher.rs` (changed by the fix: decrypt key index)
- `src/cli.rs` (changed by the fix: empty-key guard)
- `src/hex.rs`, `src/lib.rs`, `src/mac.rs`, `src/main.rs`, `tests/baseline.rs` (listed in `changed-files.txt` because the whole tree is a new staged addition; not modified by the fix)
- `Cargo.toml` (dependency check)

Inputs: `fix-summary.md`, `changes.diff`, `changed-files.txt`, `bug-context.md`.

The two fix changes are themselves sound. The decrypt index now matches encrypt (`src/cipher.rs:15`), and the empty-key guard (`src/cli.rs:33-35`) runs after key resolution, so it covers both `--key ""` and `RCRYPT_KEY=""`. The fix introduces no new vulnerability. The HIGH finding below is pre-existing code in a changed file, sitting next to the new guard. The guard does not address it.

| Severity | Count |
|----------|-------|
| CRITICAL | 0 |
| HIGH     | 1 |
| MEDIUM   | 0 |
| LOW      | 2 |
| INFO     | 4 |

Remediation required: yes

## Findings

### SEC-1: Hardcoded default key used as a silent fallback

- **Severity:** HIGH
- **Location:** `src/cli.rs:12`, used at `src/cli.rs:32`
- **Description:** When neither `--key` nor `RCRYPT_KEY` is given, the tool encrypts with a constant key compiled into the source and binary, and it gives no warning. Anyone with the public source or the binary can decrypt such messages and forge valid tags for them. A user who forgets the flag, or runs in a shell where `RCRYPT_KEY` is not exported, gets output that looks protected but is not. The fix's new `key.is_empty()` check runs on this same resolved value but does not catch it, because the default is non-empty.
- **Code:**
  ```rust
  const DEFAULT_KEY: &str = "rcrypt-default-key-2026";
  ```
  ```rust
      let key = flag_key.or(env_key).unwrap_or_else(|| DEFAULT_KEY.to_string());
  ```
- **Remediation:** Remove `DEFAULT_KEY` and fail when no key is supplied, for example `let key = flag_key.or(env_key).ok_or("no key: pass --key KEY or set RCRYPT_KEY")?;`, and keep the existing empty-key check after it. This keeps the `--key` / `RCRYPT_KEY` interface and the `<ciphertext-hex>:<tag-hex>` output format required by `bug-context.md`. All baseline tests already pass `--key` explicitly, and `help` returns before key resolution. Update the module doc and `USAGE` to say that a key is required.

### SEC-2: Tag comparison is not constant-time

- **Severity:** LOW
- **Location:** `src/mac.rs:21`
- **Description:** `verify` compares the computed tag with the supplied one using slice `==`, which returns at the first mismatching byte. In principle a timing oracle could recover a valid tag byte by byte. For a one-shot local CLI, process start-up noise hides the difference. The FNV-1a tag is also forgeable by design (see SEC-6). So this is hardening, not an exploitable path.
- **Code:**
  ```rust
      tag(key, data).as_slice() == expected
  ```
- **Remediation:** Use a length check plus an accumulate-XOR comparison (std only), for example:
  ```rust
  let computed = tag(key, data);
  computed.len() == expected.len()
      && computed.iter().zip(expected).fold(0u8, |acc, (a, b)| acc | (a ^ b)) == 0
  ```

### SEC-3: Public library functions still panic on an empty key

- **Severity:** LOW
- **Location:** `src/cipher.rs:7`, `src/cipher.rs:15`
- **Description:** The fix places the empty-key guard only in `cli::run` (`src/cli.rs:33-35`). `cipher::encrypt` and `cipher::decrypt` are `pub` in the library crate (`src/lib.rs:7`) and still evaluate `i % key.len()`. Any other caller that passes an empty key with non-empty data triggers a divide-by-zero panic. The CLI is not reachable this way, so this is defence in depth.
- **Code:**
  ```rust
          .map(|(i, byte)| byte.wrapping_sub(key[i % key.len()]))
  ```
- **Remediation:** Document the non-empty-key precondition on both functions with a `# Panics` doc section and add an explicit `assert!(!key.is_empty(), "key must not be empty")` so the failure message is clear. Alternatively, return `Result` from these functions, though this changes the library API and the baseline tests that call them.

### SEC-4: Key on the command line is visible to other local users

- **Severity:** INFO (accepted by the constraint "Keep the CLI interface")
- **Location:** `src/cli.rs:50-52`
- **Description:** `--key KEY` puts the secret in the process argument list (`ps`, `/proc/<pid>/cmdline`) and in shell history. The same applies to the plaintext `<TEXT>` argument of `encrypt`. The interface is fixed by `bug-context.md`, so this is recorded and not escalated.
- **Code:**
  ```rust
          if arg == "--key" {
              let value = iter.next().ok_or("--key needs a value")?;
              key = Some(value.clone());
  ```
- **Remediation:** Recommend `RCRYPT_KEY` over `--key` in `USAGE` and the module docs. A future interface change could read the key from stdin or a file.

### SEC-5: Stray positional arguments are echoed to stderr

- **Severity:** INFO
- **Location:** `src/cli.rs:56`
- **Description:** If a user mistypes the command as `rcrypt encrypt hi secret`, intending `secret` as the key, the error message prints `"secret"` to stderr, where it may end up in logs. Values given via `--key` are never echoed, and no error path includes the key.
- **Code:**
  ```rust
              return Err(format!("unexpected argument {arg:?}"));
  ```
- **Remediation:** Optional: report the position instead of the value, for example `unexpected extra argument at position N`.

### SEC-6: Teaching-grade cipher and tag

- **Severity:** INFO (accepted by `bug-context.md` constraints)
- **Location:** `src/cipher.rs:7`, `src/mac.rs:10-17`
- **Description:** The repeating-key byte cipher falls to known-plaintext and frequency analysis. The FNV-1a tag over `key || data` is not a secure MAC: it is linear-ish, 64-bit, and forgeable. `bug-context.md` states that replacing the algorithms is out of scope.
- **Code:**
  ```rust
          .map(|(i, byte)| byte.wrapping_add(key[i % key.len()]))
  ```
- **Remediation:** None in scope. Keep the "teaching-grade" disclaimer in `src/lib.rs:3-4`.

### SEC-7: No minimum key strength

- **Severity:** INFO
- **Location:** `src/cli.rs:33`
- **Description:** The new guard rejects only the empty string. One-byte or whitespace-only keys are accepted. Given SEC-6, key length does not materially change security, so this is an observation only.
- **Code:**
  ```rust
      if key.is_empty() {
  ```
- **Remediation:** None required. Optionally print a warning for very short keys.

## Checks with no findings

- **Command injection:** clean. No process spawning (`std::process` is used only for `ExitCode` in `src/main.rs:1`).
- **Path injection:** clean. No filesystem access anywhere in `src/`.
- **Format-string injection:** clean. All `format!` and `eprintln!` calls use literal format strings with user data passed as arguments (`src/cli.rs:40`, `src/cli.rs:56`, `src/cli.rs:59`, `src/hex.rs:11`, `src/hex.rs:17`, `src/main.rs:12`).
- **Missing validation / attacker-triggerable panics (CLI path):** clean. The empty key is now rejected (`src/cli.rs:33-35`). `hex::decode` rejects odd length and non-hex input, and multi-byte UTF-8 split by `chunks(2)` returns an error rather than panicking (`src/hex.rs:10-19`). A wrong-length tag makes `verify` return false (`src/mac.rs:21`). A missing `:` returns an error (`src/cli.rs:70-72`). Non-UTF-8 plaintext is handled by `from_utf8_lossy` (`src/cli.rs:79`). Input size is bounded by the OS argument limit.
- **Unsafe dependencies:** clean. `[dependencies]` is empty (`Cargo.toml:7`), and there are no `unsafe` blocks in `src/`.
- **Secret leakage via logs/errors:** clean apart from SEC-5. No error message includes the key, and the tag-mismatch message does not reveal which part failed (`src/cli.rs:76`).
- **XSS / CSRF:** not applicable. The tool is a local CLI and serves no web content.

## References

- `src/cipher.rs:7`
- `src/cipher.rs:15`
- `src/cli.rs:12`
- `src/cli.rs:32`
- `src/cli.rs:33-35`
- `src/cli.rs:40`
- `src/cli.rs:50-52`
- `src/cli.rs:56`
- `src/cli.rs:59`
- `src/cli.rs:70-72`
- `src/cli.rs:76`
- `src/cli.rs:79`
- `src/hex.rs:10-19`
- `src/hex.rs:11`
- `src/hex.rs:17`
- `src/lib.rs:3-4`
- `src/lib.rs:7`
- `src/mac.rs:10-17`
- `src/mac.rs:21`
- `src/main.rs:1`
- `src/main.rs:12`
- `Cargo.toml:7`
- `context/bugs/001-rcrypt/bug-context.md` (Constraints section)
- `context/bugs/001-rcrypt/fix-summary.md`
