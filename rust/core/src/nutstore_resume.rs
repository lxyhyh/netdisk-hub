//! 会话凭据的可持久化字节形态（任务 B / ADR-007）。
//!
//! 边界：
//! - 这里只做「结构 → 字节」的编解码，**不做加密**。加密与完整性由 Android
//!   Keystore + AES-GCM 负责（`KeystoreSessionStore`）。因此本模块的 CRC 只是
//!   用来尽早拒绝明显损坏的数据，**不能**当作安全边界：真正的防篡改靠 GCM 的
//!   认证标签。
//! - 解出来的字节交给 Provider 重新建立会话（`ProviderBackend::restore_session`），
//!   Kotlin 侧永远只看到不透明 ByteArray，看不到 token。
//! - 字段一多就显式给长度，不靠分隔符：凭据里可能有任意字节，分隔符迟早冲突。
//!
//! 布局（大端）：
//! ```text
//! magic  8B  "NDHRES01"
//! version 1B 1
//! count   1B 字段个数
//! 每字段：len u32 + bytes
//! crc32   4B  前面全部字节的 CRC-32（IEEE）
//! ```

use crate::error::NetdiskError;

/// 格式标识。库升级改了布局就必须换新的 magic，旧数据会被当作「不可恢复」。
const MAGIC: &[u8; 8] = b"NDHRES01";
/// 当前布局版本。
const VERSION: u8 = 1;
/// 凭据字段固定四个：token / user_name / uid / machine_name。
const FIELD_COUNT: u8 = 4;
/// 单条会话凭据的硬上限。正常的 token 只有几十字节，8 KiB 已经非常宽松。
pub const MAX_BLOB_BYTES: usize = 8 * 1024;
/// 头部长度：magic + version + count。
const HEADER_LEN: usize = MAGIC.len() + 2;
/// 尾部长度：crc32。
const CRC_LEN: usize = 4;

/// 可以落盘的会话凭据。字段与 [`crate::nutstore_auth::NutstoreCredentials`] 一一对应。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SessionSecret {
    pub token: String,
    pub user_name: String,
    pub uid: String,
    pub machine_name: String,
}

/// 把会话凭据编码成字节。
///
/// 调用方负责加密与落盘；这里产出的字节**含明文 token**。
pub fn encode(secret: &SessionSecret) -> Vec<u8> {
    let fields = [
        secret.token.as_bytes(),
        secret.user_name.as_bytes(),
        secret.uid.as_bytes(),
        secret.machine_name.as_bytes(),
    ];
    let mut out = Vec::with_capacity(HEADER_LEN + fields.len() * 4 + CRC_LEN);
    out.extend_from_slice(MAGIC);
    out.push(VERSION);
    out.push(FIELD_COUNT);
    for field in fields {
        out.extend_from_slice(&(field.len() as u32).to_be_bytes());
        out.extend_from_slice(field);
    }
    let crc = crc32(&out);
    out.extend_from_slice(&crc.to_be_bytes());
    out
}

/// 解码。任何一处不符合预期都返回「不可恢复」，且**不回显输入内容**。
pub fn decode(bytes: &[u8]) -> Result<SessionSecret, NetdiskError> {
    if bytes.len() > MAX_BLOB_BYTES {
        return Err(corrupted());
    }
    let payload = verified(bytes)?;
    let [token, user_name, uid, machine_name] = read_fields(payload)?;
    Ok(SessionSecret {
        token,
        user_name,
        uid,
        machine_name,
    })
}

/// 先验 crc 再验头部：两步都通过才认为结构可信。
fn verified(bytes: &[u8]) -> Result<&[u8], NetdiskError> {
    let (payload, crc) = split_crc(bytes)?;
    if crc32(payload) != crc {
        return Err(corrupted());
    }
    check_header(payload)?;
    Ok(payload)
}

/// 按固定顺序读出四个字段，并要求刚好用到末尾（多一个字节都算损坏）。
fn read_fields(payload: &[u8]) -> Result<[String; FIELD_COUNT as usize], NetdiskError> {
    let mut cursor = HEADER_LEN;
    let mut fields: [String; FIELD_COUNT as usize] = std::array::from_fn(|_| String::new());
    for slot in fields.iter_mut() {
        *slot = read_field(payload, &mut cursor)?;
    }
    if cursor != payload.len() {
        return Err(corrupted());
    }
    Ok(fields)
}

/// 同一句文案：不区分「太短 / magic 不对 / 版本不认识」，避免把内部布局当成线索暴露出去。
fn corrupted() -> NetdiskError {
    NetdiskError::InvalidArgument {
        detail: "会话恢复数据已损坏，无法恢复".to_string(),
    }
}

/// 拆出「除 crc 之外的全部字节」与尾部 crc。
fn split_crc(bytes: &[u8]) -> Result<(&[u8], u32), NetdiskError> {
    if bytes.len() < HEADER_LEN + CRC_LEN {
        return Err(corrupted());
    }
    let split = bytes.len() - CRC_LEN;
    let (payload, tail) = bytes.split_at(split);
    let crc = u32::from_be_bytes([tail[0], tail[1], tail[2], tail[3]]);
    Ok((payload, crc))
}

fn check_header(payload: &[u8]) -> Result<(), NetdiskError> {
    if &payload[..MAGIC.len()] != MAGIC {
        return Err(corrupted());
    }
    if payload[MAGIC.len()] != VERSION || payload[MAGIC.len() + 1] != FIELD_COUNT {
        return Err(corrupted());
    }
    Ok(())
}

/// 读一个「u32 长度 + 内容」字段。空字符串是合法的：uid 可能为空。
fn read_field(payload: &[u8], cursor: &mut usize) -> Result<String, NetdiskError> {
    let start = *cursor;
    let len_end = start + 4;
    if len_end > payload.len() {
        return Err(corrupted());
    }
    let len = u32::from_be_bytes([
        payload[start],
        payload[start + 1],
        payload[start + 2],
        payload[start + 3],
    ]) as usize;
    let data_end = len_end
        .checked_add(len)
        .filter(|end| *end <= payload.len())
        .ok_or_else(corrupted)?;
    let text = std::str::from_utf8(&payload[len_end..data_end]).map_err(|_| corrupted())?;
    *cursor = data_end;
    Ok(text.to_string())
}

/// CRC-32（IEEE 802.3，与 zlib / gzip 同一条多项式）。
///
/// 手写查表会多一份常量表；凭据最多 8 KiB，逐位计算完全够用。
fn crc32(bytes: &[u8]) -> u32 {
    let mut crc = 0xFFFF_FFFFu32;
    for byte in bytes {
        crc ^= u32::from(*byte);
        for _ in 0..8 {
            let mask = (crc & 1).wrapping_neg();
            crc = (crc >> 1) ^ (0xEDB8_8320 & mask);
        }
    }
    !crc
}

#[cfg(test)]
mod tests {
    use super::*;

    fn secret() -> SessionSecret {
        SessionSecret {
            token: "tok-123".to_string(),
            user_name: "alice@example.test".to_string(),
            uid: "u-9".to_string(),
            machine_name: "bWFjaGluZS0x".to_string(),
        }
    }

    #[test]
    fn round_trip_preserves_every_field() {
        assert_eq!(decode(&encode(&secret())).unwrap(), secret());
    }

    #[test]
    fn empty_uid_is_allowed() {
        let mut value = secret();
        value.uid = String::new();
        assert_eq!(decode(&encode(&value)).unwrap().uid, "");
    }

    #[test]
    fn blob_starts_with_the_magic_and_ends_with_a_crc() {
        let bytes = encode(&secret());
        assert_eq!(&bytes[..8], MAGIC);
        assert_eq!(bytes[8], VERSION);
        assert_eq!(bytes[9], FIELD_COUNT);
        let payload_len = bytes.len() - CRC_LEN;
        let crc = u32::from_be_bytes([
            bytes[payload_len],
            bytes[payload_len + 1],
            bytes[payload_len + 2],
            bytes[payload_len + 3],
        ]);
        assert_eq!(crc, crc32(&bytes[..payload_len]));
    }

    #[test]
    fn truncated_blob_is_rejected() {
        let bytes = encode(&secret());
        assert!(decode(&bytes[..bytes.len() - 1]).is_err());
        assert!(decode(&[]).is_err());
    }

    #[test]
    fn flipped_byte_is_rejected_by_the_crc() {
        let mut bytes = encode(&secret());
        let last = bytes.len() - CRC_LEN - 1;
        bytes[last] ^= 0x01;
        assert!(decode(&bytes).is_err());
    }

    #[test]
    fn wrong_magic_is_rejected() {
        let mut bytes = encode(&secret());
        bytes[0] = b'X';
        // 改内容后 crc 也不对了；先重算 crc 以证明 magic 检查真的在起作用。
        let payload_len = bytes.len() - CRC_LEN;
        let crc = crc32(&bytes[..payload_len]);
        bytes[payload_len..].copy_from_slice(&crc.to_be_bytes());
        assert!(decode(&bytes).is_err());
    }

    #[test]
    fn unknown_version_is_rejected() {
        let mut bytes = encode(&secret());
        bytes[8] = 9;
        let payload_len = bytes.len() - CRC_LEN;
        let crc = crc32(&bytes[..payload_len]);
        bytes[payload_len..].copy_from_slice(&crc.to_be_bytes());
        assert!(decode(&bytes).is_err());
    }

    #[test]
    fn oversized_blob_is_rejected_before_parsing() {
        assert!(decode(&vec![0u8; MAX_BLOB_BYTES + 1]).is_err());
    }

    #[test]
    fn trailing_garbage_is_rejected() {
        let mut bytes = encode(&secret());
        let payload_len = bytes.len() - CRC_LEN;
        // 在 crc 之前插入一个字节，并重算 crc：长度校验能发现「读完了还有剩」。
        let mut grown = bytes[..payload_len].to_vec();
        grown.push(0x00);
        let crc = crc32(&grown);
        grown.extend_from_slice(&crc.to_be_bytes());
        bytes = grown;
        assert!(decode(&bytes).is_err());
    }

    #[test]
    fn errors_never_echo_the_input() {
        let mut bytes = encode(&secret());
        bytes[12] = 0xFF;
        let message = decode(&bytes).unwrap_err().to_string();
        assert!(!message.contains("tok-123"));
        assert!(message.contains("会话恢复数据已损坏"));
    }
}
