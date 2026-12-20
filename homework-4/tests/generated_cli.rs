//! Tests for the `cli::run` key handling: empty-key guard and required key.

use rcrypt::cli;

fn args(list: &[&str]) -> Vec<String> {
    list.iter().map(|s| s.to_string()).collect()
}

#[test]
fn test_run_empty_flag_key_encrypt_returns_error() {
    let err = cli::run(&args(&["encrypt", "--key", "", "hi"]), None).unwrap_err();
    assert_eq!(err, "key must not be empty");
}

#[test]
fn test_run_empty_flag_key_decrypt_returns_error() {
    let err = cli::run(&args(&["decrypt", "--key", "", "00:cbf29ce484222325"]), None).unwrap_err();
    assert_eq!(err, "key must not be empty");
}

#[test]
fn test_run_empty_env_key_returns_error() {
    let err = cli::run(&args(&["encrypt", "hi"]), Some(String::new())).unwrap_err();
    assert_eq!(err, "key must not be empty");
}

#[test]
fn test_run_empty_flag_key_overrides_valid_env_key_and_errors() {
    let err = cli::run(&args(&["encrypt", "--key", "", "hi"]), Some("secret".into())).unwrap_err();
    assert_eq!(err, "key must not be empty");
}

#[test]
fn test_run_no_key_encrypt_returns_no_key_error() {
    let err = cli::run(&args(&["encrypt", "hi"]), None).unwrap_err();
    assert_eq!(err, "no key: pass --key KEY or set RCRYPT_KEY");
}

#[test]
fn test_run_no_key_decrypt_returns_no_key_error() {
    let err = cli::run(&args(&["decrypt", "00:00"]), None).unwrap_err();
    assert_eq!(err, "no key: pass --key KEY or set RCRYPT_KEY");
}

#[test]
fn test_run_env_key_matches_flag_key_output() {
    let from_flag = cli::run(&args(&["encrypt", "--key", "secret", "hello world"]), None).unwrap();
    let from_env = cli::run(&args(&["encrypt", "hello world"]), Some("secret".into())).unwrap();
    assert_eq!(from_flag, from_env);
}

#[test]
fn test_run_flag_key_takes_precedence_over_env_key() {
    let with_flag = cli::run(&args(&["encrypt", "--key", "a", "hi"]), Some("b".into())).unwrap();
    let flag_only = cli::run(&args(&["encrypt", "--key", "a", "hi"]), None).unwrap();
    assert_eq!(with_flag, flag_only);
}

#[test]
fn test_run_encrypt_known_vector_with_secret_key() {
    let out = cli::run(&args(&["encrypt", "--key", "secret", "hello world"]), None).unwrap();
    assert_eq!(out, "dbcacfded494ead4d5dec9:a7f2ff2de0e0985f");
}

#[test]
fn test_run_round_trip_multi_byte_key_returns_original_text() {
    let token = cli::run(&args(&["encrypt", "--key", "secret", "hello world"]), None).unwrap();
    let text = cli::run(&args(&["decrypt", "--key", "secret", &token]), None).unwrap();
    assert_eq!(text, "hello world");
}

#[test]
fn test_run_decrypt_wrong_key_returns_tag_mismatch() {
    let token = cli::run(&args(&["encrypt", "--key", "secret", "hi"]), None).unwrap();
    let err = cli::run(&args(&["decrypt", "--key", "other", &token]), None).unwrap_err();
    assert!(err.starts_with("tag mismatch"));
}

#[test]
fn test_run_help_without_key_succeeds_and_mentions_key_required() {
    let out = cli::run(&args(&["help"]), None).unwrap();
    assert!(out.contains("A key is required."));
}
