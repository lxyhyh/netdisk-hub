//! 客户端运行环境（Android → Kotlin → UniFFI → Rust）。
//!
//! 为什么要这个模块：官方客户端的所有请求头都带运行期环境（User-Agent 里的
//! `Build.VERSION.RELEASE` / `Build.MODEL` / `versionName`，Accept-Language 里的系统
//! Locale，Authorization 里的 machine_name）。这些值**只能由平台层读取**，Rust 拿不到。
//!
//! 职责切分（对应 `docs/ARCHITECTURE.md` §10）：
//! - [`ClientEnv`]：**公共**的 Android 运行环境，与任何网盘无关，字段只取官方客户端
//!   真的会用到的那些；
//! - 各 Provider 的「客户端画像」（版本号、UA 拼法、设备标识规则）留在自己的
//!   Adapter 里，**不共用未经证实的构造公式**。
//!
//! 硬约束：生产路径上不允许出现 `android` / `unknown` / `0.0.0` 这类占位值。
//! 读不到真实值时必须显式报错，而不是悄悄退化成一个「看起来像客户端」的字符串。

use crate::error::NetdiskError;

/// Android 运行环境。
///
/// 字段来源与用途（每一条都对应官方客户端的真实取值点）：
/// - `os_release` ← `Build.VERSION.RELEASE`，进 UA（`HttpConfig.getUserAgent()`）；
/// - `sdk_int` ← `Build.VERSION.SDK_INT`，部分分支用它选 API（本 Adapter 只记录）；
/// - `device_model` ← `Build.MODEL`，进 UA；
/// - `device_manufacturer` / `device_brand` ← `Build.MANUFACTURER` / `Build.BRAND`，
///   坚果云当前链路未使用，保留给其他 Provider 与审计；
/// - `locale_language` / `locale_country` ← `Locale.getDefault()`，用来生成
///   `Accept-Language`；
/// - `time_zone` ← `TimeZone.getDefault().id`，保留给需要时间参数的 Provider；
/// - `machine_name` ← 安装级设备标识，生成规则见 Provider 侧文档。
///
/// 注意：这不是「越多越好」的字段堆。每个字段都要有消费方，否则就只是噪音。
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ClientEnv {
    /// `Build.VERSION.RELEASE`，例如 `14`。
    pub os_release: String,
    /// `Build.VERSION.SDK_INT`，例如 `34`。
    pub sdk_int: u32,
    /// `Build.MODEL`，例如 `Pixel 8`。
    pub device_model: String,
    /// `Build.MANUFACTURER`。
    pub device_manufacturer: String,
    /// `Build.BRAND`。
    pub device_brand: String,
    /// `Locale.getDefault().getLanguage()`，例如 `zh`。
    pub locale_language: String,
    /// `Locale.getDefault().getCountry()`，例如 `CN`。
    pub locale_country: String,
    /// `TimeZone.getDefault().getID()`，例如 `Asia/Shanghai`。
    pub time_zone: String,
    /// 安装级设备标识（官方称为 machine_name）。
    ///
    /// 生成规则见 `docs/evidence/index-坚果云.md`：`ja.java:44-49` 在登录成功回写时
    /// 发现库里的 machine_name 为空，就用 `UUID.randomUUID()` 的 16 字节做标准 Base64
    /// （`utils/y.java:97-110` → `common/za.java` 的 `m2427D`，**不追加换行**）。
    pub machine_name: String,
}

/// 取字段的函数类型。单独起名只是为了不让 clippy 抱怨元组太复杂。
type FieldReader = fn(&ClientEnv) -> &str;

/// 一个字段都不允许为空：空值会让官方客户端的请求头变成畸形串。
const REQUIRED: [(&str, FieldReader); 5] = [
    ("os_release", |env| &env.os_release),
    ("device_model", |env| &env.device_model),
    ("locale_language", |env| &env.locale_language),
    ("time_zone", |env| &env.time_zone),
    ("machine_name", |env| &env.machine_name),
];

impl ClientEnv {
    /// 校验必填字段。
    ///
    /// 只在构造 Provider 时调用一次：宁可创建失败，也不要用占位值发出请求。
    pub fn validate(&self) -> Result<(), NetdiskError> {
        for (name, get) in REQUIRED {
            if get(self).trim().is_empty() {
                return Err(NetdiskError::InvalidArgument {
                    detail: format!("客户端运行环境缺少必填字段：{name}"),
                });
            }
        }
        if self.sdk_int == 0 {
            return Err(NetdiskError::InvalidArgument {
                detail: "客户端运行环境缺少必填字段：sdk_int".to_string(),
            });
        }
        Ok(())
    }

    /// 生成 `Accept-Language`。
    ///
    /// 官方 apache 链路（`connection/w.java:116-121`）不直接用系统 Locale，而是二分：
    /// 语言里含 `zh` → `Locale.PRC.toString()`（即 `zh_CN`），否则 `Locale.US.toString()`
    /// （即 `en_US`）。这与 okhttp 链路（`HttpConfig.getAcceptLanguage()` 直接返回
    /// `Locale.getDefault().toString()`）**不是同一条规则**，不要合并。
    /// 本项目走 apache 那条链路的接口集（`/mcmd/**`），因此按二分规则生成。
    pub fn accept_language(&self) -> String {
        if self.locale_language.starts_with("zh") {
            "zh_CN".to_string()
        } else {
            "en_US".to_string()
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn env() -> ClientEnv {
        ClientEnv {
            os_release: "14".to_string(),
            sdk_int: 34,
            device_model: "Pixel 8".to_string(),
            device_manufacturer: "Google".to_string(),
            device_brand: "google".to_string(),
            locale_language: "zh".to_string(),
            locale_country: "CN".to_string(),
            time_zone: "Asia/Shanghai".to_string(),
            machine_name: "bWFjaGluZS1uYW1l".to_string(),
        }
    }

    #[test]
    fn complete_environment_passes_validation() {
        assert!(env().validate().is_ok());
    }

    #[test]
    fn empty_required_field_is_rejected_by_name() {
        let mut broken = env();
        broken.device_model = "  ".to_string();
        let err = broken.validate().unwrap_err();
        assert!(err.to_string().contains("device_model"), "{err}");
    }

    #[test]
    fn zero_sdk_is_rejected() {
        let mut broken = env();
        broken.sdk_int = 0;
        assert!(broken.validate().is_err());
    }

    #[test]
    fn chinese_locale_maps_to_zh_cn() {
        assert_eq!(env().accept_language(), "zh_CN");
    }

    #[test]
    fn any_zh_variant_still_maps_to_zh_cn() {
        let mut value = env();
        value.locale_language = "zh".to_string();
        value.locale_country = "HK".to_string();
        assert_eq!(value.accept_language(), "zh_CN");
    }

    #[test]
    fn non_chinese_locale_maps_to_en_us() {
        let mut value = env();
        value.locale_language = "ja".to_string();
        value.locale_country = "JP".to_string();
        assert_eq!(value.accept_language(), "en_US");
    }
}
