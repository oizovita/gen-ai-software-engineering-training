# Verified Research: 001-rcrypt

## Verification Summary
- Status: PASS
- Research Quality: 3 - GOOD
- Claims checked: 38 (Verified 32, Drifted 1, Wrong 1, Unverifiable 4)
- Accuracy: 94.1% (32 / 34)
- Root causes covered: 2 of 2 symptoms

## Verified Claims
| # | Claim | Reference | Result |
|---|---|---|---|
| 1 | `cipher::decrypt` indexes the key with `(i + 1) % key.len()`; quoted snippet matches the source | `src/cipher.rs:15` | Verified |
| 2 | `cipher::encrypt` indexes the key with `i % key.len()`; quoted snippet matches the source | `src/cipher.rs:7` | Verified |
| 3 | Encrypt function spans lines 4-9 | `src/cipher.rs:4-9` | Verified |
| 4 | With a one-byte key, `i % 1` and `(i + 1) % 1` are both 0, so the bug is hidden | `src/cipher.rs:7`, `src/cipher.rs:15` | Verified |
| 5 | Byte 0 with key `secret`: 0x68 + 0x73 = 0xdb; 0xdb − 0x65 = 0x76 (`'v'`), consistent with the reported first ciphertext byte `db` and first output char `v` | `src/cipher.rs:7`, `src/cipher.rs:15`, `bug-context.md:18-20` | Verified (arithmetic checked) |
| 6 | `main` collects args, reads `RCRYPT_KEY`, calls `rcrypt::cli::run(&args, env_key)` | `src/main.rs:4-6` | Verified |
| 7 | `std::env::var("RCRYPT_KEY").ok()` yields `Some("")` for a set-but-empty variable | `src/main.rs:5` | Verified |
| 8 | `run` parses options and resolves the key | `src/cli.rs:31-32` | Verified |
| 9 | Key resolution snippet `flag_key.or(env_key).unwrap_or_else(\|\| DEFAULT_KEY.to_string())` matches; `Some("")` is kept, default used only when both are `None` | `src/cli.rs:32` | Verified |
| 10 | `DEFAULT_KEY` constant | `src/cli.rs:12` | Verified |
| 11 | `"encrypt"` dispatches to `encrypt_command`, `"decrypt"` to `decrypt_command(key.as_bytes(), &input)` | `src/cli.rs:35`, `src/cli.rs:36` | Verified |
| 12 | `match command` is at line 34 | `src/cli.rs:34` | Verified |
| 13 | `decrypt_command` splits on `:` and hex-decodes both halves | `src/cli.rs:67-71`, `src/hex.rs:9` | Verified |
| 14 | Tag is checked with `mac::verify(key, &ciphertext, &tag)` | `src/cli.rs:72`, `src/mac.rs:20-22` | Verified |
| 15 | Tag is computed over the ciphertext, not the plaintext, so it passes regardless of the cipher bug | `src/cli.rs:62`, `src/mac.rs:10-17` | Verified |
| 16 | `cipher::decrypt(&ciphertext, key)` is called at line 75 | `src/cli.rs:75` | Verified |
| 17 | Output converted with `String::from_utf8_lossy` (source of `�`) | `src/cli.rs:76` | Verified |
| 18 | Encrypt path: `encrypt_command` at 60 calls `cipher::encrypt` at 61 | `src/cli.rs:60`, `src/cli.rs:61` | Verified |
| 19 | `parse_options` spans 42-58; `--key ""` accepted as `Some("")`, only a missing value rejected | `src/cli.rs:42-58`, `src/cli.rs:47-49`, `src/cli.rs:48` | Verified |
| 20 | With empty text and empty key the map closure never runs, so no panic; token is `:` + FNV offset `cbf29ce484222325` | `src/cipher.rs:5-8`, `src/mac.rs:3`, `src/mac.rs:11-16` | Verified (tag value matches `FNV_OFFSET` for empty key and data) |
| 21 | `mac::tag` works with an empty key (chains an empty iterator) | `src/mac.rs:12` | Verified |
| 22 | Tag mismatch error message "tag mismatch: wrong key or tampered input" | `src/cli.rs:73` | Verified |
| 23 | With an empty key and matching tag on non-empty ciphertext, decrypt hits the same `%` by zero | `src/cli.rs:75`, `src/cipher.rs:15` | Verified |
| 24 | Root cause of Symptom 2: `key.len()` is 0 and `%` by zero panics; the CLI never validates the key | `src/cipher.rs:7`, `src/cipher.rs:15`, `src/cli.rs:32` | Verified |
| 25 | `main` maps `Err` to `error: <msg>` on stderr and `ExitCode::from(2)` | `src/main.rs:11-14`, `src/main.rs:13` | Verified |
| 26 | `cipher` is a public module | `src/lib.rs:6` | Verified |
| 27 | `cli.rs:61` and `cli.rs:75` are the only app callers of `cipher::encrypt` / `cipher::decrypt` (grep of `src/`) | `src/cli.rs:61`, `src/cli.rs:75` | Verified |
| 28 | `run` takes `env_key` as a parameter, so the `RCRYPT_KEY=""` case is testable without the process environment | `src/cli.rs:22` | Verified |
| 29 | `cipher_encrypt_adds_key_bytes` pins `i % n` indexing (`"abc"` + `[1,2]` = `"bdd"`) | `tests/baseline.rs:26-28`, `tests/baseline.rs:27` | Verified |
| 30 | `cipher_decrypt_with_single_byte_key_restores_text` only covers a one-byte key; no multi-byte round-trip test exists | `tests/baseline.rs:31-34`, `tests/baseline.rs:32-33` | Verified |
| 31 | `cli_decrypt_rejects_tampered_tag` exercises the `cli::run` decrypt path; no test covers an empty key | `tests/baseline.rs:52-58` | Verified |
| 32 | `tests/baseline.rs` contains 9 tests | `tests/baseline.rs:9-58` | Verified (count only; pass status see Discrepancies U4) |
| 33 | `run` returns `Err` only for usage and parse errors, never for an empty key | `src/cli.rs:25`, `src/cli.rs:31`, `src/cli.rs:37` (+ `src/cli.rs:36`) | Drifted: substance right (no key validation), but the list of `Err` sites omits `src/cli.rs:36`, which propagates `decrypt_command` errors (`src/cli.rs:69`, `src/cli.rs:70`, `src/cli.rs:71`, `src/cli.rs:73`) |

## Discrepancies Found

**D1 (Drifted) - `Err` sites in `cli::run`**
- Research (`codebase-research.md:116`): `run` only returns `Err` for usage and parse errors at `src/cli.rs:25`, `src/cli.rs:31`, `src/cli.rs:37`.
- Code: `src/cli.rs:36` also returns `Err` from `decrypt_command`, including the non-parse tag mismatch at `src/cli.rs:73`.
- Correct references: `src/cli.rs:25`, `src/cli.rs:31`, `src/cli.rs:36` (via `src/cli.rs:69-73`), `src/cli.rs:37`. The conclusion (no empty-key check anywhere) still holds.

**W1 (Wrong) - panic column**
- Research (`codebase-research.md:100`): "column 48 is the `%`".
- Code: in `src/cipher.rs:7`, column 48 is the `i` that starts the expression `i % key.len()`; the `%` is at column 50. Rust reports the start of the overflowing expression. The panic line (`src/cipher.rs:7`) and the root cause are correct; only the column explanation is wrong. Does not affect any root cause or fix location.

**U1 (Unverifiable) - Symptom 1 reproduction output** (`codebase-research.md:12-19`): the `od -c` output and exit code 0 were not re-run (command execution was not approved in this session). The first byte is consistent with the code (see claim 5).

**U2 (Unverifiable) - one-letter key round trip output** (`codebase-research.md:23-28`): not re-run. Consistent with claim 4.

**U3 (Unverifiable) - panic output and exit code 101** (`codebase-research.md:70-77`): not re-run. Line `src/cipher.rs:7` and the message match `bug-context.md:29-30`; exit code 101 is standard Rust panic behaviour but was not observed here.

**U4 (Unverifiable) - "`cargo test` passes (9 passed, 0 failed)"** (`codebase-research.md:135`): the 9-test count is verified; the pass result was not re-run.

**Gaps:** none in root-cause coverage. The `RCRYPT_KEY=""` path was not run by the researcher either; it is confirmed by code reading (`src/main.rs:5`, `src/cli.rs:32`).

## Research Quality Assessment
- Level: 3 - GOOD
- Reasoning: Accuracy is 94.1% (≥ 85%, but < 95%, so Level 4 is not reached; there is also one Wrong claim). The only Wrong claim (panic column) is not about a root cause. Both symptoms have verified root causes: Symptom 1 at `src/cipher.rs:15` (key index `(i + 1)` vs `i` at `src/cipher.rs:7`); Symptom 2 at `src/cipher.rs:7` / `src/cipher.rs:15` (`%` by `key.len() == 0`) with the missing validation at `src/cli.rs:32`. Change locations are named for both.
- Notes for the Bug Planner:
  - Symptom 1 fix: `src/cipher.rs:15`, use `key[i % key.len()]`. `tests/baseline.rs:27` pins encrypt indexing, so do not touch `src/cipher.rs:7`.
  - Symptom 2 fix: in `cli::run` between `src/cli.rs:32` and `src/cli.rs:34`, return `Err` for an empty key; `src/main.rs:11-14` already turns it into exit code 2. This also covers `RCRYPT_KEY=""` (`src/main.rs:5`) and the empty-text case.
  - `run` already returns `Err` from `src/cli.rs:36` (decrypt errors) as well as 25/31/37 (D1); the new check must come before the dispatch so an empty key does not reach the tag-mismatch message at `src/cli.rs:73`.
  - Ignore the "column 48 is the `%`" remark (W1).
  - Runtime outputs (U1-U4) were not re-run during verification; run `cargo test` and the reproductions as part of fix validation.

## References
- `context/bugs/001-rcrypt/bug-context.md:1-40`
- `context/bugs/001-rcrypt/research/codebase-research.md:1-145`
- `src/main.rs:1-16` (cited: 4, 5, 6, 11-14, 13)
- `src/lib.rs:1-9` (cited: 6)
- `src/cli.rs:1-77` (cited: 12, 22, 25, 31, 32, 34, 35, 36, 37, 42-58, 47-49, 48, 60, 61, 62, 67-71, 72, 73, 75, 76)
- `src/cipher.rs:1-17` (cited: 4-9, 7, 15)
- `src/hex.rs:1-20` (cited: 9)
- `src/mac.rs:1-22` (cited: 3, 10-17, 12, 20-22)
- `tests/baseline.rs:1-58` (cited: 26-28, 27, 31-34, 32-33, 52-58)
