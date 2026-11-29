//! 本地文件读写：下载落盘与上传读盘。
//!
//! 两个 MockProvider 与真实 Adapter 共用同一套语义：续传时追加、首次新建，
//! 失败一律给明确的 InvalidArgument。抽成独立模块是为了让真实 Adapter
//! 不必依赖 mock 模块。

use crate::error::NetdiskError;
use crate::model::{TransferOpts, TransferReport};

/// 把远端数据写到本地文件，返回实际写入的字节数与续传起点。
///
/// 续传时用追加模式打开，否则新建文件；`resume_from` 超过文件长度时取文件长度，
/// 保证切片的起点不会越界。所有 Provider 的下载语义一致，所以放在这里共用。
pub(crate) fn write_download(
    data: &[u8],
    to: &std::path::Path,
    options: &TransferOpts,
) -> Result<TransferReport, NetdiskError> {
    let total = data.len() as u64;
    let resumed_from = options.resume_from.min(total);
    let tail = &data[resumed_from as usize..];
    let mut file = open_download_target(to, resumed_from)?;
    std::io::Write::write_all(&mut file, tail)
        .map_err(|err| NetdiskError::internal(format!("写本地文件失败：{err}")))?;
    Ok(TransferReport {
        bytes: tail.len() as u64,
        resumed_from,
    })
}

/// 读出本地文件内容（上传用）。
pub(crate) fn read_payload(from: &std::path::Path) -> Result<Vec<u8>, NetdiskError> {
    std::fs::read(from)
        .map_err(|err| NetdiskError::invalid_argument(format!("无法读取本地文件：{err}")))
}

/// 续传时追加、首次下载时新建。
fn open_download_target(
    to: &std::path::Path,
    resumed_from: u64,
) -> Result<std::fs::File, NetdiskError> {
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
