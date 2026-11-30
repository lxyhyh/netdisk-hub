//! 生产 HTTP 传输层：ureq 3.5.2（ADR-006）。
//!
//! 设计原则（全部来自 ADR-006 与本任务书）：
//! - 只允许 HTTPS：由 ureq 的 https_only 在建立任何连接之前拒绝明文请求；
//! - 证书校验恒定开启：对外没有跳过校验的开关，测试只替换信任的根证书集合；
//! - 不跟随重定向：max_redirects 为 0，3xx 一律映射成网络错误，绝不当作成功；
//! - 不使用环境代理：显式 proxy(None)，避免命中开发机上的 HTTP_PROXY 之类变量；
//! - 每个阶段都有超时：解析、连接、发送头、发送体、收响应头、收响应体、整体；
//! - 元数据与登录响应体上限 8 MiB，下载错误体上限 8 KiB（见 http::MAX_ERROR_BODY）；
//! - 错误信息只包含本项目自己写的固定中文文案，绝不拼接 ureq 的错误对象——
//!   ureq 的 Display 会把完整 URL 打出来（RequireHttpsOnly 就带 URL）。
//!
//! 流式方向：上传把本地文件直接交给 ureq 读（Content-Length 由文件元数据推出），
//! 下载把响应体分块写进调用方给的 sink，两边都不在内存里攒整个文件。

use std::fs::File;
use std::io::{self, Read, Write};
use std::time::Duration;

use ureq::Agent;
use ureq::config::RedirectAuthHeaders;
use ureq::http::Request;
use ureq::tls::{Certificate, RootCerts, TlsConfig, TlsProvider};

use crate::error::NetdiskError;
use crate::http::{
    HttpMethod, HttpRequest, HttpResponse, HttpTransport, MAX_ERROR_BODY, RequestBody,
    StreamResponse, truncate_error_body,
};

/// 元数据与登录类响应体的硬上限：8 MiB。
///
/// 列目录、getUserInfo、登录这类响应都是短 JSON；超过这个量说明对端不是本项目
/// 预期的服务，直接失败比把内存吃光更安全。
pub const MAX_METADATA_BODY: usize = 8 * 1024 * 1024;

/// 流式读写每次搬运的字节数。
const CHUNK: usize = 64 * 1024;

/// 传输层的时间与大小限制。
///
/// 默认值按「手机网络 + 大文件上传」取值：握手与响应头较快，上传/下载体放宽到
/// 十分钟。所有字段都是显式设置的，没有依赖 ureq 的 None 默认（那等于不设超时）。
#[derive(Debug, Clone)]
pub struct TransportSettings {
    /// 域名解析上限。
    pub resolve: Duration,
    /// 建立 TCP + TLS 连接的上限。
    pub connect: Duration,
    /// 发送请求头的上限。
    pub send_request: Duration,
    /// 发送请求体的上限（上传）。
    pub send_body: Duration,
    /// 收到响应头的上限。
    pub recv_response: Duration,
    /// 读完响应体的上限（下载）。
    pub recv_body: Duration,
    /// 一次调用的整体上限；None 表示只受分阶段超时约束。
    pub global: Option<Duration>,
    /// 元数据与登录响应体上限，默认 MAX_METADATA_BODY。
    pub max_metadata_body: usize,
}

impl Default for TransportSettings {
    fn default() -> Self {
        Self {
            resolve: Duration::from_secs(10),
            connect: Duration::from_secs(20),
            send_request: Duration::from_secs(30),
            send_body: Duration::from_secs(600),
            recv_response: Duration::from_secs(60),
            recv_body: Duration::from_secs(600),
            global: None,
            max_metadata_body: MAX_METADATA_BODY,
        }
    }
}

/// 真实网络传输层。
///
/// 构造时不发任何请求：只有 execute / send_file / download_to 被调用时才会
/// 解析域名、建连接。
pub struct UreqTransport {
    agent: Agent,
    settings: TransportSettings,
}

impl UreqTransport {
    /// 生产配置：Mozilla 内置根证书（webpki-roots），不依赖系统/用户 CA。
    ///
    /// 用内置根证书而不是 Android 系统信任库，是为了让「谁能冒充服务端」这件事
    /// 不受用户设备上装的第三方 CA（包括各种抓包工具的根证书）影响。
    pub fn new() -> Self {
        Self::with_settings(TransportSettings::default())
    }

    /// 用自定义的时间与大小限制构造，信任策略仍是内置根证书。
    pub fn with_settings(settings: TransportSettings) -> Self {
        Self::build(settings, RootCerts::WebPki)
    }

    /// 换成指定的根证书集合，其余配置与生产完全一致（校验照旧开启）。
    ///
    /// 只有一个正当用途：测试里用现场签发的证书验证「证书校验真的生效」。
    /// 参数是 DER 编码的 CA 证书；空集合会让所有连接失败，不会变成「信任一切」。
    pub fn with_trusted_roots(settings: TransportSettings, roots: &[Vec<u8>]) -> Self {
        let certs: Vec<Certificate<'static>> = roots
            .iter()
            .map(|der| Certificate::from_der(der.as_slice()).to_owned())
            .collect();
        Self::build(settings, RootCerts::new_with_certs(&certs))
    }

    /// 实际使用的 ureq Agent，供测试断言配置真的落地了。
    pub fn agent(&self) -> &Agent {
        &self.agent
    }

    /// 实际生效的设置。
    pub fn settings(&self) -> &TransportSettings {
        &self.settings
    }

    fn build(settings: TransportSettings, roots: RootCerts) -> Self {
        let tls = TlsConfig::builder()
            .provider(TlsProvider::Rustls)
            .root_certs(roots)
            .use_sni(true)
            .disable_verification(false)
            .build();
        let config = Agent::config_builder()
            .https_only(true)
            .http_status_as_error(false)
            .max_redirects(0)
            .max_redirects_will_error(true)
            .redirect_auth_headers(RedirectAuthHeaders::Never)
            .proxy(None)
            .tls_config(tls)
            .timeout_resolve(Some(settings.resolve))
            .timeout_connect(Some(settings.connect))
            .timeout_send_request(Some(settings.send_request))
            .timeout_send_body(Some(settings.send_body))
            .timeout_recv_response(Some(settings.recv_response))
            .timeout_recv_body(Some(settings.recv_body))
            .timeout_global(settings.global)
            .build();
        Self {
            agent: Agent::new_with_config(config),
            settings,
        }
    }

    /// 读完一个缓冲式响应：状态码原样保留，响应体受 max_metadata_body 约束。
    fn finish_buffered(
        &self,
        response: ureq::http::Response<ureq::Body>,
    ) -> Result<HttpResponse, NetdiskError> {
        let status = response.status().as_u16();
        if is_redirect(status) {
            return Err(redirect_not_followed());
        }
        let limit = self.settings.max_metadata_body as u64;
        let body = response
            .into_body()
            .into_with_config()
            .limit(limit)
            .read_to_vec()
            .map_err(|err| map_body_error(err, limit))?;
        Ok(HttpResponse { status, body })
    }
}
impl HttpTransport for UreqTransport {
    fn execute(&self, request: &HttpRequest) -> Result<HttpResponse, NetdiskError> {
        let parts = base_parts(request)?;
        match request.body.as_ref() {
            None => self.send_buffered(parts, ()),
            Some(RequestBody::Bytes(bytes)) => self.send_buffered(parts, bytes.clone()),
            Some(RequestBody::File(_)) => Err(streamed_body_rejected()),
        }
    }

    fn send_file(&self, request: &HttpRequest) -> Result<HttpResponse, NetdiskError> {
        let file = open_payload_file(request)?;
        let parts = base_parts(request)?;
        self.send_buffered(parts, file)
    }

    fn download_to(
        &self,
        request: &HttpRequest,
        sink: &mut dyn Write,
        max_bytes: u64,
    ) -> Result<StreamResponse, NetdiskError> {
        let response = self.download_response(request)?;
        let status = response.status().as_u16();
        let body = response.into_body();
        match status_kind(status) {
            StatusKind::Redirect => Err(redirect_not_followed()),
            StatusKind::Error => Ok(StreamResponse::failed(status, read_error_body(body))),
            StatusKind::Ok => copy_limited(body, sink, max_bytes).map(StreamResponse::ok),
        }
    }
}

impl UreqTransport {
    /// 发一个缓冲式请求并读完响应；execute 与 send_file 共用这一段。
    fn send_buffered(
        &self,
        parts: ureq::http::request::Parts,
        body: impl ureq::AsSendBody,
    ) -> Result<HttpResponse, NetdiskError> {
        let response = self
            .agent
            .run(Request::from_parts(parts, body))
            .map_err(|err| map_ureq_error(&err))?;
        self.finish_buffered(response)
    }

    /// 下载请求：先拒绝不合规的请求体，再拿响应头。
    fn download_response(
        &self,
        request: &HttpRequest,
    ) -> Result<ureq::http::Response<ureq::Body>, NetdiskError> {
        reject_download_body(request)?;
        let parts = base_parts(request)?;
        self.agent
            .run(Request::from_parts(parts, ()))
            .map_err(|err| map_ureq_error(&err))
    }
}

impl Default for UreqTransport {
    fn default() -> Self {
        Self::new()
    }
}

/// 下载请求不允许带请求体。
fn reject_download_body(request: &HttpRequest) -> Result<(), NetdiskError> {
    if !request.has_streamed_body() {
        return Ok(());
    }
    Err(NetdiskError::Unsupported {
        detail: "下载请求不带请求体".to_string(),
    })
}

/// 缓冲式传输不接受文件流请求体。
fn streamed_body_rejected() -> NetdiskError {
    NetdiskError::Unsupported {
        detail: "缓冲式传输不接受文件流请求体，请改用 send_file".to_string(),
    }
}

/// 取出 send_file 的本地文件，并在这里就把打开失败翻译成本地文件错误。
fn open_payload_file(request: &HttpRequest) -> Result<File, NetdiskError> {
    let Some(RequestBody::File(path)) = request.body.as_ref() else {
        return Err(NetdiskError::InvalidArgument {
            detail: "send_file 要求请求体是本地文件".to_string(),
        });
    };
    File::open(path)
        .map_err(|err| NetdiskError::invalid_argument(format!("无法读取本地文件：{err}")))
}

/// 装配 method / uri / headers；请求体在调用方按形态另外挂上去。
fn base_parts(request: &HttpRequest) -> Result<ureq::http::request::Parts, NetdiskError> {
    let uri = parse_uri(&request.url)?;
    let builder = Request::builder()
        .method(method_of(request.method))
        .uri(uri);
    let (parts, ()) = with_headers(builder, &request.headers)
        .body(())
        .map_err(|_| NetdiskError::invalid_argument("请求头格式不正确"))?
        .into_parts();
    Ok(parts)
}

fn method_of(method: HttpMethod) -> ureq::http::Method {
    match method {
        HttpMethod::Get => ureq::http::Method::GET,
        HttpMethod::Post => ureq::http::Method::POST,
    }
}

/// 单独解析 uri：http 的构造错误里带着原始 uri，绝不能透出去。
fn parse_uri(url: &str) -> Result<ureq::http::Uri, NetdiskError> {
    url.parse()
        .map_err(|_| NetdiskError::invalid_argument("请求地址格式不正确"))
}

fn with_headers(
    mut builder: ureq::http::request::Builder,
    headers: &[(String, String)],
) -> ureq::http::request::Builder {
    for (name, value) in headers {
        builder = builder.header(name.as_str(), value.as_str());
    }
    builder
}

/// 状态码只分三类：3xx 拒绝、4xx/5xx 交给 Adapter、其余当成功。
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum StatusKind {
    Ok,
    Redirect,
    Error,
}

fn status_kind(status: u16) -> StatusKind {
    match status {
        300..=399 => StatusKind::Redirect,
        400..=599 => StatusKind::Error,
        _ => StatusKind::Ok,
    }
}

/// 3xx：本项目不跟随重定向，也不把它当成功。
fn is_redirect(status: u16) -> bool {
    (300..400).contains(&status)
}

fn redirect_not_followed() -> NetdiskError {
    NetdiskError::Network {
        detail: "服务端返回了重定向，本项目不跟随重定向".to_string(),
    }
}

/// 分块把响应体写进 sink，超过 max_bytes 立刻失败。
fn copy_limited(
    body: ureq::Body,
    sink: &mut dyn Write,
    max_bytes: u64,
) -> Result<u64, NetdiskError> {
    let mut reader = body.into_reader();
    let mut buf = vec![0u8; CHUNK];
    let mut written: u64 = 0;
    loop {
        let read = reader.read(&mut buf).map_err(map_stream_read_error)?;
        if read == 0 {
            return Ok(written);
        }
        written = transfer(&buf[..read], sink, written, max_bytes)?;
    }
}

fn transfer(
    chunk: &[u8],
    sink: &mut dyn Write,
    written: u64,
    max_bytes: u64,
) -> Result<u64, NetdiskError> {
    let next = written + chunk.len() as u64;
    if next > max_bytes {
        return Err(NetdiskError::Network {
            detail: format!("响应体超过上限 {max_bytes} 字节"),
        });
    }
    sink.write_all(chunk)
        .map_err(|err| NetdiskError::internal(format!("写本地文件失败：{err}")))?;
    Ok(next)
}

/// 失败响应的错误体：最多保留 MAX_ERROR_BODY 字节。
///
/// 这里不走 limit：ureq 的 limit 在超限时直接报错，而我们需要的是「截断后仍然
/// 把前 8 KiB 交给 Adapter 去映射业务错误码」。
fn read_error_body(body: ureq::Body) -> Vec<u8> {
    let mut collected: Vec<u8> = Vec::new();
    let _ = body
        .into_reader()
        .take(MAX_ERROR_BODY as u64)
        .read_to_end(&mut collected);
    truncate_error_body(collected)
}

/// 读取响应体时的 io 错误：区分「对端提前断开」与其它失败。
fn map_stream_read_error(err: io::Error) -> NetdiskError {
    if err.kind() == io::ErrorKind::UnexpectedEof {
        return NetdiskError::Network {
            detail: "下载中断：连接在传输完成前关闭".to_string(),
        };
    }
    NetdiskError::Network {
        detail: "读取响应体失败".to_string(),
    }
}

/// 缓冲式读取的错误：超限单独给文案，其余按网络错误处理。
fn map_body_error(err: ureq::Error, limit: u64) -> NetdiskError {
    if let ureq::Error::BodyExceedsLimit(_) = err {
        return NetdiskError::Network {
            detail: format!("响应体超过上限 {limit} 字节"),
        };
    }
    map_ureq_error(&err)
}
/// io 层错误的分类：只按错误种类给固定文案。
///
/// TLS 握手失败在 rustls 里被包成 io::ErrorKind::InvalidData，而 io::Error 的
/// Display 会带对端给出的原始描述，所以这里一个字符都不转发。
fn classify_io_error(err: &io::Error) -> &'static str {
    let kind = err.kind();
    IO_MESSAGES
        .iter()
        .find(|(candidate, _)| *candidate == kind)
        .map(|(_, message)| *message)
        .unwrap_or(NETWORK_FAILED)
}

const IO_MESSAGES: [(io::ErrorKind, &str); 4] = [
    (io::ErrorKind::InvalidData, TLS_FAILED),
    (io::ErrorKind::TimedOut, TIMEOUT),
    (io::ErrorKind::ConnectionRefused, UNREACHABLE),
    (io::ErrorKind::UnexpectedEof, CLOSED_EARLY),
];

const TLS_FAILED: &str = "TLS 握手失败或证书校验不通过";
const TIMEOUT: &str = "请求超时：网络无响应或超过配置的时限";
const UNREACHABLE: &str = "无法建立连接";
const CLOSED_EARLY: &str = "连接在传输完成前关闭";
const NETWORK_FAILED: &str = "网络请求失败";

/// ureq 错误到统一错误的映射。
///
/// 只按变体给固定文案：ureq 的 Display 会把 URL、代理地址等内容带出来，
/// 任何情况下都不能把它拼进 detail。变体清单来自 ureq 3.5.2 的源码。
fn map_ureq_error(err: &ureq::Error) -> NetdiskError {
    if let ureq::Error::BadUri(_) = err {
        return NetdiskError::invalid_argument("请求地址格式不正确");
    }
    if let ureq::Error::Io(io_err) = err {
        return NetdiskError::Network {
            detail: classify_io_error(io_err).to_string(),
        };
    }
    let detail = classify_ureq(err).unwrap_or(NETWORK_FAILED);
    NetdiskError::Network {
        detail: detail.to_string(),
    }
}

/// 把 ureq 的错误分成四小类查问，避免一个 match 堆到十几个分支。
fn classify_ureq(err: &ureq::Error) -> Option<&'static str> {
    classify_connection(err)
        .or_else(|| classify_tls(err))
        .or_else(|| classify_redirect(err))
        .or_else(|| classify_response(err))
}

/// 连接阶段失败：超时、DNS、连不上、对端要求 TLS。
fn classify_connection(err: &ureq::Error) -> Option<&'static str> {
    match err {
        ureq::Error::Timeout(_) => Some(TIMEOUT),
        ureq::Error::HostNotFound => Some("域名解析失败"),
        ureq::Error::ConnectionFailed => Some(UNREACHABLE),
        ureq::Error::TlsRequired => Some("连接未使用 TLS，已拒绝"),
        _ => None,
    }
}

/// TLS 与证书校验失败。
fn classify_tls(err: &ureq::Error) -> Option<&'static str> {
    match err {
        ureq::Error::Tls(_) | ureq::Error::Rustls(_) | ureq::Error::Pem(_) => Some(TLS_FAILED),
        ureq::Error::RequireHttpsOnly(_) => Some("请求被拒绝：传输层只允许 HTTPS"),
        _ => None,
    }
}

/// 重定向：本项目一律不跟随。
fn classify_redirect(err: &ureq::Error) -> Option<&'static str> {
    match err {
        ureq::Error::RedirectFailed | ureq::Error::TooManyRedirects => Some(REDIRECTED),
        _ => None,
    }
}

/// 响应阶段：响应体/响应头超限、解压失败。
fn classify_response(err: &ureq::Error) -> Option<&'static str> {
    match err {
        ureq::Error::BodyExceedsLimit(_) => Some("响应体超过上限"),
        ureq::Error::LargeResponseHeader(_, _) => Some("响应头超过上限"),
        ureq::Error::Decompress(_, _) => Some("响应体解压失败"),
        _ => None,
    }
}

const REDIRECTED: &str = "服务端返回了重定向，本项目不跟随重定向";

#[cfg(test)]
mod tests {
    use super::*;
    use crate::http::HttpMethod;

    fn request(method: HttpMethod, url: &str, body: Option<RequestBody>) -> HttpRequest {
        HttpRequest {
            method,
            url: url.to_string(),
            headers: Vec::new(),
            body,
        }
    }

    #[test]
    fn classify_response_covers_every_response_failure() {
        assert_eq!(
            classify_response(&ureq::Error::BodyExceedsLimit(8)),
            Some("响应体超过上限")
        );
        assert_eq!(
            classify_response(&ureq::Error::LargeResponseHeader(1, 2)),
            Some("响应头超过上限")
        );
        assert_eq!(
            classify_response(&ureq::Error::Decompress("gzip", io::Error::other("x"))),
            Some("响应体解压失败")
        );
        assert_eq!(classify_response(&ureq::Error::HostNotFound), None);
    }

    #[test]
    fn classify_redirect_covers_both_redirect_failures() {
        assert_eq!(
            classify_redirect(&ureq::Error::RedirectFailed),
            Some(REDIRECTED)
        );
        assert_eq!(
            classify_redirect(&ureq::Error::TooManyRedirects),
            Some(REDIRECTED)
        );
        assert_eq!(classify_redirect(&ureq::Error::HostNotFound), None);
    }

    #[test]
    fn classify_connection_covers_every_connection_failure() {
        assert_eq!(
            classify_connection(&ureq::Error::Timeout(ureq::Timeout::Connect)),
            Some(TIMEOUT)
        );
        assert_eq!(
            classify_connection(&ureq::Error::HostNotFound),
            Some("域名解析失败")
        );
        assert_eq!(
            classify_connection(&ureq::Error::ConnectionFailed),
            Some(UNREACHABLE)
        );
        assert_eq!(
            classify_connection(&ureq::Error::TlsRequired),
            Some("连接未使用 TLS，已拒绝")
        );
        assert_eq!(classify_connection(&ureq::Error::RedirectFailed), None);
    }

    #[test]
    fn classify_tls_covers_tls_and_https_only() {
        assert_eq!(classify_tls(&ureq::Error::Tls("x")), Some(TLS_FAILED));
        assert_eq!(
            classify_tls(&ureq::Error::RequireHttpsOnly("http://a".to_string())),
            Some("请求被拒绝：传输层只允许 HTTPS")
        );
        assert_eq!(classify_tls(&ureq::Error::HostNotFound), None);
    }

    #[test]
    fn map_ureq_error_never_echoes_the_original_error() {
        let secret = "https://app.jianguoyun.com/secret?token=abc";
        let bad = map_ureq_error(&ureq::Error::BadUri(secret.to_string()));
        assert!(bad.to_string().ends_with("请求地址格式不正确"));
        let insecure = map_ureq_error(&ureq::Error::RequireHttpsOnly(secret.to_string()));
        assert!(!insecure.to_string().contains("jianguoyun"));
        let timeout = map_ureq_error(&ureq::Error::Timeout(ureq::Timeout::Connect));
        assert!(timeout.to_string().contains("超时"));
        let io_err = map_ureq_error(&ureq::Error::Io(io::Error::from(
            io::ErrorKind::ConnectionRefused,
        )));
        assert!(io_err.to_string().contains("无法建立连接"));
        let unknown = map_ureq_error(&ureq::Error::HostNotFound);
        assert!(unknown.to_string().contains("域名解析失败"));
    }

    #[test]
    fn classify_io_error_maps_known_kinds_and_falls_back() {
        assert_eq!(
            classify_io_error(&io::Error::from(io::ErrorKind::InvalidData)),
            TLS_FAILED
        );
        assert_eq!(
            classify_io_error(&io::Error::from(io::ErrorKind::TimedOut)),
            TIMEOUT
        );
        assert_eq!(
            classify_io_error(&io::Error::from(io::ErrorKind::ConnectionRefused)),
            UNREACHABLE
        );
        assert_eq!(
            classify_io_error(&io::Error::from(io::ErrorKind::UnexpectedEof)),
            CLOSED_EARLY
        );
        assert_eq!(
            classify_io_error(&io::Error::from(io::ErrorKind::PermissionDenied)),
            NETWORK_FAILED
        );
    }

    #[test]
    fn status_kind_separates_redirect_error_and_success() {
        assert_eq!(status_kind(200), StatusKind::Ok);
        assert_eq!(status_kind(304), StatusKind::Redirect);
        assert_eq!(status_kind(404), StatusKind::Error);
        assert_eq!(status_kind(599), StatusKind::Error);
        assert!(is_redirect(301));
        assert!(!is_redirect(200));
        assert!(!is_redirect(400));
    }

    #[test]
    fn method_of_maps_both_methods() {
        assert_eq!(method_of(HttpMethod::Get), ureq::http::Method::GET);
        assert_eq!(method_of(HttpMethod::Post), ureq::http::Method::POST);
    }

    #[test]
    fn parse_uri_hides_the_original_error() {
        assert!(parse_uri("https://example.test/a").is_ok());
        let err = parse_uri("not a uri").unwrap_err();
        assert!(err.to_string().ends_with("请求地址格式不正确"));
        assert!(!err.to_string().contains("not a uri"));
    }

    #[test]
    fn base_parts_carries_method_uri_and_headers() {
        let req = HttpRequest {
            method: HttpMethod::Post,
            url: "https://example.test/path".to_string(),
            headers: vec![("X-Test".to_string(), "1".to_string())],
            body: None,
        };
        let parts = base_parts(&req).expect("parts");
        assert_eq!(parts.method, ureq::http::Method::POST);
        assert_eq!(parts.uri.path(), "/path");
        assert_eq!(parts.headers.get("X-Test").unwrap(), "1");
    }

    #[test]
    fn base_parts_rejects_an_invalid_url() {
        let req = request(HttpMethod::Get, ":::", None);
        let err = base_parts(&req).unwrap_err();
        assert!(err.to_string().ends_with("请求地址格式不正确"));
    }

    #[test]
    fn streamed_body_is_rejected_for_buffered_execute() {
        let err = streamed_body_rejected();
        assert!(err.to_string().contains("send_file"));
    }

    #[test]
    fn reject_download_body_only_objects_to_streamed_bodies() {
        let plain = request(HttpMethod::Get, "https://example.test/a", None);
        assert!(reject_download_body(&plain).is_ok());
        let bytes = request(
            HttpMethod::Post,
            "https://example.test/a",
            Some(RequestBody::Bytes(vec![1, 2, 3])),
        );
        assert!(reject_download_body(&bytes).is_ok());
        let streamed = request(
            HttpMethod::Post,
            "https://example.test/a",
            Some(RequestBody::File(std::path::PathBuf::from("/nonexistent"))),
        );
        let err = reject_download_body(&streamed).unwrap_err();
        assert!(err.to_string().contains("下载请求不带请求体"));
    }

    #[test]
    fn open_payload_file_rejects_a_non_file_body_before_opening() {
        let bytes = request(
            HttpMethod::Post,
            "https://example.test/a",
            Some(RequestBody::Bytes(vec![1])),
        );
        let err = open_payload_file(&bytes).unwrap_err();
        assert!(err.to_string().contains("本地文件"));
    }

    #[test]
    fn open_payload_file_reports_a_missing_file_without_leaking_the_path() {
        let missing = std::env::temp_dir().join("netdiskhub-missing-payload.bin");
        let req = request(
            HttpMethod::Post,
            "https://example.test/a",
            Some(RequestBody::File(missing)),
        );
        let err = open_payload_file(&req).unwrap_err();
        assert!(err.to_string().contains("无法读取本地文件"));
    }

    #[test]
    fn transfer_enforces_the_byte_limit_before_writing() {
        let mut sink: Vec<u8> = Vec::new();
        assert_eq!(transfer(b"abc", &mut sink, 0, 3).unwrap(), 3);
        let err = transfer(b"d", &mut sink, 3, 3).unwrap_err();
        assert!(err.to_string().contains("超过上限"));
    }

    #[test]
    fn transfer_reports_a_sink_failure_as_internal() {
        let mut sink = FailingSink;
        let err = transfer(b"abc", &mut sink, 0, 16).unwrap_err();
        assert!(err.to_string().contains("写本地文件失败"));
    }

    struct FailingSink;

    impl Write for FailingSink {
        fn write(&mut self, _buf: &[u8]) -> io::Result<usize> {
            Err(io::Error::from(io::ErrorKind::PermissionDenied))
        }

        fn flush(&mut self) -> io::Result<()> {
            Ok(())
        }
    }

    #[test]
    fn map_stream_read_error_distinguishes_truncation() {
        let truncated = map_stream_read_error(io::Error::from(io::ErrorKind::UnexpectedEof));
        assert!(truncated.to_string().contains("下载中断"));
        let other = map_stream_read_error(io::Error::from(io::ErrorKind::PermissionDenied));
        assert!(other.to_string().contains("读取响应体失败"));
    }

    #[test]
    fn map_body_error_keeps_the_limit_message() {
        let err = map_body_error(ureq::Error::BodyExceedsLimit(9), 9);
        assert!(err.to_string().contains("超过上限 9 字节"));
        let other = map_body_error(ureq::Error::HostNotFound, 9);
        assert!(other.to_string().contains("域名解析失败"));
    }

    #[test]
    fn redirect_not_followed_is_a_network_error() {
        assert!(redirect_not_followed().to_string().contains("不跟随重定向"));
    }

    #[test]
    fn with_headers_keeps_every_header_in_order() {
        let headers = vec![
            ("A".to_string(), "1".to_string()),
            ("B".to_string(), "2".to_string()),
        ];
        let built = with_headers(Request::builder(), &headers).body(()).unwrap();
        assert_eq!(built.headers().get("A").unwrap(), "1");
        assert_eq!(built.headers().get("B").unwrap(), "2");
    }

    #[test]
    fn default_transport_matches_new() {
        let direct = UreqTransport::new();
        let defaulted = UreqTransport::default();
        assert_eq!(
            direct.settings.max_metadata_body,
            defaulted.settings.max_metadata_body
        );
    }
}
