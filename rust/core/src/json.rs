//! 最小 JSON 解析器。
//!
//! 为什么不用 serde：核心库要解析网盘响应，而给 core 增加第三方依赖
//! 必须先提 ADR 并经批准（AGENTS.md 第 3 条）。这里手写一个够用的
//! 递归下降解析器：只做读取、不做序列化，字段顺序保留，便于断言。
//!
//! 支持：对象、数组、字符串（含 \u 转义与代理对）、数字、true/false/null。
//! 不支持：注释、尾随逗号、NaN/Infinity（都不是合法 JSON）。

use std::fmt;

/// 解析出来的 JSON 值。
#[derive(Debug, Clone, PartialEq)]
pub enum Json {
    Null,
    Bool(bool),
    Number(f64),
    String(String),
    Array(Vec<Json>),
    Object(Vec<(String, Json)>),
}

/// 解析错误。只给位置与原因，不回显输入内容（输入可能含凭据）。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct JsonError {
    /// 出错的字节偏移。
    pub offset: usize,
    /// 人类可读的原因。
    pub reason: &'static str,
}

impl fmt::Display for JsonError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "JSON 解析失败（偏移 {}）：{}", self.offset, self.reason)
    }
}

impl std::error::Error for JsonError {}

impl Json {
    /// 按 key 取对象成员。
    pub fn get(&self, key: &str) -> Option<&Json> {
        match self {
            Self::Object(fields) => fields
                .iter()
                .find(|(name, _)| name == key)
                .map(|(_, value)| value),
            _ => None,
        }
    }

    /// 字符串值。
    pub fn as_str(&self) -> Option<&str> {
        match self {
            Self::String(text) => Some(text),
            _ => None,
        }
    }

    /// 布尔值。
    pub fn as_bool(&self) -> Option<bool> {
        match self {
            Self::Bool(flag) => Some(*flag),
            _ => None,
        }
    }

    /// 整数值；小数返回 None，避免悄悄截断。
    pub fn as_i64(&self) -> Option<i64> {
        match self {
            Self::Number(value) if value.fract() == 0.0 => Some(*value as i64),
            _ => None,
        }
    }

    /// 数组元素。
    pub fn as_array(&self) -> Option<&[Json]> {
        match self {
            Self::Array(items) => Some(items),
            _ => None,
        }
    }

    /// 是否为 null。
    pub fn is_null(&self) -> bool {
        matches!(self, Self::Null)
    }
}

/// 把字符串转成带引号的 JSON 字面量（含必要转义）。
///
/// 供在没有序列化库的情况下拼装请求体用：只转义 JSON 规定必须转义的字符，
/// 其余字符（含 UTF-8 正文）原样保留。
pub fn escape_string(value: &str) -> String {
    let mut out = String::with_capacity(value.len() + 2);
    out.push('"');
    for ch in value.chars() {
        match ch {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\t' => out.push_str("\\t"),
            c if (c as u32) < 0x20 => out.push_str(&format!("\\u{:04x}", c as u32)),
            c => out.push(c),
        }
    }
    out.push('"');
    out
}

#[cfg(test)]
mod escape_tests {
    use super::escape_string;

    #[test]
    fn escapes_only_what_json_requires() {
        assert_eq!(escape_string("plain"), "\"plain\"");
        assert_eq!(escape_string("a\"b"), "\"a\\\"b\"");
        assert_eq!(escape_string("a\\b"), "\"a\\\\b\"");
        assert_eq!(escape_string("a\nb"), "\"a\\nb\"");
        assert_eq!(escape_string("中"), "\"中\"");
    }

    #[test]
    fn escape_results_round_trip_through_the_parser() {
        let original = "line1\nline2\t\"quoted\" 反斜杠\\ 中文";
        let escaped = escape_string(original);
        let parsed = super::parse(&escaped).expect("转义结果必须是合法 JSON");
        assert_eq!(parsed.as_str(), Some(original));
    }
}

/// 解析一个完整的 JSON 文档。
pub fn parse(text: &str) -> Result<Json, JsonError> {
    let bytes = text.as_bytes();
    let mut parser = Parser { pos: 0 };
    parser.skip_whitespace(bytes);
    let value = parser.parse_value(bytes)?;
    parser.skip_whitespace(bytes);
    if parser.pos != bytes.len() {
        return Err(parser.error("文档结束后还有多余内容"));
    }
    Ok(value)
}

struct Parser {
    pos: usize,
}

impl Parser {
    fn error(&self, reason: &'static str) -> JsonError {
        JsonError {
            offset: self.pos,
            reason,
        }
    }

    fn peek(&self, bytes: &[u8]) -> Option<u8> {
        bytes.get(self.pos).copied()
    }

    fn bump(&mut self, bytes: &[u8]) -> Option<u8> {
        let byte = self.peek(bytes)?;
        self.pos += 1;
        Some(byte)
    }

    fn skip_whitespace(&mut self, bytes: &[u8]) {
        while let Some(byte) = self.peek(bytes) {
            if byte == b' ' || byte == b'\t' || byte == b'\n' || byte == b'\r' {
                self.pos += 1;
            } else {
                break;
            }
        }
    }

    fn expect(&mut self, bytes: &[u8], expected: u8) -> Result<(), JsonError> {
        match self.bump(bytes) {
            Some(byte) if byte == expected => Ok(()),
            _ => Err(self.error("字符不符合预期")),
        }
    }

    fn parse_value(&mut self, bytes: &[u8]) -> Result<Json, JsonError> {
        match self.peek(bytes) {
            Some(b'{') => self.parse_object(bytes),
            Some(b'[') => self.parse_array(bytes),
            Some(b'"') => self.parse_string(bytes).map(Json::String),
            Some(b't') => self.parse_literal(bytes, "true", Json::Bool(true)),
            Some(b'f') => self.parse_literal(bytes, "false", Json::Bool(false)),
            Some(b'n') => self.parse_literal(bytes, "null", Json::Null),
            Some(byte) if byte == b'-' || byte.is_ascii_digit() => self.parse_number(bytes),
            Some(_) => Err(self.error("无法识别的值起始字符")),
            None => Err(self.error("文档意外结束")),
        }
    }

    fn parse_literal(&mut self, bytes: &[u8], text: &str, value: Json) -> Result<Json, JsonError> {
        if bytes[self.pos..].starts_with(text.as_bytes()) {
            self.pos += text.len();
            Ok(value)
        } else {
            Err(self.error("字面量不完整"))
        }
    }

    fn parse_object(&mut self, bytes: &[u8]) -> Result<Json, JsonError> {
        self.expect(bytes, b'{')?;
        let mut fields: Vec<(String, Json)> = Vec::new();
        self.skip_whitespace(bytes);
        if self.peek(bytes) == Some(b'}') {
            self.pos += 1;
            return Ok(Json::Object(fields));
        }
        loop {
            self.skip_whitespace(bytes);
            let key = self.parse_string(bytes)?;
            self.skip_whitespace(bytes);
            self.expect(bytes, b':')?;
            self.skip_whitespace(bytes);
            let value = self.parse_value(bytes)?;
            fields.push((key, value));
            self.skip_whitespace(bytes);
            match self.bump(bytes) {
                Some(b',') => continue,
                Some(b'}') => return Ok(Json::Object(fields)),
                _ => return Err(self.error("对象缺少逗号或右花括号")),
            }
        }
    }

    fn parse_array(&mut self, bytes: &[u8]) -> Result<Json, JsonError> {
        self.expect(bytes, b'[')?;
        let mut items: Vec<Json> = Vec::new();
        self.skip_whitespace(bytes);
        if self.peek(bytes) == Some(b']') {
            self.pos += 1;
            return Ok(Json::Array(items));
        }
        loop {
            self.skip_whitespace(bytes);
            items.push(self.parse_value(bytes)?);
            self.skip_whitespace(bytes);
            match self.bump(bytes) {
                Some(b',') => continue,
                Some(b']') => return Ok(Json::Array(items)),
                _ => return Err(self.error("数组缺少逗号或右方括号")),
            }
        }
    }

    fn parse_string(&mut self, bytes: &[u8]) -> Result<String, JsonError> {
        self.expect(bytes, b'"')?;
        let mut out = String::new();
        loop {
            match self.bump(bytes) {
                Some(b'"') => return Ok(out),
                Some(b'\\') => {
                    let escape = self
                        .bump(bytes)
                        .ok_or_else(|| self.error("转义序列不完整"))?;
                    match escape {
                        b'"' => out.push('"'),
                        b'\\' => out.push('\\'),
                        b'/' => out.push('/'),
                        b'b' => out.push('\u{0008}'),
                        b'f' => out.push('\u{000C}'),
                        b'n' => out.push('\n'),
                        b'r' => out.push('\r'),
                        b't' => out.push('\t'),
                        b'u' => {
                            let first = self.parse_hex4(bytes)?;
                            if (0xD800..0xDC00).contains(&first) {
                                if self.bump(bytes) != Some(b'\\') || self.bump(bytes) != Some(b'u')
                                {
                                    return Err(self.error("代理对不完整"));
                                }
                                let second = self.parse_hex4(bytes)?;
                                if !(0xDC00..0xE000).contains(&second) {
                                    return Err(self.error("代理对低位非法"));
                                }
                                let code = 0x1_0000 + ((first - 0xD800) << 10) + (second - 0xDC00);
                                out.push(
                                    char::from_u32(code).ok_or_else(|| self.error("码点非法"))?,
                                );
                            } else if (0xDC00..0xE000).contains(&first) {
                                return Err(self.error("出现孤立的低位代理"));
                            } else {
                                out.push(
                                    char::from_u32(first).ok_or_else(|| self.error("码点非法"))?,
                                );
                            }
                        }
                        _ => return Err(self.error("未知转义字符")),
                    }
                }
                Some(byte) if byte < 0x80 => out.push(byte as char),
                Some(byte) => {
                    let start = self.pos - 1;
                    let width = if byte >= 0xF0 {
                        4
                    } else if byte >= 0xE0 {
                        3
                    } else {
                        2
                    };
                    let end = start + width;
                    if end > bytes.len() {
                        return Err(self.error("UTF-8 序列被截断"));
                    }
                    let chunk = &bytes[start..end];
                    let text =
                        std::str::from_utf8(chunk).map_err(|_| self.error("UTF-8 序列非法"))?;
                    out.push_str(text);
                    self.pos = end;
                }
                None => return Err(self.error("字符串未闭合")),
            }
        }
    }

    fn parse_hex4(&mut self, bytes: &[u8]) -> Result<u32, JsonError> {
        let mut value = 0u32;
        for _ in 0..4 {
            let byte = self.bump(bytes).ok_or_else(|| self.error("u 转义不完整"))?;
            let digit = match byte {
                b'0'..=b'9' => (byte - b'0') as u32,
                b'a'..=b'f' => (byte - b'a') as u32 + 10,
                b'A'..=b'F' => (byte - b'A') as u32 + 10,
                _ => return Err(self.error("u 转义含非十六进制字符")),
            };
            value = value * 16 + digit;
        }
        Ok(value)
    }

    fn parse_number(&mut self, bytes: &[u8]) -> Result<Json, JsonError> {
        let start = self.pos;
        if self.peek(bytes) == Some(b'-') {
            self.pos += 1;
        }
        while matches!(self.peek(bytes), Some(b'0'..=b'9')) {
            self.pos += 1;
        }
        if self.peek(bytes) == Some(b'.') {
            self.pos += 1;
            while matches!(self.peek(bytes), Some(b'0'..=b'9')) {
                self.pos += 1;
            }
        }
        if matches!(self.peek(bytes), Some(b'e') | Some(b'E')) {
            self.pos += 1;
            if matches!(self.peek(bytes), Some(b'+') | Some(b'-')) {
                self.pos += 1;
            }
            while matches!(self.peek(bytes), Some(b'0'..=b'9')) {
                self.pos += 1;
            }
        }
        let text =
            std::str::from_utf8(&bytes[start..self.pos]).map_err(|_| self.error("数字非法"))?;
        text.parse::<f64>()
            .map(Json::Number)
            .map_err(|_| self.error("数字非法"))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_flat_object_with_ordered_fields() {
        let value = parse(r#"{"token":"abc","userName":"alice","uid":"42"}"#).expect("应解析成功");
        assert_eq!(value.get("token").and_then(Json::as_str), Some("abc"));
        assert_eq!(value.get("userName").and_then(Json::as_str), Some("alice"));
        assert_eq!(value.get("uid").and_then(Json::as_str), Some("42"));
        assert_eq!(value.get("missing"), None);
    }

    #[test]
    fn parses_nested_objects_arrays_and_literals() {
        let text = r#"{"sandboxes":[{"sandboxId":1,"isDefault":true},{"sandboxId":2,"isDefault":false}],"total":null}"#;
        let value = parse(text).expect("应解析成功");
        let sandboxes = value
            .get("sandboxes")
            .and_then(Json::as_array)
            .expect("sandboxes 应是数组");
        assert_eq!(sandboxes.len(), 2);
        assert_eq!(
            sandboxes[0].get("sandboxId").and_then(Json::as_i64),
            Some(1)
        );
        assert_eq!(
            sandboxes[0].get("isDefault").and_then(Json::as_bool),
            Some(true)
        );
        assert!(value.get("total").expect("total 存在").is_null());
    }

    #[test]
    fn decodes_escapes_and_surrogate_pairs() {
        let value = parse(r#"{"a":"line\nbreak","b":"\u4e2d\u6587","c":"\ud83d\ude00"}"#)
            .expect("应解析成功");
        assert_eq!(value.get("a").and_then(Json::as_str), Some("line\nbreak"));
        assert_eq!(value.get("b").and_then(Json::as_str), Some("中文"));
        assert_eq!(value.get("c").and_then(Json::as_str), Some("😀"));
    }

    #[test]
    fn keeps_raw_utf8_untouched() {
        let value = parse(r#"{"note":"坚果云 readme"}"#).expect("应解析成功");
        assert_eq!(
            value.get("note").and_then(Json::as_str),
            Some("坚果云 readme")
        );
    }

    #[test]
    fn parses_numbers_with_fraction_and_exponent() {
        let value = parse("[0,-1,2.5,1e3,-4.25E-2]").expect("应解析成功");
        let items = value.as_array().expect("应是数组");
        assert_eq!(items[0].as_i64(), Some(0));
        assert_eq!(items[1].as_i64(), Some(-1));
        assert_eq!(items[2].as_i64(), None);
        assert_eq!(items[3].as_i64(), Some(1000));
    }

    #[test]
    fn rejects_malformed_documents() {
        let broken = [
            "",
            "{",
            "{\"a\":}",
            "[1,]",
            "{\"a\":1}trailing",
            "{\"a\":1 \"b\":2}",
        ];
        for text in broken {
            assert!(parse(text).is_err(), "应拒绝：{text}");
        }
    }

    #[test]
    fn error_carries_offset_but_not_payload() {
        // 尾随逗号不是合法 JSON；输入里带一个明确像凭据的值，用来确认错误不回显它。
        let err = parse("{\"token\":\"secret-value\",}").expect_err("应失败");
        let rendered = err.to_string();
        assert!(
            !rendered.contains("secret-value"),
            "错误消息不能回显载荷：{rendered}"
        );
    }
}
