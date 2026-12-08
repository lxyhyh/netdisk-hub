//! 坚果云登录接口的线上格式（wire format）。
//!
//! 全部字段与路径都来自 APK 静态证据，来源见每条的注释：
//!   reverse/nutstore/sources/sources/nutstore/android/connection/w.java
//!   reverse/nutstore/sources/sources/nutstore/android/v2/data/remote/api/HttpConfig.java
//!   docs/evidence/index-坚果云.md §4
//!
//! 待确认（不要当成已知事实）：客户端 Base64Coder（common/za.java 的
//! D(byte[])）在每 76 个字符后追加 System.getProperty("line.separator")，
//! 即使内容不足 76 字符也会追加一次。HTTP 头里的换行几乎必然被网络栈裁掉，
//! 静态证据无法证明最终上线形态，因此本项目按「不带换行」构造，
//! 该差异记入动态风险清单。
//!
//! 这里只做「构造请求 + 解析响应」的纯函数，不发任何网络请求，
//! 也不接触真实账号：账号密码由调用方传入，测试一律用虚构值。

use crate::base64;
use crate::error::NetdiskError;
use crate::http::{HttpMethod, HttpRequest, RequestBody};
use crate::json;

/// 默认服务地址。
/// 证据：v2/data/remote/api/w.java 附近 `new URI("https", "app.jianguoyun.com", null, null, null)`；
/// 域名清单见 common/g.java（j=app.jianguoyun.com）。
pub const DEFAULT_HOST: &str = "app.jianguoyun.com";

/// 账号密码登录路径。证据：connection/w.java 常量 D = "/mcmd/loginV2"。
pub const PATH_LOGIN: &str = "/mcmd/loginV2";

/// 登录取人机验证票据路径。证据：connection/w.java 常量 Z = "/mcmd/getLoginCaptchaV2"。
pub const PATH_LOGIN_CAPTCHA: &str = "/mcmd/getLoginCaptchaV2";

/// User-Agent 前缀。
/// 证据：HttpConfig.getUserAgent() 用 String.format("%s-%s-%s-%s", ...) 拼
/// "NutstoreApp-Android"、Build.VERSION.RELEASE、Build.MODEL、versionName。
pub const UA_PREFIX: &str = "NutstoreApp-Android";

/// 登录请求的输入。
///
/// 除了账号密码，其余字段都只在「服务端要求人机验证」时才有值；
/// 没有票据时按客户端行为省略 tfPasscode 与整组票据字段。
#[derive(Debug, Clone, Default)]
pub struct LoginRequest {
    pub account: String,
    pub password: String,
    /// 两步验证码；为空表示没有。
    pub two_factor_passcode: Option<String>,
    /// 人机验证票据（来自 LoginCaptcha 响应）。
    pub captcha: Option<CaptchaTicket>,
}

/// 人机验证票据。字段名来自 CaptchaResponse 的 @SerializedName / 字段名。
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct CaptchaTicket {
    /// custom_ticket：票据本体。
    pub custom_ticket: String,
    /// exp：过期时间（服务端给的单位未在静态证据中确定，原样透传）。
    pub exp: i64,
    /// sig：票据签名。
    pub sig: String,
    /// reusable：票据是否可重复使用。
    pub reusable: bool,
    /// needRealCaptcha：服务端要求走网页验证码才放行。
    ///
    /// 证据：connection/CaptchaResponse.java:10 的 needRealCaptcha 字段，
    /// 消费点 v2/ui/login/f.java:31 等。为 true 时官方客户端会弹腾讯验证码
    /// WebView；本项目禁 WebView，只能如实返回 HumanVerificationRequired。
    pub need_real_captcha: bool,
    /// ticket / randstr：腾讯验证码的回传字段，没有时为空。
    pub ticket: String,
    pub randstr: String,
}

impl CaptchaTicket {
    /// 由人机验证结果构造：官方在挑战通过后只回传 ticket 与 randstr，
    /// custom_ticket / exp / sig / reusable 一律为 null（m.java:22-25 走 D(str,str2,str3,str4,str5,null,null,null,null)），
    /// 而 JSON 助手对 null 是「删键」。因此这里把票据组置空，由 push_custom_ticket_group 跳过。
    pub fn from_challenge(challenge: &crate::model::HumanChallenge) -> Self {
        Self {
            custom_ticket: String::new(),
            exp: 0,
            sig: String::new(),
            reusable: false,
            need_real_captcha: true,
            ticket: challenge.ticket.clone(),
            randstr: challenge.token.clone(),
        }
    }

    /// 写 custom_ticket / exp / sig / reusable 四个字段。
    ///
    /// 只有真的拿到票据（custom_ticket 非空）才写：挑战通过后的那一跳
    /// custom_ticket 是 null，官方客户端不会发这四个键（m.java:21-25）。
    fn push_custom_ticket_group(&self, out: &mut String) {
        if self.custom_ticket.is_empty() {
            return;
        }
        push_field(out, "custom_ticket", &self.custom_ticket, true);
        push_raw(out, "exp", &self.exp.to_string(), true);
        push_field(out, "sig", &self.sig, true);
        push_raw(
            out,
            "reusable",
            if self.reusable { "true" } else { "false" },
            true,
        );
    }
}

/// 登录成功后服务端返回的凭据。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct LoginResponse {
    pub token: String,
    pub user_name: String,
    pub uid: String,
}

impl LoginRequest {
    /// 只用账号密码构造。
    pub fn password_only(account: impl Into<String>, password: impl Into<String>) -> Self {
        Self {
            account: account.into(),
            password: password.into(),
            two_factor_passcode: None,
            captcha: None,
        }
    }

    /// 构造请求体 JSON。
    ///
    /// 字段顺序与客户端一致：userName、password、（tfPasscode）、（custom_ticket、
    /// exp、sig、reusable、ticket、randstr）。顺序不影响 JSON 语义，但保持与
    /// 客户端一致便于比对抓包。
    ///
    /// 注意：userName 与 password **只做 Base64，不做哈希**。
    /// 证据：connection/w.java 用 `nutstore.android.utils.y.H(str)`，
    /// 该方法即 Base64（utils/y.java:124-126）。
    pub fn body(&self) -> String {
        let mut out = String::from("{");
        push_field(
            &mut out,
            "userName",
            &base64::encode_str(&self.account),
            false,
        );
        push_field(
            &mut out,
            "password",
            &base64::encode_str(&self.password),
            true,
        );
        if let Some(code) = self
            .two_factor_passcode
            .as_deref()
            .filter(|v| !v.is_empty())
        {
            // 客户端只在非空时才写这个字段。
            push_field(&mut out, "tfPasscode", code, true);
        }
        self.push_captcha(&mut out);
        out.push('}');
        out
    }

    /// 票据字段：只有真的取到票据时才写。
    ///
    /// 证据：connection/w.java 有两条构造路径。带票据的 10 参重载
    /// (w.java:171-196) 把 custom_ticket / exp / sig / reusable / ticket /
    /// randstr 一并写入；不带票据的 4 参重载 (w.java:198-210) 只写
    /// userName / password / tfPasscode，这几个键根本不出现。
    /// 早先版本无条件发空串票据，被服务端判成 IllegalArgument
    /// (custom_ticket is blank)，本轮真实登录失败即源于此。
    fn push_captcha(&self, out: &mut String) {
        let Some(ticket) = self.captcha.as_ref() else {
            return;
        };
        ticket.push_custom_ticket_group(out);
        // ticket / randstr 只在网页验证码挑战后才有值；官方 10 参重载传 null，
        // JSON 助手对 null 是「删掉这个键」，所以空值也照做。
        if !ticket.ticket.is_empty() {
            push_field(out, "ticket", &ticket.ticket, true);
        }
        if !ticket.randstr.is_empty() {
            push_field(out, "randstr", &ticket.randstr, true);
        }
    }

    /// 构造 HTTP 请求。
    ///
    /// 请求头按客户端行为：Content-Type 为 application/json; charset=UTF-8，
    /// 带 User-Agent 与 Accept-Language。
    /// 证据：connection/w.java 的 D(w, str) 里 setContentType("application/json; charset=UTF-8")。
    pub fn to_http(&self, host: &str, user_agent: &str, accept_language: &str) -> HttpRequest {
        HttpRequest {
            method: HttpMethod::Post,
            url: format!("https://{host}{PATH_LOGIN}"),
            headers: vec![
                (
                    "Content-Type".to_string(),
                    "application/json; charset=UTF-8".to_string(),
                ),
                ("User-Agent".to_string(), user_agent.to_string()),
                ("Accept-Language".to_string(), accept_language.to_string()),
            ],
            body: Some(RequestBody::Bytes(self.body().into_bytes())),
        }
    }
}

fn push_field(out: &mut String, key: &str, value: &str, comma: bool) {
    if comma {
        out.push(',');
    }
    push_raw(out, key, &json::escape_string(value), false);
}

fn push_raw(out: &mut String, key: &str, raw_value: &str, comma: bool) {
    if comma {
        out.push(',');
    }
    out.push('"');
    out.push_str(key);
    out.push_str("\":");
    out.push_str(raw_value);
}

/// 登录取人机验证票据的请求。
///
/// 证据：connection/w.java:332-343 把账号原文放进查询参数 un 后发 GET。
/// 组合关系见 fragment/bi.java:31-35：先取票据，再把 custom_ticket / exp /
/// sig / reusable 塞进 loginV2 的请求体。
pub fn captcha_request(
    host: &str,
    account: &str,
    user_agent: &str,
    accept_language: &str,
) -> HttpRequest {
    let query = format!("un={}", crate::nutstore_files::percent_encode(account));
    HttpRequest {
        method: HttpMethod::Get,
        url: format!("https://{host}{PATH_LOGIN_CAPTCHA}?{query}"),
        headers: vec![
            ("User-Agent".to_string(), user_agent.to_string()),
            ("Accept-Language".to_string(), accept_language.to_string()),
        ],
        body: None,
    }
}

/// 解析票据响应。
///
/// 字段来自 connection/CaptchaResponse.java:7-13 的 Gson 注解与字段名：
/// custom_ticket / exp / sig / reusable / needRealCaptcha。
/// ticket 与 randstr 只在网页验证码挑战后回填，这里保持为空。
pub fn parse_captcha_response(status: u16, body: &[u8]) -> Result<CaptchaTicket, NetdiskError> {
    let text = String::from_utf8_lossy(body);
    if status >= 400 {
        return Err(map_error_response(status, &text));
    }
    let parsed = json::parse(&text).map_err(|err| NetdiskError::Internal {
        detail: format!("取人机验证票据的响应不是合法 JSON：{err}"),
    })?;
    let field = |name: &str| {
        parsed
            .get(name)
            .and_then(|value| value.as_str())
            .unwrap_or_default()
            .to_string()
    };
    Ok(CaptchaTicket {
        custom_ticket: field("custom_ticket"),
        exp: parsed
            .get("exp")
            .and_then(|value| value.as_i64())
            .unwrap_or(0),
        sig: field("sig"),
        reusable: parsed
            .get("reusable")
            .and_then(|value| value.as_bool())
            .unwrap_or(false),
        need_real_captcha: parsed
            .get("needRealCaptcha")
            .and_then(|value| value.as_bool())
            .unwrap_or(false),
        ticket: String::new(),
        randstr: String::new(),
    })
}

/// 构造 User-Agent。
pub fn user_agent(os_release: &str, device_model: &str, app_version: &str) -> String {
    format!("{UA_PREFIX}-{os_release}-{device_model}-{app_version}")
}

/// 构造 Authorization 头。
///
/// 格式 `Base64(userName)-Base64(machineName):token`：前两段走 Base64，
/// 第三段是 token 明文。
///
/// 证据（静态读取反编译产物）：`connection/i.java:1291-1293` 的 `h()`
/// 返回 `utils.y.H(zl.E()) + "-" + utils.y.H(zl.d()) + ":" + zl.H()`；
/// `zl.E()` 是 userName（`zl.java:177-182`，为空才回落 login_name），
/// `zl.d()` 是 machine_name（`zl.java:188-190`），
/// `zl.H()` 是 token（`zl.java:196-198`），`utils.y.H` 是标准 Base64
/// （`utils/y.java:124-126`）。
pub fn authorization(user_name: &str, machine_name: &str, token: &str) -> String {
    format!(
        "{}-{}:{}",
        base64::encode_str(user_name),
        base64::encode_str(machine_name),
        token
    )
}

/// 解析登录响应。
///
/// 成功响应的字段来自 NutstoreRequestHelper$LoginSignupResponse.injectJson：
/// token / userName / uid（uid 的 JSON 键取自 UserInfo.UID）。
pub fn parse_login_response(status: u16, body: &[u8]) -> Result<LoginResponse, NetdiskError> {
    let text = String::from_utf8_lossy(body);
    if status >= 400 {
        return Err(map_error_response(status, &text));
    }
    let parsed = json::parse(&text).map_err(|err| NetdiskError::Internal {
        detail: format!("登录响应不是合法 JSON：{err}"),
    })?;
    let token = parsed
        .get("token")
        .and_then(|v| v.as_str())
        .unwrap_or_default();
    if token.is_empty() {
        return Err(NetdiskError::Internal {
            detail: "登录响应缺少 token".to_string(),
        });
    }
    Ok(LoginResponse {
        token: token.to_string(),
        user_name: parsed
            .get("userName")
            .and_then(|v| v.as_str())
            .unwrap_or_default()
            .to_string(),
        uid: parsed
            .get("uid")
            .and_then(|v| v.as_str())
            .unwrap_or_default()
            .to_string(),
    })
}

/// 错误码分类标签。
///
/// 用「查表 + 单一映射函数」而不是一个大 match：圈复杂度不随码表增长，
/// 新增错误码只改表、不改控制流。
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(usize)]
enum Envelope {
    Auth,
    Expired,
    Verify,
    Traffic,
    Disabled,
    Unavailable,
}

/// 服务端错误码 → 分类。码表来自 RequestException 的常量声明。
const ENVELOPE_CODES: [(&str, Envelope); 13] = [
    ("AuthenticationFailed", Envelope::Auth),
    ("NoSuchUser", Envelope::Auth),
    ("UnAuthorized", Envelope::Auth),
    ("AccountExpired", Envelope::Expired),
    ("NeedTwoFactorsAuthentication", Envelope::Verify),
    ("NeedSetupTwoFactorsAuth", Envelope::Verify),
    ("NeedSmsAuthentication", Envelope::Verify),
    ("NeedWechatAuthentication", Envelope::Verify),
    ("TwoFactorsAuthenticationFailed", Envelope::Verify),
    ("BlockedTemporarily", Envelope::Traffic),
    ("TrafficRateExhausted", Envelope::Traffic),
    ("DisabledByTeamAdmin", Envelope::Disabled),
    ("ServiceUnAvailable", Envelope::Unavailable),
];

/// 查表得到分类标签。
fn envelope_kind(code: &str) -> Option<Envelope> {
    ENVELOPE_CODES
        .iter()
        .find(|(known, _)| *known == code)
        .map(|(_, kind)| *kind)
}

/// 从响应体里取错误信封的两个字段。信封缺失时两者都是空串。
pub(crate) fn error_envelope(text: &str) -> (String, String) {
    let Ok(parsed) = json::parse(text) else {
        return (String::new(), String::new());
    };
    let field = |name: &str| {
        parsed
            .get(name)
            .and_then(|v| v.as_str())
            .unwrap_or_default()
            .to_string()
    };
    (field("errorCode"), field("detailMsg"))
}

/// 已识别的错误码 → 统一错误。六个分类各对应一个分支。
///
/// 统一错误模型里 RateLimited 只带 retry_after_ms、不带文本字段（见
/// rust/core/src/error.rs，改动它会破坏既有 UniFFI 契约），所以该分支不使用
/// text；服务端给的重试间隔静态证据里没有，填 0 表示未知。
fn map_known_error(code: &str, detail: &str, kind: Envelope) -> NetdiskError {
    let text = describe(code, detail, fallback_message(kind));
    match kind {
        Envelope::Traffic => NetdiskError::RateLimited { retry_after_ms: 0 },
        Envelope::Auth | Envelope::Disabled => NetdiskError::AuthFailed { detail: text },
        Envelope::Expired => NetdiskError::InvalidSession { detail: text },
        Envelope::Verify => NetdiskError::HumanVerificationRequired { detail: text },
        Envelope::Unavailable => NetdiskError::Network { detail: text },
    }
}

/// 每类错误的兜底说明（服务端没给 detailMsg 时用）。
fn fallback_message(kind: Envelope) -> &'static str {
    FALLBACK_MESSAGES[kind as usize]
}

/// 兜底说明表，索引与 [`Envelope`] 的判别值一致。
const FALLBACK_MESSAGES: [&str; 6] = [
    "账号或密码不正确",
    "登录状态已失效",
    "服务端要求额外验证",
    "请求过于频繁",
    "账号被团队管理员禁用",
    "服务端暂时不可用",
];

/// 把 HTTP 错误响应映射成统一错误分类。
///
/// 错误信封字段来自 RequestException.ErrorDetail.injectJson：errorCode / detailMsg / payload。
/// 错误码常量来自 RequestException（ACCOUNT_EXPIRED 等）。
pub(crate) fn map_error_response(status: u16, text: &str) -> NetdiskError {
    let (code, detail) = error_envelope(text);
    if code.is_empty() {
        return NetdiskError::Internal {
            detail: format!("服务端返回 HTTP {status}，响应体没有错误信封"),
        };
    }
    // IllegalArgument 是通用参数错误（RequestException.java:20），不属六类
    // 认证/风控语义，单列一支映射成参数错误，让调用方能看见服务端的原话。
    // 不收进 ENVELOPE_CODES：多一个 match 分支会把 map_known_error 的圈
    // 复杂度推过门禁阈值 6。
    if code == "IllegalArgument" {
        return NetdiskError::invalid_argument(describe(&code, &detail, "服务端拒绝了请求参数"));
    }
    match envelope_kind(&code) {
        Some(kind) => map_known_error(&code, &detail, kind),
        None => NetdiskError::Internal {
            detail: describe(&code, &detail, "未识别的服务端错误"),
        },
    }
}

pub(crate) fn describe(code: &str, detail: &str, fallback: &str) -> String {
    if detail.is_empty() {
        format!("{fallback}（{code}）")
    } else {
        format!("{fallback}（{code}：{detail}）")
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn password_is_base64_encoded_and_never_hashed() {
        // 虚构账号；断言 Base64("alpha-pass-123") 与 Base64("alpha@example.test")。
        let request = LoginRequest::password_only("alpha@example.test", "alpha-pass-123");
        let body = request.body();
        assert!(
            body.contains("\"userName\":\"YWxwaGFAZXhhbXBsZS50ZXN0\""),
            "{body}"
        );
        assert!(
            body.contains("\"password\":\"YWxwaGEtcGFzcy0xMjM=\""),
            "{body}"
        );
    }

    #[test]
    fn body_omits_two_factor_passcode_when_empty() {
        let mut request = LoginRequest::password_only("u", "p");
        assert!(!request.body().contains("tfPasscode"));
        request.two_factor_passcode = Some("123456".to_string());
        assert!(request.body().contains("\"tfPasscode\":\"123456\""));
    }

    #[test]
    fn body_omits_the_captcha_group_when_there_is_no_ticket() {
        // 官方不带票据的 4 参重载（w.java:198-210）根本不写这组字段。
        // 早先版本无条件发空串票据，服务端回
        // IllegalArgument（custom_ticket is blank），真实登录因此失败。
        let body = LoginRequest::password_only("u", "p").body();
        for key in [
            "custom_ticket",
            "exp",
            "sig",
            "reusable",
            "ticket",
            "randstr",
        ] {
            assert!(!body.contains(key), "不应出现字段 {key}：{body}");
        }
    }

    #[test]
    fn body_carries_the_captcha_group_only_when_a_ticket_exists() {
        let mut request = LoginRequest::password_only("u", "p");
        request.captcha = Some(CaptchaTicket {
            custom_ticket: "ct-1".to_string(),
            exp: 1700000000,
            sig: "sig-1".to_string(),
            reusable: true,
            ..CaptchaTicket::default()
        });
        let body = request.body();
        assert!(body.contains("\"custom_ticket\":\"ct-1\""), "{body}");
        assert!(body.contains("\"exp\":1700000000"), "{body}");
        assert!(body.contains("\"sig\":\"sig-1\""), "{body}");
        assert!(body.contains("\"reusable\":true"), "{body}");
        // 没有挑战票据时 ticket / randstr 不出现。
        assert!(!body.contains("\"ticket\":"), "{body}");
        assert!(!body.contains("randstr"), "{body}");
    }

    #[test]
    fn request_targets_the_documented_endpoint() {
        let request = LoginRequest::password_only("u", "p");
        let http = request.to_http(DEFAULT_HOST, &user_agent("14", "Pixel", "4.26.5"), "zh_CN");
        assert_eq!(http.method, HttpMethod::Post);
        assert_eq!(http.url, "https://app.jianguoyun.com/mcmd/loginV2");
        assert_eq!(
            http.header("content-type"),
            Some("application/json; charset=UTF-8")
        );
        assert_eq!(
            http.header("User-Agent"),
            Some("NutstoreApp-Android-14-Pixel-4.26.5")
        );
    }

    #[test]
    fn authorization_matches_client_format() {
        // Base64("alice")="YWxpY2U="；Base64("machine-1")="bWFjaGluZS0x"；
        // 第三段是 token 明文，不做 Base64。
        assert_eq!(
            authorization("alice", "machine-1", "tok"),
            "YWxpY2U=-bWFjaGluZS0x:tok"
        );
    }

    #[test]
    fn authorization_keeps_the_token_in_plain_text() {
        // token 若被 Base64 会变成 dG9r；这里锁死它原样出现。
        let header = authorization("alice", "machine-1", "tok");
        assert!(header.ends_with(":tok"));
        assert!(!header.contains("dG9r"));
    }

    #[test]
    fn base64_keeps_rfc4648_padding() {
        // 客户端用的 Base64Coder（common/za.java）保留 "=" 填充，这里必须一致。
        assert_eq!(base64::encode_str("42"), "NDI=");
        assert_eq!(base64::encode_str("abc"), "YWJj");
    }

    #[test]
    fn parses_successful_login_response() {
        let body = br#"{"token":"tok-1","userName":"alice","uid":"42"}"#;
        let parsed = parse_login_response(200, body).expect("应解析成功");
        assert_eq!(parsed.token, "tok-1");
        assert_eq!(parsed.user_name, "alice");
        assert_eq!(parsed.uid, "42");
    }

    #[test]
    fn maps_authentication_failure() {
        let body =
            br#"{"errorCode":"AuthenticationFailed","detailMsg":"bad password","payload":null}"#;
        match parse_login_response(400, body) {
            Err(NetdiskError::AuthFailed { detail }) => {
                assert!(detail.contains("AuthenticationFailed"), "{detail}");
                assert!(detail.contains("bad password"), "{detail}");
            }
            other => panic!("应映射为 AuthFailed，实际 {other:?}"),
        }
    }

    #[test]
    fn maps_two_factor_requirement_to_human_verification() {
        let body = br#"{"errorCode":"NeedTwoFactorsAuthentication","detailMsg":"","payload":null}"#;
        assert!(matches!(
            parse_login_response(400, body),
            Err(NetdiskError::HumanVerificationRequired { .. })
        ));
    }

    #[test]
    fn maps_account_expired_to_invalid_session() {
        let body = br#"{"errorCode":"AccountExpired","detailMsg":"","payload":null}"#;
        assert!(matches!(
            parse_login_response(401, body),
            Err(NetdiskError::InvalidSession { .. })
        ));
    }

    #[test]
    fn response_without_token_is_internal_error() {
        assert!(matches!(
            parse_login_response(200, br#"{"userName":"alice"}"#),
            Err(NetdiskError::Internal { .. })
        ));
    }

    #[test]
    fn non_json_success_body_is_internal_error() {
        assert!(matches!(
            parse_login_response(200, b"<html>oops</html>"),
            Err(NetdiskError::Internal { .. })
        ));
    }

    #[test]
    fn maps_traffic_errors_to_rate_limited() {
        // 两个流量类错误码都映射到 RateLimited；该变体没有文本字段，
        // 只断言重试间隔取未知值 0。
        for code in ["BlockedTemporarily", "TrafficRateExhausted"] {
            let body = format!(r#"{{"errorCode":"{code}","detailMsg":"slow down"}}"#);
            match parse_login_response(429, body.as_bytes()) {
                Err(NetdiskError::RateLimited { retry_after_ms }) => {
                    assert_eq!(retry_after_ms, 0, "{code} 的重试间隔应为未知 0");
                }
                other => panic!("{code} 应映射为 RateLimited，实际 {other:?}"),
            }
        }
    }

    #[test]
    fn maps_team_disabled_to_auth_failed() {
        let body = br#"{"errorCode":"DisabledByTeamAdmin","detailMsg":""}"#;
        assert!(matches!(
            parse_login_response(403, body),
            Err(NetdiskError::AuthFailed { .. })
        ));
    }

    #[test]
    fn maps_service_unavailable_to_network() {
        let body = br#"{"errorCode":"ServiceUnAvailable","detailMsg":""}"#;
        assert!(matches!(
            parse_login_response(503, body),
            Err(NetdiskError::Network { .. })
        ));
    }

    #[test]
    fn unrecognized_error_code_is_internal() {
        let body = br#"{"errorCode":"SomethingBrandNew","detailMsg":"x"}"#;
        assert!(matches!(
            parse_login_response(400, body),
            Err(NetdiskError::Internal { .. })
        ));
    }

    #[test]
    fn error_envelope_without_fields_falls_back_to_defaults() {
        // 空信封：两个字段都取不到，走兜底文案。
        let body = br#"{"unexpected":1}"#;
        match parse_login_response(400, body) {
            Err(NetdiskError::Internal { detail }) => {
                assert!(detail.contains("没有错误信封"), "{detail}");
            }
            other => panic!("应映射为 Internal，实际 {other:?}"),
        }
    }
}
