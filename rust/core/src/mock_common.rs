//! 两个 MockProvider 共用的内存虚拟文件系统。
//!
//! 只做「文件系统模拟」：不涉及网络、不涉及认证。认证放在各自的 Provider 里，
//! 这样两个 Mock 的登录行为可以不同，而文件操作语义保持一致。
//!
//! 复杂度约束：CI 硬门禁要求 CRAP ≤ 6（docs/SCOPE.md），而 CRAP 的下界就是
//! 函数自身的圈复杂度，所以校验、续传计算、目录搬迁各自拆成独立函数。

use std::collections::{BTreeMap, BTreeSet};

use crate::error::NetdiskError;
use crate::model::{
    ListOptions, Page, Quota, RemoteFile, RemotePath, TransferOpts, TransferReport,
};

/// 一个文件条目的元数据。
#[derive(Debug, Clone)]
struct Entry {
    data: Vec<u8>,
    modified_ms: u64,
    id: String,
}

/// 内存虚拟文件系统。
pub(crate) struct MockFs {
    dirs: BTreeSet<String>,
    files: BTreeMap<String, Entry>,
    total_bytes: u64,
    next_id: u64,
    id_prefix: &'static str,
    default_page_size: u32,
}

impl MockFs {
    pub(crate) fn new(total_bytes: u64, id_prefix: &'static str, default_page_size: u32) -> Self {
        let mut dirs = BTreeSet::new();
        dirs.insert(RemotePath::ROOT.to_string());
        Self {
            dirs,
            files: BTreeMap::new(),
            total_bytes,
            next_id: 1,
            id_prefix,
            default_page_size,
        }
    }

    fn next_entry_id(&mut self) -> String {
        let n = self.next_id;
        self.next_id += 1;
        format!("{}-{}", self.id_prefix, n)
    }

    fn next_modified_ms(&self) -> u64 {
        // 用递增序号伪造时间戳：可预测、可断言，不依赖系统时钟。
        1_700_000_000_000 + self.next_id * 1_000
    }

    /// 目录是否存在。
    pub(crate) fn is_dir(&self, path: &RemotePath) -> bool {
        self.dirs.contains(&path.value)
    }

    /// 普通文件是否存在。
    pub(crate) fn is_file(&self, path: &RemotePath) -> bool {
        self.files.contains_key(&path.value)
    }

    fn exists(&self, path: &RemotePath) -> bool {
        self.is_dir(path) || self.is_file(path)
    }

    /// 新建目录。父目录必须存在且为目录。
    pub(crate) fn mkdir(&mut self, path: &RemotePath) -> Result<(), NetdiskError> {
        if self.exists(path) {
            return Err(NetdiskError::AlreadyExists {
                path: path.value.clone(),
            });
        }
        self.require_existing_dir(&path.parent(), "父目录")?;
        self.dirs.insert(path.value.clone());
        Ok(())
    }

    /// 要求给定路径是一个已存在的目录。
    ///
    /// `label` 是调用方给出的前缀：重命名时目标目录用「目标父目录」，
    /// 其它写入操作用「父目录」。这些文案会原样出现在 Kotlin 侧的
    /// `NetdiskException.InvalidArgument.detail` 里，是接口的一部分。
    fn require_existing_dir(&self, path: &RemotePath, label: &str) -> Result<(), NetdiskError> {
        if self.is_dir(path) {
            return Ok(());
        }
        Err(NetdiskError::invalid_argument(format!(
            "{label}不存在：{}",
            path.value
        )))
    }

    /// 列目录（支持游标分页）。
    pub(crate) fn list(
        &self,
        path: &RemotePath,
        options: &ListOptions,
    ) -> Result<Page, NetdiskError> {
        if !self.is_dir(path) {
            return Err(NetdiskError::NotFound {
                path: path.value.clone(),
            });
        }
        let page_size = if options.page_size == 0 {
            self.default_page_size
        } else {
            options.page_size
        };
        let mut entries = self.children(path);
        if let Some(cursor) = &options.cursor {
            entries.retain(|entry| &entry.name > cursor);
        }
        let has_more = entries.len() > page_size as usize;
        let mut page_entries: Vec<RemoteFile> =
            entries.into_iter().take(page_size as usize).collect();
        let next_cursor = if has_more {
            page_entries.last().map(|entry| entry.name.clone())
        } else {
            None
        };
        page_entries.shrink_to_fit();
        Ok(Page {
            entries: page_entries,
            next_cursor,
            has_more,
        })
    }

    fn children(&self, dir: &RemotePath) -> Vec<RemoteFile> {
        let mut out = self.child_dirs(dir);
        out.extend(self.child_files(dir));
        out.sort_by(|a, b| a.name.cmp(&b.name));
        out
    }

    /// 直属子目录。
    fn child_dirs(&self, dir: &RemotePath) -> Vec<RemoteFile> {
        self.dirs
            .iter()
            .filter_map(|path| self.child_name(dir, path).map(|name| (name, path)))
            .map(|(name, path)| RemoteFile {
                name,
                path: RemotePath {
                    value: path.clone(),
                },
                is_dir: true,
                size: 0,
                modified_ms: None,
                id: None,
            })
            .collect()
    }

    /// 直属文件。
    fn child_files(&self, dir: &RemotePath) -> Vec<RemoteFile> {
        self.files
            .iter()
            .filter_map(|(path, entry)| self.child_name(dir, path).map(|name| (name, path, entry)))
            .map(|(name, path, entry)| RemoteFile {
                name,
                path: RemotePath {
                    value: path.clone(),
                },
                is_dir: false,
                size: entry.data.len() as u64,
                modified_ms: Some(entry.modified_ms),
                id: Some(entry.id.clone()),
            })
            .collect()
    }

    /// 若 child 是 dir 的直属子项，返回其名字。
    fn child_name(&self, dir: &RemotePath, child: &str) -> Option<String> {
        if child == dir.value {
            return None;
        }
        let prefix = dir_prefix(dir);
        let name = child.strip_prefix(&prefix)?;
        if name.is_empty() || name.contains('/') {
            return None;
        }
        Some(name.to_string())
    }

    /// 写入文件（供种子数据与上传共用）。
    pub(crate) fn put_file(
        &mut self,
        path: &RemotePath,
        data: Vec<u8>,
        options: &TransferOpts,
    ) -> Result<TransferReport, NetdiskError> {
        self.require_writable_target(path)?;
        let resumed_from = self.resolve_resume(path, options)?;
        let written = data.len() as u64 - resumed_from;
        let merged = self.merge_existing(path, &data, resumed_from);
        let id = self.entry_id_for_write(path);
        let modified_ms = self.next_modified_ms();
        self.files.insert(
            path.value.clone(),
            Entry {
                data: merged,
                modified_ms,
                id,
            },
        );
        Ok(TransferReport {
            bytes: written,
            resumed_from,
        })
    }

    /// 写入前的目标校验：非根、父目录存在、不是目录。
    fn require_writable_target(&self, path: &RemotePath) -> Result<(), NetdiskError> {
        if path.is_root() {
            return Err(NetdiskError::invalid_argument("不能写入根目录"));
        }
        self.require_existing_dir(&path.parent(), "父目录")?;
        if self.is_dir(path) {
            return Err(NetdiskError::AlreadyExists {
                path: path.value.clone(),
            });
        }
        Ok(())
    }

    /// 计算实际生效的续传起点。
    fn resolve_resume(
        &self,
        path: &RemotePath,
        options: &TransferOpts,
    ) -> Result<u64, NetdiskError> {
        let Some(existing) = self.files.get(&path.value) else {
            if options.resume_from != 0 {
                return Err(NetdiskError::invalid_argument("目标不存在，无法续传"));
            }
            return Ok(0);
        };
        if !options.overwrite {
            return Err(NetdiskError::AlreadyExists {
                path: path.value.clone(),
            });
        }
        if options.resume_from > existing.data.len() as u64 {
            return Err(NetdiskError::invalid_argument("续传起点超过已有文件长度"));
        }
        Ok(options.resume_from)
    }

    /// 续传时保留已有前缀，再追加新数据。
    fn merge_existing(&self, path: &RemotePath, data: &[u8], resumed_from: u64) -> Vec<u8> {
        let mut merged = match self.files.get(&path.value) {
            Some(existing) if resumed_from > 0 => existing.data[..resumed_from as usize].to_vec(),
            _ => Vec::new(),
        };
        merged.extend_from_slice(&data[resumed_from as usize..]);
        merged
    }

    /// 覆盖写保留原 id，新写分配新 id。
    fn entry_id_for_write(&mut self, path: &RemotePath) -> String {
        match self.files.get(&path.value) {
            Some(existing) => existing.id.clone(),
            None => self.next_entry_id(),
        }
    }

    /// 读取完整文件内容。续传切片由调用方负责，这样元数据（总长度）只有一处真相。
    pub(crate) fn read_all(&self, path: &RemotePath) -> Result<Vec<u8>, NetdiskError> {
        if let Some(entry) = self.files.get(&path.value) {
            return Ok(entry.data.clone());
        }
        if self.is_dir(path) {
            return Err(NetdiskError::invalid_argument(format!(
                "目标是目录，不能下载：{}",
                path.value
            )));
        }
        Err(NetdiskError::NotFound {
            path: path.value.clone(),
        })
    }

    /// 删除。目录必须为空。
    pub(crate) fn remove(&mut self, path: &RemotePath) -> Result<(), NetdiskError> {
        if self.files.remove(&path.value).is_some() {
            return Ok(());
        }
        self.require_absent_dir(path)?;
        self.dirs.remove(&path.value);
        Ok(())
    }

    /// 删除目录前的校验：必须是已存在、非根、且空的目录。
    fn require_absent_dir(&self, path: &RemotePath) -> Result<(), NetdiskError> {
        if !self.is_dir(path) {
            return Err(NetdiskError::NotFound {
                path: path.value.clone(),
            });
        }
        if path.is_root() {
            return Err(NetdiskError::invalid_argument("不能删除根目录"));
        }
        if self.has_children(&path.value) {
            return Err(NetdiskError::invalid_argument(format!(
                "目录非空，不能删除：{}",
                path.value
            )));
        }
        Ok(())
    }

    fn has_children(&self, dir: &str) -> bool {
        let prefix = format!("{dir}/");
        self.dirs.iter().any(|path| path.starts_with(&prefix))
            || self.files.keys().any(|path| path.starts_with(&prefix))
    }

    /// 重命名 / 移动。
    pub(crate) fn rename(
        &mut self,
        from: &RemotePath,
        to: &RemotePath,
    ) -> Result<(), NetdiskError> {
        self.require_movable_source(from)?;
        self.require_free_destination(to)?;
        self.require_existing_dir(&to.parent(), "目标父目录")?;
        if self.move_file(from, to) {
            return Ok(());
        }
        self.move_dir_tree(from, to);
        Ok(())
    }

    fn require_movable_source(&self, from: &RemotePath) -> Result<(), NetdiskError> {
        if self.exists(from) {
            return Ok(());
        }
        Err(NetdiskError::NotFound {
            path: from.value.clone(),
        })
    }

    fn require_free_destination(&self, to: &RemotePath) -> Result<(), NetdiskError> {
        if !to.is_root() && !self.exists(to) {
            return Ok(());
        }
        Err(NetdiskError::AlreadyExists {
            path: to.value.clone(),
        })
    }

    /// 移动普通文件；源不是文件时返回 false。
    fn move_file(&mut self, from: &RemotePath, to: &RemotePath) -> bool {
        let Some(mut entry) = self.files.remove(&from.value) else {
            return false;
        };
        entry.modified_ms = self.next_modified_ms();
        self.files.insert(to.value.clone(), entry);
        true
    }

    /// 搬移整个目录子树（调用前已确认源是目录）。
    fn move_dir_tree(&mut self, from: &RemotePath, to: &RemotePath) {
        self.move_dirs(from, to);
        self.move_files_under(from, to);
    }

    fn move_dirs(&mut self, from: &RemotePath, to: &RemotePath) {
        let old_prefix = format!("{}/", from.value);
        let new_prefix = format!("{}/", to.value);
        let moved: Vec<String> = self
            .dirs
            .iter()
            .filter(|dir| dir.starts_with(&old_prefix) || **dir == from.value)
            .cloned()
            .collect();
        for dir in moved {
            self.dirs.remove(&dir);
            let new_dir = rewrite_prefix(&dir, &from.value, &old_prefix, &to.value, &new_prefix);
            self.dirs.insert(new_dir);
        }
    }

    fn move_files_under(&mut self, from: &RemotePath, to: &RemotePath) {
        let old_prefix = format!("{}/", from.value);
        let new_prefix = format!("{}/", to.value);
        let moved: Vec<String> = self
            .files
            .keys()
            .filter(|file| file.starts_with(&old_prefix))
            .cloned()
            .collect();
        for file in moved {
            let Some(entry) = self.files.remove(&file) else {
                continue;
            };
            let new_file = format!("{}{}", new_prefix, &file[old_prefix.len()..]);
            self.files.insert(new_file, entry);
        }
    }

    /// 配额。
    pub(crate) fn quota(&self) -> Quota {
        let used: u64 = self
            .files
            .values()
            .map(|entry| entry.data.len() as u64)
            .sum();
        Quota {
            used_bytes: used,
            total_bytes: Some(self.total_bytes),
            file_count: Some(self.files.len() as u64),
        }
    }
}

/// 把远端数据写到本地文件，返回实际写入的字节数与续传起点。
///
/// 续传时用追加模式打开，否则新建文件；`resume_from` 超过文件长度时取文件长度，
/// 保证切片的起点不会越界。两个 Mock 的下载语义完全一致，所以放在这里共用。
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

/// 目录前缀：根目录是 "/"，其余是 "<path>/"。
fn dir_prefix(dir: &RemotePath) -> String {
    if dir.is_root() {
        "/".to_string()
    } else {
        format!("{}/", dir.value)
    }
}

/// 把 path 从源前缀改写成目标前缀；源自身整体替换成目标路径。
fn rewrite_prefix(path: &str, from: &str, old_prefix: &str, to: &str, new_prefix: &str) -> String {
    if path == from {
        return to.to_string();
    }
    format!("{}{}", new_prefix, &path[old_prefix.len()..])
}
