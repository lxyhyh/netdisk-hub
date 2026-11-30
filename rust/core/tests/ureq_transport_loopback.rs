//! UreqTransport 的本地回环测试。
//!
//! 全部测试都在 127.0.0.1 上跑，不解析外部域名、不连接任何真实网盘，也不能
//! 因为网络环境变化而失败。HTTPS 服务端用 rustls + rcgen 现场签发一套 CA 与
//! 服务端证书：客户端信任的根证书集合由测试显式注入，生产代码里没有任何
//! "跳过校验" 的开关。

use std::io::{self, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use rcgen::{
    BasicConstraints, CertificateParams, ExtendedKeyUsagePurpose, IsCa, Issuer, KeyPair,
    KeyUsagePurpose,
};
use rustls::pki_types::{CertificateDer, PrivateKeyDer, PrivatePkcs8KeyDer};
use rustls::{ServerConfig, ServerConnection, StreamOwned};

use netdiskhub_core::error::NetdiskError;
use netdiskhub_core::http::{HttpMethod, HttpRequest, HttpTransport, RequestBody};
use netdiskhub_core::ureq_transport::{MAX_METADATA_BODY, TransportSettings, UreqTransport};

// ---------------------------------------------------------------- 断言助手

fn expect_network(err: NetdiskError) -> String {
    match err {
        NetdiskError::Network { detail } => detail,
        other => panic!("期望 Network，实际是 {other:?}"),
    }
}

fn expect_internal(err: NetdiskError) -> String {
    match err {
        NetdiskError::Internal { detail } => detail,
        other => panic!("期望 Internal，实际是 {other:?}"),
    }
}

fn expect_invalid_argument(err: NetdiskError) -> String {
    match err {
        NetdiskError::InvalidArgument { detail } => detail,
        other => panic!("期望 InvalidArgument，实际是 {other:?}"),
    }
}

fn expect_unsupported(err: NetdiskError) -> String {
    match err {
        NetdiskError::Unsupported { detail } => detail,
        other => panic!("期望 Unsupported，实际是 {other:?}"),
    }
}

/// 任何错误文案里都不允许出现这些值。
fn assert_no_leak(text: &str, secrets: &[&str]) {
    for secret in secrets {
        assert!(
            !text.contains(secret),
            "错误文案泄漏了敏感值 {secret}：{text}"
        );
    }
}

// ---------------------------------------------------------------- 测试 PKI

struct TestPki {
    ca_der: Vec<u8>,
    server_cert_der: Vec<u8>,
    server_key_der: Vec<u8>,
}

fn generate_pki() -> TestPki {
    let ca_key = KeyPair::generate().expect("生成 CA 私钥");
    let mut ca_params = CertificateParams::new(Vec::<String>::new()).expect("CA 参数");
    ca_params.is_ca = IsCa::Ca(BasicConstraints::Unconstrained);
    ca_params.key_usages = vec![
        KeyUsagePurpose::KeyCertSign,
        KeyUsagePurpose::CrlSign,
        KeyUsagePurpose::DigitalSignature,
    ];
    let ca_cert = ca_params.self_signed(&ca_key).expect("自签 CA");

    let server_key = KeyPair::generate().expect("生成服务端私钥");
    let mut server_params =
        CertificateParams::new(vec!["127.0.0.1".to_string(), "localhost".to_string()])
            .expect("服务端参数");
    server_params.is_ca = IsCa::ExplicitNoCa;
    server_params.use_authority_key_identifier_extension = true;
    server_params.key_usages = vec![
        KeyUsagePurpose::DigitalSignature,
        KeyUsagePurpose::KeyEncipherment,
    ];
    server_params.extended_key_usages = vec![ExtendedKeyUsagePurpose::ServerAuth];
    let issuer = Issuer::new(ca_params, ca_key);
    let server_cert = server_params
        .signed_by(&server_key, &issuer)
        .expect("签发服务端证书");

    TestPki {
        ca_der: ca_cert.der().to_vec(),
        server_cert_der: server_cert.der().to_vec(),
        server_key_der: server_key.serialize_der(),
    }
}

fn server_config(pki: &TestPki) -> Arc<ServerConfig> {
    let certs = vec![CertificateDer::from(pki.server_cert_der.clone())];
    let key = PrivateKeyDer::Pkcs8(PrivatePkcs8KeyDer::from(pki.server_key_der.clone()));
    Arc::new(
        ServerConfig::builder()
            .with_no_client_auth()
            .with_single_cert(certs, key)
            .expect("构造服务端 TLS 配置"),
    )
}

// ---------------------------------------------------------------- 回环服务端

#[derive(Debug, Clone)]
struct RecordedRequest {
    method: String,
    path: String,
    headers: Vec<(String, String)>,
    body_len: usize,
}

impl RecordedRequest {
    fn header(&self, name: &str) -> Option<&str> {
        self.headers
            .iter()
            .find(|(key, _)| key == name)
            .map(|(_, value)| value.as_str())
    }
}

type Handler =
    Arc<dyn Fn(&RecordedRequest, &mut StreamOwned<ServerConnection, TcpStream>) + Send + Sync>;

struct TestServer {
    port: u16,
    hits: Arc<AtomicUsize>,
    requests: Arc<Mutex<Vec<RecordedRequest>>>,
    stop: Arc<AtomicBool>,
}

impl TestServer {
    fn url(&self, path: &str) -> String {
        format!("https://127.0.0.1:{}{}", self.port, path)
    }

    fn hits(&self) -> usize {
        self.hits.load(Ordering::SeqCst)
    }

    fn request_count(&self) -> usize {
        self.requests.lock().expect("请求记录锁").len()
    }

    fn last_request(&self) -> RecordedRequest {
        self.requests
            .lock()
            .expect("请求记录锁")
            .last()
            .cloned()
            .expect("服务端应当记录到一次请求")
    }
}

impl Drop for TestServer {
    fn drop(&mut self) {
        self.stop.store(true, Ordering::SeqCst);
        // 唤醒阻塞在 accept 上的线程，让它看到 stop 标志后退出。
        let _ = TcpStream::connect(("127.0.0.1", self.port));
    }
}

fn spawn_server(pki: &TestPki, handler: Handler) -> TestServer {
    let config = server_config(pki);
    let listener = TcpListener::bind(("127.0.0.1", 0)).expect("绑定回环端口");
    let port = listener.local_addr().expect("读取本地端口").port();
    let hits = Arc::new(AtomicUsize::new(0));
    let requests: Arc<Mutex<Vec<RecordedRequest>>> = Arc::new(Mutex::new(Vec::new()));
    let stop = Arc::new(AtomicBool::new(false));

    {
        let hits = Arc::clone(&hits);
        let requests = Arc::clone(&requests);
        let stop = Arc::clone(&stop);
        std::thread::spawn(move || {
            for incoming in listener.incoming() {
                if stop.load(Ordering::SeqCst) {
                    break;
                }
                let stream = match incoming {
                    Ok(stream) => stream,
                    Err(_) => break,
                };
                hits.fetch_add(1, Ordering::SeqCst);
                let config = Arc::clone(&config);
                let handler = Arc::clone(&handler);
                let requests = Arc::clone(&requests);
                std::thread::spawn(move || {
                    let conn = match ServerConnection::new(config) {
                        Ok(conn) => conn,
                        Err(_) => return,
                    };
                    let mut tls = StreamOwned::new(conn, stream);
                    let request = match read_request(&mut tls) {
                        Ok(request) => request,
                        Err(_) => return,
                    };
                    requests.lock().expect("请求记录锁").push(request.clone());
                    handler(&request, &mut tls);
                });
            }
        });
    }

    TestServer {
        port,
        hits,
        requests,
        stop,
    }
}

const MAX_TEST_REQUEST_BODY: usize = 32 * 1024 * 1024;

fn read_request(tls: &mut StreamOwned<ServerConnection, TcpStream>) -> io::Result<RecordedRequest> {
    let mut buffer = Vec::new();
    let mut chunk = [0u8; 8192];
    let head_end = loop {
        if let Some(pos) = find_subslice(&buffer, b"\r\n\r\n") {
            break pos;
        }
        let read = tls.read(&mut chunk)?;
        if read == 0 {
            return Err(io::Error::new(io::ErrorKind::UnexpectedEof, "请求头未收完"));
        }
        buffer.extend_from_slice(&chunk[..read]);
    };
    let head = String::from_utf8_lossy(&buffer[..head_end]).to_string();
    let mut lines = head.split("\r\n");
    let request_line = lines.next().unwrap_or_default();
    let mut request_parts = request_line.split(' ');
    let method = request_parts.next().unwrap_or_default().to_string();
    let path = request_parts.next().unwrap_or_default().to_string();
    let mut headers = Vec::new();
    for line in lines {
        if let Some((name, value)) = line.split_once(':') {
            headers.push((name.trim().to_ascii_lowercase(), value.trim().to_string()));
        }
    }
    let content_length = headers
        .iter()
        .find(|(name, _)| name == "content-length")
        .and_then(|(_, value)| value.parse::<usize>().ok())
        .unwrap_or(0);
    if content_length > MAX_TEST_REQUEST_BODY {
        return Err(io::Error::new(io::ErrorKind::InvalidData, "请求体过大"));
    }
    let mut body = buffer[head_end + 4..].to_vec();
    while body.len() < content_length {
        let read = tls.read(&mut chunk)?;
        if read == 0 {
            break;
        }
        body.extend_from_slice(&chunk[..read]);
    }
    Ok(RecordedRequest {
        method,
        path,
        headers,
        body_len: body.len(),
    })
}

fn find_subslice(haystack: &[u8], needle: &[u8]) -> Option<usize> {
    if needle.is_empty() || haystack.len() < needle.len() {
        return None;
    }
    haystack
        .windows(needle.len())
        .position(|window| window == needle)
}

fn write_response(
    tls: &mut StreamOwned<ServerConnection, TcpStream>,
    status_line: &str,
    extra_headers: &[(&str, &str)],
    body: &[u8],
) -> io::Result<()> {
    let mut head = format!(
        "HTTP/1.1 {status_line}\r\nContent-Length: {}\r\nConnection: close\r\n",
        body.len()
    );
    for (name, value) in extra_headers {
        head.push_str(&format!("{name}: {value}\r\n"));
    }
    head.push_str("\r\n");
    tls.write_all(head.as_bytes())?;
    tls.write_all(body)?;
    tls.flush()?;
    Ok(())
}

fn ok_handler(body: &'static str) -> Handler {
    Arc::new(move |_request, tls| {
        let _ = write_response(tls, "200 OK", &[], body.as_bytes());
    })
}

// ---------------------------------------------------------------- 请求构造

fn get(url: &str) -> HttpRequest {
    HttpRequest {
        method: HttpMethod::Get,
        url: url.to_string(),
        headers: Vec::new(),
        body: None,
    }
}

fn post(url: &str, body: Vec<u8>) -> HttpRequest {
    HttpRequest {
        method: HttpMethod::Post,
        url: url.to_string(),
        headers: vec![(
            "Content-Type".to_string(),
            "application/octet-stream".to_string(),
        )],
        body: Some(RequestBody::Bytes(body)),
    }
}

#[derive(Default)]
struct RecordingSink {
    chunk_sizes: Vec<usize>,
    data: Vec<u8>,
}

impl Write for RecordingSink {
    fn write(&mut self, buf: &[u8]) -> io::Result<usize> {
        self.chunk_sizes.push(buf.len());
        self.data.extend_from_slice(buf);
        Ok(buf.len())
    }

    fn flush(&mut self) -> io::Result<()> {
        Ok(())
    }
}

struct FailingSink;

impl Write for FailingSink {
    fn write(&mut self, _buf: &[u8]) -> io::Result<usize> {
        Err(io::Error::new(
            io::ErrorKind::PermissionDenied,
            "本地文件不可写",
        ))
    }

    fn flush(&mut self) -> io::Result<()> {
        Ok(())
    }
}

// ---------------------------------------------------------------- 配置断言

#[test]
fn transport_pins_https_only_and_refuses_to_follow_redirects() {
    let transport = UreqTransport::new();
    let config = transport.agent().config();
    assert!(config.https_only(), "必须强制 HTTPS");
    assert!(
        !config.http_status_as_error(),
        "4xx/5xx 必须交给 Adapter 解析错误信封，不能变成传输层异常"
    );
    assert_eq!(config.max_redirects(), 0, "不许跟随重定向");
    assert!(config.proxy().is_none(), "不许走环境变量里的代理");
    assert!(
        !config.tls_config().disable_verification(),
        "证书校验不允许关闭"
    );
    let timeouts = config.timeouts();
    assert_eq!(timeouts.resolve, Some(transport.settings().resolve));
    assert_eq!(timeouts.connect, Some(transport.settings().connect));
    assert_eq!(
        timeouts.send_request,
        Some(transport.settings().send_request)
    );
    assert_eq!(timeouts.send_body, Some(transport.settings().send_body));
    assert_eq!(
        timeouts.recv_response,
        Some(transport.settings().recv_response)
    );
    assert_eq!(timeouts.recv_body, Some(transport.settings().recv_body));
    assert_eq!(transport.settings().max_metadata_body, MAX_METADATA_BODY);
    assert_eq!(MAX_METADATA_BODY, 8 * 1024 * 1024);
}

#[test]
fn construction_performs_no_io() {
    // 没有任何监听者也能构造：说明构造期不解析域名、不建连接。
    let transport = UreqTransport::new();
    assert_eq!(transport.settings().resolve, Duration::from_secs(10));
    assert!(transport.settings().global.is_none());
    let roots: Vec<Vec<u8>> = Vec::new();
    let guarded = UreqTransport::with_trusted_roots(TransportSettings::default(), &roots);
    assert_eq!(guarded.settings().max_metadata_body, MAX_METADATA_BODY);
}

#[test]
fn plain_http_is_rejected_before_any_connection() {
    let transport = UreqTransport::new();
    let err = transport
        .execute(&get("http://127.0.0.1:9/mcmd/loginV2?sig=SECRET-SIG"))
        .expect_err("明文请求必须被拒绝");
    let detail = expect_network(err);
    assert!(detail.contains("只允许 HTTPS"), "实际文案：{detail}");
    assert_no_leak(&detail, &["127.0.0.1", "SECRET-SIG", "loginV2"]);
}

// ---------------------------------------------------------------- 证书校验

#[test]
fn trusted_root_completes_a_request() {
    let pki = generate_pki();
    let server = spawn_server(&pki, ok_handler("pong"));
    let transport = UreqTransport::with_trusted_roots(
        TransportSettings::default(),
        std::slice::from_ref(&pki.ca_der),
    );

    let response = transport
        .execute(&get(&server.url("/cmd/getUserInfoV3?x=1")))
        .expect("受信任的证书应当握手成功");
    assert_eq!(response.status, 200);
    assert_eq!(response.text(), "pong");

    let recorded = server.last_request();
    assert_eq!(recorded.method, "GET");
    assert_eq!(recorded.path, "/cmd/getUserInfoV3?x=1");
}

#[test]
fn untrusted_certificate_fails_verification() {
    let pki = generate_pki();
    let server = spawn_server(&pki, ok_handler("pong"));
    // 生产默认信任 Mozilla 内置根证书，不信任这把现场签发的 CA。
    let transport = UreqTransport::new();
    let err = transport
        .execute(&get(&server.url("/mcmd/loginV2")))
        .expect_err("未受信任的证书必须握手失败");
    let detail = expect_network(err);
    assert!(
        detail.contains("TLS 握手失败或证书校验不通过"),
        "实际文案：{detail}"
    );
    assert_no_leak(&detail, &["127.0.0.1", "localhost", "mcmd"]);
}

#[test]
fn empty_trust_store_never_means_trust_everything() {
    let pki = generate_pki();
    let server = spawn_server(&pki, ok_handler("pong"));
    let transport = UreqTransport::with_trusted_roots(TransportSettings::default(), &[]);
    let err = transport
        .execute(&get(&server.url("/")))
        .expect_err("空的信任集合必须让连接失败");
    let detail = expect_network(err);
    assert!(
        detail.contains("TLS 握手失败或证书校验不通过"),
        "实际文案：{detail}"
    );
}

// ---------------------------------------------------------------- 重定向

#[test]
fn redirect_is_reported_and_never_followed() {
    let pki = generate_pki();
    let handler: Handler = Arc::new(|_request, tls| {
        let _ = write_response(
            tls,
            "302 Found",
            &[("Location", "https://127.0.0.1:1/second")],
            b"",
        );
    });
    let server = spawn_server(&pki, handler);
    let transport = UreqTransport::with_trusted_roots(
        TransportSettings::default(),
        std::slice::from_ref(&pki.ca_der),
    );

    let err = transport
        .execute(&get(&server.url("/mcmd/getDirV1")))
        .expect_err("3xx 不能当成功");
    let detail = expect_network(err);
    assert!(detail.contains("不跟随重定向"), "实际文案：{detail}");
    assert_eq!(server.request_count(), 1, "只允许发出一次请求");
    assert_eq!(server.hits(), 1, "不允许为跟随重定向再建连接");
}

#[test]
fn redirect_on_download_is_reported() {
    let pki = generate_pki();
    let handler: Handler = Arc::new(|_request, tls| {
        let _ = write_response(
            tls,
            "301 Moved Permanently",
            &[("Location", "https://127.0.0.1:1/mcmd/getFile")],
            b"",
        );
    });
    let server = spawn_server(&pki, handler);
    let transport = UreqTransport::with_trusted_roots(
        TransportSettings::default(),
        std::slice::from_ref(&pki.ca_der),
    );
    let mut sink = RecordingSink::default();
    let err = transport
        .download_to(&get(&server.url("/mcmd/getFile")), &mut sink, 1024)
        .expect_err("下载遇到 3xx 必须失败");
    assert!(expect_network(err).contains("不跟随重定向"));
    assert!(sink.data.is_empty(), "重定向响应体不能写进目标文件");
}

// ---------------------------------------------------------------- 超时

#[test]
fn slow_response_header_times_out() {
    let pki = generate_pki();
    let handler: Handler = Arc::new(|_request, tls| {
        std::thread::sleep(Duration::from_millis(1500));
        let _ = write_response(tls, "200 OK", &[], b"late");
    });
    let server = spawn_server(&pki, handler);
    let settings = TransportSettings {
        recv_response: Duration::from_millis(250),
        ..TransportSettings::default()
    };
    let transport = UreqTransport::with_trusted_roots(settings, std::slice::from_ref(&pki.ca_der));
    let err = transport
        .execute(&get(&server.url("/mcmd/loginV2")))
        .expect_err("超过接收响应头的时限必须失败");
    let detail = expect_network(err);
    assert!(detail.contains("超时"), "实际文案：{detail}");
}

// ---------------------------------------------------------------- 状态码与大小

#[test]
fn error_status_is_preserved_for_the_adapter() {
    let pki = generate_pki();
    let handler: Handler = Arc::new(|_request, tls| {
        let _ = write_response(
            tls,
            "404 Not Found",
            &[("Content-Type", "application/json")],
            br#"{"errorCode":404,"message":"not found"}"#,
        );
    });
    let server = spawn_server(&pki, handler);
    let transport = UreqTransport::with_trusted_roots(
        TransportSettings::default(),
        std::slice::from_ref(&pki.ca_der),
    );
    let response = transport
        .execute(&get(&server.url("/mcmd/getMetaData")))
        .expect("4xx 不是传输层异常");
    assert_eq!(response.status, 404);
    assert!(response.text().contains("errorCode"));
}

#[test]
fn metadata_body_over_limit_stops_reading() {
    let pki = generate_pki();
    let handler: Handler = Arc::new(|_request, tls| {
        let body = vec![b'a'; 4096];
        let _ = write_response(tls, "200 OK", &[], &body);
    });
    let server = spawn_server(&pki, handler);
    let settings = TransportSettings {
        max_metadata_body: 1024,
        ..TransportSettings::default()
    };
    let transport = UreqTransport::with_trusted_roots(settings, std::slice::from_ref(&pki.ca_der));
    let err = transport
        .execute(&get(&server.url("/cmd/getUserInfoV3")))
        .expect_err("超过元数据上限必须失败");
    let detail = expect_network(err);
    assert!(detail.contains("超过上限 1024 字节"), "实际文案：{detail}");
}

#[test]
fn download_over_limit_is_reported_before_writing() {
    let pki = generate_pki();
    let handler: Handler = Arc::new(|_request, tls| {
        let body = vec![b'z'; 4096];
        let _ = write_response(tls, "200 OK", &[], &body);
    });
    let server = spawn_server(&pki, handler);
    let transport = UreqTransport::with_trusted_roots(
        TransportSettings::default(),
        std::slice::from_ref(&pki.ca_der),
    );
    let mut sink = RecordingSink::default();
    let err = transport
        .download_to(&get(&server.url("/mcmd/getFile")), &mut sink, 1024)
        .expect_err("超过下载上限必须失败");
    let detail = expect_network(err);
    assert!(detail.contains("超过上限"), "实际文案：{detail}");
    assert!(sink.data.is_empty(), "超限数据不得写进目标文件");
}

#[test]
fn download_truncated_body_is_reported() {
    let pki = generate_pki();
    let handler: Handler = Arc::new(|_request, tls| {
        // 声明 4096 字节，实际只发 128 字节就断开。
        let head = "HTTP/1.1 200 OK\r\nContent-Length: 4096\r\nConnection: close\r\n\r\n";
        let _ = tls.write_all(head.as_bytes());
        let _ = tls.write_all(&[b'q'; 128]);
        let _ = tls.flush();
    });
    let server = spawn_server(&pki, handler);
    let transport = UreqTransport::with_trusted_roots(
        TransportSettings::default(),
        std::slice::from_ref(&pki.ca_der),
    );
    let mut sink = RecordingSink::default();
    let err = transport
        .download_to(&get(&server.url("/mcmd/getFile")), &mut sink, 1024 * 1024)
        .expect_err("对端提前断开必须失败");
    let detail = expect_network(err);
    assert!(
        detail.contains("下载中断") || detail.contains("读取响应体失败"),
        "实际文案：{detail}"
    );
    assert!(sink.data.len() <= 128, "只允许写进已收到的字节");
}

#[test]
fn download_write_failure_is_reported() {
    let pki = generate_pki();
    let handler: Handler = Arc::new(|_request, tls| {
        let body = vec![b'w'; 4096];
        let _ = write_response(tls, "200 OK", &[], &body);
    });
    let server = spawn_server(&pki, handler);
    let transport = UreqTransport::with_trusted_roots(
        TransportSettings::default(),
        std::slice::from_ref(&pki.ca_der),
    );
    let mut sink = FailingSink;
    let err = transport
        .download_to(&get(&server.url("/mcmd/getFile")), &mut sink, 1024 * 1024)
        .expect_err("写盘失败必须变成 Internal");
    let detail = expect_internal(err);
    assert!(detail.contains("写本地文件失败"), "实际文案：{detail}");
}

#[test]
fn download_is_streamed_in_bounded_chunks() {
    let pki = generate_pki();
    let handler: Handler = Arc::new(|_request, tls| {
        let body = vec![b's'; 1024 * 1024];
        let _ = write_response(tls, "200 OK", &[], &body);
    });
    let server = spawn_server(&pki, handler);
    let transport = UreqTransport::with_trusted_roots(
        TransportSettings::default(),
        std::slice::from_ref(&pki.ca_der),
    );
    let mut sink = RecordingSink::default();
    let response = transport
        .download_to(
            &get(&server.url("/mcmd/getFile")),
            &mut sink,
            8 * 1024 * 1024,
        )
        .expect("正常下载应当成功");
    assert_eq!(response.status, 200);
    assert_eq!(response.bytes, 1024 * 1024);
    assert_eq!(sink.data.len(), 1024 * 1024);
    assert!(
        sink.chunk_sizes.iter().all(|size| *size <= 64 * 1024),
        "单次写入不得超过 64 KiB，实际：{:?}",
        sink.chunk_sizes
    );
    assert!(sink.chunk_sizes.len() > 1, "整块一次性写入说明没有流式搬运");
}

// ---------------------------------------------------------------- 上传

#[test]
fn upload_streams_file_body_with_content_length() {
    let pki = generate_pki();
    let handler: Handler = Arc::new(|request, tls| {
        let _ = write_response(
            tls,
            "200 OK",
            &[("Content-Type", "application/json")],
            format!("{{\"received\":{}}}", request.body_len).as_bytes(),
        );
    });
    let server = spawn_server(&pki, handler);
    let transport = UreqTransport::with_trusted_roots(
        TransportSettings::default(),
        std::slice::from_ref(&pki.ca_der),
    );

    let path = std::env::temp_dir().join(format!("netdiskhub-upload-{}.bin", std::process::id()));
    let payload = vec![b'u'; 3 * 1024 * 1024];
    std::fs::write(&path, &payload).expect("写本地测试文件");

    let mut request = post(&server.url("/mcmd/uploadFile?sndId=1"), Vec::new());
    request.body = Some(RequestBody::File(path.clone()));
    let response = transport.send_file(&request).expect("流式上传应当成功");
    assert_eq!(response.status, 200);
    assert!(response.text().contains("3145728"));

    let recorded = server.last_request();
    assert_eq!(recorded.method, "POST");
    assert_eq!(recorded.body_len, payload.len());
    assert_eq!(
        recorded.header("content-length"),
        Some(payload.len().to_string().as_str()),
        "必须按文件元数据推 Content-Length，而不是 chunked"
    );

    let _ = std::fs::remove_file(&path);
}

#[test]
fn buffered_execute_rejects_streamed_body() {
    let transport = UreqTransport::new();
    let mut request = post("https://127.0.0.1:9/mcmd/uploadFile", Vec::new());
    request.body = Some(RequestBody::File(std::path::PathBuf::from(
        "/tmp/nonexistent",
    )));
    let detail = expect_unsupported(
        transport
            .execute(&request)
            .expect_err("缓冲式接口不接受文件体"),
    );
    assert!(detail.contains("send_file"), "实际文案：{detail}");
}

#[test]
fn send_file_requires_a_file_body() {
    let transport = UreqTransport::new();
    let request = post("https://127.0.0.1:9/mcmd/uploadFile", b"tiny".to_vec());
    let detail = expect_invalid_argument(transport.send_file(&request).expect_err("必须有文件体"));
    assert!(detail.contains("本地文件"), "实际文案：{detail}");
}

#[test]
fn send_file_missing_local_file_is_invalid_argument() {
    let transport = UreqTransport::new();
    let path = std::env::temp_dir().join("netdiskhub-definitely-missing.bin");
    let mut request = post("https://127.0.0.1:9/mcmd/uploadFile", Vec::new());
    request.body = Some(RequestBody::File(path));
    let detail = expect_invalid_argument(transport.send_file(&request).expect_err("文件不存在"));
    assert!(detail.contains("无法读取本地文件"), "实际文案：{detail}");
}

#[test]
fn download_rejects_a_request_body() {
    let transport = UreqTransport::new();
    let mut request = get("https://127.0.0.1:9/mcmd/getFile");
    request.body = Some(RequestBody::File(std::path::PathBuf::from(
        "/tmp/nonexistent",
    )));
    let mut sink = RecordingSink::default();
    let detail = expect_unsupported(
        transport
            .download_to(&request, &mut sink, 1024)
            .expect_err("下载请求不带请求体"),
    );
    assert!(detail.contains("下载请求不带请求体"), "实际文案：{detail}");
}

// ---------------------------------------------------------------- 不泄漏

#[test]
fn errors_never_leak_headers_paths_or_hosts() {
    let secrets = [
        "SECRET-TOKEN-VALUE",
        "SECRET-SIG",
        "loginV2",
        "127.0.0.1",
        "user=alice",
    ];

    let transport = UreqTransport::new();
    let mut request = get("http://127.0.0.1:9/mcmd/loginV2?sig=SECRET-SIG&user=alice");
    request.headers.push((
        "Authorization".to_string(),
        "Nutstore SECRET-TOKEN-VALUE".to_string(),
    ));
    let detail = expect_network(transport.execute(&request).expect_err("明文必须被拒"));
    assert_no_leak(&detail, &secrets);

    // 握手失败（未受信任的证书）同样不能把地址带出来。
    let pki = generate_pki();
    let server = spawn_server(&pki, ok_handler("pong"));
    let detail = expect_network(
        UreqTransport::new()
            .execute(&get(&server.url("/mcmd/loginV2?sig=SECRET-SIG")))
            .expect_err("证书不受信任必须失败"),
    );
    assert_no_leak(&detail, &secrets);

    // 地址格式错误：ureq 的 BadUri 会带原始 URI，必须被替换成固定文案。
    let detail = expect_invalid_argument(
        UreqTransport::new()
            .execute(&get("ht!tp://127.0.0.1:9/mcmd/loginV2?sig=SECRET-SIG"))
            .expect_err("非法 URI 必须失败"),
    );
    assert_eq!(detail, "请求地址格式不正确");
    assert_no_leak(&detail, &secrets);
}

#[test]
fn display_of_a_transport_error_has_no_request_details() {
    let pki = generate_pki();
    let server = spawn_server(&pki, ok_handler("pong"));
    let err = UreqTransport::new()
        .execute(&get(&server.url("/mcmd/loginV2?sig=SECRET-SIG")))
        .expect_err("证书不受信任必须失败");
    let rendered = format!("{err}");
    assert_no_leak(&rendered, &["SECRET-SIG", "127.0.0.1", "loginV2"]);
}
