//! Baseline tests that ship with the app, before the pipeline runs.

use rcrypt::{cipher, cli, hex, mac};

fn args(list: &[&str]) -> Vec<String> {
    list.iter().map(|s| s.to_string()).collect()
}

#[test]
fn hex_encode_then_decode_returns_input() {
    let bytes = [0u8, 15, 16, 255];
    assert_eq!(hex::decode(&hex::encode(&bytes)).unwrap(), bytes);
}

#[test]
fn hex_decode_odd_length_is_error() {
    assert!(hex::decode("abc").is_err());
}

#[test]
fn hex_decode_non_hex_character_is_error() {
    assert!(hex::decode("zz").is_err());
}

#[test]
fn cipher_encrypt_adds_key_bytes() {
    assert_eq!(cipher::encrypt(b"abc", &[1, 2]), b"bdd");
}

#[test]
fn cipher_decrypt_with_single_byte_key_restores_text() {
    let ciphertext = cipher::encrypt(b"hello", b"k");
    assert_eq!(cipher::decrypt(&ciphertext, b"k"), b"hello");
}

#[test]
fn mac_tag_differs_for_different_keys() {
    assert_ne!(mac::tag(b"one", b"data"), mac::tag(b"two", b"data"));
}

#[test]
fn mac_verify_accepts_own_tag() {
    let tag = mac::tag(b"key", b"data");
    assert!(mac::verify(b"key", b"data", &tag));
}

#[test]
fn cli_help_prints_usage() {
    assert!(cli::run(&args(&["help"]), None).unwrap().starts_with("usage:"));
}

#[test]
fn cli_decrypt_rejects_tampered_tag() {
    let token = cli::run(&args(&["encrypt", "--key", "k", "hi"]), None).unwrap();
    let last = if token.ends_with('0') { '1' } else { '0' };
    let tampered = format!("{}{last}", &token[..token.len() - 1]);
    assert!(cli::run(&args(&["decrypt", "--key", "k", &tampered]), None).is_err());
}
