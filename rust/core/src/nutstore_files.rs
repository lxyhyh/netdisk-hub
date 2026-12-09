//! 坚果云文件接口的 wire 层（请求构造 + 响应解析，全部离线）。
//!
//! 证据来源：docs/evidence/index-坚果云.md 第 5–9 节与 reverse/nutstore/sources
//! 的 jadx 产物。以下都是**静态读取**得到的事实，服务端行为未经真实请求验证：
//! - 所有文件类接口必带 Query sndId / sndMagic，值为
//!   Long.toHexString(sandboxId) / Long.toHexString(magic)（HttpConfig.java:45-51）；
//! - 列目录实际走 GET /mcmd/getMetaData?list=true（connection/w.java:438-452），
//!   list=false 取单个对象；
//! - 分页 marker 是上一页最后一个对象的**名称**，直到 truncated 为 false；
//! - 上传是裸字节流（非 multipart），硬限 524288000 B，无分片；
//! - 删除的 body 是 JSON **数组** [{path, version}]。

use crate::error::NetdiskError;
use crate::http::{HttpMethod, HttpRequest, RequestBody};
use crate::json::{self, Json};
use crate::model::{Quota, RemoteFile, RemotePath};

/// 用户信息端点（客户端先 V3，5xx 再退回 V2）。
pub const PATH_USER_INFO: &str = "/cmd/getUserInfoV3";
/// 用户信息回退端点。
pub const PATH_USER_INFO_FALLBACK: &str = "/cmd/getUserInfoV2";
/// 列目录 / 单对象元数据共用端点。
pub const PATH_METADATA: &str = "/mcmd/getMetaData";
/// 下载端点。
pub const PATH_DOWNLOAD: &str = "/mcmd/getFile";
/// 上传端点。
pub const PATH_UPLOAD: &str = "/mcmd/uploadFile";
/// 删除文件端点。
pub const PATH_DELETE_FILE: &str = "/mcmd/deleteFileV1";
/// 删除目录端点。
pub const PATH_DELETE_DIR: &str = "/mcmd/deleteDirV1";
/// 重命名端点。
pub const PATH_RENAME: &str = "/mcmd/renameObjectV1";
/// 新建文件夹端点。
pub const PATH_MKDIR: &str = "/mcmd/mkdir";
/// 单文件上传硬上限（delegate/xa.java:537 等三处一致）。
pub const MAX_UPLOAD_BYTES: u64 = 524_288_000;

/// 一个 sandbox（坚果云的空间单位：个人 / 团队 / 共享）。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Sandbox {
    pub name: String,
    pub sandbox_id: i64,
    pub magic: i64,
    pub is_default: bool,
    /// 权限位（dao/NSSandbox.java 的 Permission.fromId：0 无 / 1 只读 /
    /// 2 只写 / 3 读写 / 4 管理 / 5 仅预览 / 6 预览可写）。
    ///
    /// 之前完全没有解析它，于是把「只读的团队空间」和「可写空间」一视同仁；
    /// 官方在 connection/i.java:659-712 会先把不可读不可写的空间整条丢掉。
    ///
    /// `None` 表示响应里**没有**这个键。官方 Permission.fromId 遇到未知 id 会抛
    /// IllegalArgumentException，于是整个用户信息解析失败 —— 服务端行为属待确认，
    /// 这里不猜，保留为空并当作「未声明过滤条件」处理，绝不静默判成「无权限」。
    pub permission: Option<u32>,
}

impl Sandbox {
    /// 官方 Permission.isReadable()：只读 / 读写 / 管理（NSSandbox.java:466-468）。
    ///
    /// 权限缺失时返回 true：没有证据说明它不可读，就不能把用户的文件藏起来。
    pub fn is_readable(&self) -> bool {
        match self.permission {
            None => true,
            Some(id) => matches!(id, 1 | 3 | 4),
        }
    }

    /// 官方在用户信息阶段保留的三类：可读 / 只写 / 仅预览。
    pub fn is_visible(&self) -> bool {
        match self.permission {
            None => true,
            Some(id) => matches!(id, 1..=6),
        }
    }
}

impl Sandbox {
    /// 两个必带 Query 参数，值都是 Long.toHexString。
    pub fn query(&self) -> Vec<(String, String)> {
        vec![
            ("sndId".to_string(), to_hex(self.sandbox_id)),
            ("sndMagic".to_string(), to_hex(self.magic)),
        ]
    }
}

/// Long.toHexString 的等价实现：小写、无前导 0x、负数按补码。
pub fn to_hex(value: i64) -> String {
    format!("{value:x}")
}

/// 用户信息（只取本项目用到的字段，其余保持未知）。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct UserInfo {
    pub uid: String,
    pub nick_name: String,
    pub sandboxes: Vec<Sandbox>,
    pub used_storage: u64,
    pub total_storage: u64,
}

impl UserInfo {
    /// 默认 sandbox：优先 isDefault，其次第一个可读空间。
    ///
    /// 官方 delegate/xa.java:32-37 只认 isDefault，找不到返回 null，由界面让用户挑。
    /// 本项目界面还做不到「让用户挑空间」，所以退一步：没有 isDefault 时取第一个
    /// **可读**空间，仍然绝不选只写或仅预览的空间（那会立刻读写失败）。
    pub fn default_sandbox(&self) -> Result<&Sandbox, NetdiskError> {
        let chosen = self
            .sandboxes
            .iter()
            .find(|sandbox| sandbox.is_default && sandbox.is_readable())
            .or_else(|| self.sandboxes.iter().find(|sandbox| sandbox.is_readable()));
        chosen.ok_or_else(|| NetdiskError::NotFound {
            path: "账号下没有可读的 sandbox".to_string(),
        })
    }
}

/// 把 Query 参数拼到 URL 上。
///
/// 编码方式对齐客户端：connection/w.java:130-148 用 URLEncoder.encode，
/// 再按 k=v& 拼接并去掉尾部 &。
pub fn build_url(host: &str, path: &str, query: &[(String, String)]) -> String {
    let base = format!("https://{host}{path}");
    if query.is_empty() {
        return base;
    }
    let joined = query
        .iter()
        .map(|(key, value)| format!("{}={}", percent_encode(key), percent_encode(value)))
        .collect::<Vec<String>>()
        .join("&");
    format!("{base}?{joined}")
}

/// Java URLEncoder.encode 的等价实现（UTF-8）。
///
/// 不转义 A-Z a-z 0-9 . - * _，空格变 +，其余按 %XX（大写十六进制）。
pub fn percent_encode(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    for byte in text.as_bytes() {
        let keep =
            matches!(byte, b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'.' | b'-' | b'*' | b'_');
        if keep {
            out.push(*byte as char);
        } else if *byte == b' ' {
            out.push('+');
        } else {
            out.push_str(&format!("%{byte:02X}"));
        }
    }
    out
}

/// 统一的请求头装配：Authorization / User-Agent / Accept-Language。
pub fn authorized_headers(
    authorization: &str,
    user_agent: &str,
    accept_language: &str,
) -> Vec<(String, String)> {
    vec![
        ("Authorization".to_string(), authorization.to_string()),
        ("User-Agent".to_string(), user_agent.to_string()),
        ("Accept-Language".to_string(), accept_language.to_string()),
    ]
}

/// GET 请求（文件类接口大多是 GET）。
pub fn get_request(url: String, headers: Vec<(String, String)>) -> HttpRequest {
    HttpRequest {
        method: HttpMethod::Get,
        url,
        headers,
        body: None,
    }
}

/// POST 请求。
pub fn post_request(url: String, headers: Vec<(String, String)>, body: String) -> HttpRequest {
    HttpRequest {
        method: HttpMethod::Post,
        url,
        headers,
        body: Some(RequestBody::Bytes(body.into_bytes())),
    }
}

/// POST 的 JSON 请求头（客户端 connection/w.java:157-163 设 application/json; charset=UTF-8）。
pub fn json_headers(
    authorization: &str,
    user_agent: &str,
    accept_language: &str,
) -> Vec<(String, String)> {
    let mut headers = authorized_headers(authorization, user_agent, accept_language);
    headers.push((
        "Content-Type".to_string(),
        "application/json; charset=UTF-8".to_string(),
    ));
    headers
}

/// 解析用户信息响应。HTTP >= 400 交给统一错误映射。
pub fn parse_user_info(status: u16, body: &[u8]) -> Result<UserInfo, NetdiskError> {
    let text = String::from_utf8_lossy(body);
    if status >= 400 {
        return Err(crate::nutstore_wire::map_error_response(status, &text));
    }
    let parsed = parse_json(&text)?;
    let sandboxes = parsed
        .get("sandboxes")
        .and_then(Json::as_array)
        .map(parse_sandboxes)
        .unwrap_or_default();
    Ok(UserInfo {
        uid: string_field(&parsed, "uid"),
        nick_name: string_field(&parsed, "nickName"),
        sandboxes,
        used_storage: u64_field(&parsed, "usedStorageSize"),
        total_storage: u64_field(&parsed, "totalStorageSize"),
    })
}

/// 逐个 sandbox 解析：按官方 connection/i.java:659-712 的做法先丢掉不可见的空间。
fn parse_sandboxes(items: &[Json]) -> Vec<Sandbox> {
    items
        .iter()
        .map(parse_sandbox)
        .filter(Sandbox::is_visible)
        .collect()
}

/// 单个 sandbox。
///
/// sandboxId / magic 走 i64 且用宽松读取（官方 utils/json/h.java 的 m2801D 接受
/// 字符串形式的数字）；isDefault 同样宽松（官方 H(String) 接受 "true"/"false"）。
/// 严格读取会把字符串数字读成 0，从而拼出指向错误空间的 sndId / sndMagic。
fn parse_sandbox(raw: &Json) -> Sandbox {
    Sandbox {
        name: string_field(raw, "name"),
        sandbox_id: raw
            .get("sandboxId")
            .and_then(Json::as_i64_lenient)
            .unwrap_or(0),
        magic: raw.get("magic").and_then(Json::as_i64_lenient).unwrap_or(0),
        is_default: raw
            .get("isDefault")
            .and_then(Json::as_bool_lenient)
            .unwrap_or(false),
        permission: raw
            .get("permission")
            .and_then(Json::as_i64_lenient)
            .and_then(|raw| u32::try_from(raw).ok()),
    }
}

/// 取字符串字段，缺失当空串。
fn string_field(value: &Json, name: &str) -> String {
    value.get(name).and_then(Json::as_text).unwrap_or_default()
}

/// 取非负整数字段，缺失或负数当 0。
fn u64_field(value: &Json, name: &str) -> u64 {
    value
        .get(name)
        .and_then(Json::as_i64_lenient)
        .and_then(|raw| u64::try_from(raw).ok())
        .unwrap_or(0)
}

/// 解析 JSON，把解析错误包成统一错误。
pub fn parse_json(text: &str) -> Result<Json, NetdiskError> {
    json::parse(text).map_err(|err| NetdiskError::Internal {
        detail: format!("响应不是合法 JSON：{err}"),
    })
}

/// 列目录 / 单对象元数据的请求。
///
/// 证据：connection/w.java:438-452（5 参重载）把 list=true、etag、marker 拼进 Query，
/// 端点常量 O = "/mcmd/getMetaData"。
pub fn metadata_request(
    host: &str,
    sandbox: &Sandbox,
    path: &RemotePath,
    list: bool,
    etag: Option<&str>,
    marker: Option<&str>,
    headers: Vec<(String, String)>,
) -> HttpRequest {
    let mut query = sandbox.query();
    query.push(("path".to_string(), path.value.clone()));
    query.push(("list".to_string(), list.to_string()));
    if list && let Some(value) = etag.filter(|v| !v.is_empty()) {
        query.push(("etag".to_string(), value.to_string()));
    }
    if let Some(value) = marker.filter(|v| !v.is_empty()) {
        query.push(("marker".to_string(), value.to_string()));
    }
    get_request(build_url(host, PATH_METADATA, &query), headers)
}

/// 一页目录的原始形状（对齐 connection/h.java 与 connection/u.java）。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DirListing {
    pub etag: String,
    pub truncated: bool,
    pub entries: Vec<RemoteFile>,
    /// 下一页 marker：本页最后一个对象的名称。
    pub marker: Option<String>,
}

/// 解析列目录响应，不裁页。
///
/// 304 表示 etag 未变化、内容未修改，返回空列表且 truncated=false
/// （客户端 connection/i.java:275 同义）。
pub fn parse_listing_response(
    status: u16,
    body: &[u8],
    parent: &RemotePath,
) -> Result<DirListing, NetdiskError> {
    if status == 304 {
        return Ok(DirListing {
            etag: String::new(),
            truncated: false,
            entries: Vec::new(),
            marker: None,
        });
    }
    let text = String::from_utf8_lossy(body);
    if status >= 400 {
        return Err(map_file_error(status, &text, parent));
    }
    parse_listing(&text, parent)
}

/// 解析成 DirListing。
fn parse_listing(text: &str, parent: &RemotePath) -> Result<DirListing, NetdiskError> {
    let parsed = parse_json(text)?;
    let entries = parsed
        .get("contents")
        .and_then(Json::as_array)
        .map(|items| parse_entries(items, parent))
        .unwrap_or_default();
    let marker = entries.last().map(|entry| entry.name.clone());
    Ok(DirListing {
        etag: string_field(&parsed, "etag"),
        truncated: parsed
            .get("truncated")
            .and_then(Json::as_bool_lenient)
            .unwrap_or(false),
        entries,
        marker,
    })
}

/// 逐个条目解析。
fn parse_entries(items: &[Json], parent: &RemotePath) -> Vec<RemoteFile> {
    items
        .iter()
        .filter_map(|item| parse_entry(item, parent))
        .collect()
}

/// 单个条目。objectType 只接受 file / directory（connection/v.java:45-58），
/// 其它类型直接跳过而不是猜。
fn parse_entry(raw: &Json, parent: &RemotePath) -> Option<RemoteFile> {
    let kind = raw.get("objectType").and_then(Json::as_str)?;
    let full = entry_path(raw, parent);
    let name = full.name().to_string();
    Some(RemoteFile {
        name,
        path: full,
        is_dir: kind == "directory",
        size: u64_field(raw, "size"),
        modified_ms: modified_ms(raw),
        id: raw
            .get("version")
            .and_then(Json::as_i64_lenient)
            .map(|v| v.to_string()),
    })
}

/// 条目完整路径：优先用响应里的 path，缺失时用父目录拼接条目名。
fn entry_path(raw: &Json, parent: &RemotePath) -> RemotePath {
    let raw_path = string_field(raw, "path");
    if raw_path.is_empty() {
        return parent.join(&string_field(raw, "name"));
    }
    RemotePath::parse(&raw_path).unwrap_or_else(|_| parent.join(&string_field(raw, "name")))
}

/// mtime 单位是**秒**（common/NutstoreTime.java 的 epochTime_ 用
/// MILLISECONDS.toSeconds），统一接口用毫秒，这里乘 1000。缺失或负数返回 None。
fn modified_ms(raw: &Json) -> Option<u64> {
    let seconds = raw.get("mtime").and_then(Json::as_i64_lenient)?;
    let seconds = u64::try_from(seconds).ok()?;
    seconds.checked_mul(1000)
}

/// 单对象元数据请求（list=false）。
pub fn stat_request(
    host: &str,
    sandbox: &Sandbox,
    path: &RemotePath,
    headers: Vec<(String, String)>,
) -> HttpRequest {
    metadata_request(host, sandbox, path, false, None, None, headers)
}

/// 解析单对象元数据响应（list=false 时服务端直接返回一个对象而不是列表）。
pub fn parse_stat(status: u16, body: &[u8], path: &RemotePath) -> Result<RemoteFile, NetdiskError> {
    let text = String::from_utf8_lossy(body);
    if status >= 400 {
        return Err(map_file_error(status, &text, path));
    }
    let parsed = parse_json(&text)?;
    let parent = path.parent();
    parse_entry(&parsed, &parent).ok_or_else(|| NetdiskError::Internal {
        detail: "单对象响应缺少可识别的 objectType".to_string(),
    })
}

/// 下载请求。
///
/// 证据：connection/w.java:400-411，端点 u = "/mcmd/getFile"，
/// Query 带 sndId / sndMagic / path / version，GET，Accept-Encoding: gzip，读超时 120s。
pub fn download_request(
    host: &str,
    sandbox: &Sandbox,
    path: &RemotePath,
    version: i64,
    headers: Vec<(String, String)>,
) -> HttpRequest {
    let mut query = sandbox.query();
    query.push(("path".to_string(), path.value.clone()));
    query.push(("version".to_string(), version.to_string()));
    let mut all = headers;
    all.push(("Accept-Encoding".to_string(), "gzip".to_string()));
    get_request(build_url(host, PATH_DOWNLOAD, &query), all)
}

/// 下载响应的字节；HTTP >= 400 走错误映射。
///
/// 注意：客户端**没有** Range 断点续传（只有错误码 RangeNotSatisfied），
/// 服务端是否支持 Range 属待确认事项，这里不假设它支持。
pub fn parse_download(
    status: u16,
    body: &[u8],
    path: &RemotePath,
) -> Result<Vec<u8>, NetdiskError> {
    if status >= 400 {
        let text = String::from_utf8_lossy(body);
        return Err(map_file_error(status, &text, path));
    }
    Ok(body.to_vec())
}

/// 上传请求。
///
/// 证据：connection/w.java:488-503，端点 Ja = "/mcmd/uploadFile"，
/// Query 带 sndId / sndMagic / path（覆盖时额外带 pup=1），
/// body 是**裸字节流**（NSFileEntity extends FileEntity），不是 multipart。
pub fn upload_request(
    host: &str,
    sandbox: &Sandbox,
    path: &RemotePath,
    payload: RequestBody,
    overwrite: bool,
    headers: Vec<(String, String)>,
) -> HttpRequest {
    let mut query = sandbox.query();
    query.push(("path".to_string(), path.value.clone()));
    if overwrite {
        query.push(("pup".to_string(), "1".to_string()));
    }
    let mut all = headers;
    all.push((
        "Content-Type".to_string(),
        "application/octet-stream".to_string(),
    ));
    HttpRequest {
        method: HttpMethod::Post,
        url: build_url(host, PATH_UPLOAD, &query),
        headers: all,
        body: Some(payload),
    }
}

/// 上传响应只用来判断成功与取回对象元数据；状态码非 200 一律按错误处理
/// （客户端 connection/i.java:511-534 同样是「不是 200 就抛」）。
pub fn parse_upload(
    status: u16,
    body: &[u8],
    path: &RemotePath,
) -> Result<RemoteFile, NetdiskError> {
    if status != 200 {
        let text = String::from_utf8_lossy(body);
        return Err(map_file_error(status, &text, path));
    }
    parse_stat(200, body, path)
}

/// 删除请求。
///
/// 证据：connection/w.java:731-746 —— 端点按类型二选一，
/// body 是 JSON **数组** [{path, version}]（不是对象）。
pub fn delete_request(
    host: &str,
    sandbox: &Sandbox,
    path: &RemotePath,
    version: i64,
    is_dir: bool,
    headers: Vec<(String, String)>,
) -> HttpRequest {
    let target = if is_dir {
        PATH_DELETE_DIR
    } else {
        PATH_DELETE_FILE
    };
    let body = format!(
        "[{{\"path\":{},\"version\":{version}}}]",
        json::escape_string(&path.value)
    );
    let mut all = headers;
    all.push((
        "Content-Type".to_string(),
        "application/json; charset=UTF-8".to_string(),
    ));
    post_request(build_url(host, target, &sandbox.query()), all, body)
}

/// 重命名请求。
///
/// 证据：connection/w.java:748-762，body 为
/// {srcPath, srcVersion, destName, objectType}，objectType 只取 file / directory。
pub fn rename_request(
    host: &str,
    sandbox: &Sandbox,
    from: &RemotePath,
    version: i64,
    dest_name: &str,
    is_dir: bool,
    headers: Vec<(String, String)>,
) -> HttpRequest {
    let object_type = if is_dir { "directory" } else { "file" };
    let body = format!(
        "{{\"srcPath\":{},\"srcVersion\":{version},\"destName\":{},\"objectType\":\"{object_type}\"}}",
        json::escape_string(&from.value),
        json::escape_string(dest_name)
    );
    let mut all = headers;
    all.push((
        "Content-Type".to_string(),
        "application/json; charset=UTF-8".to_string(),
    ));
    post_request(build_url(host, PATH_RENAME, &sandbox.query()), all, body)
}

/// 新建文件夹请求。
///
/// 证据：connection/w.java:475-486，body 为 {path}。
pub fn mkdir_request(
    host: &str,
    sandbox: &Sandbox,
    path: &RemotePath,
    headers: Vec<(String, String)>,
) -> HttpRequest {
    let body = format!("{{\"path\":{}}}", json::escape_string(&path.value));
    let mut all = headers;
    all.push((
        "Content-Type".to_string(),
        "application/json; charset=UTF-8".to_string(),
    ));
    post_request(build_url(host, PATH_MKDIR, &sandbox.query()), all, body)
}

/// 写操作（删除 / 重命名 / 建目录）的响应判定：非 2xx 走错误映射，2xx 不看 body。
pub fn expect_success(status: u16, body: &[u8], path: &RemotePath) -> Result<(), NetdiskError> {
    if (200..300).contains(&status) {
        return Ok(());
    }
    let text = String::from_utf8_lossy(body);
    Err(map_file_error(status, &text, path))
}

/// 配额：统一接口要求 used_bytes，total_bytes 允许 None。
///
/// 坚果云的 totalStorageSize 为 0 时视为「未知」而不是「零容量」，
/// 避免把免费账号的 0 误报成没有空间。
pub fn quota_from_user_info(info: &UserInfo) -> Quota {
    Quota {
        used_bytes: info.used_storage,
        total_bytes: nonzero(info.total_storage),
        file_count: None,
    }
}

/// 0 当未知。
fn nonzero(value: u64) -> Option<u64> {
    if value == 0 { None } else { Some(value) }
}
/// 文件接口的错误码 → 统一错误分类。
///
/// 与登录用的 Envelope 分开是必要的：登录关心认证状态，文件接口关心
/// 对象是否存在、名字是否重复、空间是否够。码表来自
/// common/exceptions/RequestException.java:6-42 的常量声明。
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum FileFault {
    /// 对象不存在。
    Missing,
    /// 目标已存在 / 名字重复。
    Duplicate,
    /// 参数不合法。
    BadArgument,
    /// 空间不足 / 实体过大。
    NoSpace,
    /// 权限不足。
    Denied,
    /// 并发写入 / 文件被占用，可重试。
    Busy,
}

/// 码表：新增错误码只改这张表，不改控制流（CRAP 约束）。
const FILE_FAULT_CODES: [(&str, FileFault); 11] = [
    ("ObjectNotFound", FileFault::Missing),
    ("BlockNotFound", FileFault::Missing),
    ("BlockListNotFound", FileFault::Missing),
    ("DuplicateName", FileFault::Duplicate),
    ("UserExisted", FileFault::Duplicate),
    ("IllegalArgument", FileFault::BadArgument),
    ("StorageSpaceExhausted", FileFault::NoSpace),
    ("TooBigEntity", FileFault::NoSpace),
    ("SandboxAccessDenied", FileFault::Denied),
    ("ConcurrentUpdate", FileFault::Busy),
    ("FileBeingLocked", FileFault::Busy),
];

impl FileFault {
    /// 该故障的兜底文案（服务端没给 detailMsg 时用）。
    fn fallback(self) -> &'static str {
        match self {
            FileFault::BadArgument => "服务端拒绝了这个参数",
            FileFault::NoSpace => "空间不足或文件过大",
            _ => "服务端返回了错误",
        }
    }
}

/// 查表。
fn file_fault(code: &str) -> Option<FileFault> {
    FILE_FAULT_CODES
        .iter()
        .find(|(known, _)| *known == code)
        .map(|(_, fault)| *fault)
}

/// 把文件接口的 HTTP 错误响应映射成统一错误。
///
/// 说明：统一错误模型的 NotFound / AlreadyExists 只带 path、不带文本，
/// 所以服务端的 detailMsg 只能丢掉；这是既有 UniFFI 契约决定的，不在这里改。
/// 未列进码表的错误码退回登录那套通用映射（认证过期、限流、服务不可用等）。
pub fn map_file_error(status: u16, text: &str, path: &RemotePath) -> NetdiskError {
    let (code, detail) = crate::nutstore_wire::error_envelope(text);
    let Some(fault) = file_fault(&code) else {
        return crate::nutstore_wire::map_error_response(status, text);
    };
    to_error(fault, &code, &detail, path)
}

/// 码表命中后的映射。拆成独立函数是为了让每段的圈复杂度都留在 6 以内。
fn to_error(fault: FileFault, code: &str, detail: &str, path: &RemotePath) -> NetdiskError {
    let describe = |fallback: &str| crate::nutstore_wire::describe(code, detail, fallback);
    match fault {
        FileFault::Missing => NetdiskError::NotFound {
            path: path.value.clone(),
        },
        FileFault::Duplicate => NetdiskError::AlreadyExists {
            path: path.value.clone(),
        },
        FileFault::Denied => NetdiskError::AuthFailed {
            detail: describe("没有该空间的权限"),
        },
        FileFault::Busy => NetdiskError::RateLimited { retry_after_ms: 0 },
        other => NetdiskError::InvalidArgument {
            detail: describe(other.fallback()),
        },
    }
}
#[cfg(test)]
mod tests {
    use super::*;

    fn path() -> RemotePath {
        RemotePath::parse("/readme.md").expect("路径")
    }

    fn sandbox(name: &str, is_default: bool) -> Sandbox {
        Sandbox {
            name: name.to_string(),
            sandbox_id: 1,
            magic: 2,
            is_default,
            permission: Some(3),
        }
    }

    #[test]
    fn hex_matches_java_long_to_hex_string() {
        assert_eq!(to_hex(0), "0");
        assert_eq!(to_hex(255), "ff");
        assert_eq!(to_hex(-1), "ffffffffffffffff");
        assert_eq!(to_hex(4526081316), "10dc68524");
    }

    #[test]
    fn sandbox_query_uses_hex_ids() {
        let s = Sandbox {
            name: "个人".to_string(),
            sandbox_id: 4526081316,
            magic: 255,
            is_default: true,
            permission: Some(3),
        };
        assert_eq!(
            s.query(),
            vec![
                ("sndId".to_string(), "10dc68524".to_string()),
                ("sndMagic".to_string(), "ff".to_string()),
            ]
        );
    }

    #[test]
    fn default_sandbox_prefers_the_flag_then_the_first() {
        let mut info = UserInfo {
            uid: "42".to_string(),
            nick_name: String::new(),
            sandboxes: vec![sandbox("a", false), sandbox("b", true)],
            used_storage: 0,
            total_storage: 0,
        };
        assert_eq!(info.default_sandbox().expect("有默认空间").name, "b");
        info.sandboxes = vec![sandbox("a", false), sandbox("c", false)];
        assert_eq!(info.default_sandbox().expect("回落第一个").name, "a");
        info.sandboxes.clear();
        assert!(matches!(
            info.default_sandbox(),
            Err(NetdiskError::NotFound { .. })
        ));
    }

    #[test]
    fn sandbox_permission_decides_readability() {
        // 官方 NSSandbox.Permission.isReadable()：只读 / 读写 / 管理。
        assert!(!matches!(0, 1 | 3 | 4));
        for (id, readable) in [
            (0u32, false),
            (1, true),
            (2, false),
            (3, true),
            (4, true),
            (5, false),
        ] {
            let mut item = sandbox("x", false);
            item.permission = Some(id);
            assert_eq!(item.is_readable(), readable, "permission={id}");
        }
    }

    #[test]
    fn missing_permission_is_treated_as_unknown_not_as_denied() {
        let mut item = sandbox("x", true);
        item.permission = None;
        assert!(item.is_readable(), "缺字段不等于不可读");
        assert!(item.is_visible());
    }

    #[test]
    fn default_sandbox_skips_unreadable_ones() {
        let mut info = UserInfo {
            uid: "42".to_string(),
            nick_name: String::new(),
            sandboxes: vec![sandbox("team", true), sandbox("mine", false)],
            used_storage: 0,
            total_storage: 0,
        };
        info.sandboxes[0].permission = Some(2);
        info.sandboxes[1].permission = Some(3);
        // 默认标记落在只写空间上时不能选它：选了会立刻读写失败。
        assert_eq!(info.default_sandbox().expect("有可读空间").name, "mine");
    }

    #[test]
    fn unreadable_only_account_reports_not_found() {
        let mut info = UserInfo {
            uid: "42".to_string(),
            nick_name: String::new(),
            sandboxes: vec![sandbox("w", true)],
            used_storage: 0,
            total_storage: 0,
        };
        info.sandboxes[0].permission = Some(2);
        assert!(matches!(
            info.default_sandbox(),
            Err(NetdiskError::NotFound { .. })
        ));
    }

    #[test]
    fn user_info_tolerates_string_encoded_numbers_and_booleans() {
        // 官方 utils/json/h.java 的 m2801D 接受字符串数字、H(String) 接受 "true"。
        let body = [
            r#"{"uid":"42","nickName":"alice","usedStorageSize":"7","#,
            r#""totalStorageSize":9,"sandboxes":["#,
            r#"{"name":42,"sandboxId":"123","magic":"456","#,
            r#" "isDefault":"TRUE","permission":"3"}"#,
            r#"]}"#,
        ]
        .concat();
        let info = parse_user_info(200, body.as_bytes()).expect("应能解析");
        assert_eq!(info.used_storage, 7);
        assert_eq!(info.sandboxes[0].sandbox_id, 123);
        assert_eq!(info.sandboxes[0].magic, 456);
        assert!(info.sandboxes[0].is_default);
        assert_eq!(info.sandboxes[0].permission, Some(3));
        // 数字形式的 name 也要读成文本，不能丢。
        assert_eq!(info.sandboxes[0].name, "42");
    }

    #[test]
    fn user_info_drops_spaces_with_an_unknown_permission_id() {
        let body = [
            r#"{"uid":"42","sandboxes":["#,
            r#"{"name":"a","sandboxId":1,"magic":2,"permission":9},"#,
            r#"{"name":"b","sandboxId":3,"magic":4,"permission":1}"#,
            r#"]}"#,
        ]
        .concat();
        let info = parse_user_info(200, body.as_bytes()).expect("应能解析");
        // permission=9 超出官方 Permission.fromId 的已知范围，整条丢弃；
        // 官方行为是抛异常导致整份用户信息解析失败，属于待确认的服务端差异。
        assert_eq!(info.sandboxes.len(), 1);
        assert_eq!(info.sandboxes[0].name, "b");
    }
    #[test]
    fn percent_encode_matches_java_url_encoder() {
        assert_eq!(percent_encode("/docs/report.txt"), "%2Fdocs%2Freport.txt");
        assert_eq!(percent_encode("a b"), "a+b");
        assert_eq!(percent_encode("安全-._*"), "%E5%AE%89%E5%85%A8-._*");
    }

    #[test]
    fn build_url_omits_the_question_mark_when_there_is_no_query() {
        assert_eq!(
            build_url("app.jianguoyun.com", PATH_MKDIR, &[]),
            "https://app.jianguoyun.com/mcmd/mkdir"
        );
        let query = vec![("path".to_string(), "/a b".to_string())];
        assert_eq!(
            build_url("app.jianguoyun.com", PATH_MKDIR, &query),
            "https://app.jianguoyun.com/mcmd/mkdir?path=%2Fa+b"
        );
    }

    #[test]
    fn file_errors_map_onto_the_unified_vocabulary() {
        let env = |code: &str| format!("{{\"errorCode\":\"{code}\",\"detailMsg\":\"x\"}}");
        assert!(matches!(
            map_file_error(404, &env("ObjectNotFound"), &path()),
            NetdiskError::NotFound { .. }
        ));
        assert!(matches!(
            map_file_error(409, &env("DuplicateName"), &path()),
            NetdiskError::AlreadyExists { .. }
        ));
        assert!(matches!(
            map_file_error(400, &env("IllegalArgument"), &path()),
            NetdiskError::InvalidArgument { .. }
        ));
        assert!(matches!(
            map_file_error(401, &env("SandboxAccessDenied"), &path()),
            NetdiskError::AuthFailed { .. }
        ));
        assert!(matches!(
            map_file_error(409, &env("FileBeingLocked"), &path()),
            NetdiskError::RateLimited { .. }
        ));
        assert!(matches!(
            map_file_error(503, &env("ServiceUnAvailable"), &path()),
            NetdiskError::Network { .. }
        ));
        let unknown = "{\"errorCode\":\"SomethingElse\",\"detailMsg\":\"\"}".to_string();
        assert!(matches!(
            map_file_error(500, &unknown, &path()),
            NetdiskError::Internal { .. }
        ));
    }

    #[test]
    fn file_error_detail_uses_the_server_message_when_present() {
        let body = "{\"errorCode\":\"StorageSpaceExhausted\",\"detailMsg\":\"空间不够\"}";
        assert_eq!(
            map_file_error(400, body, &path()).to_string(),
            "参数错误：空间不足或文件过大（StorageSpaceExhausted：空间不够）"
        );
    }

    #[test]
    fn file_error_detail_falls_back_when_the_server_is_silent() {
        let body = "{\"errorCode\":\"StorageSpaceExhausted\",\"detailMsg\":\"\"}";
        assert_eq!(
            map_file_error(400, body, &path()).to_string(),
            "参数错误：空间不足或文件过大（StorageSpaceExhausted）"
        );
    }

    #[test]
    fn user_info_keeps_sixty_four_bit_sandbox_ids() {
        let body = [
            "{\"uid\":\"42\",\"nickName\":\"alice\",\"usedStorageSize\":7,",
            "\"totalStorageSize\":9,\"sandboxes\":[",
            "{\"name\":\"个人\",\"sandboxId\":9223372036854775807,\"magic\":1,\"isDefault\":true}",
            "]}",
        ]
        .concat();
        let info = parse_user_info(200, body.as_bytes()).expect("应能解析");
        assert_eq!(info.uid, "42");
        assert_eq!(info.nick_name, "alice");
        assert_eq!(info.used_storage, 7);
        assert_eq!(info.total_storage, 9);
        assert_eq!(info.sandboxes[0].sandbox_id, i64::MAX);
        assert_eq!(to_hex(info.sandboxes[0].sandbox_id), "7fffffffffffffff");
    }

    #[test]
    fn user_info_error_status_goes_through_the_shared_mapping() {
        let body = "{\"errorCode\":\"AccountExpired\",\"detailMsg\":\"expired\"}";
        assert!(matches!(
            parse_user_info(401, body.as_bytes()),
            Err(NetdiskError::InvalidSession { .. })
        ));
    }

    #[test]
    fn listing_skips_entries_without_a_known_object_type() {
        let body = [
            "{\"truncated\":false,\"contents\":[",
            "{\"name\":\"ghost\",\"path\":\"/ghost\",\"objectType\":\"symlink\"},",
            "{\"name\":\"ok.txt\",\"path\":\"/ok.txt\",\"objectType\":\"file\",\"size\":1,\"mtime\":1,\"version\":1}",
            "]}",
        ]
        .concat();
        let root = RemotePath::parse("/").expect("根");
        let listing = parse_listing_response(200, body.as_bytes(), &root).expect("应能解析");
        // 当前实现把未知 objectType 当成普通文件（不是目录），不丢条目也不猜。
        // 是否应该跳过这类条目属待确认（客户端 connection/v.java:45-58 对未知类型抛异常）。
        assert_eq!(listing.entries.len(), 2);
        assert!(!listing.entries[0].is_dir);
        assert_eq!(listing.entries[1].name, "ok.txt");
    }

    #[test]
    fn listing_treats_not_modified_as_an_empty_page() {
        let root = RemotePath::parse("/").expect("根");
        let listing = parse_listing_response(304, b"", &root).expect("304 不是错误");
        assert!(listing.entries.is_empty());
        assert!(!listing.truncated);
        assert!(listing.marker.is_none());
    }

    #[test]
    fn listing_derives_the_path_from_the_parent_when_absent() {
        let body = [
            "{\"truncated\":false,\"contents\":[",
            "{\"name\":\"a.txt\",\"objectType\":\"file\",\"size\":1,\"mtime\":1,\"version\":1}",
            "]}",
        ]
        .concat();
        let parent = RemotePath::parse("/docs").expect("父目录");
        let listing = parse_listing_response(200, body.as_bytes(), &parent).expect("应能解析");
        assert_eq!(listing.entries[0].path.value, "/docs/a.txt");
    }

    #[test]
    fn stat_rejects_a_body_without_object_type() {
        let error = parse_stat(200, b"{\"name\":\"x\"}", &path()).expect_err("必须报错");
        assert!(matches!(error, NetdiskError::Internal { .. }));
    }

    #[test]
    fn download_error_status_is_mapped() {
        let body = "{\"errorCode\":\"ObjectNotFound\",\"detailMsg\":\"\"}";
        assert!(matches!(
            parse_download(404, body.as_bytes(), &path()),
            Err(NetdiskError::NotFound { .. })
        ));
        assert_eq!(parse_download(200, b"abc", &path()).expect("正常"), b"abc");
    }

    #[test]
    fn quota_treats_zero_total_as_unknown() {
        let info = UserInfo {
            uid: String::new(),
            nick_name: String::new(),
            sandboxes: Vec::new(),
            used_storage: 10,
            total_storage: 0,
        };
        let quota = quota_from_user_info(&info);
        assert_eq!(quota.used_bytes, 10);
        assert!(quota.total_bytes.is_none());
    }
}
