//! Keyed integrity tag: 64-bit FNV-1a over `key || data`.

const FNV_OFFSET: u64 = 0xcbf2_9ce4_8422_2325;
const FNV_PRIME: u64 = 0x0000_0100_0000_01b3;

/// Length of a tag in bytes.
pub const TAG_LEN: usize = 8;

/// Computes the tag of `data` under `key`.
pub fn tag(key: &[u8], data: &[u8]) -> [u8; TAG_LEN] {
    let mut hash = FNV_OFFSET;
    for byte in key.iter().chain(data) {
        hash ^= u64::from(*byte);
        hash = hash.wrapping_mul(FNV_PRIME);
    }
    hash.to_be_bytes()
}

/// Returns true when `expected` is the tag of `data` under `key`.
pub fn verify(key: &[u8], data: &[u8], expected: &[u8]) -> bool {
    tag(key, data).as_slice() == expected
}
