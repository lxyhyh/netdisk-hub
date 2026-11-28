//! 最小 Base64 编码器。
//!
//! 坚果云登录接口要求 userName 与 password 都先做 Base64（证据：
//! docs/evidence/index-坚果云.md §4.1，客户端只做 Base64，没有 MD5/SHA 哈希）。
//! 这里手写实现，避免为了一行编码引入第三方依赖（AGENTS.md 第 3 条）。

/// 标准字母表（RFC 4648，含 padding）。
const ALPHABET: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

/// 编码为 Base64 文本（标准字母表，带 "=" 填充）。
pub fn encode(input: &[u8]) -> String {
    let mut out = String::with_capacity(input.len().div_ceil(3) * 4);
    for chunk in input.chunks(3) {
        let b0 = chunk[0] as u32;
        let b1 = chunk.get(1).copied().unwrap_or(0) as u32;
        let b2 = chunk.get(2).copied().unwrap_or(0) as u32;
        let triple = (b0 << 16) | (b1 << 8) | b2;
        out.push(ALPHABET[(triple >> 18) as usize & 0x3F] as char);
        out.push(ALPHABET[(triple >> 12) as usize & 0x3F] as char);
        if chunk.len() > 1 {
            out.push(ALPHABET[(triple >> 6) as usize & 0x3F] as char);
        } else {
            out.push('=');
        }
        if chunk.len() > 2 {
            out.push(ALPHABET[triple as usize & 0x3F] as char);
        } else {
            out.push('=');
        }
    }
    out
}

/// 编码 UTF-8 字符串。
pub fn encode_str(text: &str) -> String {
    encode(text.as_bytes())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn matches_rfc4648_vectors() {
        // RFC 4648 §10 的官方测试向量。
        assert_eq!(encode(b""), "");
        assert_eq!(encode(b"f"), "Zg==");
        assert_eq!(encode(b"fo"), "Zm8=");
        assert_eq!(encode(b"foo"), "Zm9v");
        assert_eq!(encode(b"foob"), "Zm9vYg==");
        assert_eq!(encode(b"fooba"), "Zm9vYmE=");
        assert_eq!(encode(b"foobar"), "Zm9vYmFy");
    }

    #[test]
    fn encodes_utf8_payloads() {
        // 中文账号按 UTF-8 编码后再 Base64。
        assert_eq!(encode_str("中文"), "5Lit5paH");
        // 空串编码为空串：客户端不会发空密码，但编码器本身不该 panic。
        assert_eq!(encode_str(""), "");
    }

    #[test]
    fn output_length_is_always_a_multiple_of_four() {
        for width in 0..16usize {
            let payload = vec![0x41u8; width];
            assert_eq!(
                encode(&payload).len() % 4,
                0,
                "宽度 {width} 的编码长度应是 4 的倍数"
            );
        }
    }
}
