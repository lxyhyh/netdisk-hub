//! 统一错误类型。
//!
//! 设计约束：
//! - 只表达「通用语义」，不含任何网盘专有名（不出现 baidu / nutstore / sign / zid 之类）；
//! - Kotlin 侧只需要按类别决定 UI（提示重试、要求人机验证、判登录失效……）；
//! - 不携带原始响应体、token、cookie 等敏感内容，只保留可读说明与定位用字段。

use std::fmt;

/// 统一错误分类。
///
/// 变体覆盖本项目四类真实场景：认证、风控挑战、限流、网络与参数/状态错误。
/// 后续真实 Adapter 只能映射到这些类别，不得自行扩展「网盘专有错误」。
/// 命名约定：文本字段一律叫 `detail`，**不要叫 `message`**。
///
/// UniFFI 0.32.2 的 Kotlin 生成器会把变体字段直接生成为同名属性，
/// 而 `kotlin.Throwable` 已经有 `val message: String?`；两者同名会让生成的
/// `sealed class ... : Exception()` 报 `Conflicting declarations: val message: String`，
/// Android 编译直接失败（实测于 CI，`netdiskhub_core.kt:2569`）。
/// 已在本地生成绑定并核对：改名为 `detail` 后无冲突。
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Error)]
pub enum NetdiskError {
    /// 认证失败：账号不存在、密码错误、验证码错误、二维码失效等。
    AuthFailed { detail: String },
    /// 需要人机验证：调用方必须先完成挑战，再带着新的凭据重试。
    HumanVerificationRequired { detail: String },
    /// 被限流或触发频控，调用方应按 retry_after_ms 退避。
    RateLimited { retry_after_ms: u64 },
    /// 网络层错误：超时、连接中断、DNS、TLS 等。
    Network { detail: String },
    /// 参数不合法：路径非法、选项越界、本地文件不可读等。
    InvalidArgument { detail: String },
    /// 该 Provider 不支持此操作。
    Unsupported { detail: String },
    /// 目标不存在。
    NotFound { path: String },
    /// 目标已存在（例如同名文件、目标目录已被占用）。
    AlreadyExists { path: String },
    /// 会话句柄无效或已失效。
    InvalidSession { detail: String },
    /// 其余未归类的内部错误。
    Internal { detail: String },
}

impl NetdiskError {
    /// 便于内部构造短错误。
    pub(crate) fn invalid_argument(detail: impl Into<String>) -> Self {
        Self::InvalidArgument {
            detail: detail.into(),
        }
    }

    pub(crate) fn internal(detail: impl Into<String>) -> Self {
        Self::Internal {
            detail: detail.into(),
        }
    }

    pub(crate) fn unsupported(detail: impl Into<String>) -> Self {
        Self::Unsupported {
            detail: detail.into(),
        }
    }

    pub(crate) fn auth_failed(detail: impl Into<String>) -> Self {
        Self::AuthFailed {
            detail: detail.into(),
        }
    }
}

impl fmt::Display for NetdiskError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(&self.describe())
    }
}

impl NetdiskError {
    /// Display 用的完整文案。
    ///
    /// 十个变体若挤在一个 match 里，圈复杂度就是 11；而 CRAP 的下界恰好等于
    /// 圈复杂度（覆盖率 100% 时 CRAP = comp），所以这里按「载荷种类」拆成四段。
    fn describe(&self) -> String {
        if let Some(text) = self.describe_named() {
            return text;
        }
        if let Some(text) = self.describe_valued() {
            return text;
        }
        if let Some(text) = self.describe_located() {
            return text;
        }
        self.describe_residual()
    }

    /// 带自由文本说明、前缀为「名词 + 冒号」的三个变体。
    fn describe_named(&self) -> Option<String> {
        match self {
            Self::AuthFailed { detail } => Some(format!("认证失败：{detail}")),
            Self::HumanVerificationRequired { detail } => Some(format!("需要人机验证：{detail}")),
            Self::Network { detail } => Some(format!("网络错误：{detail}")),
            _ => None,
        }
    }

    /// 带自由文本说明、前缀为「动词短语」的三个变体。
    fn describe_valued(&self) -> Option<String> {
        match self {
            Self::InvalidArgument { detail } => Some(format!("参数错误：{detail}")),
            Self::Unsupported { detail } => Some(format!("不支持的操作：{detail}")),
            Self::InvalidSession { detail } => Some(format!("会话无效：{detail}")),
            _ => None,
        }
    }

    /// 载荷是路径的两个变体。
    fn describe_located(&self) -> Option<String> {
        match self {
            Self::NotFound { path } => Some(format!("目标不存在：{path}")),
            Self::AlreadyExists { path } => Some(format!("目标已存在：{path}")),
            _ => None,
        }
    }

    /// 剩余两个变体：限流带毫秒数，其余带说明。
    fn describe_residual(&self) -> String {
        match self {
            Self::RateLimited { retry_after_ms } => {
                format!("请求被限流，{retry_after_ms} 毫秒后重试")
            }
            Self::Internal { detail } => format!("内部错误：{detail}"),
            other => format!("{other:?}"),
        }
    }
}

impl std::error::Error for NetdiskError {}

#[cfg(test)]
mod tests {
    use super::NetdiskError;

    #[test]
    fn display_covers_every_variant() {
        let cases = [
            (
                NetdiskError::AuthFailed {
                    detail: "账号或密码不正确".to_string(),
                },
                "认证失败：账号或密码不正确",
            ),
            (
                NetdiskError::HumanVerificationRequired {
                    detail: "服务端要求额外验证".to_string(),
                },
                "需要人机验证：服务端要求额外验证",
            ),
            (
                NetdiskError::RateLimited {
                    retry_after_ms: 1500,
                },
                "请求被限流，1500 毫秒后重试",
            ),
            (
                NetdiskError::Network {
                    detail: "连接超时".to_string(),
                },
                "网络错误：连接超时",
            ),
            (
                NetdiskError::InvalidArgument {
                    detail: "参数错误".to_string(),
                },
                "参数错误：参数错误",
            ),
            (
                NetdiskError::Unsupported {
                    detail: "暂不支持".to_string(),
                },
                "不支持的操作：暂不支持",
            ),
            (
                NetdiskError::NotFound {
                    path: "/a.txt".to_string(),
                },
                "目标不存在：/a.txt",
            ),
            (
                NetdiskError::AlreadyExists {
                    path: "/b.txt".to_string(),
                },
                "目标已存在：/b.txt",
            ),
            (
                NetdiskError::InvalidSession {
                    detail: "尚未登录".to_string(),
                },
                "会话无效：尚未登录",
            ),
            (
                NetdiskError::Internal {
                    detail: "解析失败".to_string(),
                },
                "内部错误：解析失败",
            ),
        ];
        for (error, expected) in cases {
            assert_eq!(error.to_string(), expected);
        }
    }

    #[test]
    fn display_never_leaks_the_debug_representation() {
        let error = NetdiskError::AuthFailed {
            detail: "账号或密码不正确".to_string(),
        };
        assert!(!error.to_string().contains("AuthFailed"));
    }
}
