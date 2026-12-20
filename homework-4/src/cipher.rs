//! Repeating-key byte cipher (a Vigenère cipher over bytes).

/// Encrypts `data` by adding the repeating `key` to each byte, modulo 256.
pub fn encrypt(data: &[u8], key: &[u8]) -> Vec<u8> {
    data.iter()
        .enumerate()
        .map(|(i, byte)| byte.wrapping_add(key[i % key.len()]))
        .collect()
}

/// Reverses [`encrypt`] by subtracting the same repeating `key`.
pub fn decrypt(data: &[u8], key: &[u8]) -> Vec<u8> {
    data.iter()
        .enumerate()
        .map(|(i, byte)| byte.wrapping_sub(key[(i + 1) % key.len()]))
        .collect()
}
