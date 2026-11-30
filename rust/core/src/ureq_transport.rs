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
    HttpMethod, HttpRequest, HttpResponse, HttpTransport, RequestBody, StreamResponse,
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

impl Default for UreqTransport {
    fn default() -> Self {
        Self::new()
    }
}

impl HttpTransport for UreqTransport {
    fn execute(&self, request: &HttpRequest) -> Result<HttpResponse, NetdiskError> {
        if request.has_streamed_body() {
            return Err(NetdiskError::Unsupported {
                detail: "缓冲式传输不接受文件流请求体，请改用 send_file".to_string(),
            });
        }
        let parts = base_parts(request)?;
        let response = match request.body.as_ref() {
            None => self.agent.run(Request::from_parts(parts, ())),
            Some(RequestBody::Bytes(bytes)) => {
                self.agent.run(Request::from_parts(parts, bytes.clone()))
            }
            Some(RequestBody::File(_)) => {
                return Err(NetdiskError::Unsupported {
                    detail: "缓冲式传输不接受文件流请求体，请改用 send_file".to_string(),
                });
            }
        };
        let response = response.map_err(|err| map_ureq_error(&err))?;
        self.finish_buffered(response)
    }

    fn send_file(&self, request: &HttpRequest) -> Result<HttpResponse, NetdiskError> {
        let path = match request.body.as_ref() {
            Some(RequestBody::File(path)) => path,
            _ => {
                return Err(NetdiskError::InvalidArgument {
                    detail: "send_file 要求请求体是本地文件".to_string(),
                });
            }
        };
        let file = File::open(path)
            .map_err(|err| NetdiskError::invalid_argument(format!("无法读取本地文件：{err}")))?;
        let parts = base_parts(request)?;
        let response = self
            .agent
            .run(Request::from_parts(parts, file))
            .map_err(|err| map_ureq_error(&err))?;
        self.finish_buffered(response)
    }

    fn download_to(
        &self,
        request: &HttpRequest,
        sink: &mut dyn Write,
        max_bytes: u64,
    ) -> Result<StreamResponse, NetdiskError> {
        if request.has_streamed_body() {
            return Err(NetdiskError::Unsupported {
                detail: "下载请求不带请求体".to_string(),
            });
        }
        let parts = base_parts(request)?;
        let response = self
            .agent
            .run(Request::from_parts(parts, ()))
            .map_err(|err| map_ureq_error(&err))?;
        let status = response.status().as_u16();
        if is_redirect(status) {
            return Err(redirect_not_followed());
        }
        if status >= 400 {
            let body = read_error_body(response.into_body());
            return Ok(StreamResponse::failed(status, body));
        }
        let written = copy_limited(response.into_body(), sink, max_bytes)?;
        Ok(StreamResponse::ok(written))
    }
}

/// 装配 method / uri / headers；请求体在调用方按形态另外挂上去。
fn base_parts(request: &HttpRequest) -> Result<ureq::http::request::Parts, NetdiskError> {
    let method = match request.method {
        HttpMethod::Get => ureq::http::Method::GET,
        HttpMethod::Post => ureq::http::Method::POST,
    };
    // 先单独解析 uri：http 的构造错误里带着原始 uri，绝不能透出去。
    let uri: ureq::http::Uri = request
        .url
        .parse()
        .map_err(|_| NetdiskError::invalid_argument("请求地址格式不正确"))?;
    let mut builder = Request::builder().method(method).uri(uri);
    for (name, value) in &request.headers {
        builder = builder.header(name.as_str(), value.as_str());
    }
    let (parts, ()) = builder
        .body(())
        .map_err(|_| NetdiskError::invalid_argument("请求头格式不正确"))?
        .into_parts();
    Ok(parts)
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
            break;
        }
        let next = written + read as u64;
        if next > max_bytes {
            return Err(NetdiskError::Network {
                detail: format!("响应体超过上限 {max_bytes} 字节"),
            });
        }
        sink.write_all(&buf[..read])
            .map_err(|err| NetdiskError::internal(format!("写本地文件失败：{err}")))?;
        written = next;
    }
    Ok(written)
}

/// 失败响应的错误体：最多保留 MAX_ERROR_BODY 字节。
///
/// 这里不走 limit：ureq 的 limit 在超限时直接报错，而我们需要的是「截断后仍然
/// 把前 8 KiB 交给 Adapter 去映射业务错误码」。
fn read_error_body(body: ureq::Body) -> Vec<u8> {
    use crate::http::truncate_error_body;
    let mut reader = body.into_reader();
    let mut buf = vec![0u8; CHUNK];
    let mut collected: Vec<u8> = Vec::new();
    while collected.len() < crate::http::MAX_ERROR_BODY {
        match reader.read(&mut buf) {
            Ok(0) => break,
            Ok(read) => collected.extend_from_slice(&buf[..read]),
            Err(_) => break,
        }
    }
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
/// TLS 握手失败在 rustls 里被包成 `io::ErrorKind::InvalidData`，而 io::Error 的
/// Display 会带对端给出的原始描述，所以这里一个字符都不转发。
fn classify_io_error(err: &io::Error) -> &'static str {
    match err.kind() {
        io::ErrorKind::InvalidData => "TLS 握手失败或证书校验不通过",
        io::ErrorKind::TimedOut | io::ErrorKind::WouldBlock => {
            "请求超时：网络无响应或超过配置的时限"
        }
        io::ErrorKind::ConnectionRefused => "无法建立连接",
        io::ErrorKind::UnexpectedEof
        | io::ErrorKind::ConnectionAborted
        | io::ErrorKind::ConnectionReset => "连接在传输完成前关闭",
        _ => "网络请求失败",
    }
}

/// ureq 错误到统一错误的映射。
///
/// 只按变体给固定文案：ureq 的 Display 会把 URL、代理地址等内容带出来，
/// 任何情况下都不能把它拼进 detail。
fn map_ureq_error(err: &ureq::Error) -> NetdiskError {
    let detail = match err {
        ureq::Error::Timeout(_) => "请求超时：网络无响应或超过配置的时限",
        ureq::Error::HostNotFound => "域名解析失败",
        ureq::Error::ConnectionFailed => "无法建立连接",
        ureq::Error::TlsRequired => "连接未使用 TLS，已拒绝",
        ureq::Error::Tls(_) | ureq::Error::Rustls(_) | ureq::Error::Pem(_) => {
            "TLS 握手失败或证书校验不通过"
        }
        ureq::Error::RedirectFailed | ureq::Error::TooManyRedirects => {
            "服务端返回了重定向，本项目不跟随重定向"
        }
        ureq::Error::RequireHttpsOnly(_) => "请求被拒绝：传输层只允许 HTTPS",
        // rustls 把握手失败包成 io::Error(InvalidData)，ureq 再把它归进 Io 分支。
        // 这里只按错误种类给文案，不去读原始 message（那里面可能带对端信息）。
        ureq::Error::Io(io_err) => classify_io_error(io_err),
        ureq::Error::BodyExceedsLimit(_) => "响应体超过上限",
        ureq::Error::LargeResponseHeader(_, _) => "响应头超过上限",
        ureq::Error::Decompress(_, _) => "响应体解压失败",
        _ => "网络请求失败",
    };
    if let ureq::Error::BadUri(_) = err {
        return NetdiskError::invalid_argument("请求地址格式不正确");
    }
    NetdiskError::Network {
        detail: detail.to_string(),
    }
}

#[cfg(test)]
mod tests;
