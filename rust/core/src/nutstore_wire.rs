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
use crate::http::{HttpMethod, HttpRequest};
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
/// 没有票据时按客户端行为省略 tfPasscode，其余字段发空值。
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
    /// ticket / randstr：腾讯验证码的回传字段，没有时为空。
    pub ticket: String,
    pub randstr: String,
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
    /// 字段顺序与客户端一致：userName、password、（tfPasscode）、custom_ticket、
    /// exp、sig、reusable、ticket、randstr。顺序不影响 JSON 语义，但保持与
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
        let empty = CaptchaTicket::default();
        let ticket = self.captcha.as_ref().unwrap_or(&empty);
        push_field(&mut out, "custom_ticket", &ticket.custom_ticket, true);
        push_raw(&mut out, "exp", &ticket.exp.to_string(), true);
        push_field(&mut out, "sig", &ticket.sig, true);
        push_raw(
            &mut out,
            "reusable",
            if ticket.reusable { "true" } else { "false" },
            true,
        );
        push_field(&mut out, "ticket", &ticket.ticket, true);
        push_field(&mut out, "randstr", &ticket.randstr, true);
        out.push('}');
        out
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
            body: Some(self.body().into_bytes()),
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

/// 构造 User-Agent。
pub fn user_agent(os_release: &str, device_model: &str, app_version: &str) -> String {
    format!("{UA_PREFIX}-{os_release}-{device_model}-{app_version}")
}

/// 构造 Authorization 头。
///
/// 格式 `Base64(token)-Base64(uid):userName`，uid 与 token 都做 Base64，
/// userName 明文。证据：HttpConfig.getAuthorization 的 String.format("%s-%s:%s", ...)，
/// 前两个实参走 utils.y.H（Base64），第三个直接拼。
pub fn authorization(token: &str, uid: &str, user_name: &str) -> String {
    format!(
        "{}-{}:{}",
        base64::encode_str(token),
        base64::encode_str(uid),
        user_name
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

/// 把 HTTP 错误响应映射成统一错误分类。
///
/// 错误信封字段来自 RequestException.ErrorDetail.injectJson：errorCode / detailMsg / payload。
/// 错误码常量来自 RequestException（ACCOUNT_EXPIRED 等）。
fn map_error_response(status: u16, text: &str) -> NetdiskError {
    let parsed = json::parse(text).ok();
    let code = parsed
        .as_ref()
        .and_then(|v| v.get("errorCode"))
        .and_then(|v| v.as_str())
        .unwrap_or_default();
    let detail = parsed
        .as_ref()
        .and_then(|v| v.get("detailMsg"))
        .and_then(|v| v.as_str())
        .unwrap_or_default();
    match code {
        "AuthenticationFailed" | "NoSuchUser" | "UnAuthorized" => NetdiskError::AuthFailed {
            detail: describe(code, detail, "账号或密码不正确"),
        },
        "AccountExpired" => NetdiskError::InvalidSession {
            detail: describe(code, detail, "登录状态已失效"),
        },
        "NeedTwoFactorsAuthentication"
        | "NeedSetupTwoFactorsAuth"
        | "NeedSmsAuthentication"
        | "NeedWechatAuthentication"
        | "TwoFactorsAuthenticationFailed" => NetdiskError::HumanVerificationRequired {
            detail: describe(code, detail, "服务端要求额外验证"),
        },
        // 统一错误模型里 RateLimited 只带 retry_after_ms、不带文本字段
        // （见 rust/core/src/error.rs，改动它会破坏既有 UniFFI 契约），
        // 所以这里不传 detail；服务端给的重试间隔静态证据里没有，填 0 表示未知。
        "BlockedTemporarily" | "TrafficRateExhausted" => {
            NetdiskError::RateLimited { retry_after_ms: 0 }
        }
        "DisabledByTeamAdmin" => NetdiskError::AuthFailed {
            detail: describe(code, detail, "账号被团队管理员禁用"),
        },
        "ServiceUnAvailable" => NetdiskError::Network {
            detail: describe(code, detail, "服务端暂时不可用"),
        },
        "" => NetdiskError::Internal {
            detail: format!("服务端返回 HTTP {status}，响应体没有错误信封"),
        },
        other => NetdiskError::Internal {
            detail: describe(other, detail, "未识别的服务端错误"),
        },
    }
}

fn describe(code: &str, detail: &str, fallback: &str) -> String {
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
    fn body_always_carries_captcha_fields_even_without_ticket() {
        let request = LoginRequest::password_only("u", "p");
        let body = request.body();
        for key in [
            "custom_ticket",
            "exp",
            "sig",
            "reusable",
            "ticket",
            "randstr",
        ] {
            assert!(body.contains(key), "缺少字段 {key}：{body}");
        }
        assert!(body.contains("\"exp\":0"));
        assert!(body.contains("\"reusable\":false"));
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
        // Base64("tok")="dG9r"；Base64("42")="NDI="（2 字节补一个 =）。
        // uid 与 token 都带填充，userName 明文。
        assert_eq!(authorization("tok", "42", "alice"), "dG9r-NDI=:alice");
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
}
