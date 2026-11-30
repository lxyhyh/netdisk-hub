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

use crate::error::NetdiskError;
use crate::http::HttpTransport;
use crate::mock_alpha::MockAlpha;
use crate::mock_beta::MockBeta;
use crate::model::{
    AuthInput, ListOptions, Page, ProviderInfo, Quota, RemoteFile, RemotePath, TransferOpts,
    TransferReport,
};
use crate::nutstore_backend::NutstoreBackend;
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
fn nutstore_backend() -> NutstoreBackend {
    NutstoreBackend::new(
        nutstore_transport(),
        crate::nutstore_backend::default_user_agent(),
    )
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
    #[uniffi::constructor]
    pub fn new(provider_id: String) -> Result<Arc<Self>, NetdiskError> {
        let backend: Arc<dyn ProviderBackend> = match provider_id.as_str() {
            "mock-alpha" => Arc::new(MockAlpha::new()),
            "mock-beta" => Arc::new(MockBeta::new()),
            crate::nutstore_backend::PROVIDER_ID => Arc::new(nutstore_backend()),
            other => {
                return Err(NetdiskError::NotFound {
                    path: format!("未知的 Provider：{other}"),
                });
            }
        };
        Ok(Arc::new(Self { backend }))
    }

    /// 自描述信息。
    pub fn info(&self) -> ProviderInfo {
        self.backend.info()
    }

    /// 登录。
    pub fn connect(&self, auth: &AuthInput) -> Result<Arc<Session>, NetdiskError> {
        self.backend.connect(auth).map(Session::wrap)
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

    fn alpha_session() -> (Arc<NetdiskClient>, Arc<Session>) {
        let client = NetdiskClient::new("mock-alpha".to_string()).unwrap();
        let session = client
            .connect(&AuthInput::Password {
                account: "alpha@example.test".to_string(),
                password: "alpha-pass-123".to_string(),
            })
            .unwrap();
        (client, session)
    }

    #[test]
    fn unknown_provider_is_rejected() {
        match NetdiskClient::new("no-such-provider".to_string()) {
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
        let client = NetdiskClient::new("nutstore".to_string()).unwrap();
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
        let client = NetdiskClient::new("nutstore".to_string()).unwrap();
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
        let client = NetdiskClient::new("mock-alpha".to_string()).unwrap();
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
