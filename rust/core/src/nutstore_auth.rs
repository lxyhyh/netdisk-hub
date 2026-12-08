//! 坚果云 Provider 的认证状态机（离线实现，不联网）。
//!
//! 边界（对应 T-201 的约束）：
//! - 协议细节全部留在 Rust，Kotlin 只看到通用 `NetdiskClient` / 不透明 `Session`；
//! - 这里**不注册**到 `provider_ids()` / `NetdiskClient::new`，因为那会改变
//!   UniFFI 对外接口面并连带要求更新既有 22 条仪器测试断言；
//!   注册是后续单独一步（本文件因此是纯 Rust 内部模块，可独立测试）。
//! - 没有任何真实网络调用：`HttpTransport` 由调用方注入，测试用
//!   [`crate::http::RecordingTransport`] 回放脱敏固定响应。
//! - 凭据只在结构体内部保存，`Debug` 实现显式脱敏，避免日志泄漏。

use std::fmt;
use std::sync::Arc;

use crate::error::NetdiskError;
use crate::http::{HttpRequest, HttpResponse, HttpTransport};
use crate::model::AuthInput;
use crate::nutstore_profile::NutstoreProfile;
use crate::nutstore_wire::{self, CaptchaTicket, LoginRequest, LoginResponse};

/// 认证后的会话凭据。
///
/// **不实现 `Debug` 派生**：见下面手写的 `Debug`，token 只显示长度。
#[derive(Clone, PartialEq, Eq)]
pub struct NutstoreCredentials {
    pub token: String,
    pub user_name: String,
    pub uid: String,
    /// 客户端自己生成的设备名，服务端只用它做展示与并发冲突提示。
    ///
    /// 它参与 Authorization 前两段的 Base64（见 nutstore_wire::authorization），
    /// 因此必须随凭据一起保存，不能登录后丢掉。
    pub machine_name: String,
}

impl fmt::Debug for NutstoreCredentials {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("NutstoreCredentials")
            .field("user_name", &self.user_name)
            .field("uid", &self.uid)
            .field("machine_name", &self.machine_name)
            .field("token_len", &self.token.len())
            .finish_non_exhaustive()
    }
}

/// 认证状态。
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum AuthState {
    /// 尚未登录。
    Anonymous,
    /// 已登录，持有凭据。
    LoggedIn(NutstoreCredentials),
}

impl AuthState {
    /// 是否已登录。
    pub fn is_logged_in(&self) -> bool {
        matches!(self, Self::LoggedIn(_))
    }

    /// 取凭据；未登录返回 None。
    pub fn credentials(&self) -> Option<&NutstoreCredentials> {
        match self {
            Self::LoggedIn(creds) => Some(creds),
            Self::Anonymous => None,
        }
    }
}

/// 坚果云 Adapter（认证部分）。
pub struct NutstoreAuth {
    transport: Arc<dyn HttpTransport>,
    host: String,
    /// 官方客户端环境画像：UA / Accept-Language / machine_name 的唯一来源。
    ///
    /// 早先这里是三个独立字符串字段，默认值分别是写死的
    /// android / netdiskhub / 0.0.0 与 netdiskhub-android。
    /// 那些占位值会让服务端识别出「不是官方客户端」，已全部移除：
    /// 现在没有真实环境就构造不出 Adapter（见 crate::client_env::ClientEnv::validate）。
    profile: NutstoreProfile,
    state: AuthState,
}

impl NutstoreAuth {
    /// 用注入的传输层与官方环境画像构造。
    pub fn new(transport: Arc<dyn HttpTransport>, profile: NutstoreProfile) -> Self {
        Self {
            transport,
            host: nutstore_wire::DEFAULT_HOST.to_string(),
            profile,
            state: AuthState::Anonymous,
        }
    }

    /// 覆盖服务地址（企业版/自建域名场景；默认 app.jianguoyun.com）。
    pub fn with_host(mut self, host: impl Into<String>) -> Self {
        self.host = host.into();
        self
    }

    /// 当前认证状态。
    pub fn state(&self) -> &AuthState {
        &self.state
    }

    /// 退出登录：清空内部凭据。
    pub fn sign_out(&mut self) {
        self.state = AuthState::Anonymous;
    }

    /// 用统一认证输入登录。
    ///
    /// 支持密码与两步验证码；短信/扫码路径在坚果云的静态证据里不完整，
    /// 这里明确返回 `Unsupported`，不猜协议。
    pub fn connect(&mut self, auth: &AuthInput) -> Result<(), NetdiskError> {
        match auth {
            AuthInput::Password { account, password } => {
                self.connect_with_password(account, password, None, None)
            }
            AuthInput::SmsCode { .. } | AuthInput::ScanCode { .. } => {
                Err(NetdiskError::Unsupported {
                    detail: format!(
                        "坚果云的 {} 登录在静态证据里未还原完整协议，暂不支持",
                        auth.redacted_kind()
                    ),
                })
            }
        }
    }

    /// 账号密码登录（可带两步验证码与人机验证票据）。
    pub fn connect_with_password(
        &mut self,
        account: &str,
        password: &str,
        two_factor_passcode: Option<&str>,
        captcha: Option<CaptchaTicket>,
    ) -> Result<(), NetdiskError> {
        if account.is_empty() || password.is_empty() {
            return Err(NetdiskError::InvalidArgument {
                detail: "账号与密码都不能为空".to_string(),
            });
        }
        let request = self.build_login_request(account, password, two_factor_passcode, captcha)?;
        let parsed = self.post_login(&request)?;
        self.remember(account, parsed);
        Ok(())
    }

    /// 组装登录请求：没有现成票据时先去取一张。
    fn build_login_request(
        &self,
        account: &str,
        password: &str,
        two_factor_passcode: Option<&str>,
        captcha: Option<CaptchaTicket>,
    ) -> Result<LoginRequest, NetdiskError> {
        let mut request = LoginRequest::password_only(account, password);
        request.two_factor_passcode = two_factor_passcode.map(|v| v.to_string());
        request.captcha = match captcha {
            Some(ticket) => Some(ticket),
            None => self.fetch_captcha(account)?,
        };
        Ok(request)
    }

    /// 发出登录请求并解析响应；不改内部状态。
    fn post_login(&self, request: &LoginRequest) -> Result<LoginResponse, NetdiskError> {
        let http: HttpRequest = request.to_http(
            &self.host,
            &self.profile.user_agent,
            &self.profile.accept_language,
        );
        let response: HttpResponse = self.transport.execute(&http)?;
        nutstore_wire::parse_login_response(response.status, &response.body)
    }

    /// 登录成功后记下凭据。
    /// 服务端没回 userName 时用请求里的账号兜底（客户端同样行为）。
    fn remember(&mut self, account: &str, parsed: LoginResponse) {
        let user_name = if parsed.user_name.is_empty() {
            account.to_string()
        } else {
            parsed.user_name
        };
        self.state = AuthState::LoggedIn(NutstoreCredentials {
            token: parsed.token,
            user_name,
            uid: parsed.uid,
            machine_name: self.profile.machine_name.clone(),
        });
    }

    /// 登录前先取人机验证票据。
    ///
    /// 顺序照官方客户端：fragment/bi.java:31-35 先 GET getLoginCaptchaV2 拿票据，
    /// 再把 custom_ticket / exp / sig / reusable 塞进 loginV2 的请求体。
    /// 票据查询参数里的账号是**原文**（w.java:332-343 直接 URLEncoder 后放进 un），
    /// 不是 Base64；Base64 只用于登录请求体。
    ///
    /// 三种结果：
    /// - 服务端要求网页验证码（needRealCaptcha=true）→ HumanVerificationRequired，
    ///   本项目禁 WebView，不伪造通过；
    /// - 拿到空票据 → 返回 None，走不带票据的 4 参登录路径；
    /// - 取票据本身 5xx → 也走不带票据的路径，与官方 catch 分支一致
    ///   （bi.java:36-42 只有 httpStatus >= 500 才回退，其余错误照常抛出）。
    fn fetch_captcha(&self, account: &str) -> Result<Option<CaptchaTicket>, NetdiskError> {
        let request = nutstore_wire::captcha_request(
            &self.host,
            account,
            &self.profile.user_agent,
            &self.profile.accept_language,
        );
        let response = self.transport.execute(&request)?;
        if response.status >= 500 {
            return Ok(None);
        }
        let ticket = nutstore_wire::parse_captcha_response(response.status, &response.body)?;
        if ticket.need_real_captcha {
            return Err(NetdiskError::HumanVerificationRequired {
                detail: "坚果云要求先完成网页人机验证才能登录".to_string(),
            });
        }
        if ticket.custom_ticket.is_empty() {
            return Ok(None);
        }
        Ok(Some(ticket))
    }

    /// 构造 Authorization 头；未登录返回 `InvalidSession`。
    pub fn authorization_header(&self) -> Result<String, NetdiskError> {
        let creds = self
            .state
            .credentials()
            .ok_or_else(|| NetdiskError::InvalidSession {
                detail: "尚未登录".to_string(),
            })?;
        Ok(nutstore_wire::authorization(
            &creds.user_name,
            &creds.machine_name,
            &creds.token,
        ))
    }

    /// 不带请求头（无 token）构造一个已登录的 Adapter，供文件接口测试用。
    pub fn with_credentials_for_test(
        transport: Arc<dyn HttpTransport>,
        profile: NutstoreProfile,
        credentials: NutstoreCredentials,
    ) -> Self {
        let mut adapter = Self::new(transport, profile);
        adapter.state = AuthState::LoggedIn(credentials);
        adapter
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::http::{FailingTransport, RecordingTransport};

    /// 票据响应的最小合法形态：有票据、不要求网页验证码。
    fn captcha_body() -> String {
        r#"{"custom_ticket":"ct-1","exp":1700000000,"sig":"sig-1","reusable":false,"needRealCaptcha":false}"#
            .to_string()
    }

    /// 登录两跳：先取票据，再 POST 登录。responses 里只写登录的一次响应。
    fn adapter(login: Vec<HttpResponse>) -> NutstoreAuth {
        let mut responses = vec![HttpResponse::ok(captcha_body())];
        responses.extend(login);
        NutstoreAuth::new(Arc::new(RecordingTransport::new(responses)), profile())
    }

    /// 测试用官方环境画像：真机参数取自 Android 侧读取的同一套字段。
    fn profile() -> crate::nutstore_profile::NutstoreProfile {
        let env = crate::client_env::ClientEnv {
            os_release: "14".to_string(),
            sdk_int: 34,
            device_model: "Pixel 8".to_string(),
            device_manufacturer: "Google".to_string(),
            device_brand: "google".to_string(),
            locale_language: "zh".to_string(),
            locale_country: "CN".to_string(),
            time_zone: "Asia/Shanghai".to_string(),
            machine_name: "bWFjaGluZS0x".to_string(),
        };
        crate::nutstore_profile::NutstoreProfile::from_env(&env).expect("测试环境必须合法")
    }

    fn adapter_with(responses: Vec<HttpResponse>) -> NutstoreAuth {
        NutstoreAuth::new(Arc::new(RecordingTransport::new(responses)), profile())
    }

    #[test]
    fn successful_login_stores_credentials_and_marks_state() {
        let auth = adapter(vec![HttpResponse::ok(
            br#"{"token":"tok-1","userName":"alice","uid":"42"}"#.to_vec(),
        )]);
        let mut auth = auth;
        auth.connect_with_password("alice@example.test", "alpha-pass-123", None, None)
            .expect("登录应成功");
        assert!(auth.state().is_logged_in());
        let creds = auth.state().credentials().expect("应有凭据");
        assert_eq!(creds.token, "tok-1");
        assert_eq!(creds.uid, "42");
    }

    #[test]
    fn authorization_header_is_built_from_stored_credentials() {
        let mut auth = adapter(vec![HttpResponse::ok(
            br#"{"token":"tok-1","userName":"alice","uid":"42"}"#.to_vec(),
        )]);
        auth.connect_with_password("alice@example.test", "alpha-pass-123", None, None)
            .expect("登录应成功");
        // Base64("alice")="YWxpY2U="；machine_name 来自环境画像；
        // token 明文出现在冒号后。
        assert_eq!(
            auth.authorization_header().expect("应能构造"),
            format!(
                "YWxpY2U=-{}:tok-1",
                crate::base64::encode_str(&profile().machine_name)
            )
        );
    }

    #[test]
    fn anonymous_adapter_cannot_build_authorization_header() {
        let auth = adapter(vec![]);
        assert!(matches!(
            auth.authorization_header(),
            Err(NetdiskError::InvalidSession { .. })
        ));
    }

    #[test]
    fn wrong_password_maps_to_auth_failed_and_keeps_state_anonymous() {
        let mut auth = adapter(vec![HttpResponse::with_status(
            400,
            br#"{"errorCode":"AuthenticationFailed","detailMsg":"bad","payload":null}"#.to_vec(),
        )]);
        let err = auth
            .connect_with_password("alice@example.test", "wrong", None, None)
            .expect_err("应失败");
        assert!(matches!(err, NetdiskError::AuthFailed { .. }));
        assert!(!auth.state().is_logged_in(), "失败后必须保持未登录");
    }

    #[test]
    fn two_factor_requirement_surfaces_human_verification() {
        let mut auth = adapter(vec![HttpResponse::with_status(
            400,
            br#"{"errorCode":"NeedTwoFactorsAuthentication","detailMsg":"","payload":null}"#
                .to_vec(),
        )]);
        let err = auth
            .connect_with_password("alice@example.test", "alpha-pass-123", None, None)
            .expect_err("应失败");
        assert!(matches!(
            err,
            NetdiskError::HumanVerificationRequired { .. }
        ));
    }

    #[test]
    fn sms_and_scan_login_are_explicitly_unsupported() {
        let mut auth = adapter(vec![]);
        let sms = AuthInput::SmsCode {
            phone: "13000000000".to_string(),
            code: "111111".to_string(),
            request_id: None,
        };
        assert!(matches!(
            auth.connect(&sms),
            Err(NetdiskError::Unsupported { .. })
        ));
        let scan = AuthInput::ScanCode {
            ticket: "t".to_string(),
        };
        assert!(matches!(
            auth.connect(&scan),
            Err(NetdiskError::Unsupported { .. })
        ));
    }

    #[test]
    fn empty_credentials_are_rejected_before_any_request() {
        let mut auth = adapter(vec![]);
        assert!(matches!(
            auth.connect_with_password("", "x", None, None),
            Err(NetdiskError::InvalidArgument { .. })
        ));
    }

    #[test]
    fn network_failure_is_classified_as_network_error() {
        let transport: Arc<dyn HttpTransport> = Arc::new(FailingTransport::new("超时"));
        let mut auth = NutstoreAuth::new(transport, profile());
        assert!(matches!(
            auth.connect_with_password("alice@example.test", "alpha-pass-123", None, None),
            Err(NetdiskError::Network { .. })
        ));
    }

    #[test]
    fn sign_out_clears_credentials() {
        let mut auth = adapter(vec![HttpResponse::ok(
            br#"{"token":"tok-1","userName":"alice","uid":"42"}"#.to_vec(),
        )]);
        auth.connect_with_password("alice@example.test", "alpha-pass-123", None, None)
            .expect("登录应成功");
        auth.sign_out();
        assert!(!auth.state().is_logged_in());
        assert!(auth.authorization_header().is_err());
    }

    #[test]
    fn credentials_debug_does_not_leak_token() {
        let creds = NutstoreCredentials {
            token: "super-secret-token-value".to_string(),
            user_name: "alice".to_string(),
            uid: "42".to_string(),
            machine_name: "machine-1".to_string(),
        };
        let rendered = format!("{creds:?}");
        assert!(!rendered.contains("super-secret-token-value"), "{rendered}");
        assert!(rendered.contains("token_len"), "{rendered}");
    }

    #[test]
    fn login_prefetches_a_captcha_ticket_and_carries_it_in_the_body() {
        let transport = Arc::new(RecordingTransport::new(vec![
            HttpResponse::ok(captcha_body()),
            HttpResponse::ok(br#"{"token":"tok-1","userName":"alice","uid":"42"}"#.to_vec()),
        ]));
        let mut auth = NutstoreAuth::new(transport.clone(), profile());
        auth.connect_with_password("alice@example.test", "alpha-pass-123", None, None)
            .expect("登录应成功");
        let requests = transport.recorded();
        assert_eq!(requests.len(), 2, "先取票据再登录");
        assert_eq!(requests[0].method.as_str(), "GET");
        assert_eq!(
            requests[0].url,
            "https://app.jianguoyun.com/mcmd/getLoginCaptchaV2?un=alice%40example.test"
        );
        let body = requests[1].body_text().expect("登录请求必须有 body");
        assert!(body.contains(r#""custom_ticket":"ct-1""#), "{body}");
        assert!(body.contains(r#""exp":1700000000"#), "{body}");
        assert!(body.contains(r#""sig":"sig-1""#), "{body}");
        assert!(body.contains(r#""reusable":false"#), "{body}");
        assert!(
            !body.contains(r#""ticket":"#),
            "没有挑战票据时不得写 ticket 键：{body}"
        );
    }

    #[test]
    fn empty_captcha_ticket_falls_back_to_the_plain_login_body() {
        let transport = Arc::new(RecordingTransport::new(vec![
            HttpResponse::ok(br#"{"custom_ticket":"","exp":0,"sig":"","reusable":false}"#.to_vec()),
            HttpResponse::ok(br#"{"token":"tok-1","userName":"alice","uid":"42"}"#.to_vec()),
        ]));
        let mut auth = NutstoreAuth::new(transport.clone(), profile());
        auth.connect_with_password("alice@example.test", "alpha-pass-123", None, None)
            .expect("登录应成功");
        let body = transport.recorded()[1]
            .body_text()
            .expect("登录请求必须有 body")
            .to_string();
        assert!(!body.contains("custom_ticket"), "{body}");
        assert!(
            body.contains(r#""userName":"YWxpY2VAZXhhbXBsZS50ZXN0""#),
            "{body}"
        );
    }

    #[test]
    fn web_captcha_demand_is_reported_without_attempting_a_login() {
        let transport = Arc::new(RecordingTransport::new(vec![HttpResponse::ok(
            br#"{"custom_ticket":"ct","needRealCaptcha":true}"#.to_vec(),
        )]));
        let mut auth = NutstoreAuth::new(transport.clone(), profile());
        let error = auth
            .connect_with_password("alice@example.test", "alpha-pass-123", None, None)
            .expect_err("要求网页验证码时必须明确失败");
        assert!(matches!(
            error,
            NetdiskError::HumanVerificationRequired { .. }
        ));
        assert_eq!(transport.request_count(), 1, "不得继续发登录请求");
    }

    #[test]
    fn captcha_failure_with_5xx_falls_back_to_the_plain_login() {
        let transport = Arc::new(RecordingTransport::new(vec![
            HttpResponse::with_status(503, b"oops".to_vec()),
            HttpResponse::ok(br#"{"token":"tok-1","userName":"alice","uid":"42"}"#.to_vec()),
        ]));
        let mut auth = NutstoreAuth::new(transport.clone(), profile());
        auth.connect_with_password("alice@example.test", "alpha-pass-123", None, None)
            .expect("取票据 5xx 时按官方行为回退");
        assert_eq!(transport.request_count(), 2);
    }

    #[test]
    fn captcha_failure_with_4xx_surfaces_the_error() {
        let transport = Arc::new(RecordingTransport::new(vec![HttpResponse::with_status(
            400,
            br#"{"errorCode":"IllegalArgument","detailMsg":"un is blank"}"#.to_vec(),
        )]));
        let mut auth = NutstoreAuth::new(transport.clone(), profile());
        let error = auth
            .connect_with_password("alice@example.test", "alpha-pass-123", None, None)
            .expect_err("4xx 必须直接失败");
        assert!(matches!(error, NetdiskError::InvalidArgument { .. }));
        assert_eq!(transport.request_count(), 1);
    }

    #[test]
    fn supplied_captcha_skips_the_prefetch_request() {
        let mut auth = adapter_with(vec![HttpResponse::ok(
            br#"{"token":"tok-1","userName":"alice","uid":"42"}"#.to_vec(),
        )]);
        let ticket = CaptchaTicket {
            custom_ticket: "ct-1".to_string(),
            exp: 1700000000,
            sig: "sig-1".to_string(),
            ..CaptchaTicket::default()
        };
        auth.connect_with_password("alice@example.test", "alpha-pass-123", None, Some(ticket))
            .expect("登录应成功");
        assert_eq!(
            auth.state().credentials().map(|c| c.token.as_str()),
            Some("tok-1")
        );
    }

    #[test]
    fn missing_user_name_falls_back_to_the_account() {
        // 服务端没回 userName 时，用请求里的账号名兜底（客户端同样行为）。
        let mut auth = adapter(vec![HttpResponse::ok(
            br#"{"token":"tok-1","uid":"42"}"#.to_vec(),
        )]);
        auth.connect_with_password("alice@example.test", "alpha-pass-123", None, None)
            .expect("登录应成功");
        let creds = auth.state().credentials().expect("应已登录");
        assert_eq!(creds.user_name, "alice@example.test");
        assert_eq!(creds.uid, "42");
    }
}
