//! rcrypt: a small command-line tool for simple text encryption.
//!
//! The cipher is a repeating-key byte cipher and the tag is a keyed FNV-1a hash.
//! Both are teaching-grade: the tool shows the shape of encrypt-then-MAC, not real cryptography.

pub mod cipher;
pub mod cli;
pub mod hex;
pub mod mac;
