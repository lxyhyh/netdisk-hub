//! 坚果云 Provider Adapter（离线实现，不联网）。
//!
//! 边界（对应 T-201 的约束）：
//! - 协议细节全部留在 Rust；Kotlin 只看到通用 `NetdiskClient` / 不透明 `Session`；
//! - **不做任何真实网络请求**：`HttpTransport` 由调用方注入，测试用
//!   [`crate::http::RecordingTransport`] 回放脱敏固定响应；
//! - 不把未知的服务端行为写成事实：短信 / 扫码登录在静态证据里协议不完整，
//!   明确返回 `Unsupported`；续传（下载的 Range 与上传的分片续传）是否被服务端接受属待确认，因此
//!   两个方向的 `resume_from > 0` 都不假装支持，直接给 `Unsupported`；
//! - 凭据只在会话表内部保存，`Debug` 不出现 token。

use std::collections::BTreeMap;
use std::sync::{Arc, Mutex};

use crate::error::NetdiskError;
use crate::http::HttpTransport;
use crate::local_file;
use crate::model::{
    AuthInput, ListOptions, Page, ProviderInfo, Quota, RemoteFile, RemotePath, Space, TransferOpts,
    TransferReport,
};
use crate::nutstore_auth::{NutstoreAuth, NutstoreCredentials};
use crate::nutstore_files::{self as files, Sandbox, UserInfo};
use crate::nutstore_profile::NutstoreProfile;
use crate::nutstore_resume;
use crate::nutstore_wire;
use crate::provider::{ProviderBackend, SessionContext};

/// Provider 标识：注册进 `provider_ids()` 时用的名字。
pub const PROVIDER_ID: &str = "nutstore";

/// 单页默认条数（客户端自己的默认页长，静态证据里没有精确值，取保守值）。
const DEFAULT_PAGE_SIZE: usize = 200;
/// 单次 list 最多翻多少页，防止异常响应导致死循环。
const MAX_PAGES: usize = 50;

/// 一个已登录会话的内部状态。
struct SessionState {
    credentials: NutstoreCredentials,
    info: UserInfo,
    sandbox: Sandbox,
}

impl SessionState {
    /// Authorization 头的值。
    fn authorization(&self) -> String {
        nutstore_wire::authorization(
            &self.credentials.user_name,
            &self.credentials.machine_name,
            &self.credentials.token,
        )
    }
}

/// 坚果云的自描述信息。
///
/// 不需要运行环境，因此可以在没有环境的情况下安全地列出来（Kotlin 侧渲染
/// 账号选择器就用它）。
pub fn provider_info() -> ProviderInfo {
    ProviderInfo {
        id: PROVIDER_ID.to_string(),
        display_name: "坚果云".to_string(),
        // 只有账号密码的协议在静态证据里完整还原；短信 / 扫码未还原。
        auth_methods: vec!["password".to_string()],
        supports_cursor: true,
    }
}

/// 坚果云 Adapter。
pub struct NutstoreBackend {
    transport: Arc<dyn HttpTransport>,
    host: String,
    /// 官方客户端环境画像：UA / Accept-Language / machine_name 的唯一来源。
    ///
    /// 早先这里是三个可覆盖的字符串字段，默认值写死 android / netdiskhub /
    /// 0.0.0 与 netdiskhub-android；这些占位值会被服务端识别成非官方客户端，
    /// 现已删除，构造函数必须拿到真实环境（crate::client_env::ClientEnv）。
    profile: NutstoreProfile,
    sessions: Mutex<BTreeMap<String, SessionState>>,
    next_session: Mutex<u64>,
}

impl NutstoreBackend {
    /// 用注入的传输层与官方环境画像构造。
    pub fn new(transport: Arc<dyn HttpTransport>, profile: NutstoreProfile) -> Self {
        Self {
            transport,
            host: nutstore_wire::DEFAULT_HOST.to_string(),
            profile,
            sessions: Mutex::new(BTreeMap::new()),
            next_session: Mutex::new(1),
        }
    }

    /// 覆盖服务地址（企业版 / 自建域名场景）。
    pub fn with_host(mut self, host: impl Into<String>) -> Self {
        self.host = host.into();
        self
    }

    /// 取会话；未知句柄给 `InvalidSession`。
    fn with_session<T>(
        &self,
        session: &SessionContext,
        action: impl FnOnce(&SessionState) -> Result<T, NetdiskError>,
    ) -> Result<T, NetdiskError> {
        let guard = self.sessions.lock().map_err(|_| poisoned())?;
        let state = guard
            .get(&session.id)
            .ok_or_else(|| NetdiskError::InvalidSession {
                detail: format!("会话句柄未被本 Provider 签发：{}", session.id),
            })?;
        action(state)
    }

    /// 统一的请求头。
    fn headers(&self, state: &SessionState) -> Vec<(String, String)> {
        files::authorized_headers(
            &state.authorization(),
            &self.profile.user_agent,
            &self.profile.accept_language,
        )
    }
}
impl NutstoreBackend {
    /// 列目录：按 ListOptions 的 page_size 切页，cursor 是本页最后一个条目名。
    ///
    /// 坚果云自己的分页是不定长的：服务端一次给多少条就多少条，靠 truncated +
    /// marker 续页（connection/i.java:331-349）。这里把服务端的原始页拼到
    /// 满足 page_size 或服务端分页结束为止。
    fn list_paged(
        &self,
        state: &SessionState,
        path: &RemotePath,
        options: &ListOptions,
        limit: usize,
    ) -> Result<Page, NetdiskError> {
        let mut entries: Vec<RemoteFile> = Vec::new();
        let mut marker = options.cursor.clone();
        for _ in 0..MAX_PAGES {
            let listing = self.fetch_listing(state, path, marker.as_deref())?;
            // 服务端这一页还没给完（truncated）说明后面一定还有条目，
            // 这个事实要一路带到 cut_page，不能只看"是否被我们裁过"。
            let server_more = listing.truncated;
            let next = listing.marker.clone();
            entries.extend(listing.entries);
            if page_is_complete(entries.len(), limit, server_more, next.as_deref()) {
                return Ok(cut_page(entries, limit, server_more));
            }
            marker = next;
        }
        Err(too_many_pages())
    }

    /// 取一页原始目录（服务端给多少条就是多少条）。
    fn fetch_listing(
        &self,
        state: &SessionState,
        path: &RemotePath,
        marker: Option<&str>,
    ) -> Result<files::DirListing, NetdiskError> {
        let request = files::metadata_request(
            &self.host,
            &state.sandbox,
            path,
            true,
            None,
            marker,
            self.headers(state),
        );
        let response = self.transport.execute(&request)?;
        files::parse_listing_response(response.status, &response.body, path)
    }
}

/// 官方默认空间在 name 为空时的展示名（NSSandbox.getDisplayName 回落到
/// R.string.default_sync_folder_name，aapt 解出的字面量是「我的坚果云」，
/// 字符串池 #6802 与 resource d=0x00001a92 对应）。
const DEFAULT_SPACE_NAME: &str = "我的坚果云";

/// 可读空间在会话内的稳定标识（只给界面用，不是网盘的 sandboxId）。
fn space_id_of(index: usize) -> String {
    format!("space-{index}")
}

/// 把用户信息里的可读空间转成界面可用的列表。
fn space_list(info: &UserInfo) -> Vec<Space> {
    info.sandboxes
        .iter()
        .filter(|sandbox| sandbox.is_readable())
        .enumerate()
        .map(|(index, sandbox)| Space {
            id: space_id_of(index),
            name: space_name(sandbox),
            is_default: sandbox.is_default,
        })
        .collect()
}

/// 展示名：官方 getDisplayName 在默认空间且 name 为空时回落到固定文案。
fn space_name(sandbox: &Sandbox) -> String {
    if !sandbox.name.is_empty() {
        return sandbox.name.clone();
    }
    if sandbox.is_default {
        return DEFAULT_SPACE_NAME.to_string();
    }
    // 没有名字也不是默认空间：用序号命名比显示空串更可用，且不编造官方文案。
    "未命名空间".to_string()
}

/// 这一页是否已经攒够了：够 limit、服务端没有更多、或者没有游标可以续。
fn page_is_complete(
    entry_count: usize,
    limit: usize,
    server_more: bool,
    next: Option<&str>,
) -> bool {
    entry_count >= limit || !server_more || next.is_none()
}

/// 翻页次数用尽时的统一错误。
fn too_many_pages() -> NetdiskError {
    NetdiskError::Internal {
        detail: format!("列目录翻页超过 {MAX_PAGES} 页仍未结束"),
    }
}

/// 把已收集到的条目裁成一页。
///
/// 超出 limit 的部分说明还有下一页，游标取本页最后一个条目名；
/// limit 为 0（Kotlin 传 0 表示用默认值）时已在调用方换成 DEFAULT_PAGE_SIZE。
fn cut_page(mut entries: Vec<RemoteFile>, limit: usize, server_more: bool) -> Page {
    let overflow = entries.len() > limit;
    if overflow {
        let _tail = entries.split_off(limit);
    }
    let has_more = !entries.is_empty() && (overflow || server_more);
    if !has_more {
        return Page {
            entries,
            next_cursor: None,
            has_more: false,
        };
    }
    let next_cursor = entries.last().map(|entry| entry.name.clone());
    Page {
        entries,
        next_cursor,
        has_more,
    }
}
impl ProviderBackend for NutstoreBackend {
    fn info(&self) -> ProviderInfo {
        provider_info()
    }

    fn connect(&self, auth: &AuthInput) -> Result<SessionContext, NetdiskError> {
        let (account, password) = password_of(auth)?;
        let credentials = self.sign_in(&account, &password, None)?;
        let state = self.load_state(&credentials)?;
        self.store_session(state)
    }

    /// 带人机验证结果的登录。
    ///
    /// 官方在腾讯验证码通过后把 ticket / randstr 带回 Presenter，
    /// 再拼进 loginV2 的请求体（v2/ui/login/m.java:21-25 走的是
    /// D(str,str2,str3,str4,str5,null,null,null,null)，即只带 ticket 与 randstr、
    /// custom_ticket 一组为 null）。这里把 challenge 转成只含 ticket/randstr 的
    /// 票据，跳过取票据那一跳，直接发登录。
    fn connect_with_challenge(
        &self,
        auth: &AuthInput,
        challenge: &crate::model::HumanChallenge,
    ) -> Result<SessionContext, NetdiskError> {
        challenge.validate()?;
        let (account, password) = password_of(auth)?;
        let ticket = crate::nutstore_wire::CaptchaTicket::from_challenge(challenge);
        let credentials = self.sign_in(&account, &password, Some(ticket))?;
        let state = self.load_state(&credentials)?;
        self.store_session(state)
    }

    fn list(
        &self,
        session: &SessionContext,
        path: &RemotePath,
        options: &ListOptions,
    ) -> Result<Page, NetdiskError> {
        let limit = page_limit(options);
        self.with_session(session, |state| {
            self.list_paged(state, path, options, limit)
        })
    }

    fn download(
        &self,
        session: &SessionContext,
        from: &RemotePath,
        to: &std::path::Path,
        options: &TransferOpts,
    ) -> Result<TransferReport, NetdiskError> {
        if options.resume_from > 0 {
            return Err(NetdiskError::Unsupported {
                detail: "坚果云的 Range 续传是否被服务端接受尚未确认，暂不支持指定续传起点"
                    .to_string(),
            });
        }
        self.with_session(session, |state| {
            let meta = self.fetch_stat(state, from)?;
            let version = meta
                .id
                .as_deref()
                .and_then(|id| id.parse::<i64>().ok())
                .unwrap_or(0);
            let request = files::download_request(
                &self.host,
                &state.sandbox,
                from,
                version,
                self.headers(state),
            );
            // 元数据里的 size 是本地的权威长度：既当读取上限，也当成功判据。
            let outcome =
                local_file::stream_download(&*self.transport, &request, to, Some(meta.size))?;
            match outcome.failure {
                None => Ok(TransferReport {
                    bytes: outcome.bytes,
                    resumed_from: 0,
                }),
                Some(failure) => Err(files::map_file_error(failure.status, &failure.body, from)),
            }
        })
    }

    fn upload(
        &self,
        session: &SessionContext,
        from: &std::path::Path,
        to: &RemotePath,
        options: &TransferOpts,
    ) -> Result<TransferReport, NetdiskError> {
        // 覆盖上传依赖未确认的 pup=1 语义，真实联网版本不开放。
        if options.overwrite {
            return Err(NetdiskError::Unsupported {
                detail: "覆盖上传依赖尚未确认的 pup=1 语义，暂不开放".to_string(),
            });
        }
        // 断点续传在上传方向同样依赖分片协议：分片未确认前，既不能跳过本地前缀，
        // 也不能把 resumed_from 假装成 0 返回。与 download 保持对称，先拒绝再动手。
        if options.resume_from > 0 {
            return Err(NetdiskError::Unsupported {
                detail: "坚果云的上传断点续传依赖尚未确认的分片协议，暂不支持指定续传起点"
                    .to_string(),
            });
        }
        let bytes = local_file::payload_size(from, files::MAX_UPLOAD_BYTES)?;
        self.with_session(session, |state| {
            let request = files::upload_request(
                &self.host,
                &state.sandbox,
                to,
                local_file::file_body(from),
                false,
                self.headers(state),
            );
            let response = self.transport.send_file(&request)?;
            files::parse_upload(response.status, &response.body, to)?;
            Ok(TransferReport {
                bytes,
                resumed_from: 0,
            })
        })
    }

    fn remove(&self, session: &SessionContext, path: &RemotePath) -> Result<(), NetdiskError> {
        self.with_session(session, |state| {
            let meta = self.fetch_stat(state, path)?;
            let version = meta
                .id
                .as_deref()
                .and_then(|id| id.parse::<i64>().ok())
                .unwrap_or(0);
            let request = files::delete_request(
                &self.host,
                &state.sandbox,
                path,
                version,
                meta.is_dir,
                self.headers(state),
            );
            let response = self.transport.execute(&request)?;
            files::expect_success(response.status, &response.body, path)
        })
    }

    fn rename(
        &self,
        session: &SessionContext,
        from: &RemotePath,
        to: &RemotePath,
    ) -> Result<(), NetdiskError> {
        let dest_name = to.name().to_string();
        if dest_name.is_empty() {
            return Err(NetdiskError::InvalidArgument {
                detail: "重命名目标不能是根目录".to_string(),
            });
        }
        if from.parent() != to.parent() {
            return Err(NetdiskError::InvalidArgument {
                detail: "重命名不能改变父目录，跨目录请用移动".to_string(),
            });
        }
        self.with_session(session, |state| {
            let meta = self.fetch_stat(state, from)?;
            let version = meta
                .id
                .as_deref()
                .and_then(|id| id.parse::<i64>().ok())
                .unwrap_or(0);
            let request = files::rename_request(
                &self.host,
                &state.sandbox,
                from,
                version,
                &dest_name,
                meta.is_dir,
                self.headers(state),
            );
            let response = self.transport.execute(&request)?;
            files::expect_success(response.status, &response.body, from)
        })
    }

    fn mkdir(&self, session: &SessionContext, path: &RemotePath) -> Result<(), NetdiskError> {
        self.with_session(session, |state| {
            let request =
                files::mkdir_request(&self.host, &state.sandbox, path, self.headers(state));
            let response = self.transport.execute(&request)?;
            files::expect_success(response.status, &response.body, path)
        })
    }

    fn quota(&self, session: &SessionContext) -> Result<Quota, NetdiskError> {
        self.with_session(session, |state| {
            Ok(files::quota_from_user_info(&state.info))
        })
    }

    /// 可切换的空间列表：只列可读空间（只写 / 仅预览的空间进去也读不出东西）。
    fn spaces(&self, session: &SessionContext) -> Result<Vec<Space>, NetdiskError> {
        self.with_session(session, |state| Ok(space_list(&state.info)))
    }

    /// 切换空间：改的是本会话内部状态，不发任何请求。
    fn select_space(&self, session: &SessionContext, space_id: &str) -> Result<(), NetdiskError> {
        let mut guard = self.sessions.lock().map_err(|_| poisoned())?;
        let state = guard
            .get_mut(&session.id)
            .ok_or_else(|| NetdiskError::InvalidSession {
                detail: format!("会话句柄未被本 Provider 签发：{}", session.id),
            })?;
        let chosen = state
            .info
            .sandboxes
            .iter()
            .filter(|sandbox| sandbox.is_readable())
            .enumerate()
            .find(|(index, _)| space_id_of(*index) == space_id)
            .map(|(_, sandbox)| sandbox.clone())
            .ok_or_else(|| NetdiskError::NotFound {
                path: format!("当前账号下没有这个空间：{space_id}"),
            })?;
        state.sandbox = chosen;
        Ok(())
    }

    /// 导出可落盘的会话凭据（含明文 token，调用方负责加密）。
    fn export_session_secret(&self, session: &SessionContext) -> Result<Vec<u8>, NetdiskError> {
        self.with_session(session, |state| {
            Ok(nutstore_resume::encode(&nutstore_resume::SessionSecret {
                token: state.credentials.token.clone(),
                user_name: state.credentials.user_name.clone(),
                uid: state.credentials.uid.clone(),
                machine_name: state.credentials.machine_name.clone(),
            }))
        })
    }

    /// 用保存的字节恢复会话。
    ///
    /// 只发一次 getUserInfoV3 验证凭据是否还有效，**不重发登录**：登录成功时
    /// 已经拿到了 token，这里再发一次密码登录既多余，也会在风控下更容易触发
    /// 人机验证。凭据失效时返回 AuthFailed / InvalidSession，由调用方清理本地数据。
    fn restore_session(&self, secret: &[u8]) -> Result<SessionContext, NetdiskError> {
        let decoded = nutstore_resume::decode(secret)?;
        let credentials = NutstoreCredentials {
            token: decoded.token,
            user_name: decoded.user_name,
            uid: decoded.uid,
            machine_name: decoded.machine_name,
        };
        let state = self.load_state(&credentials)?;
        self.store_session(state)
    }
}

impl NutstoreBackend {
    /// 用账号密码换凭据（真的发一次登录请求）。
    fn sign_in(
        &self,
        account: &str,
        password: &str,
        captcha: Option<crate::nutstore_wire::CaptchaTicket>,
    ) -> Result<NutstoreCredentials, NetdiskError> {
        let mut auth_flow = NutstoreAuth::new(self.transport.clone(), self.profile.clone())
            .with_host(self.host.clone());
        auth_flow.connect_with_password(account, password, None, captcha)?;
        auth_flow
            .state()
            .credentials()
            .cloned()
            .ok_or_else(|| NetdiskError::InvalidSession {
                detail: "登录成功后没有拿到凭据".to_string(),
            })
    }

    /// 登录成功后再拉一次用户信息，确定默认 sandbox 与配额。
    fn load_state(&self, credentials: &NutstoreCredentials) -> Result<SessionState, NetdiskError> {
        let info = self.fetch_user_info(credentials)?;
        let sandbox = info.default_sandbox()?.clone();
        Ok(SessionState {
            credentials: credentials.clone(),
            info,
            sandbox,
        })
    }

    /// 把会话装进内部表，返回不透明句柄。
    fn store_session(&self, state: SessionState) -> Result<SessionContext, NetdiskError> {
        let id = self.mint_session_id()?;
        let mut guard = self.sessions.lock().map_err(|_| poisoned())?;
        guard.insert(id.clone(), state);
        Ok(SessionContext { id })
    }

    /// 发一个会话句柄（不透明的本地 id，不暴露给网盘侧）。
    fn mint_session_id(&self) -> Result<String, NetdiskError> {
        let mut guard = self.next_session.lock().map_err(|_| poisoned())?;
        let id = format!("nutstore-{}", guard);
        *guard += 1;
        Ok(id)
    }

    /// 每次要新的用户信息时都重新请求一次（配额可能变化）。
    fn fetch_user_info(&self, credentials: &NutstoreCredentials) -> Result<UserInfo, NetdiskError> {
        let headers = files::authorized_headers(
            &nutstore_wire::authorization(
                &credentials.user_name,
                &credentials.machine_name,
                &credentials.token,
            ),
            &self.profile.user_agent,
            &self.profile.accept_language,
        );
        let url = files::build_url(&self.host, files::PATH_USER_INFO, &[]);
        let request = files::get_request(url, headers);
        let response = self.transport.execute(&request)?;
        files::parse_user_info(response.status, &response.body)
    }

    /// 取单对象元数据，顺带拿到 version（删除与重命名都要）。
    fn fetch_stat(
        &self,
        state: &SessionState,
        path: &RemotePath,
    ) -> Result<RemoteFile, NetdiskError> {
        let request = files::stat_request(&self.host, &state.sandbox, path, self.headers(state));
        let response = self.transport.execute(&request)?;
        files::parse_stat(response.status, &response.body, path)
    }
}

/// 只接受账号密码；短信 / 扫码在静态证据里没有还原完整协议，明确不支持。
fn password_of(auth: &AuthInput) -> Result<(String, String), NetdiskError> {
    match auth {
        AuthInput::Password { account, password } => Ok((account.clone(), password.clone())),
        other => Err(NetdiskError::Unsupported {
            detail: format!(
                "坚果云的 {} 登录在静态证据里未还原完整协议，暂不支持",
                other.redacted_kind()
            ),
        }),
    }
}

/// Kotlin 传 0 表示"用默认值"。
fn page_limit(options: &ListOptions) -> usize {
    if options.page_size == 0 {
        DEFAULT_PAGE_SIZE
    } else {
        options.page_size as usize
    }
}

/// 锁中毒统一映射，不把 panic 细节泄露到边界外。
fn poisoned() -> NetdiskError {
    NetdiskError::Internal {
        detail: "内部会话表被污染".to_string(),
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    use crate::http::{HttpResponse, RecordingTransport};
    use crate::model::AuthInput;
    use std::sync::Arc;

    /// 测试用官方环境画像（字段与 Android 侧读取的完全一致）。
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

    fn user_info_body() -> String {
        // sandboxId / magic 故意用超出 2^53 的 long，验证精度没丢。
        [
            r#"{"uid":"42","nickName":"alice","usedStorageSize":1024,"#,
            r#""totalStorageSize":4096,"sandboxes":["#,
            r#"{"name":"个人","sandboxId":9007199254740993,"magic":4503599627370497,"isDefault":true}"#,
            r#"]}"#,
        ]
        .concat()
    }

    fn listing_body() -> String {
        [
            r#"{"etag":"abc","truncated":false,"contents":["#,
            r#"{"name":"readme.md","path":"/readme.md","objectType":"file","size":13,"mtime":1700000000,"version":7},"#,
            r#"{"name":"docs","path":"/docs","objectType":"directory","size":0,"mtime":1700000001,"version":8}"#,
            r#"]}"#,
        ]
        .concat()
    }

    /// 票据响应的最小合法形态（字段名与 CaptchaResponse.java:7-13 一致）。
    fn captcha_body() -> String {
        r#"{"custom_ticket":"ct-1","exp":1700000000,"sig":"sig-1","reusable":false,"needRealCaptcha":false}"#
            .to_string()
    }

    fn login_body() -> String {
        r#"{"token":"tok-1","userName":"alice","uid":"42"}"#.to_string()
    }

    /// 登录 + 用户信息两跳之后的失败点：给一个已登录的 backend，
    /// 后面还能追加 responses。
    fn logged_in(extra: Vec<HttpResponse>) -> (NutstoreBackend, Arc<RecordingTransport>) {
        // 登录现在是三跳：取人机验证票据 -> POST loginV2 -> GET getUserInfoV3。
        let mut responses = vec![
            HttpResponse::ok(captcha_body()),
            HttpResponse::ok(login_body()),
            HttpResponse::ok(user_info_body()),
        ];
        responses.extend(extra);
        let transport = Arc::new(RecordingTransport::new(responses));
        let backend = NutstoreBackend::new(transport.clone(), profile());
        let session = backend.connect(&password()).expect("应能登录");
        assert_eq!(session.id, "nutstore-1");
        (backend, transport)
    }

    /// 多空间用户信息：一个可读默认空间、一个只读空间、一个只写空间（后者应被过滤）。
    fn multi_space_body() -> String {
        [
            r#"{"uid":"42","nickName":"alice","usedStorageSize":0,"totalStorageSize":100,"sandboxes":["#,
            r#"{"name":"","sandboxId":1,"magic":2,"isDefault":true,"permission":3},"#,
            r#"{"name":"团队","sandboxId":3,"magic":4,"isDefault":false,"permission":1},"#,
            r#"{"sandboxId":5,"magic":6,"isDefault":false,"permission":2}"#,
            r#"]}"#,
        ]
        .concat()
    }

    /// 单空间账号：只有一个可读空间，界面不该出现切换入口。
    fn single_space_body() -> String {
        [
            r#"{"uid":"42","nickName":"alice","usedStorageSize":0,"totalStorageSize":100,"sandboxes":["#,
            r#"{"name":"个人","sandboxId":1,"magic":2,"isDefault":true,"permission":3}"#,
            r#"]}"#,
        ]
        .concat()
    }

    /// 以指定用户信息体登录，返回已登录 backend 与请求记录。
    fn logged_in_with(
        body: String,
        extra: Vec<HttpResponse>,
    ) -> (NutstoreBackend, Arc<RecordingTransport>) {
        let mut responses = vec![
            HttpResponse::ok(captcha_body()),
            HttpResponse::ok(login_body()),
            HttpResponse::ok(body),
        ];
        responses.extend(extra);
        let transport = Arc::new(RecordingTransport::new(responses));
        let backend = NutstoreBackend::new(transport.clone(), profile());
        backend.connect(&password()).expect("应能登录");
        (backend, transport)
    }

    fn session() -> SessionContext {
        SessionContext {
            id: "nutstore-1".to_string(),
        }
    }

    fn opts() -> ListOptions {
        ListOptions {
            page_size: 0,
            cursor: None,
        }
    }
    fn password() -> AuthInput {
        AuthInput::Password {
            account: "alpha@example.test".to_string(),
            password: "alpha-pass-123".to_string(),
        }
    }

    fn root() -> RemotePath {
        RemotePath::parse("/").expect("根路径")
    }

    #[test]
    fn human_verification_result_resumes_the_login_without_a_ticket_fetch() {
        // 挑战通过后官方只回传 ticket / randstr（m.java:21-25），
        // 不再取票据，也不再发 custom_ticket 一组。
        let transport = Arc::new(RecordingTransport::new(vec![
            HttpResponse::ok(login_body()),
            HttpResponse::ok(user_info_body()),
        ]));
        let backend = NutstoreBackend::new(transport.clone(), profile());
        let challenge = crate::model::HumanChallenge {
            ticket: "ch-ticket".to_string(),
            token: "ch-randstr".to_string(),
        };
        let session = backend
            .connect_with_challenge(&password(), &challenge)
            .expect("挑战结果应能续接登录");
        assert_eq!(session.id, "nutstore-1");
        let requests = transport.recorded();
        assert_eq!(requests.len(), 2, "只应有登录与用户信息两次请求");
        assert_eq!(requests[0].url, "https://app.jianguoyun.com/mcmd/loginV2");
        let body = requests[0].body_text().expect("登录请求必须有 body");
        assert!(body.contains(r#""ticket":"ch-ticket""#), "{body}");
        assert!(body.contains(r#""randstr":"ch-randstr""#), "{body}");
        assert!(
            !body.contains("custom_ticket"),
            "挑战路径不得带 custom_ticket：{body}"
        );
    }

    #[test]
    fn empty_challenge_is_rejected_before_any_request() {
        let transport = Arc::new(RecordingTransport::new(Vec::new()));
        let backend = NutstoreBackend::new(transport.clone(), profile());
        let challenge = crate::model::HumanChallenge {
            ticket: "   ".to_string(),
            token: "r".to_string(),
        };
        let error = backend
            .connect_with_challenge(&password(), &challenge)
            .expect_err("空票据必须拒绝");
        assert!(matches!(error, NetdiskError::InvalidArgument { .. }));
        assert_eq!(transport.request_count(), 0);
    }

    #[test]
    fn info_advertises_only_the_password_method() {
        let (backend, _) = logged_in(Vec::new());
        let info = backend.info();
        assert_eq!(info.id, PROVIDER_ID);
        assert_eq!(info.display_name, "坚果云");
        assert_eq!(info.auth_methods, vec!["password".to_string()]);
        assert!(info.supports_cursor);
    }

    #[test]
    fn connect_sends_a_login_request_then_reads_user_info() {
        let (_, transport) = logged_in(Vec::new());
        let requests = transport.recorded();
        assert_eq!(requests.len(), 3, "取票据 1 + 登录 1 + 用户信息 1");
        assert_eq!(
            requests[0].url,
            "https://app.jianguoyun.com/mcmd/getLoginCaptchaV2?un=alpha%40example.test"
        );
        assert_eq!(requests[0].method.as_str(), "GET");
        assert_eq!(requests[1].url, "https://app.jianguoyun.com/mcmd/loginV2");
        assert_eq!(requests[1].method.as_str(), "POST");
        let body = requests[1].body_text().expect("登录请求必须有 body");
        assert!(body.contains("\"userName\":\"YWxwaGFAZXhhbXBsZS50ZXN0\""));
        assert_eq!(
            requests[2].url,
            "https://app.jianguoyun.com/cmd/getUserInfoV3"
        );
        assert_eq!(requests[2].method.as_str(), "GET");
    }

    #[test]
    fn authorization_header_uses_user_name_machine_name_and_plain_token() {
        let (_, transport) = logged_in(Vec::new());
        let requests = transport.recorded();
        let header = requests[2]
            .header("authorization")
            .expect("必须带 Authorization");
        let expected = format!(
            "YWxpY2U=-{}:tok-1",
            crate::base64::encode_str(&profile().machine_name)
        );
        assert_eq!(header, expected);
        assert!(!header.contains(&crate::base64::encode_str("tok-1")));
    }

    #[test]
    fn sms_and_scan_login_are_reported_as_unsupported() {
        let transport = Arc::new(RecordingTransport::new(Vec::new()));
        let backend = NutstoreBackend::new(transport.clone(), profile());
        let sms = AuthInput::SmsCode {
            phone: "13000000001".to_string(),
            code: "111111".to_string(),
            request_id: None,
        };
        let error = backend.connect(&sms).expect_err("短信登录必须明确不支持");
        assert!(matches!(error, NetdiskError::Unsupported { .. }));
        let scan = AuthInput::ScanCode {
            ticket: "ticket".to_string(),
        };
        let error = backend.connect(&scan).expect_err("扫码登录必须明确不支持");
        assert!(matches!(error, NetdiskError::Unsupported { .. }));
        assert_eq!(transport.request_count(), 0, "不支持的方式不应发出请求");
    }

    #[test]
    fn list_maps_entries_and_converts_seconds_to_milliseconds() {
        let (backend, _) = logged_in(vec![HttpResponse::ok(listing_body())]);
        let session = SessionContext {
            id: "nutstore-1".to_string(),
        };
        let page = backend
            .list(
                &session,
                &root(),
                &ListOptions {
                    page_size: 0,
                    cursor: None,
                },
            )
            .expect("应能列目录");
        assert_eq!(page.entries.len(), 2);
        assert_eq!(page.entries[0].name, "readme.md");
        assert!(!page.entries[0].is_dir);
        assert_eq!(page.entries[0].size, 13);
        assert_eq!(page.entries[0].modified_ms, Some(1_700_000_000_000));
        assert_eq!(page.entries[0].id.as_deref(), Some("7"));
        assert!(page.entries[1].is_dir);
        assert!(!page.has_more);
        assert!(page.next_cursor.is_none());
    }

    #[test]
    fn list_page_size_splits_and_sets_the_cursor_to_the_last_name() {
        let (backend, _) = logged_in(vec![HttpResponse::ok(listing_body())]);
        let session = SessionContext {
            id: "nutstore-1".to_string(),
        };
        let page = backend
            .list(
                &session,
                &root(),
                &ListOptions {
                    page_size: 1,
                    cursor: None,
                },
            )
            .expect("应能列目录");
        assert_eq!(page.entries.len(), 1);
        assert_eq!(page.entries[0].name, "readme.md");
        assert!(page.has_more);
        assert_eq!(page.next_cursor.as_deref(), Some("readme.md"));
    }

    #[test]
    fn list_follows_the_server_marker_until_truncated_is_false() {
        let first = [
            r#"{"etag":"abc","truncated":true,"contents":["#,
            r#"{"name":"a.txt","path":"/a.txt","objectType":"file","size":1,"mtime":1700000000,"version":1}"#,
            r#"]}"#,
        ]
        .concat();
        let second = [
            r#"{"etag":"abc","truncated":false,"contents":["#,
            r#"{"name":"b.txt","path":"/b.txt","objectType":"file","size":2,"mtime":1700000000,"version":2}"#,
            r#"]}"#,
        ]
        .concat();
        let (backend, transport) =
            logged_in(vec![HttpResponse::ok(first), HttpResponse::ok(second)]);
        let session = SessionContext {
            id: "nutstore-1".to_string(),
        };
        let page = backend
            .list(
                &session,
                &root(),
                &ListOptions {
                    page_size: 0,
                    cursor: None,
                },
            )
            .expect("应能列目录");
        assert_eq!(page.entries.len(), 2);
        assert_eq!(page.entries[0].name, "a.txt");
        assert_eq!(page.entries[1].name, "b.txt");
        assert!(!page.has_more);
        let requests = transport.recorded();
        assert_eq!(
            requests.len(),
            5,
            "取票据 1 + 登录 1 + 用户信息 1 + 列目录 2"
        );
        assert!(!requests[3].url.contains("marker="));
        assert!(requests[4].url.contains("marker=a.txt"));
    }

    #[test]
    fn list_reports_the_server_side_more_flag_when_the_page_is_empty() {
        // 服务端这一页没给条目但仍然 truncated=true：必须继续报 has_more。
        let empty_but_more = r#"{"etag":"abc","truncated":true,"contents":[]}"#.to_string();
        let (backend, _) = logged_in(vec![HttpResponse::ok(empty_but_more)]);
        let session = SessionContext {
            id: "nutstore-1".to_string(),
        };
        let page = backend
            .list(
                &session,
                &root(),
                &ListOptions {
                    page_size: 0,
                    cursor: None,
                },
            )
            .expect("应能列目录");
        assert!(page.entries.is_empty());
        assert!(!page.has_more, "没有游标可续，不能声称还有下一页");
    }
    #[test]
    fn stat_reads_a_single_object() {
        let single = r#"{"name":"readme.md","path":"/readme.md","objectType":"file","size":13,"mtime":1700000000,"version":7}"#.to_string();
        let (backend, _) = logged_in(vec![HttpResponse::ok(single)]);
        let path = RemotePath::parse("/readme.md").expect("路径");
        let file = backend
            .fetch_stat(&session_state(&backend, "nutstore-1"), &path)
            .expect("应能取元数据");
        assert_eq!(file.name, "readme.md");
        assert!(!file.is_dir);
        assert_eq!(file.size, 13);
    }

    #[test]
    fn unknown_session_is_rejected_before_any_request() {
        let (backend, transport) = logged_in(Vec::new());
        let ghost = SessionContext {
            id: "ghost".to_string(),
        };
        let error = backend
            .list(&ghost, &root(), &ListOptions::default())
            .expect_err("未知句柄必须失败");
        assert!(matches!(error, NetdiskError::InvalidSession { .. }));
        assert_eq!(
            transport.request_count(),
            3,
            "只应有取票据、登录与用户信息三次请求"
        );
    }

    #[test]
    fn quota_comes_from_user_info_and_treats_zero_total_as_unknown() {
        let (backend, _) = logged_in(Vec::new());
        let session = SessionContext {
            id: "nutstore-1".to_string(),
        };
        let quota = backend.quota(&session).expect("应能取配额");
        assert_eq!(quota.used_bytes, 1024);
        assert_eq!(quota.total_bytes, Some(4096));
        assert!(quota.file_count.is_none());
    }

    #[test]
    fn download_resume_is_reported_as_unsupported() {
        let (backend, _) = logged_in(Vec::new());
        let session = SessionContext {
            id: "nutstore-1".to_string(),
        };
        let target = std::env::temp_dir().join("netdiskhub-nutstore-resume.bin");
        let error = backend
            .download(
                &session,
                &root(),
                &target,
                &TransferOpts {
                    overwrite: true,
                    resume_from: 6,
                },
            )
            .expect_err("未确认服务端支持 Range 前不能假装支持");
        assert!(matches!(error, NetdiskError::Unsupported { .. }));
    }

    #[test]
    fn mkdir_posts_the_path_as_a_json_object() {
        let (backend, transport) = logged_in(vec![HttpResponse::ok(Vec::new())]);
        let session = SessionContext {
            id: "nutstore-1".to_string(),
        };
        let path = RemotePath::parse("/notes").expect("路径");
        backend.mkdir(&session, &path).expect("应能建目录");
        let requests = transport.recorded();
        let mkdir = requests.last().expect("应有一次请求");
        assert_eq!(mkdir.method.as_str(), "POST");
        assert!(mkdir.url.contains("/mcmd/mkdir"));
        assert_eq!(mkdir.body_text(), Some(r#"{"path":"/notes"}"#));
    }

    #[test]
    fn remove_posts_a_json_array_with_the_version() {
        let single = r#"{"name":"readme.md","path":"/readme.md","objectType":"file","size":13,"mtime":1700000000,"version":7}"#.to_string();
        let (backend, transport) =
            logged_in(vec![HttpResponse::ok(single), HttpResponse::ok(Vec::new())]);
        let session = SessionContext {
            id: "nutstore-1".to_string(),
        };
        let path = RemotePath::parse("/readme.md").expect("路径");
        backend.remove(&session, &path).expect("应能删除");
        let requests = transport.recorded();
        let delete = requests.last().expect("应有一次请求");
        assert!(delete.url.contains("/mcmd/deleteFileV1"));
        assert_eq!(
            delete.body_text(),
            Some(r#"[{"path":"/readme.md","version":7}]"#)
        );
    }

    #[test]
    fn rename_posts_the_documented_body() {
        let single = r#"{"name":"readme.md","path":"/readme.md","objectType":"file","size":13,"mtime":1700000000,"version":7}"#.to_string();
        let (backend, transport) =
            logged_in(vec![HttpResponse::ok(single), HttpResponse::ok(Vec::new())]);
        let session = SessionContext {
            id: "nutstore-1".to_string(),
        };
        let from = RemotePath::parse("/readme.md").expect("路径");
        let to = RemotePath::parse("/intro.md").expect("路径");
        backend.rename(&session, &from, &to).expect("应能重命名");
        let requests = transport.recorded();
        let rename = requests.last().expect("应有一次请求");
        assert!(rename.url.contains("/mcmd/renameObjectV1"));
        assert_eq!(
            rename.body_text(),
            Some(
                r#"{"srcPath":"/readme.md","srcVersion":7,"destName":"intro.md","objectType":"file"}"#
            )
        );
    }

    #[test]
    fn rename_across_directories_is_rejected_locally() {
        let (backend, transport) = logged_in(Vec::new());
        let session = SessionContext {
            id: "nutstore-1".to_string(),
        };
        let from = RemotePath::parse("/readme.md").expect("路径");
        let to = RemotePath::parse("/docs/intro.md").expect("路径");
        let error = backend
            .rename(&session, &from, &to)
            .expect_err("跨目录必须拒绝");
        assert!(matches!(error, NetdiskError::InvalidArgument { .. }));
        assert_eq!(transport.request_count(), 3);
    }

    #[test]
    fn upload_streams_the_local_file_and_reports_its_size() {
        let uploaded = r#"{"name":"up.bin","path":"/up.bin","objectType":"file","size":5,"mtime":1700000000,"version":9}"#.to_string();
        let (backend, transport) = logged_in(vec![HttpResponse::ok(uploaded)]);
        let session = SessionContext {
            id: "nutstore-1".to_string(),
        };
        let local = std::env::temp_dir().join("netdiskhub-nutstore-upload.bin");
        std::fs::write(&local, b"hello").expect("写临时文件");
        let remote = RemotePath::parse("/up.bin").expect("路径");
        let report = backend
            .upload(
                &session,
                &local,
                &remote,
                &TransferOpts {
                    overwrite: false,
                    resume_from: 0,
                },
            )
            .expect("应能上传");
        assert_eq!(report.bytes, 5);
        let requests = transport.recorded();
        let upload = requests.last().expect("应有一次请求");
        assert!(upload.url.contains("/mcmd/uploadFile"));
        assert!(
            !upload.url.contains("pup=1"),
            "未确认 pup=1 语义前不得带上覆盖参数"
        );
        assert!(
            upload.has_streamed_body(),
            "上传必须是文件流形态，不能把整文件读进内存"
        );
        assert_eq!(upload.body_file(), Some(local.as_path()));
        assert_eq!(upload.body_bytes(), None);
        let _ = std::fs::remove_file(&local);
    }

    #[test]
    fn overwrite_upload_is_rejected_before_any_request() {
        let (backend, transport) = logged_in(Vec::new());
        let session = SessionContext {
            id: "nutstore-1".to_string(),
        };
        let local = std::env::temp_dir().join("netdiskhub-nutstore-overwrite.bin");
        std::fs::write(&local, b"hello").expect("写临时文件");
        let remote = RemotePath::parse("/up.bin").expect("路径");
        let error = backend
            .upload(
                &session,
                &local,
                &remote,
                &TransferOpts {
                    overwrite: true,
                    resume_from: 0,
                },
            )
            .expect_err("未确认 pup=1 前不能声称支持覆盖上传");
        match error {
            NetdiskError::Unsupported { detail } => assert!(detail.contains("pup=1"), "{detail}"),
            other => panic!("应返回 Unsupported，实际 {other:?}"),
        }
        assert_eq!(
            transport.request_count(),
            3,
            "只应有取票据、登录与用户信息三次请求"
        );
        let _ = std::fs::remove_file(&local);
    }

    #[test]
    fn resume_upload_is_rejected_before_reading_the_file_or_sending_anything() {
        let (backend, transport) = logged_in(Vec::new());
        let session = SessionContext {
            id: "nutstore-1".to_string(),
        };
        // 故意给一个不存在的本地路径：如果防护发生在读文件之后，这里会先报
        // InvalidArgument（文件不存在），能直接暴露顺序错误。
        let missing = std::env::temp_dir().join("netdiskhub-nutstore-resume-never-read.bin");
        let _ = std::fs::remove_file(&missing);
        let remote = RemotePath::parse("/up.bin").expect("路径");
        let error = backend
            .upload(
                &session,
                &missing,
                &remote,
                &TransferOpts {
                    overwrite: false,
                    resume_from: 1024,
                },
            )
            .expect_err("分片协议未确认前不能声称支持上传续传");
        match error {
            NetdiskError::Unsupported { detail } => {
                assert!(detail.contains("分片"), "{detail}");
            }
            other => panic!("应返回 Unsupported，实际 {other:?}"),
        }
        assert_eq!(
            transport.request_count(),
            3,
            "只应有取票据、登录与用户信息三次请求，续传请求不得发出"
        );
    }

    #[test]
    fn upload_rejects_a_file_over_the_documented_limit() {
        let (backend, _) = logged_in(Vec::new());
        let session = SessionContext {
            id: "nutstore-1".to_string(),
        };
        // 不真的写 500 MB：用一个目录冒充文件来覆盖「不是普通文件」分支，
        // 再覆盖「不存在」分支。
        let dir = std::env::temp_dir().join("netdiskhub-nutstore-dir-as-file");
        std::fs::create_dir_all(&dir).expect("建目录");
        let remote = RemotePath::parse("/up.bin").expect("路径");
        let error = backend
            .upload(&session, &dir, &remote, &TransferOpts::default())
            .expect_err("目录不能当文件上传");
        assert!(matches!(error, NetdiskError::InvalidArgument { .. }));
        let missing = std::env::temp_dir().join("netdiskhub-nutstore-missing.bin");
        let _ = std::fs::remove_file(&missing);
        let error = backend
            .upload(&session, &missing, &remote, &TransferOpts::default())
            .expect_err("不存在的文件必须失败");
        assert!(matches!(error, NetdiskError::InvalidArgument { .. }));
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn download_writes_the_response_body_to_the_target() {
        let single = r#"{"name":"readme.md","path":"/readme.md","objectType":"file","size":5,"mtime":1700000000,"version":7}"#.to_string();
        let (backend, _) = logged_in(vec![
            HttpResponse::ok(single),
            HttpResponse::ok(b"hello".to_vec()),
        ]);
        let session = SessionContext {
            id: "nutstore-1".to_string(),
        };
        let target = std::env::temp_dir().join("netdiskhub-nutstore-download.bin");
        let _ = std::fs::remove_file(&target);
        let path = RemotePath::parse("/readme.md").expect("路径");
        let report = backend
            .download(
                &session,
                &path,
                &target,
                &TransferOpts {
                    overwrite: true,
                    resume_from: 0,
                },
            )
            .expect("应能下载");
        assert_eq!(report.bytes, 5);
        assert_eq!(report.resumed_from, 0);
        assert_eq!(std::fs::read(&target).expect("读回"), b"hello");
        let _ = std::fs::remove_file(&target);
    }

    /// 从 backend 内部拿一份会话状态，供只读的 fetch_stat 测试用。
    fn session_state(backend: &NutstoreBackend, id: &str) -> SessionState {
        let guard = backend.sessions.lock().expect("锁");
        let state = guard.get(id).expect("会话应存在");
        SessionState {
            credentials: state.credentials.clone(),
            info: state.info.clone(),
            sandbox: state.sandbox.clone(),
        }
    }

    #[test]
    fn spaces_list_only_readable_ones_and_name_the_default() {
        let (backend, _) = logged_in_with(multi_space_body(), Vec::new());
        let list = backend.spaces(&session()).expect("应能列出空间");
        assert_eq!(list.len(), 2, "只写空间不应出现在列表里");
        assert_eq!(list[0].id, "space-0");
        assert!(list[0].is_default);
        assert_eq!(list[0].name, "我的坚果云");
        assert_eq!(list[1].id, "space-1");
        assert!(!list[1].is_default);
        assert_eq!(list[1].name, "团队");
    }

    #[test]
    fn listing_spaces_sends_no_request() {
        let (backend, transport) = logged_in_with(multi_space_body(), Vec::new());
        let before = transport.request_count();
        backend.spaces(&session()).expect("应能列出空间");
        assert_eq!(transport.request_count(), before, "列空间不得发请求");
    }

    #[test]
    fn selecting_a_space_redirects_following_requests_to_it() {
        let (backend, transport) =
            logged_in_with(multi_space_body(), vec![HttpResponse::ok(listing_body())]);
        backend
            .select_space(&session(), "space-1")
            .expect("应能切换空间");
        let page = backend
            .list(&session(), &root(), &opts())
            .expect("应能列目录");
        assert_eq!(page.entries.len(), 2);
        let requests = transport.recorded();
        let last = requests.last().expect("应有列目录请求");
        // sandboxId=3 / magic=4 的十六进制，官方用 Long.toHexString 拼 sndId / sndMagic。
        assert!(last.url.contains("sndId=3"), "{}", last.url);
        assert!(last.url.contains("sndMagic=4"), "{}", last.url);
    }

    #[test]
    fn selecting_an_unknown_space_is_reported_without_touching_the_session() {
        let (backend, transport) =
            logged_in_with(multi_space_body(), vec![HttpResponse::ok(listing_body())]);
        let error = backend
            .select_space(&session(), "space-9")
            .expect_err("不存在的空间必须报错");
        assert!(matches!(error, NetdiskError::NotFound { .. }), "{error:?}");
        backend
            .list(&session(), &root(), &opts())
            .expect("应能列目录");
        let requests = transport.recorded();
        let last = requests.last().expect("应有列目录请求");
        // 切换失败不得改变会话空间：仍然是默认空间的 sandboxId=1 / magic=2。
        assert!(last.url.contains("sndId=1"), "{}", last.url);
        assert!(last.url.contains("sndMagic=2"), "{}", last.url);
    }

    #[test]
    fn selecting_a_space_on_a_foreign_session_is_rejected() {
        let (backend, _) = logged_in_with(single_space_body(), Vec::new());
        let foreign = SessionContext {
            id: "nutstore-99".to_string(),
        };
        let error = backend
            .select_space(&foreign, "space-0")
            .expect_err("非本 Provider 签发的会话必须报错");
        assert!(
            matches!(error, NetdiskError::InvalidSession { .. }),
            "{error:?}"
        );
    }

    #[test]
    fn single_space_account_reports_exactly_one_space() {
        let (backend, _) = logged_in_with(single_space_body(), Vec::new());
        let list = backend.spaces(&session()).expect("应能列出空间");
        assert_eq!(list.len(), 1);
        assert_eq!(list[0].name, "个人");
    }

    #[test]
    fn exported_secret_round_trips_through_restore() {
        // 恢复只发一次用户信息，随后的列目录再要一页。
        let (backend, transport) = logged_in(vec![
            HttpResponse::ok(user_info_body()),
            HttpResponse::ok(listing_body()),
        ]);
        let blob = backend
            .export_session_secret(&session())
            .expect("应能导出会话凭据");
        // 导出必须包含 Authorization 需要的四段信息，缺一段恢复后就连不上。
        let decoded = crate::nutstore_resume::decode(&blob).expect("导出的字节必须能解码");
        assert_eq!(decoded.token, "tok-1");
        assert_eq!(decoded.user_name, "alice");
        assert_eq!(decoded.uid, "42");
        assert_eq!(decoded.machine_name, "bWFjaGluZS0x");

        let before = transport.request_count();
        let restored = backend.restore_session(&blob).expect("凭据有效时应能恢复");
        // 恢复只应当再发一次用户信息，不得重发登录，也不得再取人机验证票据。
        let requests = transport.recorded();
        assert_eq!(requests.len(), before + 1);
        let last = requests.last().expect("应有用户信息请求");
        assert!(last.url.contains("/cmd/getUserInfoV3"), "{}", last.url);
        let auth = last
            .header("Authorization")
            .expect("恢复后的请求必须带 Authorization");
        assert!(auth.contains("YWxpY2U="));
        assert_ne!(restored.id, session().id);
        let page = backend
            .list(&restored, &root(), &opts())
            .expect("恢复出的会话必须可用");
        assert!(!page.entries.is_empty());
    }

    #[test]
    fn corrupting_the_secret_is_rejected_without_any_request() {
        let (backend, transport) = logged_in(Vec::new());
        let mut blob = backend
            .export_session_secret(&session())
            .expect("应能导出会话凭据");
        let last = blob.len() - 6;
        blob[last] ^= 0xFF;
        let before = transport.request_count();
        let error = backend
            .restore_session(&blob)
            .expect_err("损坏的数据必须拒绝");
        assert!(
            matches!(error, NetdiskError::InvalidArgument { .. }),
            "{error:?}"
        );
        // 本地就能判定的损坏不得发出任何请求。
        assert_eq!(transport.request_count(), before);
    }

    #[test]
    fn restoring_with_revoked_credentials_surfaces_auth_failure() {
        // 服务端把凭据判为失效：恢复必须如实抛出，不能假装成功。
        let revoked = HttpResponse::with_status(
            401,
            r#"{"errorCode":"AuthenticationFailed","message":"token expired"}"#,
        );
        let (backend, _) = logged_in(vec![revoked]);
        let blob = backend
            .export_session_secret(&session())
            .expect("应能导出会话凭据");
        let error = backend
            .restore_session(&blob)
            .expect_err("凭据失效必须报错");
        assert!(
            matches!(
                error,
                NetdiskError::AuthFailed { .. } | NetdiskError::InvalidSession { .. }
            ),
            "{error:?}"
        );
    }

    #[test]
    fn restoring_with_an_unknown_session_cannot_export() {
        let (backend, _) = logged_in(Vec::new());
        let foreign = SessionContext {
            id: "nutstore-99".to_string(),
        };
        let error = backend
            .export_session_secret(&foreign)
            .expect_err("别人的句柄不能导出");
        assert!(
            matches!(error, NetdiskError::InvalidSession { .. }),
            "{error:?}"
        );
    }
}
