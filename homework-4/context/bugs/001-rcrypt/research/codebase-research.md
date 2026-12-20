# Codebase Research: 001-rcrypt

## Summary

- **Symptom 1 (decrypt returns garbled text):** `cipher::decrypt` indexes the key with `(i + 1) % key.len()` (`src/cipher.rs:15`), while `cipher::encrypt` uses `i % key.len()` (`src/cipher.rs:7`). Each byte is decrypted with the next key byte instead of the one used to encrypt it. With a one-byte key both indexes are always 0, so the bug is hidden.
- **Symptom 2 (panic on empty key):** nothing checks that the key is non-empty. `cli::run` passes an empty `--key` or `RCRYPT_KEY` value straight to the cipher (`src/cli.rs:32`). There, `i % key.len()` divides by zero (`src/cipher.rs:7`, and the same expression at `src/cipher.rs:15` in decrypt).

## Symptom 1: decrypt does not return the original text

### Reproduction

```
$ cargo run -q -- encrypt --key secret "hello world"
dbcacfded494ead4d5dec9:a7f2ff2de0e0985f
$ cargo run -q -- decrypt --key secret dbcacfded494ead4d5dec9:a7f2ff2de0e0985f | od -c
0000000    v   g   ]   y   `   !   �  **  **   q   c   y   U  \n
```

Exit code 0. The tag check passes and the output is garbled, as reported.

With a one-letter key the round trip works:

```
$ cargo run -q -- encrypt --key k "hello world"
d3d0d7d7da8be2daddd7cf:9e59cbc4d6bee88d
$ cargo run -q -- decrypt --key k d3d0d7d7da8be2daddd7cf:9e59cbc4d6bee88d
hello world
```

### Code path

1. `src/main.rs:4-6` collects the arguments, reads `RCRYPT_KEY` and calls `rcrypt::cli::run(&args, env_key)`.
2. `src/cli.rs:31-32` parses `--key` and resolves the key.
3. `src/cli.rs:36` sends `"decrypt"` to `decrypt_command(key.as_bytes(), &input)`.
4. `src/cli.rs:67-71` splits the token on `:` and hex-decodes both halves with `hex::decode` (`src/hex.rs:9`).
5. `src/cli.rs:72` checks the tag with `mac::verify(key, &ciphertext, &tag)` (`src/mac.rs:20-22`). The tag is computed over the ciphertext (`src/cli.rs:62`), not the plaintext, so it passes no matter what the cipher does.
6. `src/cli.rs:75` calls `cipher::decrypt(&ciphertext, key)`. **Faulty line: `src/cipher.rs:15`.**
7. `src/cli.rs:76` converts the result with `String::from_utf8_lossy`. This is where the `�` characters come from.

For reference, the encrypt path is `src/cli.rs:35` → `encrypt_command` (`src/cli.rs:60`) → `cipher::encrypt` (`src/cli.rs:61`, `src/cipher.rs:4-9`).

### Root cause

`src/cipher.rs:15`:

```rust
        .map(|(i, byte)| byte.wrapping_sub(key[(i + 1) % key.len()]))
```

Encryption, at `src/cipher.rs:7`:

```rust
        .map(|(i, byte)| byte.wrapping_add(key[i % key.len()]))
```

Byte `i` is encrypted with `key[i % n]` but decrypted with `key[(i + 1) % n]`, an off-by-one in the key index. Subtraction only undoes addition when both use the same key byte, so every byte comes out shifted by `key[i % n] - key[(i+1) % n]`.

Example with key `secret`, byte 0: encrypt gives `'h'` (0x68) + `'s'` (0x73) = 0xdb, which matches the first byte of the ciphertext. Decrypt gives 0xdb − `'e'` (0x65) = 0x76 = `'v'`, which matches the first byte of the garbled output.

When `n == 1`, both `i % 1` and `(i + 1) % 1` are 0. That explains the report that it "seems to work with a one-letter key", and it explains why the baseline test `cipher_decrypt_with_single_byte_key_restores_text` (`tests/baseline.rs:31-34`) passes.

### Fix location

Change `cipher::decrypt` in `src/cipher.rs` (line 15) so that byte `i` uses the same key index as `cipher::encrypt` (`src/cipher.rs:7`). Then `decrypt(encrypt(x, k), k) == x` holds for keys of any length. No change is needed in `cli.rs`, `mac.rs` or the token format.

## Symptom 2: crash on an empty key

### Reproduction

```
$ cargo run -q -- encrypt --key "" hi
thread 'main' (589819) panicked at src/cipher.rs:7:48:
attempt to calculate the remainder with a divisor of zero
note: run with `RUST_BACKTRACE=1` environment variable to display a backtrace
```

Exit code 101, which is a panic. It is not the error exit code 2 from `src/main.rs:13`.

`RCRYPT_KEY=""` variant: I could not run this one because the sandbox denied the command. From the code, it takes the same path. `std::env::var("RCRYPT_KEY").ok()` (`src/main.rs:5`) returns `Some("")` for a variable that is set but empty, and `flag_key.or(env_key)` (`src/cli.rs:32`) then picks `""` when `--key` is not given.

Related observation: when both the text and the key are empty, the command does not panic. It prints a token, because the closure never runs and so the modulo never runs:

```
$ cargo run -q -- encrypt --key "" ""
:cbf29ce484222325
```

The empty key is therefore accepted silently in this case. A check placed only in the cipher, which only runs per byte, would miss it.

### Code path

1. `src/main.rs:4-5` reads the arguments and `RCRYPT_KEY`.
2. `src/cli.rs:31` calls `parse_options` (`src/cli.rs:42-58`). At `src/cli.rs:47-49` it accepts `--key ""` as `Some("")`, because only a missing value is rejected (`src/cli.rs:48`).
3. `src/cli.rs:32` resolves the key with no validation:
   ```rust
       let key = flag_key.or(env_key).unwrap_or_else(|| DEFAULT_KEY.to_string());
   ```
   `Some("")` is kept, and `DEFAULT_KEY` is used only when both sources are `None`.
4. `src/cli.rs:35` → `encrypt_command` (`src/cli.rs:60`) → `cipher::encrypt(text.as_bytes(), key)` (`src/cli.rs:61`).
5. **Panic at `src/cipher.rs:7`** (column 48 is the `%`).

Decrypt path with an empty key: `src/cli.rs:36` → `decrypt_command` → `mac::verify` (`src/cli.rs:72`). `mac::tag` works with an empty key (`src/mac.rs:12` just chains an empty iterator). If the tag matches and the ciphertext is non-empty, `cipher::decrypt` (`src/cli.rs:75`) reaches the same division by zero at `src/cipher.rs:15`. If the tag does not match, the user gets the error "tag mismatch: wrong key or tampered input" (`src/cli.rs:73`), which is misleading for an empty key.

### Root cause

`src/cipher.rs:7` (encrypt) and `src/cipher.rs:15` (decrypt):

```rust
        .map(|(i, byte)| byte.wrapping_add(key[i % key.len()]))
```

```rust
        .map(|(i, byte)| byte.wrapping_sub(key[(i + 1) % key.len()]))
```

`key.len()` is 0, and integer `%` by zero panics in Rust. The underlying cause is that the CLI never validates the key. `src/cli.rs:32` passes an empty key on, and `run` only returns `Err` for usage and parse errors (`src/cli.rs:25`, `src/cli.rs:31`, `src/cli.rs:37`).

### Fix location

- **Primary:** `cli::run` in `src/cli.rs`, right after the key is resolved (line 32) and before the `match command` at line 34. Return `Err(...)` with a clear message when the key is empty. `src/main.rs:11-14` already turns any `Err` into `error: <msg>` on stderr and exit code 2. This one check covers `--key ""`, `RCRYPT_KEY=""`, encrypt, decrypt (before the misleading tag check), and the empty-text case. The CLI interface and output format stay the same.
- **Optional defence in depth:** `cipher::encrypt` and `cipher::decrypt` are public library functions (`src/lib.rs:6`) and still panic on an empty key when called directly. Changing their signatures to return `Result` would affect `src/cli.rs:61`, `src/cli.rs:75` and the tests at `tests/baseline.rs:27`, `tests/baseline.rs:32-33`. Whether to do this is a planning decision.

## Related code and tests

- `src/cli.rs:61`: the only caller of `cipher::encrypt` in the app.
- `src/cli.rs:75`: the only caller of `cipher::decrypt` in the app.
- `src/cli.rs:32`: key resolution, where empty-key validation belongs.
- `src/cli.rs:12`: `DEFAULT_KEY`, used only when neither `--key` nor `RCRYPT_KEY` is set. It does not cover empty values.
- `src/main.rs:11-14`: maps `Err` to stderr and `ExitCode::from(2)`. This is the existing non-panicking error path.
- `src/mac.rs:10-17`, `src/mac.rs:20-22`: tag computed over the ciphertext. It is not affected by the Symptom 1 fix, and with the CLI check it is never reached with an empty key.
- `tests/baseline.rs:26-28`, `cipher_encrypt_adds_key_bytes`: pins the encrypt indexing (`i % n`). It must keep passing, so the fix belongs in decrypt, not encrypt.
- `tests/baseline.rs:31-34`, `cipher_decrypt_with_single_byte_key_restores_text`: only covers a one-byte key, which is why Symptom 1 was not caught. There is no multi-byte round-trip test.
- `tests/baseline.rs:52-58`, `cli_decrypt_rejects_tampered_tag`: exercises the `cli::run` decrypt path. It must keep passing after a key check is added to `run`.
- No test covers an empty key, via the flag or via `env_key`. `cli::run` takes `env_key` as a parameter (`src/cli.rs:22`), so the `RCRYPT_KEY=""` case can be tested without touching the process environment.
- Current state: `cargo test` passes (9 passed in `tests/baseline.rs`, 0 failed).

## References

- `src/main.rs:4`, `src/main.rs:5`, `src/main.rs:6`, `src/main.rs:11-14`, `src/main.rs:13`
- `src/lib.rs:6`
- `src/cli.rs:12`, `src/cli.rs:22`, `src/cli.rs:25`, `src/cli.rs:31`, `src/cli.rs:32`, `src/cli.rs:34`, `src/cli.rs:35`, `src/cli.rs:36`, `src/cli.rs:37`, `src/cli.rs:42-58`, `src/cli.rs:47-49`, `src/cli.rs:48`, `src/cli.rs:60`, `src/cli.rs:61`, `src/cli.rs:62`, `src/cli.rs:67-71`, `src/cli.rs:72`, `src/cli.rs:73`, `src/cli.rs:75`, `src/cli.rs:76`
- `src/cipher.rs:4-9`, `src/cipher.rs:7`, `src/cipher.rs:15`
- `src/hex.rs:9`
- `src/mac.rs:10-17`, `src/mac.rs:12`, `src/mac.rs:20-22`
- `tests/baseline.rs:26-28`, `tests/baseline.rs:27`, `tests/baseline.rs:31-34`, `tests/baseline.rs:32-33`, `tests/baseline.rs:52-58`
