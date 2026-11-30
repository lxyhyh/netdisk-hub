//! 可替换的 HTTP 传输层。
//!
//! 目的：让 Provider Adapter 的请求构造与响应解析能在没有网络的情况下被测试。
//! 生产实现由上层注入，测试用 RecordingTransport 记录请求并回放固定响应。
//!
//! 约束：请求与响应结构里不出现任何网盘专有字段，专有部分留在各 Adapter
//! 自己的 wire 模块里。
//!
//! 流式传输：请求体可以是内存字节，也可以是本地文件路径。文件路径形态只能
//! 通过 HttpTransport::send_file 发送，缓冲式的 HttpTransport::execute 一律
//! 拒绝——这样「整文件读进内存」的写法不会悄悄回到生产路径。下载方向同理，
//! HttpTransport::download_to 把响应数据直接写进调用方给的 sink。
//!
//! 没有实现流式的传输层（例如只用于元数据测试的假传输）必须让这两个方法
//! 返回 NetdiskError::Unsupported，不得退化成缓冲实现。

use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::Mutex;

use crate::error::NetdiskError;

/// 流式下载失败时，最多保留多少字节的响应体用于错误映射。
///
/// 服务端的错误信封是短 JSON；设上限是为了不让一个畸形的超大错误页撑爆内存。
pub const MAX_ERROR_BODY: usize = 8 * 1024;

/// HTTP 方法。
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum HttpMethod {
    Get,
    Post,
}

impl HttpMethod {
    /// 大写文本，便于断言。
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Get => "GET",
            Self::Post => "POST",
        }
    }
}

/// 请求体的两种形态。
///
/// Bytes 用于登录、建目录、删除这类小 JSON；File 用于上传，表示
/// 「这些字节在磁盘上，传输层请按流读取」，不得先读成 Vec 再发。
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum RequestBody {
    Bytes(Vec<u8>),
    File(PathBuf),
}

impl RequestBody {
    /// 内存字节；文件形态返回 None。
    pub fn bytes(&self) -> Option<&[u8]> {
        match self {
            Self::Bytes(bytes) => Some(bytes.as_slice()),
            Self::File(_) => None,
        }
    }

    /// 文件路径；内存形态返回 None。
    pub fn file_path(&self) -> Option<&Path> {
        match self {
            Self::Bytes(_) => None,
            Self::File(path) => Some(path.as_path()),
        }
    }

    /// 是否需要流式发送。
    pub fn is_streamed(&self) -> bool {
        matches!(self, Self::File(_))
    }
}

/// 一次 HTTP 请求。
///
/// headers 用 Vec 保序：有签名头时顺序参与断言，也便于输出可读的差异。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HttpRequest {
    pub method: HttpMethod,
    /// 完整 URL（含 query，已编码）。
    pub url: String,
    pub headers: Vec<(String, String)>,
    /// 请求体；GET 时为 None。
    pub body: Option<RequestBody>,
}

impl HttpRequest {
    /// 取某个请求头的值（大小写不敏感）。
    pub fn header(&self, name: &str) -> Option<&str> {
        self.headers
            .iter()
            .find(|(key, _)| key.eq_ignore_ascii_case(name))
            .map(|(_, value)| value.as_str())
    }

    /// 请求体的 UTF-8 文本；非 UTF-8、没有 body、或 body 是文件流时返回 None。
    pub fn body_text(&self) -> Option<&str> {
        self.body_bytes()
            .and_then(|bytes| std::str::from_utf8(bytes).ok())
    }

    /// 请求体的内存字节；文件流形态返回 None。
    pub fn body_bytes(&self) -> Option<&[u8]> {
        self.body.as_ref().and_then(RequestBody::bytes)
    }

    /// 请求体指向的本地文件；内存形态返回 None。
    pub fn body_file(&self) -> Option<&Path> {
        self.body.as_ref().and_then(RequestBody::file_path)
    }

    /// 请求体是不是文件流。
    pub fn has_streamed_body(&self) -> bool {
        self.body.as_ref().is_some_and(RequestBody::is_streamed)
    }
}

/// 一次 HTTP 响应。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HttpResponse {
    pub status: u16,
    pub body: Vec<u8>,
}

impl HttpResponse {
    /// 构造一个 200 响应。
    pub fn ok(body: impl Into<Vec<u8>>) -> Self {
        Self {
            status: 200,
            body: body.into(),
        }
    }

    /// 构造一个指定状态码的响应。
    pub fn with_status(status: u16, body: impl Into<Vec<u8>>) -> Self {
        Self {
            status,
            body: body.into(),
        }
    }

    /// 响应体的 UTF-8 文本；非 UTF-8 时按有损替换。
    pub fn text(&self) -> String {
        String::from_utf8_lossy(&self.body).into_owned()
    }
}

/// 流式下载的结果。
///
/// bytes 是真正写进 sink 的字节数；失败时它是 0，错误信封放在 error_body 里
/// （已截断到 MAX_ERROR_BODY），由 Adapter 负责映射成统一错误。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct StreamResponse {
    pub status: u16,
    pub bytes: u64,
    pub error_body: Vec<u8>,
}

impl StreamResponse {
    /// 成功响应：数据已经写进 sink。
    pub fn ok(bytes: u64) -> Self {
        Self {
            status: 200,
            bytes,
            error_body: Vec::new(),
        }
    }

    /// 失败响应：只带回截断后的错误体。
    pub fn failed(status: u16, error_body: Vec<u8>) -> Self {
        Self {
            status,
            bytes: 0,
            error_body: truncate_error_body(error_body),
        }
    }

    /// 状态码是否表示成功。
    pub fn is_success(&self) -> bool {
        (200..300).contains(&self.status)
    }

    /// 错误体的 UTF-8 文本。
    pub fn error_text(&self) -> String {
        String::from_utf8_lossy(&self.error_body).into_owned()
    }
}

/// 把错误体截断到 MAX_ERROR_BODY，避免畸形响应撑爆内存。
pub fn truncate_error_body(mut body: Vec<u8>) -> Vec<u8> {
    body.truncate(MAX_ERROR_BODY);
    body
}

/// 传输层抽象。
///
/// 实现必须是 Send + Sync：Adapter 会被 Arc 共享给多个调用方。
pub trait HttpTransport: Send + Sync {
    /// 执行一次小请求：请求体可以是内存字节，响应体整体返回。
    ///
    /// 只用于登录、列目录、元数据、删除这类小报文。请求体是文件流时必须
    /// 返回 NetdiskError::Unsupported，不允许在这里把文件读成内存再发。
    /// 网络层错误一律映射为 NetdiskError::Network。
    fn execute(&self, request: &HttpRequest) -> Result<HttpResponse, NetdiskError>;

    /// 把请求体当文件流上传，返回服务端的小响应。
    ///
    /// 默认实现返回 Unsupported：没有实现流式上传的传输层不得承担上传，
    /// 更不能退化成「先读成 Vec 再 execute」。
    fn send_file(&self, request: &HttpRequest) -> Result<HttpResponse, NetdiskError> {
        let _ = request;
        Err(NetdiskError::Unsupported {
            detail: "当前传输层没有实现流式上传".to_string(),
        })
    }

    /// 把响应体直接写进 sink，不在内存里攒整个文件。
    ///
    /// max_bytes 是响应体的硬上限，由调用方按本地已有的元数据给出：超过这个
    /// 字节数必须立刻失败，不得先写满磁盘再报错。实现返回的 bytes 必须等于
    /// 实际写进 sink 的字节数。
    ///
    /// 默认实现返回 Unsupported，理由同上。
    fn download_to(
        &self,
        request: &HttpRequest,
        sink: &mut dyn Write,
        max_bytes: u64,
    ) -> Result<StreamResponse, NetdiskError> {
        let _ = (request, sink, max_bytes);
        Err(NetdiskError::Unsupported {
            detail: "当前传输层没有实现流式下载".to_string(),
        })
    }
}

/// 记录型假传输：按脚本回放响应，同时保留收到的请求供断言。
///
/// 只用于测试与离线联调；生产路径不得使用。它实现了流式上传与下载，
/// 这样流式接口本身可以被离线验证，而生产传输层仍必须自己实现一遍。
pub struct RecordingTransport {
    responses: Mutex<Vec<HttpResponse>>,
    recorded: Mutex<Vec<HttpRequest>>,
}

impl RecordingTransport {
    /// 按顺序给出响应。
    pub fn new(responses: Vec<HttpResponse>) -> Self {
        Self {
            responses: Mutex::new(responses),
            recorded: Mutex::new(Vec::new()),
        }
    }

    /// 便捷构造：只有一个成功响应。
    pub fn single(body: impl Into<Vec<u8>>) -> Self {
        Self::new(vec![HttpResponse::ok(body)])
    }

    /// 已经收到的请求（按收到顺序）。
    pub fn recorded(&self) -> Vec<HttpRequest> {
        self.recorded.lock().expect("transport 锁被毒化").clone()
    }

    /// 收到的请求数量。
    pub fn request_count(&self) -> usize {
        self.recorded.lock().expect("transport 锁被毒化").len()
    }

    /// 记录请求并取出下一个预设响应。
    fn next_response(&self, request: &HttpRequest) -> Result<HttpResponse, NetdiskError> {
        self.recorded
            .lock()
            .expect("transport 锁被毒化")
            .push(request.clone());
        let mut responses = self.responses.lock().expect("transport 锁被毒化");
        if responses.is_empty() {
            return Err(NetdiskError::Network {
                detail: "测试传输层没有更多预设响应".to_string(),
            });
        }
        Ok(responses.remove(0))
    }
}

impl HttpTransport for RecordingTransport {
    fn execute(&self, request: &HttpRequest) -> Result<HttpResponse, NetdiskError> {
        if request.has_streamed_body() {
            return Err(NetdiskError::Unsupported {
                detail: "缓冲式传输不接受文件流请求体，请改用 send_file".to_string(),
            });
        }
        self.next_response(request)
    }

    fn send_file(&self, request: &HttpRequest) -> Result<HttpResponse, NetdiskError> {
        if !request.has_streamed_body() {
            return Err(NetdiskError::InvalidArgument {
                detail: "send_file 要求请求体是本地文件".to_string(),
            });
        }
        self.next_response(request)
    }

    fn download_to(
        &self,
        request: &HttpRequest,
        sink: &mut dyn Write,
        max_bytes: u64,
    ) -> Result<StreamResponse, NetdiskError> {
        let response = self.next_response(request)?;
        if response.body.len() as u64 > max_bytes {
            return Err(NetdiskError::Network {
                detail: format!("响应体超过上限 {max_bytes} 字节"),
            });
        }
        if response.status >= 400 {
            return Ok(StreamResponse::failed(response.status, response.body));
        }
        sink.write_all(&response.body)
            .map_err(|err| NetdiskError::internal(format!("写本地文件失败：{err}")))?;
        Ok(StreamResponse::ok(response.body.len() as u64))
    }
}

/// 永远失败的传输层：用来断言网络不可用时错误被正确归类。
pub struct FailingTransport {
    detail: String,
}

impl FailingTransport {
    pub fn new(detail: impl Into<String>) -> Self {
        Self {
            detail: detail.into(),
        }
    }
}

impl HttpTransport for FailingTransport {
    fn execute(&self, _request: &HttpRequest) -> Result<HttpResponse, NetdiskError> {
        Err(NetdiskError::Network {
            detail: self.detail.clone(),
        })
    }

    fn send_file(&self, _request: &HttpRequest) -> Result<HttpResponse, NetdiskError> {
        Err(NetdiskError::Network {
            detail: self.detail.clone(),
        })
    }

    fn download_to(
        &self,
        _request: &HttpRequest,
        _sink: &mut dyn Write,
        _max_bytes: u64,
    ) -> Result<StreamResponse, NetdiskError> {
        Err(NetdiskError::Network {
            detail: self.detail.clone(),
        })
    }
}

/// 生产传输层尚未接入时的占位实现。
///
/// 存在的唯一目的：让依赖真实传输层的 Provider（例如坚果云）现在就能被注册和
/// 枚举，同时保证任何人都发不出请求。四个方法都直接返回错误，不做 DNS、
/// 不发 TCP、不读本地文件。
pub struct UnavailableTransport {
    detail: String,
}

impl UnavailableTransport {
    pub fn new(detail: impl Into<String>) -> Self {
        Self {
            detail: detail.into(),
        }
    }
}

impl HttpTransport for UnavailableTransport {
    fn execute(&self, _request: &HttpRequest) -> Result<HttpResponse, NetdiskError> {
        Err(NetdiskError::Network {
            detail: self.detail.clone(),
        })
    }

    fn send_file(&self, _request: &HttpRequest) -> Result<HttpResponse, NetdiskError> {
        Err(NetdiskError::Network {
            detail: self.detail.clone(),
        })
    }

    fn download_to(
        &self,
        _request: &HttpRequest,
        _sink: &mut dyn Write,
        _max_bytes: u64,
    ) -> Result<StreamResponse, NetdiskError> {
        Err(NetdiskError::Network {
            detail: self.detail.clone(),
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_request() -> HttpRequest {
        HttpRequest {
            method: HttpMethod::Get,
            url: "https://example.test/x".to_string(),
            headers: Vec::new(),
            body: None,
        }
    }

    fn file_request() -> HttpRequest {
        HttpRequest {
            method: HttpMethod::Post,
            url: "https://example.test/upload".to_string(),
            headers: Vec::new(),
            body: Some(RequestBody::File(PathBuf::from("/tmp/payload.bin"))),
        }
    }

    #[test]
    fn header_lookup_is_case_insensitive() {
        let request = HttpRequest {
            headers: vec![("Authorization".to_string(), "abc".to_string())],
            ..sample_request()
        };
        assert_eq!(request.header("authorization"), Some("abc"));
        assert_eq!(request.header("Authorization"), Some("abc"));
        assert_eq!(request.header("missing"), None);
    }

    #[test]
    fn body_text_is_none_without_body() {
        let request = sample_request();
        assert_eq!(request.body_text(), None);
        assert_eq!(request.body_bytes(), None);
        assert_eq!(request.body_file(), None);
        assert!(!request.has_streamed_body());
        assert_eq!(HttpMethod::Post.as_str(), "POST");
        assert_eq!(HttpMethod::Get.as_str(), "GET");
    }

    #[test]
    fn file_body_is_never_materialised_in_memory() {
        let request = file_request();
        assert_eq!(request.body_text(), None);
        assert_eq!(request.body_bytes(), None);
        assert_eq!(request.body_file(), Some(Path::new("/tmp/payload.bin")));
        assert!(request.has_streamed_body());
    }

    #[test]
    fn buffered_transport_refuses_a_file_body() {
        let transport = RecordingTransport::single("nope");
        let request = file_request();
        match transport.execute(&request) {
            Err(NetdiskError::Unsupported { detail }) => {
                assert!(detail.contains("send_file"), "实际：{detail}");
            }
            other => panic!("应拒绝文件流请求体，实际 {other:?}"),
        }
        assert_eq!(transport.request_count(), 0, "拒绝时不得记录请求");
    }

    #[test]
    fn send_file_requires_a_file_body() {
        let transport = RecordingTransport::single("nope");
        let request = HttpRequest {
            body: Some(RequestBody::Bytes(b"{}".to_vec())),
            ..file_request()
        };
        match transport.send_file(&request) {
            Err(NetdiskError::InvalidArgument { detail }) => {
                assert!(detail.contains("本地文件"), "实际：{detail}");
            }
            other => panic!("应要求文件体，实际 {other:?}"),
        }
    }

    #[test]
    fn download_to_streams_the_body_into_the_sink() {
        let transport = RecordingTransport::single("streamed payload");
        let mut sink: Vec<u8> = Vec::new();
        let outcome = transport
            .download_to(&sample_request(), &mut sink, 1024)
            .expect("流式下载应成功");
        assert!(outcome.is_success());
        assert_eq!(outcome.bytes, 16);
        assert_eq!(sink, b"streamed payload");
    }

    #[test]
    fn download_to_keeps_the_error_envelope_and_writes_nothing() {
        let transport = RecordingTransport::new(vec![HttpResponse::with_status(
            404,
            "{\"errorCode\":\"ObjectNotFound\"}",
        )]);
        let mut sink: Vec<u8> = Vec::new();
        let outcome = transport
            .download_to(&sample_request(), &mut sink, 1024)
            .expect("错误响应也是正常返回");
        assert!(!outcome.is_success());
        assert_eq!(outcome.status, 404);
        assert_eq!(outcome.bytes, 0);
        assert!(sink.is_empty());
        assert!(outcome.error_text().contains("ObjectNotFound"));
    }

    /// 只实现 execute 的传输层，专门用来验证 trait 的流式方法默认实现。
    struct BareTransport;

    impl HttpTransport for BareTransport {
        fn execute(&self, _request: &HttpRequest) -> Result<HttpResponse, NetdiskError> {
            Ok(HttpResponse::with_status(200, "ok"))
        }
    }

    #[test]
    fn default_streaming_methods_are_unsupported() {
        let transport = BareTransport;
        let mut sink: Vec<u8> = Vec::new();
        match transport.download_to(&sample_request(), &mut sink, u64::MAX) {
            Err(NetdiskError::Unsupported { detail }) => assert!(detail.contains("流式下载")),
            other => panic!("应返回 Unsupported，实际 {other:?}"),
        }
        match transport.send_file(&sample_request()) {
            Err(NetdiskError::Unsupported { detail }) => assert!(detail.contains("流式上传")),
            other => panic!("应返回 Unsupported，实际 {other:?}"),
        }
    }

    #[test]
    fn error_bodies_are_truncated() {
        let big = vec![b'x'; MAX_ERROR_BODY + 100];
        let response = StreamResponse::failed(500, big);
        assert_eq!(response.error_body.len(), MAX_ERROR_BODY);
        assert_eq!(truncate_error_body(vec![b'a']).len(), 1);
    }

    #[test]
    fn unavailable_transport_never_performs_a_request() {
        let transport = UnavailableTransport::new("生产传输层未接入");
        for outcome in [
            transport.execute(&sample_request()),
            transport.send_file(&file_request()),
        ] {
            match outcome {
                Err(NetdiskError::Network { detail }) => {
                    assert!(detail.contains("生产传输层未接入"));
                }
                other => panic!("应返回 Network，实际 {other:?}"),
            }
        }
        let mut sink: Vec<u8> = Vec::new();
        match transport.download_to(&sample_request(), &mut sink, u64::MAX) {
            Err(NetdiskError::Network { detail }) => assert!(detail.contains("生产传输层未接入")),
            other => panic!("应返回 Network，实际 {other:?}"),
        }
        assert!(sink.is_empty(), "占位传输层不得写入任何字节");
    }

    #[test]
    fn recording_transport_replays_in_order_and_keeps_requests() {
        let transport = RecordingTransport::new(vec![
            HttpResponse::ok("first"),
            HttpResponse::with_status(500, "boom"),
        ]);
        let request = HttpRequest {
            body: Some(RequestBody::Bytes(b"{}".to_vec())),
            ..file_request()
        };
        assert_eq!(
            transport.execute(&request).expect("第一次应成功").text(),
            "first"
        );
        assert_eq!(
            transport.execute(&request).expect("第二次应成功").status,
            500
        );
        assert_eq!(transport.request_count(), 2);
        assert!(
            transport.execute(&request).is_err(),
            "预设响应用完后必须报网络错误"
        );
        assert_eq!(transport.recorded()[0].url, "https://example.test/upload");
    }

    #[test]
    fn failing_transport_maps_to_network_error() {
        let transport = FailingTransport::new("连接被拒绝");
        match transport.execute(&sample_request()) {
            Err(NetdiskError::Network { detail }) => assert_eq!(detail, "连接被拒绝"),
            other => panic!("应返回 Network，实际 {other:?}"),
        }
    }
}
