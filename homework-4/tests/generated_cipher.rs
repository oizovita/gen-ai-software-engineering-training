//! Tests for the `cipher::decrypt` key-index fix.

use rcrypt::cipher;

#[test]
fn test_decrypt_multi_byte_key_restores_text() {
    let ciphertext = cipher::encrypt(b"hello world", b"secret");
    assert_eq!(cipher::decrypt(&ciphertext, b"secret"), b"hello world");
}

#[test]
fn test_decrypt_known_ciphertext_returns_plaintext() {
    let ciphertext = [0xdb, 0xca, 0xcf, 0xde, 0xd4, 0x94, 0xea, 0xd4, 0xd5, 0xde, 0xc9];
    assert_eq!(cipher::decrypt(&ciphertext, b"secret"), b"hello world");
}

#[test]
fn test_decrypt_data_longer_than_key_wraps_key_from_start() {
    // key [1, 2]: index 2 must use key[0], not key[1]
    assert_eq!(cipher::decrypt(&[10, 10, 10], &[1, 2]), vec![9, 8, 9]);
}

#[test]
fn test_decrypt_wraps_below_zero_modulo_256() {
    assert_eq!(cipher::decrypt(&[0], &[1]), vec![255]);
}

#[test]
fn test_decrypt_empty_data_returns_empty() {
    assert!(cipher::decrypt(&[], b"k").is_empty());
}

#[test]
fn test_decrypt_first_byte_uses_first_key_byte() {
    assert_eq!(cipher::decrypt(&[5], &[2, 100]), vec![3]);
}
