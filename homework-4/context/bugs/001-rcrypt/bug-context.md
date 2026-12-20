# Bug Context: 001-rcrypt

## Application

`rcrypt` is a command-line tool for simple text encryption, written in Rust with the standard library only. Source is in `src/`, tests are in `tests/`.

- Run: `cargo run -- encrypt --key <KEY> "<TEXT>"` and `cargo run -- decrypt --key <KEY> "<HEX:TAG>"`
- Test: `cargo test`

## Reported symptoms

### Symptom 1: decrypt does not return the original text

A user encrypts a message and then decrypts the output with the same key. The tag check passes, but the text that comes back is garbled.

```
$ cargo run -q -- encrypt --key secret "hello world"
dbcacfded494ead4d5dec9:a7f2ff2de0e0985f
$ cargo run -q -- decrypt --key secret "dbcacfded494ead4d5dec9:a7f2ff2de0e0985f"
vg]y`!�qcyU
```

Expected: `hello world`. A user reports that it "seems to work with a one-letter key".

### Symptom 2: crash on an empty key

```
$ cargo run -q -- encrypt --key "" hi
thread 'main' panicked at src/cipher.rs:7:48:
attempt to calculate the remainder with a divisor of zero
```

Expected: a clear error message and a non-zero exit code, with no panic. The same is expected when `RCRYPT_KEY` is set to an empty string.

## Constraints

- Keep the standard library only. Do not add crates.
- Keep the CLI interface and the `<ciphertext-hex>:<tag-hex>` output format.
- The cipher and the tag are teaching-grade on purpose. Replacing the algorithms is out of scope.
- `cargo test` must pass after the fix.
