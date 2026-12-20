# Test Report: 001-rcrypt

## Scope

Scope comes from the fix summaries and `changes.diff`. The diff adds whole files, so only the behaviours the two fix summaries changed are in scope. `hex.rs`, `mac.rs`, `main.rs` and the parsing helpers are unchanged by the fixes and have no new tests.

| Changed item | Location | Covered by |
|---|---|---|
| `cipher::decrypt` key index `i % key.len()` (was `(i + 1) % …`) | `src/cipher.rs:15` | all six tests in `generated_cipher.rs`; `test_run_round_trip_multi_byte_key_returns_original_text` |
| `cli::run` empty-key guard | `src/cli.rs:35-37` | `test_run_empty_flag_key_encrypt_returns_error`, `test_run_empty_flag_key_decrypt_returns_error`, `test_run_empty_env_key_returns_error`, `test_run_empty_flag_key_overrides_valid_env_key_and_errors` |
| `cli::run` required key, no default (SEC-1) | `src/cli.rs:32-34` | `test_run_no_key_encrypt_returns_no_key_error`, `test_run_no_key_decrypt_returns_no_key_error` |
| Key precedence: `--key`, then `RCRYPT_KEY` | `src/cli.rs:32-34` | `test_run_env_key_matches_flag_key_output`, `test_run_flag_key_takes_precedence_over_env_key`, `test_run_encrypt_known_vector_with_secret_key` |
| `USAGE` / module-doc text change | `src/cli.rs:8-19` | `test_run_help_without_key_succeeds_and_mentions_key_required` |
| Decrypt path still rejects a wrong key (regression guard) | `src/cli.rs` `decrypt_command` | `test_run_decrypt_wrong_key_returns_tag_mismatch` |

## Generated Tests

### `tests/generated_cipher.rs`
- `test_decrypt_multi_byte_key_restores_text`: encrypt then decrypt with the key `secret` returns `hello world` (the original symptom).
- `test_decrypt_known_ciphertext_returns_plaintext`: a fixed ciphertext decrypts to `hello world`.
- `test_decrypt_data_longer_than_key_wraps_key_from_start`: with a 2-byte key, byte index 2 uses `key[0]`.
- `test_decrypt_wraps_below_zero_modulo_256`: subtracting past zero wraps to 255.
- `test_decrypt_empty_data_returns_empty`: empty input gives empty output.
- `test_decrypt_first_byte_uses_first_key_byte`: byte 0 uses `key[0]`, not `key[1]` (the off-by-one boundary).

### `tests/generated_cli.rs`
- `test_run_empty_flag_key_encrypt_returns_error`: `--key ""` on encrypt returns `key must not be empty`.
- `test_run_empty_flag_key_decrypt_returns_error`: same for decrypt.
- `test_run_empty_env_key_returns_error`: `Some("")` from the environment returns the same error.
- `test_run_empty_flag_key_overrides_valid_env_key_and_errors`: an empty `--key` wins over a valid env key and still errors.
- `test_run_no_key_encrypt_returns_no_key_error`: no key on encrypt returns `no key: pass --key KEY or set RCRYPT_KEY`.
- `test_run_no_key_decrypt_returns_no_key_error`: same for decrypt.
- `test_run_env_key_matches_flag_key_output`: the env key and the flag key give identical output.
- `test_run_flag_key_takes_precedence_over_env_key`: `--key` is used even when an env key is set.
- `test_run_encrypt_known_vector_with_secret_key`: encrypt output equals the known vector `dbcacfded494ead4d5dec9:a7f2ff2de0e0985f`.
- `test_run_round_trip_multi_byte_key_returns_original_text`: CLI-level encrypt then decrypt round trip.
- `test_run_decrypt_wrong_key_returns_tag_mismatch`: a wrong key gives a tag mismatch error.
- `test_run_help_without_key_succeeds_and_mentions_key_required`: `help` needs no key and shows the new usage text.

## FIRST Checklist

| File | Fast | Independent | Repeatable | Self-validating | Timely |
|---|---|---|---|---|---|
| `tests/generated_cipher.rs` | Pure in-memory byte maths; 0.00s | Each test builds its own inputs; no shared state | No clock, randomness, env or disk | One assertion per test with a behaviour-named test | Written against the fixed code in the same pipeline run as the fixes |
| `tests/generated_cli.rs` | Calls `cli::run` directly; 0.00s | Each test passes its own `args` and `env_key`; the process environment is never read or set | `env_key` is injected as a parameter; all vectors are fixed | One behaviour per test; exact error strings or equality asserted | Written in the same pipeline run as the fixes |

## Test Run

Command: `cargo test`

| Target | Passed | Failed | Ignored |
|---|---|---|---|
| lib unit tests | 0 | 0 | 0 |
| bin unit tests | 0 | 0 | 0 |
| `tests/baseline.rs` | 9 | 0 | 0 |
| `tests/generated_cipher.rs` | 6 | 0 | 0 |
| `tests/generated_cli.rs` | 12 | 0 | 0 |
| doc-tests | 0 | 0 | 0 |
| **Total** | **27** | **0** | **0** |

Relevant output:

```
running 6 tests
test result: ok. 6 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out
running 12 tests
test result: ok. 12 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out
```

I did not run the new tests against the pre-fix code, so I did not confirm that they fail there. The fix is `i % key.len()`. The multi-byte-key tests pass only with a correct index, but this is reasoning, not an observed failure. Two code-level observations, neither fixed here:

- The fix summary describes the manual `RCRYPT_KEY=""` check as unrun. `test_run_empty_env_key_returns_error` now covers that path at function level.
- `security-fix-summary.md` expected exit code 1 for the new errors, while `main.rs` exits with 2. The tests assert on `cli::run` results and do not cover exit codes.

## Overall Status

PASS

## References

- Diff: `context/bugs/001-rcrypt/changes.diff`
- Fix summaries: `context/bugs/001-rcrypt/fix-summary.md`, `context/bugs/001-rcrypt/security-fix-summary.md`
- Covered code: `src/cipher.rs:15`, `src/cli.rs:8-19`, `src/cli.rs:22`, `src/cli.rs:32-37`
- Tests: `tests/generated_cipher.rs`, `tests/generated_cli.rs`
