//! Command-line parsing and the encrypt/decrypt commands.
//!
//! Usage:
//!   rcrypt encrypt [--key KEY] <TEXT>      prints <ciphertext-hex>:<tag-hex>
//!   rcrypt decrypt [--key KEY] <HEX:TAG>   checks the tag, prints the text
//!   rcrypt help
//!
//! A key is required. It comes from `--key`, then from the `RCRYPT_KEY` environment variable.
//! Prefer `RCRYPT_KEY`: a `--key` value is visible in the process list and shell history.

use crate::{cipher, hex, mac};

pub const USAGE: &str = "usage:
  rcrypt encrypt [--key KEY] <TEXT>
  rcrypt decrypt [--key KEY] <HEX:TAG>
  rcrypt help

A key is required. It is read from --key, then from the RCRYPT_KEY environment variable.
Prefer RCRYPT_KEY: a --key value is visible to other local users.";

/// Runs one command. `env_key` is the value of `RCRYPT_KEY`, if set.
pub fn run(args: &[String], env_key: Option<String>) -> Result<String, String> {
    let (command, rest) = match args.split_first() {
        Some((command, rest)) => (command.as_str(), rest),
        None => return Err(USAGE.to_string()),
    };
    if command == "help" || command == "--help" {
        return Ok(USAGE.to_string());
    }

    let (flag_key, input) = parse_options(rest)?;
    let key = flag_key
        .or(env_key)
        .ok_or("no key: pass --key KEY or set RCRYPT_KEY")?;
    if key.is_empty() {
        return Err("key must not be empty".to_string());
    }

    match command {
        "encrypt" => Ok(encrypt_command(key.as_bytes(), &input)),
        "decrypt" => decrypt_command(key.as_bytes(), &input),
        other => Err(format!("unknown command {other:?}\n\n{USAGE}")),
    }
}

/// Splits `[--key KEY] <INPUT>` into the optional key and the single positional input.
fn parse_options(args: &[String]) -> Result<(Option<String>, String), String> {
    let mut key = None;
    let mut input = None;
    let mut iter = args.iter();
    while let Some(arg) = iter.next() {
        if arg == "--key" {
            let value = iter.next().ok_or("--key needs a value")?;
            key = Some(value.clone());
        } else if input.is_none() {
            input = Some(arg.clone());
        } else {
            return Err(format!("unexpected argument {arg:?}"));
        }
    }
    let input = input.ok_or_else(|| format!("missing input\n\n{USAGE}"))?;
    Ok((key, input))
}

fn encrypt_command(key: &[u8], text: &str) -> String {
    let ciphertext = cipher::encrypt(text.as_bytes(), key);
    let tag = mac::tag(key, &ciphertext);
    format!("{}:{}", hex::encode(&ciphertext), hex::encode(&tag))
}

fn decrypt_command(key: &[u8], token: &str) -> Result<String, String> {
    let (body, tag) = token
        .split_once(':')
        .ok_or("input must look like <ciphertext-hex>:<tag-hex>")?;
    let ciphertext = hex::decode(body)?;
    let tag = hex::decode(tag)?;
    if !mac::verify(key, &ciphertext, &tag) {
        return Err("tag mismatch: wrong key or tampered input".to_string());
    }
    let plaintext = cipher::decrypt(&ciphertext, key);
    Ok(String::from_utf8_lossy(&plaintext).into_owned())
}
