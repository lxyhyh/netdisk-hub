//! 最小 JSON 解析器。
//!
//! 为什么不用 serde：核心库要解析网盘响应，而给 core 增加第三方依赖
//! 必须先提 ADR 并经批准（AGENTS.md 第 3 条）。这里手写一个够用的
//! 递归下降解析器：只做读取、不做序列化，字段顺序保留，便于断言。
//!
//! 支持：对象、数组、字符串（含 \u 转义与代理对）、数字、true/false/null。
//! 不支持：注释、尾随逗号、NaN/Infinity（都不是合法 JSON）。
//!
//! 复杂度约束：CI 硬门禁要求 CRAP ≤ 6（docs/SCOPE.md），而 CRAP 的下界
//! 就是函数自身的圈复杂度，因此**任何圈复杂度 ≥ 7 的函数无论覆盖率多高
//! 都不可能达标**。这里把解析器拆成若干小函数，转义表与宽度判断改为查表，
//! 保证每个函数的分支都压在低位。

use std::fmt;

/// 解析出来的 JSON 值。
#[derive(Debug, Clone, PartialEq)]
pub enum Json {
    Null,
    Bool(bool),
    /// 64 位整数原样保留。
    ///
    /// 坚果云的 sandboxId / magic / size / mtime / version 都是 Java long，
    /// 走 f64 会在超过 2^53 后丢精度，拼 sndId / sndMagic 时会给出错误的十六进制。
    Int(i64),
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

/// 单字符转义表；\u 与非法字符不在此表内。
const SIMPLE_ESCAPES: [(u8, char); 8] = [
    (b'"', '"'),
    (b'\\', '\\'),
    (b'/', '/'),
    (b'b', '\u{0008}'),
    (b'f', '\u{000C}'),
    (b'n', '\n'),
    (b'r', '\r'),
    (b't', '\t'),
];

/// 反斜杠后可接受的一字节转义；不认识返回 None。
fn simple_escape(byte: u8) -> Option<char> {
    SIMPLE_ESCAPES
        .iter()
        .find(|(key, _)| *key == byte)
        .map(|(_, ch)| *ch)
}

/// 由 UTF-8 首字节推断序列宽度。
fn utf8_width(byte: u8) -> usize {
    if byte >= 0xF0 {
        4
    } else if byte >= 0xE0 {
        3
    } else {
        2
    }
}

/// 十六进制数字位（入参需已转小写）。
fn hex_digit(lowercase: u8) -> Option<u32> {
    const DIGITS: &[u8; 16] = b"0123456789abcdef";
    DIGITS
        .iter()
        .position(|&candidate| candidate == lowercase)
        .map(|index| index as u32)
}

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
            Self::Int(value) => Some(*value),
            Self::Number(value) => integral(*value),
            _ => None,
        }
    }

    /// 宽松取整数值。
    ///
    /// 对齐官方 utils/json/h.java 的 m2801D / m2800D：服务端把 Java long 写成
    /// 字符串（`"123"`）时也要读出来。严格版会把这种响应读成缺失并静默降级成 0，
    /// 而 sandboxId / magic 变成 0 会让 sndId / sndMagic 指向错误的空间。
    pub fn as_i64_lenient(&self) -> Option<i64> {
        match self {
            Self::String(text) => text.trim().parse::<i64>().ok(),
            other => other.as_i64(),
        }
    }

    /// 宽松取布尔值。
    ///
    /// 官方 utils/json/h.java 的 H(String) 同时接受真正的布尔与字符串
    /// "true"/"false"（equalsIgnoreCase），其它一律当作缺失。
    pub fn as_bool_lenient(&self) -> Option<bool> {
        match self {
            Self::String(text) => parse_bool_text(text),
            other => other.as_bool(),
        }
    }

    /// 宽松取文本。
    ///
    /// 官方 m2815h 直接 obj.toString()：数字、布尔都能当字符串读。
    pub fn as_text(&self) -> Option<String> {
        match self {
            Self::String(text) => Some(text.clone()),
            Self::Int(value) => Some(value.to_string()),
            Self::Number(value) => Some(value.to_string()),
            Self::Bool(flag) => Some(flag.to_string()),
            Self::Null | Self::Array(_) | Self::Object(_) => None,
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
        push_escaped(&mut out, ch);
    }
    out.push('"');
    out
}

/// 写入单个字符的转义形态。
fn push_escaped(out: &mut String, ch: char) {
    if let Some(escaped) = simple_json_escape(ch) {
        out.push_str(escaped);
        return;
    }
    if (ch as u32) < 0x20 {
        out.push_str(&format!("\\u{:04x}", ch as u32));
        return;
    }
    out.push(ch);
}

/// 必须转义的五个可读字符，查表比 match 少 4 个分支（CRAP 门禁要求 ≤ 6）。
const ESCAPE_TABLE: [(char, &str); 5] = [
    ('"', "\\\""),
    ('\\', "\\\\"),
    ('\n', "\\n"),
    ('\r', "\\r"),
    ('\t', "\\t"),
];

/// 把 JSON 数字字面量分类成整数或浮点。
///
/// 没有小数部分、没有指数、且能塞进 i64 的字面量一律保留成整数变体，
/// 避免 Java long（坚果云的 sandboxId / magic / size / mtime / version）
/// 经 f64 走一圈后丢精度。
fn classify_number(text: &str) -> Option<Json> {
    if is_integer_literal(text)
        && let Ok(value) = text.parse::<i64>()
    {
        return Some(Json::Int(value));
    }
    text.parse::<f64>().ok().map(Json::Number)
}

/// 字面量是否是纯整数写法（可选负号 + 十进制数字）。
fn is_integer_literal(text: &str) -> bool {
    let digits = text.strip_prefix('-').unwrap_or(text);
    !digits.is_empty() && digits.bytes().all(|byte| byte.is_ascii_digit())
}

/// 浮点数恰好落在整数格点上时转成 i64；小数返回 None，避免悄悄截断。
fn integral(value: f64) -> Option<i64> {
    if value.fract() != 0.0 {
        return None;
    }
    if value > i64::MAX as f64 || value < i64::MIN as f64 {
        return None;
    }
    Some(value as i64)
}

/// 把字符串形式的布尔读出来，大小写不敏感（官方 equalsIgnoreCase）。
fn parse_bool_text(text: &str) -> Option<bool> {
    if text.eq_ignore_ascii_case("true") {
        return Some(true);
    }
    if text.eq_ignore_ascii_case("false") {
        return Some(false);
    }
    None
}

/// 查表取转义序列。
fn simple_json_escape(ch: char) -> Option<&'static str> {
    ESCAPE_TABLE
        .iter()
        .find(|(known, _)| *known == ch)
        .map(|(_, escaped)| *escaped)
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

    #[test]
    fn control_characters_use_the_unicode_form() {
        assert_eq!(escape_string("\u{0001}"), "\"\\u0001\"");
        assert_eq!(escape_string("\r"), "\"\\r\"");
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

/// 空白字符集合。
const WHITESPACE: [u8; 4] = *b" \t\n\r";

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
            if !WHITESPACE.contains(&byte) {
                break;
            }
            self.pos += 1;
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
            Some(b'{') | Some(b'[') | Some(b'"') => self.parse_structured(bytes),
            Some(byte) if byte == b'-' || byte.is_ascii_digit() => self.parse_number(bytes),
            Some(byte) => self.parse_keyword(bytes, byte),
            None => Err(self.error("文档意外结束")),
        }
    }

    /// 容器与字符串：三种以特定字符开头的值。
    fn parse_structured(&mut self, bytes: &[u8]) -> Result<Json, JsonError> {
        match self.peek(bytes) {
            Some(b'{') => self.parse_object(bytes),
            Some(b'[') => self.parse_array(bytes),
            _ => self.parse_string(bytes).map(Json::String),
        }
    }

    /// 三个字面量：true / false / null。
    fn parse_keyword(&mut self, bytes: &[u8], first: u8) -> Result<Json, JsonError> {
        match first {
            b't' => self.parse_literal(bytes, "true", Json::Bool(true)),
            b'f' => self.parse_literal(bytes, "false", Json::Bool(false)),
            b'n' => self.parse_literal(bytes, "null", Json::Null),
            _ => Err(self.error("无法识别的值起始字符")),
        }
    }

    fn parse_literal(&mut self, bytes: &[u8], text: &str, value: Json) -> Result<Json, JsonError> {
        if !bytes[self.pos..].starts_with(text.as_bytes()) {
            return Err(self.error("字面量不完整"));
        }
        self.pos += text.len();
        Ok(value)
    }

    fn parse_object(&mut self, bytes: &[u8]) -> Result<Json, JsonError> {
        self.expect(bytes, b'{')?;
        let fields = self.parse_members(bytes)?;
        Ok(Json::Object(fields))
    }

    /// 对象内部：先判空，再用循环标志收尾（避免多层提前返回抬高复杂度）。
    fn parse_members(&mut self, bytes: &[u8]) -> Result<Vec<(String, Json)>, JsonError> {
        let mut fields: Vec<(String, Json)> = Vec::new();
        let mut done = self.close_if_empty(bytes, b'}')?;
        while !done {
            fields.push(self.parse_member(bytes)?);
            done = self.close_list(bytes, b'}', "对象缺少逗号或右花括号")?;
        }
        Ok(fields)
    }

    fn parse_array(&mut self, bytes: &[u8]) -> Result<Json, JsonError> {
        self.expect(bytes, b'[')?;
        let items = self.parse_items(bytes)?;
        Ok(Json::Array(items))
    }

    /// 数组内部：先判空，再用循环标志收尾。
    fn parse_items(&mut self, bytes: &[u8]) -> Result<Vec<Json>, JsonError> {
        let mut items: Vec<Json> = Vec::new();
        let mut done = self.close_if_empty(bytes, b']')?;
        while !done {
            self.skip_whitespace(bytes);
            items.push(self.parse_value(bytes)?);
            done = self.close_list(bytes, b']', "数组缺少逗号或右方括号")?;
        }
        Ok(items)
    }

    /// 空容器：跳过空白后若紧跟右括号则消费并返回 true。
    fn close_if_empty(&mut self, bytes: &[u8], close: u8) -> Result<bool, JsonError> {
        self.skip_whitespace(bytes);
        if self.peek(bytes) != Some(close) {
            return Ok(false);
        }
        self.pos += 1;
        Ok(true)
    }

    /// 元素/成员之后的分隔符：逗号返回 false，右括号返回 true。
    fn close_list(
        &mut self,
        bytes: &[u8],
        close: u8,
        reason: &'static str,
    ) -> Result<bool, JsonError> {
        self.skip_whitespace(bytes);
        match self.bump(bytes) {
            Some(b',') => Ok(false),
            Some(byte) if byte == close => Ok(true),
            _ => Err(self.error(reason)),
        }
    }

    /// 一个 "key": value 成员。
    fn parse_member(&mut self, bytes: &[u8]) -> Result<(String, Json), JsonError> {
        self.skip_whitespace(bytes);
        let key = self.parse_string(bytes)?;
        self.skip_whitespace(bytes);
        self.expect(bytes, b':')?;
        self.skip_whitespace(bytes);
        let value = self.parse_value(bytes)?;
        Ok((key, value))
    }

    fn parse_string(&mut self, bytes: &[u8]) -> Result<String, JsonError> {
        self.expect(bytes, b'"')?;
        let mut out = String::new();
        loop {
            let Some(byte) = self.bump(bytes) else {
                return Err(self.error("字符串未闭合"));
            };
            if byte == b'"' {
                return Ok(out);
            }
            self.read_char(bytes, &mut out, byte)?;
        }
    }

    /// 写入一个非终止字节：反斜杠走转义，其余按 UTF-8 宽度整段解码。
    fn read_char(&mut self, bytes: &[u8], out: &mut String, byte: u8) -> Result<(), JsonError> {
        if byte == b'\\' {
            return self.read_escape(bytes, out);
        }
        self.read_raw_byte(bytes, out, byte)
    }

    /// 处理一个反斜杠转义。
    fn read_escape(&mut self, bytes: &[u8], out: &mut String) -> Result<(), JsonError> {
        let escape = self
            .bump(bytes)
            .ok_or_else(|| self.error("转义序列不完整"))?;
        if escape == b'u' {
            return self.read_unicode_escape(bytes, out);
        }
        let ch = simple_escape(escape).ok_or_else(|| self.error("未知转义字符"))?;
        out.push(ch);
        Ok(())
    }

    /// \uXXXX，含 UTF-16 代理对。
    fn read_unicode_escape(&mut self, bytes: &[u8], out: &mut String) -> Result<(), JsonError> {
        let first = self.parse_hex4(bytes)?;
        if (0xDC00..0xE000).contains(&first) {
            return Err(self.error("出现孤立的低位代理"));
        }
        let code = if (0xD800..0xDC00).contains(&first) {
            self.read_low_surrogate(bytes, first)?
        } else {
            first
        };
        out.push(char::from_u32(code).ok_or_else(|| self.error("码点非法"))?);
        Ok(())
    }

    /// 代理对的后半段，返回合成后的码点。
    fn read_low_surrogate(&mut self, bytes: &[u8], high: u32) -> Result<u32, JsonError> {
        if self.bump(bytes) != Some(b'\\') || self.bump(bytes) != Some(b'u') {
            return Err(self.error("代理对不完整"));
        }
        let low = self.parse_hex4(bytes)?;
        if !(0xDC00..0xE000).contains(&low) {
            return Err(self.error("代理对低位非法"));
        }
        Ok(0x1_0000 + ((high - 0xD800) << 10) + (low - 0xDC00))
    }

    /// 写入一个非转义的原始字节（可能是 UTF-8 多字节序列的首字节）。
    fn read_raw_byte(&mut self, bytes: &[u8], out: &mut String, byte: u8) -> Result<(), JsonError> {
        if byte < 0x80 {
            out.push(byte as char);
            return Ok(());
        }
        let start = self.pos - 1;
        let end = start + utf8_width(byte);
        if end > bytes.len() {
            return Err(self.error("UTF-8 序列被截断"));
        }
        let text =
            std::str::from_utf8(&bytes[start..end]).map_err(|_| self.error("UTF-8 序列非法"))?;
        out.push_str(text);
        self.pos = end;
        Ok(())
    }

    fn parse_hex4(&mut self, bytes: &[u8]) -> Result<u32, JsonError> {
        let mut value = 0u32;
        for _ in 0..4 {
            let byte = self.bump(bytes).ok_or_else(|| self.error("u 转义不完整"))?;
            let digit = hex_digit(byte.to_ascii_lowercase())
                .ok_or_else(|| self.error("u 转义含非十六进制字符"))?;
            value = value * 16 + digit;
        }
        Ok(value)
    }

    fn parse_number(&mut self, bytes: &[u8]) -> Result<Json, JsonError> {
        let start = self.pos;
        self.skip_minus(bytes);
        self.skip_digits(bytes);
        self.skip_fraction(bytes);
        self.skip_exponent(bytes);
        let text =
            std::str::from_utf8(&bytes[start..self.pos]).map_err(|_| self.error("数字非法"))?;
        classify_number(text).ok_or_else(|| self.error("数字非法"))
    }

    fn skip_minus(&mut self, bytes: &[u8]) {
        if self.peek(bytes) == Some(b'-') {
            self.pos += 1;
        }
    }

    fn skip_digits(&mut self, bytes: &[u8]) {
        while matches!(self.peek(bytes), Some(b'0'..=b'9')) {
            self.pos += 1;
        }
    }

    fn skip_fraction(&mut self, bytes: &[u8]) {
        if self.peek(bytes) != Some(b'.') {
            return;
        }
        self.pos += 1;
        self.skip_digits(bytes);
    }

    fn skip_exponent(&mut self, bytes: &[u8]) {
        if !matches!(self.peek(bytes), Some(b'e') | Some(b'E')) {
            return;
        }
        self.pos += 1;
        if matches!(self.peek(bytes), Some(b'+') | Some(b'-')) {
            self.pos += 1;
        }
        self.skip_digits(bytes);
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
    fn as_text_accepts_every_scalar_and_rejects_containers() {
        // 官方 m2815h 用 obj.toString()：字符串、数字、布尔都能当文本读，
        // 只有 null 与数组/对象没有合理文本形式。
        let value = parse(r#"{"s":"abc","i":42,"n":1.5,"b":true,"z":null,"a":[1],"o":{"k":1}}"#)
            .expect("应解析成功");
        assert_eq!(
            value.get("s").and_then(Json::as_text).as_deref(),
            Some("abc")
        );
        assert_eq!(
            value.get("i").and_then(Json::as_text).as_deref(),
            Some("42")
        );
        assert_eq!(
            value.get("n").and_then(Json::as_text).as_deref(),
            Some("1.5")
        );
        assert_eq!(
            value.get("b").and_then(Json::as_text).as_deref(),
            Some("true")
        );
        assert_eq!(value.get("z").and_then(Json::as_text), None);
        assert_eq!(value.get("a").and_then(Json::as_text), None);
        assert_eq!(value.get("o").and_then(Json::as_text), None);
        assert_eq!(value.get("missing").and_then(Json::as_text), None);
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
    fn parses_empty_containers() {
        assert_eq!(parse("{}").expect("空对象"), Json::Object(Vec::new()));
        assert_eq!(parse("[]").expect("空数组"), Json::Array(Vec::new()));
        assert_eq!(
            parse(" \n\t{ } ").expect("带空白的空对象"),
            Json::Object(Vec::new())
        );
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
    fn decodes_every_single_character_escape() {
        let value = parse(r#""\"\\\/\b\f\n\r\t""#).expect("应解析成功");
        assert_eq!(
            value.as_str(),
            Some("\"\\/\u{0008}\u{000C}\n\r\t"),
            "八种单字符转义都应还原"
        );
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
    fn keeps_sixty_four_bit_integers_exact() {
        // 坚果云的 sandboxId / magic / size / mtime / version 都是 Java long，
        // 超过 2^53 后经 f64 会丢精度，这里锁死精度。
        let value = parse("[1793578471234567890,-9223372036854775808,9007199254740993]")
            .expect("应解析成功");
        let items = value.as_array().expect("应是数组");
        assert_eq!(items[0].as_i64(), Some(1793578471234567890));
        assert_eq!(items[1].as_i64(), Some(i64::MIN));
        assert_eq!(items[2].as_i64(), Some(9007199254740993));
    }

    #[test]
    fn integers_beyond_sixty_four_bits_degrade_to_float() {
        let value = parse("[123456789012345678901234567890]").expect("应解析成功");
        let items = value.as_array().expect("应是数组");
        assert_eq!(items[0].as_i64(), None);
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
            "tru",
            "nul",
            "@",
            "\"unclosed",
        ];
        for text in broken {
            assert!(parse(text).is_err(), "应拒绝：{text}");
        }
    }

    #[test]
    fn rejects_broken_unicode_escapes() {
        let broken = [
            r#""\u12""#,
            r#""\uZZZZ""#,
            r#""\ud83d""#,
            r#""\ud83dx""#,
            r#""\ud83d\u0041""#,
            r#""\ude00""#,
            r#""\q""#,
            "\"\\",
        ];
        for text in broken {
            assert!(parse(text).is_err(), "应拒绝：{text}");
        }
    }

    #[test]
    fn accepts_four_byte_utf8_sequences() {
        // 4 字节序列（emoji）走的是 read_raw_byte 的宽度 4 分支。
        let value = parse("\"\u{1F600}\u{1F680}\"").expect("应解析成功");
        assert_eq!(value.as_str(), Some("😀🚀"));
    }

    #[test]
    fn json_accessors_return_none_for_wrong_shapes() {
        let value = parse(r#"{"a":1,"b":true,"c":[1],"d":null}"#).expect("应解析成功");
        assert_eq!(value.get("a").and_then(Json::as_str), None);
        assert_eq!(value.get("a").and_then(Json::as_bool), None);
        assert_eq!(value.get("a").and_then(Json::as_array), None);
        assert_eq!(value.get("b").and_then(Json::as_str), None);
        assert_eq!(value.get("c").and_then(Json::as_i64), None);
        assert!(value.get("d").expect("d 存在").is_null());
        assert!(!value.get("a").expect("a 存在").is_null());
        assert_eq!(Json::Null.get("a"), None);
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
        assert!(rendered.contains("偏移"));
    }
}
