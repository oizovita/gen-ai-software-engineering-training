//! Lowercase hex encoding.

/// Encodes bytes as lowercase hex.
pub fn encode(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

/// Decodes a hex string. Fails on odd length or a non-hex character.
pub fn decode(text: &str) -> Result<Vec<u8>, String> {
    if text.len() % 2 != 0 {
        return Err(format!("hex input has odd length {}", text.len()));
    }
    text.as_bytes()
        .chunks(2)
        .map(|pair| {
            let digits = std::str::from_utf8(pair).map_err(|_| "hex input is not ASCII".to_string())?;
            u8::from_str_radix(digits, 16).map_err(|_| format!("invalid hex digits {digits:?}"))
        })
        .collect()
}
