//! 本地文件读写：下载落盘与上传读盘。
//!
//! 真实 Adapter 的传输是流式的：上传只把路径交给传输层，下载把响应直接写进
//! 目标文件，两边都不把整个文件读进内存。两个 MockProvider 用的是内存载荷
//! （它们没有真实网络），但落盘语义与真实 Adapter 完全一致。
//!
//! 这一层不认识任何网盘错误码：失败时把状态码与错误体原样交回调用方，
//! 由各 Adapter 自己映射成统一错误。

use std::io::Write;
use std::path::{Path, PathBuf};

use crate::error::NetdiskError;
use crate::http::{HttpRequest, HttpTransport, RequestBody};
use crate::model::{TransferOpts, TransferReport};

/// 流式下载的结果。
///
/// failure 为 Some 时，本次写入的内容已经被丢弃（首次下载）或保留调用方的
/// 已有前缀（续传），bytes 为 0。
#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct DownloadStream {
    pub resumed_from: u64,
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
    let mut file = open_download_target(to, resumed_from)?;
    file.write_all(tail)
        .map_err(|err| NetdiskError::internal(format!("写本地文件失败：{err}")))?;
    Ok(TransferReport {
        bytes: tail.len() as u64,
        resumed_from,
    })
}

/// 流式下载：把响应体直接写进目标文件。
///
/// 续传起点由本地已有长度夹紧，避免超出文件末尾。失败时删掉本次新建的
/// 不完整文件（首次下载），续传场景保留调用方自己写进去的前缀。
pub(crate) fn stream_download(
    transport: &dyn HttpTransport,
    request: &HttpRequest,
    to: &Path,
    requested_resume: u64,
) -> Result<DownloadStream, NetdiskError> {
    let resumed_from = resume_point(to, requested_resume);
    let mut file = open_download_target(to, resumed_from)?;
    let outcome = match transport.download_to(request, &mut file) {
        Ok(outcome) => outcome,
        Err(err) => {
            discard_partial(to, resumed_from);
            return Err(err);
        }
    };
    drop(file);
    if !outcome.is_success() {
        discard_partial(to, resumed_from);
        return Ok(DownloadStream {
            resumed_from,
            bytes: 0,
            failure: Some(StreamFailure {
                status: outcome.status,
                body: outcome.error_text(),
            }),
        });
    }
    Ok(DownloadStream {
        resumed_from,
        bytes: outcome.bytes,
        failure: None,
    })
}

/// 续传起点：调用方给的值不能超过本地已有长度。
fn resume_point(to: &Path, requested: u64) -> u64 {
    if requested == 0 {
        return 0;
    }
    let existing = std::fs::metadata(to).map(|meta| meta.len()).unwrap_or(0);
    requested.min(existing)
}

/// 失败时清理：只删本次新建的文件（续传时保留调用方的已有前缀）。
fn discard_partial(to: &Path, resumed_from: u64) {
    if resumed_from == 0 {
        let _ = std::fs::remove_file(to);
    }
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

/// 续传时追加、首次下载时新建。
fn open_download_target(to: &Path, resumed_from: u64) -> Result<std::fs::File, NetdiskError> {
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

    fn target(name: &str) -> PathBuf {
        std::env::temp_dir().join(name)
    }

    #[test]
    fn stream_download_writes_the_body_and_reports_bytes() {
        let transport = RecordingTransport::single("hello");
        let out = target("netdiskhub-local-stream-ok.bin");
        let _ = std::fs::remove_file(&out);
        let outcome = stream_download(&transport, &request(), &out, 0).expect("应成功");
        assert!(outcome.failure.is_none());
        assert_eq!(outcome.bytes, 5);
        assert_eq!(outcome.resumed_from, 0);
        assert_eq!(std::fs::read(&out).unwrap(), b"hello");
        let _ = std::fs::remove_file(&out);
    }

    #[test]
    fn stream_download_reports_failure_and_removes_the_partial_file() {
        let transport = RecordingTransport::new(vec![HttpResponse::with_status(404, "not found")]);
        let out = target("netdiskhub-local-stream-fail.bin");
        let _ = std::fs::remove_file(&out);
        let outcome =
            stream_download(&transport, &request(), &out, 0).expect("错误响应也是正常返回");
        let failure = outcome.failure.expect("必须带回失败信息");
        assert_eq!(failure.status, 404);
        assert!(failure.body.contains("not found"));
        assert_eq!(outcome.bytes, 0);
        assert!(!out.exists(), "首次下载失败后不得留下半截文件");
    }

    #[test]
    fn stream_download_resumes_and_keeps_the_existing_prefix() {
        let transport = RecordingTransport::single("world");
        let out = target("netdiskhub-local-stream-resume.bin");
        std::fs::write(&out, b"hello ").unwrap();
        let outcome = stream_download(&transport, &request(), &out, 6).expect("应成功");
        assert_eq!(outcome.resumed_from, 6);
        assert_eq!(std::fs::read(&out).unwrap(), b"hello world");
        let _ = std::fs::remove_file(&out);
    }

    #[test]
    fn resume_point_never_exceeds_the_local_file_length() {
        let out = target("netdiskhub-local-resume-point.bin");
        std::fs::write(&out, b"abc").unwrap();
        assert_eq!(resume_point(&out, 0), 0);
        assert_eq!(resume_point(&out, 2), 2);
        assert_eq!(resume_point(&out, 99), 3, "超出文件长度时夹紧到实际长度");
        let missing = target("netdiskhub-local-resume-missing.bin");
        let _ = std::fs::remove_file(&missing);
        assert_eq!(resume_point(&missing, 5), 0, "文件不存在时从头开始");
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
        let _ = std::fs::remove_file(&missing);
        assert!(matches!(
            payload_size(&missing, 8),
            Err(NetdiskError::InvalidArgument { .. })
        ));
        let dir = target("netdiskhub-local-payload-dir");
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
