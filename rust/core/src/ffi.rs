//! UniFFI 对外边界。
//!
//! 这一层只做「翻译」，不含任何逻辑：
//! - **不导出** [`ProviderBackend`] trait：UniFFI 0.32.2 虽能导出 trait，但那样会把
//!   实现细节漏进 Kotlin 接口。这里改用 `#[derive(uniffi::Object)]` 的句柄；
//! - [`Session`] 是不透明对象（opaque object），**Kotlin 拿不到里面的任何字符串**，
//!   明文 token / cookie 永远不会跨过这条边界；
//! - 所有方法都是纯转发，错误类型原样透出 [`NetdiskError`]。

use std::path::PathBuf;
use std::sync::Arc;

use crate::client_env::ClientEnv;
use crate::error::NetdiskError;
use crate::http::HttpTransport;
use crate::mock_alpha::MockAlpha;
use crate::mock_beta::MockBeta;
use crate::model::{
    AuthInput, ListOptions, Page, ProviderInfo, Quota, RemoteFile, RemotePath, Space, TransferOpts,
    TransferReport,
};
use crate::nutstore_backend::NutstoreBackend;
use crate::nutstore_profile::NutstoreProfile;
use crate::provider::{ProviderBackend, SessionContext};
use crate::ureq_transport::UreqTransport;

/// 已注册的 Provider 标识列表。Kotlin 用它渲染账号类型选择器。
/// 把边界上传进来的 RemotePath 重新规范化一遍。
///
/// RemotePath 是 UniFFI record，Kotlin 侧可以直接 new 出任意 value，
/// 绕过 RemotePath::parse 的校验。所有对外方法入口都过这一层，
/// 保证「无论怎么构造，进入 ProviderBackend 的路径一定是规范化过的」。
fn normalize(path: &RemotePath) -> Result<RemotePath, NetdiskError> {
    RemotePath::parse(&path.value)
}

#[uniffi::export]
pub fn provider_ids() -> Vec<String> {
    vec![
        MockAlpha::new().info().id,
        MockBeta::new().info().id,
        crate::nutstore_backend::PROVIDER_ID.to_string(),
    ]
}

/// 单个 Provider 的自描述信息，不需要运行环境。
///
/// Kotlin 侧渲染账号选择器时用它：列出 Provider 不该要求先把设备环境备齐。
/// 未知 id 返回 [`NetdiskError::NotFound`]，与 [`NetdiskClient::new`] 一致。
#[uniffi::export]
pub fn provider_info(provider_id: String) -> Result<ProviderInfo, NetdiskError> {
    match provider_id.as_str() {
        "mock-alpha" => Ok(MockAlpha::new().info()),
        "mock-beta" => Ok(MockBeta::new().info()),
        crate::nutstore_backend::PROVIDER_ID => Ok(crate::nutstore_backend::provider_info()),
        other => Err(unknown_provider(other)),
    }
}

/// 未知 Provider 的统一错误。多个入口共用，避免各处重复拼同一句文案。
fn unknown_provider(provider_id: &str) -> NetdiskError {
    NetdiskError::NotFound {
        path: format!("未知的 Provider：{provider_id}"),
    }
}

/// 让调用方在不发任何请求的前提下检查「环境 → 请求身份」的派生结果。
///
/// 用途有两个：Android 仪器测试断言真实 Build 值拼出的 UA；排查时确认
/// 占位值没有回到生产路径。未知 Provider 返回 NetdiskError::NotFound。
#[uniffi::export]
pub fn client_fingerprint(
    provider_id: String,
    env: ClientEnv,
) -> Result<crate::model::ClientFingerprint, NetdiskError> {
    if provider_id != crate::nutstore_backend::PROVIDER_ID {
        return Err(unknown_provider(&provider_id));
    }
    let profile = resolve_profile(Some(&env))?;
    Ok(crate::model::ClientFingerprint {
        user_agent: profile.user_agent,
        accept_language: profile.accept_language,
    })
}

/// 把 UUID 文本按官方客户端的算法转成 machine_name（坚果云的安装标识）。
///
/// 随机源与持久化在 Android 侧（`java.util.UUID` + SharedPreferences 都是系统能力），
/// 编码规则收在 Rust：`utils/ja.java:39-49` → `utils/y.java:97-114` 的大端 16 字节
/// 标准 Base64。格式错了直接报错，不换一种编码糊过去。
#[uniffi::export]
pub fn machine_name_from_uuid(uuid: String) -> Result<String, NetdiskError> {
    crate::nutstore_identity::machine_name_from_uuid(&uuid)
}
/// 坚果云 Provider 用的传输层：ADR-006 批准的 ureq 实现。
///
/// 这里只构造、不发请求：UreqTransport::new() 只是把 ureq 的 Config 装好，
/// 域名解析与 TCP/TLS 建连都发生在真正调用 execute / send_file / download_to 时。
fn nutstore_transport_impl() -> Arc<UreqTransport> {
    Arc::new(UreqTransport::new())
}

fn nutstore_transport() -> Arc<dyn HttpTransport> {
    nutstore_transport_impl()
}

/// 构造坚果云 Adapter。创建时不发任何请求。
///
/// 环境由 Kotlin 侧从 android.os.Build / Locale / TimeZone 读出来后传入；
/// 缺字段会被 [`ClientEnv::validate`] 拒绝，绝不退回占位值。
fn nutstore_backend(env: Option<&ClientEnv>) -> Result<NutstoreBackend, NetdiskError> {
    let profile = resolve_profile(env)?;
    Ok(NutstoreBackend::new(nutstore_transport(), profile))
}

/// 按 id 选出 Provider 实现。Mock 忽略环境，坚果云必须拿到真实环境。
fn backend_of(
    provider_id: &str,
    env: Option<&ClientEnv>,
) -> Result<Arc<dyn ProviderBackend>, NetdiskError> {
    match provider_id {
        "mock-alpha" => Ok(Arc::new(MockAlpha::new())),
        "mock-beta" => Ok(Arc::new(MockBeta::new())),
        crate::nutstore_backend::PROVIDER_ID => Ok(Arc::new(nutstore_backend(env)?)),
        other => Err(unknown_provider(other)),
    }
}

/// 把调用方给的环境转成坚果云官方画像。
///
/// `None` 时不编造：直接报参数缺失，让上层把真实环境传进来。
fn resolve_profile(env: Option<&ClientEnv>) -> Result<NutstoreProfile, NetdiskError> {
    let env = env.ok_or_else(|| NetdiskError::InvalidArgument {
        detail: "创建坚果云客户端必须提供运行环境（Build / Locale / 时区 / machine_name）"
            .to_string(),
    })?;
    NutstoreProfile::from_env(env)
}

/// 一次登录会话。
///
/// 只持有 Provider 内部签发的不透明 id，**不暴露 token**；Kotlin 侧只能把它原样传回来。
#[derive(uniffi::Object)]
pub struct Session {
    context: SessionContext,
}

impl Session {
    fn wrap(context: SessionContext) -> Arc<Self> {
        Arc::new(Self { context })
    }
}

/// Provider 句柄。
///
/// Kotlin 侧典型用法：
/// ```kotlin
/// val client = NetdiskClient("mock-alpha")
/// val session = client.connect(AuthInput.Password("alpha@example.test", "…"))
/// val page = client.list(session, RemotePath("/"), ListOptions(0u, null))
/// ```
#[derive(uniffi::Object)]
pub struct NetdiskClient {
    backend: Arc<dyn ProviderBackend>,
}

#[uniffi::export]
impl NetdiskClient {
    /// 按 id 创建句柄。未知 id 返回 [`NetdiskError::NotFound`]。
    ///
    /// `env` 是 Android 平台侧读取的真实运行环境。Mock Provider 忽略它；
    /// 坚果云必须拿到，否则报 `InvalidArgument`，不会退回任何占位值。
    #[uniffi::constructor]
    pub fn new(provider_id: String, env: Option<ClientEnv>) -> Result<Arc<Self>, NetdiskError> {
        Ok(Arc::new(Self {
            backend: backend_of(&provider_id, env.as_ref())?,
        }))
    }

    /// 自描述信息。
    pub fn info(&self) -> ProviderInfo {
        self.backend.info()
    }

    /// 登录。
    pub fn connect(&self, auth: &AuthInput) -> Result<Arc<Session>, NetdiskError> {
        self.backend.connect(auth).map(Session::wrap)
    }

    /// 带人机验证结果的登录。
    ///
    /// 官方客户端在服务端要求网页验证码时会弹腾讯验证码，通过后把 ticket /
    /// randstr 带回来继续原生登录（v2/ui/login/c.java → m.java:21-25）。
    /// 这里对应同一条链路：Kotlin 侧拿到验证结果后调本方法，仍然走 Rust 的
    /// 原生登录协议，不经任何网页会话。
    pub fn connect_with_challenge(
        &self,
        auth: &AuthInput,
        challenge: &crate::model::HumanChallenge,
    ) -> Result<Arc<Session>, NetdiskError> {
        self.backend
            .connect_with_challenge(auth, challenge)
            .map(Session::wrap)
    }

    /// 导出可持久化的会话凭据（不透明字节，内含明文 token）。
    ///
    /// 调用方必须立刻加密落盘，不得打印、不得放进 UI 状态。不支持的 Provider
    /// 返回 `Unsupported`。
    pub fn resume_blob(&self, session: &Arc<Session>) -> Result<Vec<u8>, NetdiskError> {
        self.backend.export_session_secret(&session.context)
    }

    /// 用 [`NetdiskClient::resume_blob`] 的字节恢复会话。
    ///
    /// 数据损坏返回 `InvalidArgument`；凭据被服务端拒绝返回 `AuthFailed` /
    /// `InvalidSession`，调用方应删除本地保存的数据。
    pub fn restore_session(&self, secret: Vec<u8>) -> Result<Arc<Session>, NetdiskError> {
        self.backend.restore_session(&secret).map(Session::wrap)
    }

    /// 列目录。
    pub fn list(
        &self,
        session: &Arc<Session>,
        path: &RemotePath,
        options: ListOptions,
    ) -> Result<Page, NetdiskError> {
        let path = normalize(path)?;
        self.backend.list(&session.context, &path, &options)
    }

    /// 下载到本地路径（绝对或相对路径，由 Kotlin 侧决定）。
    pub fn download(
        &self,
        session: &Arc<Session>,
        from: &RemotePath,
        to: String,
        options: TransferOpts,
    ) -> Result<TransferReport, NetdiskError> {
        let from = normalize(from)?;
        self.backend
            .download(&session.context, &from, &PathBuf::from(to), &options)
    }

    /// 从本地路径上传。
    pub fn upload(
        &self,
        session: &Arc<Session>,
        from: String,
        to: &RemotePath,
        options: TransferOpts,
    ) -> Result<TransferReport, NetdiskError> {
        let to = normalize(to)?;
        self.backend
            .upload(&session.context, &PathBuf::from(from), &to, &options)
    }

    /// 删除。
    pub fn remove(&self, session: &Arc<Session>, path: &RemotePath) -> Result<(), NetdiskError> {
        let path = normalize(path)?;
        self.backend.remove(&session.context, &path)
    }

    /// 重命名 / 移动。
    pub fn rename(
        &self,
        session: &Arc<Session>,
        from: &RemotePath,
        to: &RemotePath,
    ) -> Result<(), NetdiskError> {
        let from = normalize(from)?;
        let to = normalize(to)?;
        self.backend.rename(&session.context, &from, &to)
    }

    /// 新建文件夹。
    pub fn mkdir(&self, session: &Arc<Session>, path: &RemotePath) -> Result<(), NetdiskError> {
        let path = normalize(path)?;
        self.backend.mkdir(&session.context, &path)
    }

    /// 查询配额。
    pub fn quota(&self, session: &Arc<Session>) -> Result<Quota, NetdiskError> {
        self.backend.quota(&session.context)
    }

    /// 可选择的网盘空间；只有多空间 Provider 返回非空列表。
    pub fn spaces(&self, session: &Arc<Session>) -> Result<Vec<Space>, NetdiskError> {
        self.backend.spaces(&session.context)
    }

    /// 切换会话使用的空间。只改会话内部状态，不发网络请求。
    pub fn select_space(
        &self,
        session: &Arc<Session>,
        space_id: String,
    ) -> Result<(), NetdiskError> {
        self.backend.select_space(&session.context, &space_id)
    }

    /// 取单个条目详情（下载前查大小、重命名后确认都靠它）。
    pub fn stat(
        &self,
        session: &Arc<Session>,
        path: &RemotePath,
    ) -> Result<RemoteFile, NetdiskError> {
        let path = normalize(path)?;
        let parent = path.parent();
        let options = ListOptions {
            page_size: 0,
            cursor: None,
        };
        let mut cursor: Option<String> = None;
        let name = path.name().to_string();
        loop {
            let page = self.backend.list(
                &session.context,
                &parent,
                &ListOptions {
                    page_size: options.page_size,
                    cursor: cursor.clone(),
                },
            )?;
            if let Some(entry) = page.entries.into_iter().find(|entry| entry.name == name) {
                return Ok(entry);
            }
            if !page.has_more {
                return Err(NetdiskError::NotFound {
                    path: path.value.clone(),
                });
            }
            cursor = page.next_cursor;
        }
    }
}
#[cfg(test)]
mod tests {
    use super::*;

    /// 测试用运行环境：字段与 Android 侧从 Build / Locale / TimeZone 读到的同源。
    fn test_env() -> ClientEnv {
        ClientEnv {
            os_release: "14".to_string(),
            sdk_int: 34,
            device_model: "Pixel 8".to_string(),
            device_manufacturer: "Google".to_string(),
            device_brand: "google".to_string(),
            locale_language: "zh".to_string(),
            locale_country: "CN".to_string(),
            time_zone: "Asia/Shanghai".to_string(),
            machine_name: "bWFjaGluZS0x".to_string(),
        }
    }
    fn alpha_session() -> (Arc<NetdiskClient>, Arc<Session>) {
        let client = NetdiskClient::new("mock-alpha".to_string(), None).unwrap();
        let session = client
            .connect(&AuthInput::Password {
                account: "alpha@example.test".to_string(),
                password: "alpha-pass-123".to_string(),
            })
            .unwrap();
        (client, session)
    }

    #[test]
    fn mock_beta_client_is_created_without_any_environment() {
        // 与 mock-alpha 对称：Mock 不需要设备环境，也必须能创建。
        let client =
            NetdiskClient::new("mock-beta".to_string(), None).expect("mock-beta 必须能创建");
        assert_eq!(client.info().id, "mock-beta");
    }

    #[test]
    fn nutstore_client_requires_an_environment() {
        let error = match NetdiskClient::new("nutstore".to_string(), None) {
            Ok(_) => panic!("没有运行环境时不得创建坚果云客户端"),
            Err(error) => error,
        };
        assert!(
            matches!(error, NetdiskError::InvalidArgument { .. }),
            "实际 {error:?}"
        );
    }

    #[test]
    fn unknown_provider_is_rejected() {
        match NetdiskClient::new("no-such-provider".to_string(), None) {
            Ok(_) => panic!("未知 Provider 必须失败"),
            Err(err) => assert!(matches!(err, NetdiskError::NotFound { .. }), "实际 {err:?}"),
        }
    }

    #[test]
    fn hand_built_remote_path_is_normalized_at_the_boundary() {
        let (client, session) = alpha_session();
        // 直接构造 record，绕过 RemotePath::parse 的校验
        let evil = RemotePath {
            value: "/documents/../readme.md".to_string(),
        };
        match client.stat(&session, &evil) {
            Ok(_) => panic!("带 .. 的路径必须在边界被拒绝"),
            Err(err) => assert!(
                matches!(err, NetdiskError::InvalidArgument { .. }),
                "实际 {err:?}"
            ),
        }
        // 重复斜杠会被规范化，而不是被当成一个不存在的名字
        let messy = RemotePath {
            value: "//documents//report.txt".to_string(),
        };
        let entry = client.stat(&session, &messy).unwrap();
        assert_eq!(entry.name, "report.txt");
        assert_eq!(entry.path.value, "/documents/report.txt");
    }

    #[test]
    fn client_fingerprint_uses_the_real_environment() {
        let fingerprint = client_fingerprint("nutstore".to_string(), test_env())
            .expect("环境完整时应能派生请求身份");
        assert_eq!(
            fingerprint.user_agent,
            "NutstoreApp-Android-14-Pixel 8-4.26.5"
        );
        assert_eq!(fingerprint.accept_language, "zh_CN");
    }

    #[test]
    fn client_fingerprint_rejects_incomplete_environment() {
        let mut env = test_env();
        env.machine_name = String::new();
        let error =
            client_fingerprint("nutstore".to_string(), env).expect_err("缺 machine_name 必须拒绝");
        assert!(matches!(error, NetdiskError::InvalidArgument { .. }));
    }

    #[test]
    fn client_fingerprint_rejects_unknown_provider() {
        let error = client_fingerprint("mock-alpha".to_string(), test_env())
            .expect_err("Mock 没有客户端画像");
        assert!(matches!(error, NetdiskError::NotFound { .. }));
    }

    #[test]
    fn provider_info_describes_each_registered_provider() {
        let alpha = provider_info("mock-alpha".to_string()).expect("mock-alpha 已注册");
        assert_eq!(alpha.id, "mock-alpha");
        assert_eq!(alpha.display_name, "Mock Alpha");
        assert_eq!(
            alpha.auth_methods,
            vec!["password", "sms_code", "scan_code"]
        );
        assert!(alpha.supports_cursor);

        let beta = provider_info("mock-beta".to_string()).expect("mock-beta 已注册");
        assert_eq!(beta.id, "mock-beta");
        assert_eq!(beta.display_name, "Mock Beta");
        assert_eq!(beta.auth_methods, vec!["password", "sms_code"]);
        assert!(beta.supports_cursor);
    }

    #[test]
    fn provider_info_describes_nutstore_without_an_environment() {
        // 枚举 Provider 不该要求先备齐设备环境：环境只有真发请求时才需要。
        let nutstore = provider_info("nutstore".to_string()).expect("nutstore 已注册");
        assert_eq!(nutstore.id, crate::nutstore_backend::PROVIDER_ID);
        assert_eq!(nutstore.display_name, "坚果云");
        assert_eq!(nutstore.auth_methods, vec!["password"]);
        assert!(nutstore.supports_cursor);
    }

    #[test]
    fn provider_info_rejects_unknown_provider() {
        let error =
            provider_info("mock-gamma".to_string()).expect_err("未注册的 Provider 必须拒绝");
        assert!(
            matches!(error, NetdiskError::NotFound { .. }),
            "实际 {error:?}"
        );
    }

    #[test]
    fn every_registered_id_has_provider_info() {
        for id in provider_ids() {
            let info = provider_info(id.clone()).expect("provider_ids 里的每个 id 都必须能查到");
            assert_eq!(info.id, id);
        }
    }

    #[test]
    fn provider_ids_are_stable() {
        assert_eq!(
            provider_ids(),
            vec![
                "mock-alpha".to_string(),
                "mock-beta".to_string(),
                "nutstore".to_string(),
            ]
        );
    }

    #[test]
    fn nutstore_client_is_created_without_any_request() {
        // 创建句柄与读 info 都不得发请求：真实传输层一旦被调用就会真的建连，
        // 而下面几步必须能在完全不触网的前提下返回。
        let client = NetdiskClient::new("nutstore".to_string(), Some(test_env())).unwrap();
        let info = client.info();
        assert_eq!(info.id, "nutstore");
        assert_eq!(info.display_name, "坚果云");
        assert_eq!(info.auth_methods, vec!["password".to_string()]);
        assert!(info.supports_cursor);
    }

    #[test]
    fn nutstore_transport_is_the_reviewed_https_only_agent() {
        // 生产传输层已接上 ureq（ADR-006）。这里只断言配置，不发任何请求：
        // 一旦真的连网，CI 就会去碰 app.jianguoyun.com，那是任务书明令禁止的。
        let transport = nutstore_transport_impl();
        let config = transport.agent().config();
        assert!(config.https_only(), "只允许 HTTPS");
        assert_eq!(config.max_redirects(), 0, "不跟随重定向");
        assert!(
            config.proxy().is_none(),
            "不使用环境代理，避免把请求转给中间人"
        );
        assert!(
            !config.tls_config().disable_verification(),
            "证书校验不允许被关闭"
        );
    }

    #[test]
    fn nutstore_rejects_non_password_auth_before_any_request() {
        let client = NetdiskClient::new("nutstore".to_string(), Some(test_env())).unwrap();
        match client.connect(&AuthInput::ScanCode {
            ticket: "ticket".to_string(),
        }) {
            Ok(_) => panic!("坚果云只有账号密码路径"),
            Err(NetdiskError::Unsupported { .. }) => {}
            Err(other) => panic!("应为 Unsupported，实际 {other:?}"),
        }
    }

    #[test]
    fn stat_walks_pages_until_found() {
        // Alpha 默认页长 2，根目录有 4 项，stat 必须翻页才能找到 readme.md。
        let (client, session) = alpha_session();
        let entry = client
            .stat(&session, &RemotePath::parse("/readme.md").unwrap())
            .unwrap();
        assert_eq!(entry.name, "readme.md");
        assert!(!entry.is_dir);
        assert_eq!(entry.size, 12);

        let dir = client
            .stat(&session, &RemotePath::parse("/documents").unwrap())
            .unwrap();
        assert!(dir.is_dir);

        match client.stat(&session, &RemotePath::parse("/nope.txt").unwrap()) {
            Ok(_) => panic!("不存在的路径必须失败"),
            Err(err) => assert!(matches!(err, NetdiskError::NotFound { .. }), "实际 {err:?}"),
        }
    }

    #[test]
    fn errors_cross_the_boundary_without_leaking_credentials() {
        let client = NetdiskClient::new("mock-alpha".to_string(), None).unwrap();
        let err = match client.connect(&AuthInput::Password {
            account: "alpha@example.test".to_string(),
            password: "totally-wrong".to_string(),
        }) {
            Ok(_) => panic!("错误密码必须失败"),
            Err(err) => err,
        };
        let text = err.to_string();
        assert!(
            matches!(err, NetdiskError::AuthFailed { .. }),
            "实际 {err:?}"
        );
        assert!(
            !text.contains("totally-wrong"),
            "错误文案不得回显用户输入的密码：{text}"
        );
    }

    /// 走一遍 UniFFI 对象层的完整文件操作链路。
    ///
    /// Rust 单测默认走 ProviderBackend trait；这一条专门覆盖 ffi 的包装层，
    /// 否则 NetdiskClient 的方法覆盖率是 0（CRAP 会被覆盖率项放大）。
    #[test]
    fn client_round_trip_covers_every_wrapper() {
        let (client, session) = alpha_session();
        let root = RemotePath::parse("/").unwrap();

        // list
        let page = client
            .list(&session, &root, ListOptions::default())
            .unwrap();
        assert!(!page.entries.is_empty());

        // quota
        let quota = client.quota(&session).unwrap();
        assert!(quota.total_bytes.is_some());

        // mkdir + rename + remove（目录为空才能删）
        let dir = RemotePath::parse("/scratch").unwrap();
        client.mkdir(&session, &dir).unwrap();
        let renamed = RemotePath::parse("/scratch2").unwrap();
        client.rename(&session, &dir, &renamed).unwrap();
        client.remove(&session, &renamed).unwrap();

        // upload + download + rename + remove（文件）
        let local = std::env::temp_dir().join("netdiskhub-ffi-round-trip.bin");
        std::fs::write(&local, b"payload-123").unwrap();
        let remote = RemotePath::parse("/scratch3.bin").unwrap();
        let up = client
            .upload(
                &session,
                local.to_string_lossy().to_string(),
                &remote,
                TransferOpts::default(),
            )
            .unwrap();
        assert_eq!(up.bytes, 11);

        let out = std::env::temp_dir().join("netdiskhub-ffi-round-trip.out");
        let down = client
            .download(
                &session,
                &remote,
                out.to_string_lossy().to_string(),
                TransferOpts::default(),
            )
            .unwrap();
        assert_eq!(down.bytes, 11);
        assert_eq!(std::fs::read(&out).unwrap(), b"payload-123");

        let moved = RemotePath::parse("/scratch4.bin").unwrap();
        client.rename(&session, &remote, &moved).unwrap();
        client.remove(&session, &moved).unwrap();

        let _ = std::fs::remove_file(&local);
        let _ = std::fs::remove_file(&out);
    }

    /// path 与 from/to 两个参数的归一化分支都要走到。
    #[test]
    fn client_rejects_bad_paths_before_touching_the_backend() {
        let (client, session) = alpha_session();
        let bad = RemotePath {
            value: "/a/../b".to_string(),
        };
        let good = RemotePath::parse("/readme.md").unwrap();
        assert!(matches!(
            client.remove(&session, &bad),
            Err(NetdiskError::InvalidArgument { .. })
        ));
        assert!(matches!(
            client.mkdir(&session, &bad),
            Err(NetdiskError::InvalidArgument { .. })
        ));
        assert!(matches!(
            client.rename(&session, &bad, &good),
            Err(NetdiskError::InvalidArgument { .. })
        ));
        assert!(matches!(
            client.rename(&session, &good, &bad),
            Err(NetdiskError::InvalidArgument { .. })
        ));
        assert!(matches!(
            client.list(&session, &bad, ListOptions::default()),
            Err(NetdiskError::InvalidArgument { .. })
        ));
        assert!(client.quota(&session).is_ok());
    }

    /// 错误文案是接口的一部分：Kotlin 侧直接读 `NetdiskException.*.detail`，
    /// 所以「为了降复杂度而拆分函数」时不能顺手改掉措辞。
    /// 这组断言锁死当前对外文案，改动会让 CI 立刻变红。
    #[test]
    fn boundary_messages_are_part_of_the_contract() {
        let (client, session) = alpha_session();

        let dotted = RemotePath {
            value: "/a/../b".to_string(),
        };
        match client.list(&session, &dotted, ListOptions::default()) {
            Err(NetdiskError::InvalidArgument { detail }) => {
                assert_eq!(detail, "路径中不允许出现 . 或 .. 段")
            }
            other => panic!("实际 {other:?}"),
        }

        let no_parent = RemotePath::parse("/no-such-parent/child.txt").unwrap();
        match client.mkdir(&session, &no_parent) {
            Err(NetdiskError::InvalidArgument { detail }) => {
                assert_eq!(detail, "父目录不存在：/no-such-parent")
            }
            other => panic!("实际 {other:?}"),
        }

        let readme = RemotePath::parse("/readme.md").unwrap();
        match client.rename(&session, &readme, &no_parent) {
            Err(NetdiskError::InvalidArgument { detail }) => {
                assert_eq!(detail, "目标父目录不存在：/no-such-parent")
            }
            other => panic!("实际 {other:?}"),
        }
    }
}
