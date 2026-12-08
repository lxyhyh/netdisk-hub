//! 坚果云的安装标识（machine_name）生成。
//!
//! 证据链（全部为静态读码，见 docs/evidence/index-坚果云.md）：
//! - 生成点唯一：`utils/ja.java:39-49` 在**登录成功回写**时执行
//!   `if (y.m2912H(machineName)) machineName = y.D(UUID.randomUUID());`
//! - 算法：`utils/y.java:97-99` 取 UUID 的 most/least 两个 long，
//!   `:102-110` 用 ByteBuffer 按**大端**写成 16 字节；
//!   `:112-114` 再走 `common/za.java` 的标准 Base64（带 `=` 填充）。
//! - 产物形态：24 个字符、以 `==` 结尾（16 字节 Base64 的固定长度）。
//! - 生命周期：存 SQLite（`dao/x.java:14` 键名 machine_name），
//!   同一安装内所有账号共用一份，重启后复用，不随账号切换重新生成。
//!
//! 所以这里只提供「UUID 字符串 → machine_name」这一段纯函数：
//! 随机源与持久化在 Android 侧（`java.util.UUID` 与 SharedPreferences 都是系统能力，
//! 不引入第三方依赖），协议格式收在 Rust，避免各端各写一套。

use crate::base64;
use crate::error::NetdiskError;

/// UUID 的规范文本长度：8-4-4-4-12，含 4 个连字符，共 36 字符。
const UUID_TEXT_LEN: usize = 36;

/// UUID 的十六进制位总数：32 个（4 个连字符不算）。
const NIBBLE_COUNT: usize = 32;

/// 把 UUID 文本按官方客户端的算法转成 machine_name。
///
/// 接受 `xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx` 形式（大小写不限）。
/// 其它形态一律报 `InvalidArgument`：宁可失败，也不悄悄换一种编码。
pub fn machine_name_from_uuid(uuid: &str) -> Result<String, NetdiskError> {
    let bytes = uuid_bytes(uuid)?;
    Ok(base64::encode(&bytes))
}

/// 是否是一个「看起来还没生成过」的 machine_name。
///
/// 官方用 `y.m2912H(...)` 判空（`utils/y.java` 的字符串判空助手），
/// 语义就是「null 或空串」。这里保持一致，不做 trim 之外的额外猜测。
pub fn is_missing(machine_name: &str) -> bool {
    machine_name.trim().is_empty()
}

/// 把 UUID 文本解成 16 字节（大端，与 `utils/y.java:102-110` 的 ByteBuffer 一致）。
fn uuid_bytes(uuid: &str) -> Result<[u8; 16], NetdiskError> {
    let trimmed = uuid.trim();
    if trimmed.len() != UUID_TEXT_LEN {
        return Err(invalid(trimmed));
    }
    let mut bytes = [0u8; 16];
    let filled = fill_nibbles(trimmed, &mut bytes)?;
    if filled != NIBBLE_COUNT {
        return Err(invalid(trimmed));
    }
    Ok(bytes)
}

/// 逐字符写入十六进制位，返回写入了多少位。
fn fill_nibbles(text: &str, bytes: &mut [u8; 16]) -> Result<usize, NetdiskError> {
    let mut filled = 0usize;
    for (position, character) in text.chars().enumerate() {
        filled = absorb(position, character, bytes, filled, text)?;
    }
    Ok(filled)
}

/// 处理一个字符：连字符位置只允许连字符，其它位置必须是十六进制位。
fn absorb(
    position: usize,
    character: char,
    bytes: &mut [u8; 16],
    filled: usize,
    source: &str,
) -> Result<usize, NetdiskError> {
    if is_dash_position(position) {
        require_dash(character, source)?;
        return Ok(filled);
    }
    let value = character.to_digit(16).ok_or_else(|| invalid(source))?;
    put_nibble(bytes, filled, value as u8);
    Ok(filled + 1)
}

/// 连字符只出现在固定位置：8 / 13 / 18 / 23。
fn is_dash_position(position: usize) -> bool {
    matches!(position, 8 | 13 | 18 | 23)
}

fn require_dash(character: char, trimmed: &str) -> Result<(), NetdiskError> {
    if character == '-' {
        return Ok(());
    }
    Err(invalid(trimmed))
}

/// 把第 index 个十六进制位写进字节数组：偶数位在高 4 bit，奇数位在低 4 bit。
fn put_nibble(bytes: &mut [u8; 16], index: usize, value: u8) {
    let slot = index / 2;
    if index.is_multiple_of(2) {
        bytes[slot] = value << 4;
    } else {
        bytes[slot] |= value;
    }
}

/// 统一的参数错误；**不回显**传入的原文，避免把设备标识写进日志。
fn invalid(source: &str) -> NetdiskError {
    if source.is_empty() {
        return NetdiskError::InvalidArgument {
            detail: "生成安装标识需要 UUID 文本，收到空串".to_string(),
        };
    }
    NetdiskError::InvalidArgument {
        detail: format!(
            "UUID 文本格式不正确（长度 {}），无法生成安装标识",
            source.chars().count()
        ),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 官方 demo 值：把 UUID f81d4fae-7dec-11d0-a765-00a0c91e6bf6 的 16 字节大端拼出来。
    const UUID_TEXT: &str = "f81d4fae-7dec-11d0-a765-00a0c91e6bf6";

    #[test]
    fn uuid_is_encoded_as_standard_base64_of_sixteen_bytes() {
        let machine = machine_name_from_uuid(UUID_TEXT).expect("合法 UUID");
        // 16 字节的标准 Base64 固定 24 字符、以 == 结尾。
        assert_eq!(machine.len(), 24, "{machine}");
        assert!(machine.ends_with("=="), "{machine}");
    }

    #[test]
    fn encoding_is_big_endian_and_matches_the_documented_byte_order() {
        // 手算：f8 1d 4f ae 7d ec 11 d0 a7 65 00 a0 c9 1e 6b f6
        let expected = base64::encode(&[
            0xf8, 0x1d, 0x4f, 0xae, 0x7d, 0xec, 0x11, 0xd0, 0xa7, 0x65, 0x00, 0xa0, 0xc9, 0x1e,
            0x6b, 0xf6,
        ]);
        assert_eq!(machine_name_from_uuid(UUID_TEXT).unwrap(), expected);
    }

    #[test]
    fn uppercase_and_surrounding_whitespace_are_accepted() {
        let lower = machine_name_from_uuid(UUID_TEXT).unwrap();
        let upper = machine_name_from_uuid(&format!("  {}  ", UUID_TEXT.to_uppercase())).unwrap();
        assert_eq!(lower, upper);
    }

    #[test]
    fn malformed_uuids_are_rejected_without_echoing_the_input() {
        for bad in [
            "",
            "not-a-uuid",
            "f81d4fae-7dec-11d0-a765-00a0c91e6bf",
            "f81d4fae7dec11d0a76500a0c91e6bf6",
            "g81d4fae-7dec-11d0-a765-00a0c91e6bf6",
            "f81d4fae-7dec-11d0-a765_00a0c91e6bf6",
        ] {
            let error = machine_name_from_uuid(bad).expect_err("必须拒绝");
            assert!(
                matches!(error, NetdiskError::InvalidArgument { .. }),
                "{bad}"
            );
            let text = error.to_string();
            if !bad.is_empty() {
                assert!(!text.contains(bad), "错误文案不得回显原文：{text}");
            }
        }
    }

    #[test]
    fn missing_means_empty_after_trim() {
        assert!(is_missing(""));
        assert!(is_missing("   "));
        assert!(!is_missing("bWFjaGluZS0x"));
    }
}
