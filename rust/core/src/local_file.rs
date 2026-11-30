//! 本地文件读写：下载落盘与上传读盘。
//!
//! 真实 Adapter 的传输是流式的：上传只把路径交给传输层，下载把响应直接写进
//! 目标文件旁边的临时文件，两边都不把整个文件读进内存。两个 MockProvider 用的是
//! 内存载荷（它们没有真实网络），但落盘语义与真实 Adapter 完全一致。
//!
//! 下载的落盘规则：先写 `<目标名>.<pid>.<序号>.part`，字节数与元数据核对通过后
//! 才 rename 到目标路径。中途失败只删临时文件，**已有的目标文件保持原样**。
//!
//! 这一层不认识任何网盘错误码：失败时把状态码与错误体原样交回调用方，
//! 由各 Adapter 自己映射成统一错误。

use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};

use crate::error::NetdiskError;
use crate::http::{HttpRequest, HttpTransport, RequestBody, StreamResponse};
use crate::model::{TransferOpts, TransferReport};

/// 流式下载的结果。
///
/// failure 为 Some 时本次没有写入任何数据，目标文件保持原样（原本不存在就仍然不存在），
/// bytes 为 0。
#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct DownloadStream {
    pub bytes: u64,
    pub failure: Option<StreamFailure>,
}

/// 服务端返回的非成功响应。
#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct StreamFailure {
    pub status: u16,
    pub body: String,
}

/// 把远端数据写到本地文件，返回实际写入的字节数与续传起点。
///
/// 用于 Mock 这类「数据已经在内存里」的实现。真实 Adapter 走 stream_download。
pub(crate) fn write_download(
    data: &[u8],
    to: &Path,
    options: &TransferOpts,
) -> Result<TransferReport, NetdiskError> {
    let total = data.len() as u64;
    let resumed_from = options.resume_from.min(total);
    let tail = &data[resumed_from as usize..];
    let mut file = open_append_or_create(to, resumed_from)?;
    file.write_all(tail)
        .map_err(|err| NetdiskError::internal(format!("写本地文件失败：{err}")))?;
    Ok(TransferReport {
        bytes: tail.len() as u64,
        resumed_from,
    })
}

/// 流式下载：把响应体写进临时文件，核对长度后原子替换目标文件。
///
/// expected_bytes 来自 stat/列表元数据：
/// - 有值时它同时是传输层的读取上限和成功判据（实际字节数必须完全相等）；
/// - 为 None 时不设上限，只按传输层返回的字节数落盘。
///
/// 任何失败都不会破坏已存在的目标文件：临时文件被删除，原文件原封不动。
pub(crate) fn stream_download(
    transport: &dyn HttpTransport,
    request: &HttpRequest,
    to: &Path,
    expected_bytes: Option<u64>,
) -> Result<DownloadStream, NetdiskError> {
    let mut part = PartFile::create(to)?;
    let outcome = transfer(transport, request, &mut part, expected_bytes)?;
    if !outcome.is_success() {
        part.remove();
        return Ok(failed(outcome));
    }
    verify_length(&mut part, &outcome, expected_bytes)?;
    part.commit()?;
    Ok(DownloadStream {
        bytes: outcome.bytes,
        failure: None,
    })
}

/// 真正发起下载：传输层失败时在这里清掉临时文件再上抛。
fn transfer(
    transport: &dyn HttpTransport,
    request: &HttpRequest,
    part: &mut PartFile,
    expected_bytes: Option<u64>,
) -> Result<StreamResponse, NetdiskError> {
    let result = transport.download_to(request, part.writer(), expected_bytes.unwrap_or(u64::MAX));
    result.map_err(|err| part.abandon(err))
}

/// 非成功响应：把状态码与错误体原样交给 Adapter 映射业务错误。
fn failed(outcome: StreamResponse) -> DownloadStream {
    DownloadStream {
        bytes: 0,
        failure: Some(StreamFailure {
            status: outcome.status,
            body: outcome.error_text(),
        }),
    }
}

/// 成功响应还要核对长度：元数据给了多大就必须收到多少。
fn verify_length(
    part: &mut PartFile,
    outcome: &StreamResponse,
    expected_bytes: Option<u64>,
) -> Result<(), NetdiskError> {
    let Some(expected) = expected_bytes else {
        return Ok(());
    };
    if outcome.bytes == expected {
        return Ok(());
    }
    let detail = format!(
        "下载长度与元数据不一致：期望 {expected} 字节，实际 {} 字节",
        outcome.bytes
    );
    Err(part.abandon(NetdiskError::Network { detail }))
}

/// 下载过程中的临时文件。
///
/// 只负责「建 → 写 → 要么删要么改名」，不关心 HTTP 语义。
struct PartFile {
    path: PathBuf,
    target: PathBuf,
    file: Option<std::fs::File>,
}

impl PartFile {
    /// 在目标文件所在目录建一个唯一的临时文件。
    fn create(to: &Path) -> Result<Self, NetdiskError> {
        let path = part_path(to);
        let file = std::fs::File::create(&path)
            .map_err(|err| NetdiskError::invalid_argument(format!("无法写入本地文件：{err}")))?;
        Ok(Self {
            path,
            target: PathBuf::from(to),
            file: Some(file),
        })
    }

    fn writer(&mut self) -> &mut dyn Write {
        self.file.as_mut().expect("临时文件已被消费")
    }

    /// 丢弃临时文件并返回传入的错误，避免每个失败分支各写一遍清理。
    fn abandon(&mut self, error: NetdiskError) -> NetdiskError {
        self.remove();
        error
    }

    fn remove(&mut self) {
        self.file = None;
        let _ = std::fs::remove_file(&self.path);
    }

    /// 落盘完成后替换目标文件：先 flush 再 sync，最后 rename。
    fn commit(&mut self) -> Result<(), NetdiskError> {
        let failed =
            |err: std::io::Error| NetdiskError::internal(format!("写入本地文件失败：{err}"));
        if let Some(mut file) = self.file.take() {
            file.flush().map_err(failed)?;
            file.sync_all().map_err(failed)?;
        }
        std::fs::rename(&self.path, &self.target)
            .map_err(|err| NetdiskError::internal(format!("替换目标文件失败：{err}")))?;
        Ok(())
    }
}

/// 临时文件名：同目录、隐藏前缀、带进程号与自增序号，避免并发下载互相覆盖。
fn part_path(to: &Path) -> PathBuf {
    static NEXT: AtomicU64 = AtomicU64::new(0);
    let name = to
        .file_name()
        .map(|value| value.to_string_lossy().into_owned())
        .unwrap_or_else(|| "download".to_string());
    let unique = NEXT.fetch_add(1, Ordering::Relaxed);
    let part_name = format!(".{name}.{}.{unique}.part", std::process::id());
    to.with_file_name(part_name)
}

/// 上传请求体：只给传输层一个路径，由它自己按流读取。
pub(crate) fn file_body(from: &Path) -> RequestBody {
    RequestBody::File(PathBuf::from(from))
}

/// 上传前校验本地文件：存在、是普通文件、不超过 Provider 上限，返回字节数。
///
/// 只看元数据，不读内容——流式上传不会把文件读进内存。
pub(crate) fn payload_size(from: &Path, max_bytes: u64) -> Result<u64, NetdiskError> {
    let meta = std::fs::metadata(from)
        .map_err(|err| NetdiskError::invalid_argument(format!("无法读取本地文件：{err}")))?;
    if !meta.is_file() {
        return Err(NetdiskError::invalid_argument(format!(
            "不是普通文件：{}",
            from.display()
        )));
    }
    let size = meta.len();
    if size > max_bytes {
        return Err(NetdiskError::InvalidArgument {
            detail: format!("单文件上限为 {max_bytes} 字节，当前为 {size}"),
        });
    }
    Ok(size)
}

/// 续传时追加、首次下载时新建（Mock 的内存载荷落盘用）。
fn open_append_or_create(to: &Path, resumed_from: u64) -> Result<std::fs::File, NetdiskError> {
    let failed =
        |err: std::io::Error| NetdiskError::invalid_argument(format!("无法写入本地文件：{err}"));
    if resumed_from > 0 {
        return std::fs::OpenOptions::new()
            .append(true)
            .open(to)
            .map_err(failed);
    }
    std::fs::File::create(to).map_err(failed)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::http::{HttpMethod, HttpResponse, RecordingTransport};

    fn request() -> HttpRequest {
        HttpRequest {
            method: HttpMethod::Get,
            url: "https://example.test/file".to_string(),
            headers: Vec::new(),
            body: None,
        }
    }

    /// 每个用例独占一个目录：cargo test 默认多线程并发，共用 temp_dir
    /// 统计 .part 数量会读到别的用例正在写的临时文件（CI 上已经真的踩到过）。
    fn target(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!("ndh-case-{}-{name}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).expect("应能建临时目录");
        dir.join(name)
    }

    /// 用例目录，用来断言没有残留的 .part。
    fn case_dir(path: &Path) -> PathBuf {
        path.parent().expect("目标文件必须有父目录").to_path_buf()
    }

    /// 临时文件（含残留的 .part）数量，用来断言失败后没有留下垃圾。
    fn part_count(dir: &Path) -> usize {
        std::fs::read_dir(dir)
            .map(|entries| {
                entries
                    .filter_map(Result::ok)
                    .filter(|entry| entry.file_name().to_string_lossy().ends_with(".part"))
                    .count()
            })
            .unwrap_or(0)
    }

    #[test]
    fn stream_download_writes_the_body_and_reports_bytes() {
        let transport = RecordingTransport::single("hello");
        let out = target("netdiskhub-local-stream-ok.bin");
        let outcome = stream_download(&transport, &request(), &out, Some(5)).expect("应成功");
        assert!(outcome.failure.is_none());
        assert_eq!(outcome.bytes, 5);
        assert_eq!(std::fs::read(&out).unwrap(), b"hello");
        assert_eq!(part_count(&case_dir(&out)), 0, "成功后不得留下临时文件");
        let _ = std::fs::remove_file(&out);
    }

    #[test]
    fn stream_download_reports_failure_and_removes_the_partial_file() {
        let transport = RecordingTransport::new(vec![HttpResponse::with_status(404, "not found")]);
        let out = target("netdiskhub-local-stream-fail.bin");
        let outcome =
            stream_download(&transport, &request(), &out, None).expect("错误响应也是正常返回");
        let failure = outcome.failure.expect("必须带回失败信息");
        assert_eq!(failure.status, 404);
        assert!(failure.body.contains("not found"));
        assert_eq!(outcome.bytes, 0);
        assert!(!out.exists(), "首次下载失败后不得留下半截文件");
    }

    #[test]
    fn stream_download_keeps_the_existing_target_when_the_body_is_short() {
        let out = target("netdiskhub-local-stream-short.bin");
        std::fs::write(&out, b"original").unwrap();
        let transport = RecordingTransport::single("abc");
        let error = stream_download(&transport, &request(), &out, Some(10))
            .expect_err("长度与元数据不一致必须失败");
        match error {
            NetdiskError::Network { detail } => {
                assert!(detail.contains("期望 10 字节"), "实际 {detail}");
            }
            other => panic!("应为 Network，实际 {other:?}"),
        }
        assert_eq!(
            std::fs::read(&out).unwrap(),
            b"original",
            "失败不得破坏已有目标文件"
        );
        let _ = std::fs::remove_file(&out);
    }

    #[test]
    fn stream_download_rejects_more_bytes_than_the_metadata_promised() {
        let out = target("netdiskhub-local-stream-long.bin");
        let transport = RecordingTransport::single("0123456789");
        let error =
            stream_download(&transport, &request(), &out, Some(4)).expect_err("超额响应必须失败");
        assert!(
            matches!(error, NetdiskError::Network { .. }),
            "实际 {error:?}"
        );
        assert!(!out.exists(), "失败后不得写出目标文件");
    }

    #[test]
    fn stream_download_without_metadata_accepts_the_body_as_is() {
        let out = target("netdiskhub-local-stream-unknown.bin");
        let transport = RecordingTransport::single("whatever");
        let outcome = stream_download(&transport, &request(), &out, None).expect("应成功");
        assert_eq!(outcome.bytes, 8);
        assert_eq!(std::fs::read(&out).unwrap(), b"whatever");
        let _ = std::fs::remove_file(&out);
    }

    #[test]
    fn stream_download_reports_transport_errors_without_touching_the_target() {
        let out = target("netdiskhub-local-stream-io.bin");
        std::fs::write(&out, b"keep-me").unwrap();
        let transport = crate::http::FailingTransport::new("连接被重置");
        let error = stream_download(&transport, &request(), &out, Some(7))
            .expect_err("传输层错误必须向上抛");
        match error {
            NetdiskError::Network { detail } => assert_eq!(detail, "连接被重置"),
            other => panic!("应为 Network，实际 {other:?}"),
        }
        assert_eq!(std::fs::read(&out).unwrap(), b"keep-me");
        let _ = std::fs::remove_file(&out);
    }

    #[test]
    fn part_paths_are_unique_and_live_next_to_the_target() {
        let out = Path::new("/tmp/netdiskhub-part-name.bin");
        let first = part_path(out);
        let second = part_path(out);
        assert_ne!(first, second, "并发下载不得共用同一个临时文件");
        assert_eq!(first.parent(), out.parent());
        let name = first.file_name().unwrap().to_string_lossy().into_owned();
        assert!(
            name.starts_with(".netdiskhub-part-name.bin."),
            "实际 {name}"
        );
        assert!(name.ends_with(".part"), "实际 {name}");
    }

    #[test]
    fn write_download_reports_resume_and_keeps_the_prefix() {
        let out = target("netdiskhub-local-write-resume.bin");
        std::fs::write(&out, b"hello ").unwrap();
        let options = TransferOpts {
            overwrite: false,
            resume_from: 6,
        };
        let report = write_download(b"hello world", &out, &options).expect("应成功");
        assert_eq!(report.resumed_from, 6);
        assert_eq!(report.bytes, 5);
        assert_eq!(std::fs::read(&out).unwrap(), b"hello world");
        let _ = std::fs::remove_file(&out);
    }

    #[test]
    fn payload_size_reports_the_file_length() {
        let out = target("netdiskhub-local-payload.bin");
        std::fs::write(&out, b"12345678").unwrap();
        assert_eq!(payload_size(&out, 8).expect("应通过"), 8);
        let error = payload_size(&out, 7).expect_err("超限必须失败");
        assert!(matches!(error, NetdiskError::InvalidArgument { .. }));
        let _ = std::fs::remove_file(&out);
    }

    #[test]
    fn payload_size_rejects_missing_paths_and_directories() {
        let missing = target("netdiskhub-local-payload-missing.bin");
        assert!(matches!(
            payload_size(&missing, 8),
            Err(NetdiskError::InvalidArgument { .. })
        ));
        let dir = std::env::temp_dir().join("netdiskhub-local-payload-dir");
        std::fs::create_dir_all(&dir).unwrap();
        let error = payload_size(&dir, 8).expect_err("目录不是可上传的文件");
        match error {
            NetdiskError::InvalidArgument { detail } => assert!(detail.contains("不是普通文件")),
            other => panic!("实际 {other:?}"),
        }
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn file_body_keeps_only_the_path() {
        let body = file_body(Path::new("/tmp/x.bin"));
        assert!(body.is_streamed());
        assert_eq!(body.file_path(), Some(Path::new("/tmp/x.bin")));
        assert_eq!(body.bytes(), None);
    }
}
