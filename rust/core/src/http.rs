//! 可替换的 HTTP 传输层。
//!
//! 目的：让 Provider Adapter 的请求构造与响应解析能在**没有网络**的情况下被
//! 测试。生产实现由上层注入（Android 侧或独立 HTTP 客户端），测试用
//! [`RecordingTransport`] 记录请求并回放固定响应。
//!
//! 约束：请求与响应结构里不出现任何网盘专有字段，专有部分留在各 Adapter
//! 自己的 wire 模块里。这里也不携带原始响应体以外的东西，便于脱敏。

use std::sync::Mutex;

use crate::error::NetdiskError;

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

/// 一次 HTTP 请求。
///
/// `headers` 用 `Vec` 保序：有签名头时顺序参与断言，也便于输出可读的差异。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HttpRequest {
    pub method: HttpMethod,
    /// 完整 URL（含 query，已编码）。
    pub url: String,
    pub headers: Vec<(String, String)>,
    /// 请求体；GET 时为 None。
    pub body: Option<Vec<u8>>,
}

impl HttpRequest {
    /// 取某个请求头的值（大小写不敏感）。
    pub fn header(&self, name: &str) -> Option<&str> {
        self.headers
            .iter()
            .find(|(key, _)| key.eq_ignore_ascii_case(name))
            .map(|(_, value)| value.as_str())
    }

    /// 请求体的 UTF-8 文本；非 UTF-8 或没有 body 时返回 None。
    pub fn body_text(&self) -> Option<&str> {
        self.body
            .as_deref()
            .and_then(|bytes| std::str::from_utf8(bytes).ok())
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

/// 传输层抽象。
///
/// 实现必须是 `Send + Sync`：Adapter 会被 `Arc` 共享给多个调用方。
pub trait HttpTransport: Send + Sync {
    /// 执行一次请求。网络层错误一律映射为 [`NetdiskError::Network`]。
    fn execute(&self, request: &HttpRequest) -> Result<HttpResponse, NetdiskError>;
}

/// 记录型假传输：按脚本回放响应，同时保留收到的请求供断言。
///
/// 只用于测试与离线联调；生产路径不得使用。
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
}

impl HttpTransport for RecordingTransport {
    fn execute(&self, request: &HttpRequest) -> Result<HttpResponse, NetdiskError> {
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

    #[test]
    fn header_lookup_is_case_insensitive() {
        let request = HttpRequest {
            method: HttpMethod::Get,
            url: "https://example.test/x".to_string(),
            headers: vec![("Authorization".to_string(), "abc".to_string())],
            body: None,
        };
        assert_eq!(request.header("authorization"), Some("abc"));
        assert_eq!(request.header("Authorization"), Some("abc"));
        assert_eq!(request.header("missing"), None);
    }

    #[test]
    fn body_text_is_none_without_body() {
        let request = sample_request();
        assert_eq!(request.body_text(), None);
        assert_eq!(HttpMethod::Post.as_str(), "POST");
        assert_eq!(HttpMethod::Get.as_str(), "GET");
    }

    #[test]
    fn recording_transport_replays_in_order_and_keeps_requests() {
        let transport = RecordingTransport::new(vec![
            HttpResponse::ok("first"),
            HttpResponse::with_status(500, "boom"),
        ]);
        let request = HttpRequest {
            method: HttpMethod::Post,
            url: "https://example.test/a".to_string(),
            headers: Vec::new(),
            body: Some(b"{}".to_vec()),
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
        assert_eq!(transport.recorded()[0].url, "https://example.test/a");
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
