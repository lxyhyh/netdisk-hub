//! 坚果云的「官方客户端画像」。
//!
//! 与 [`crate::client_env::ClientEnv`] 的分工：
//! - `ClientEnv` 是**公共**的 Android 运行环境（谁都能用）；
//! - 本模块只放坚果云自己的常量与拼装规则，**不与其他网盘共用**。
//!
//! 每一条都有静态证据，见注释里的 文件:行号（反编译产物，未进 Git）：
//!   reverse/nutstore/sources/sources/nutstore/android/rn.java
//!   reverse/nutstore/sources/sources/nutstore/android/v2/data/remote/api/HttpConfig.java
//!   reverse/nutstore/sources/sources/nutstore/android/connection/w.java

use crate::client_env::ClientEnv;
use crate::error::NetdiskError;
use crate::nutstore_wire;

/// 官方包名。证据：`rn.java:20` 的 `M = "nutstore.android"`；APK 的 `aapt badging` 同值。
pub const OFFICIAL_PACKAGE: &str = "nutstore.android";

/// 官方 versionName。
///
/// 证据：`rn.java:24` 的 `e = "4.26.5"`（BuildConfig.VERSION_NAME），
/// 与 APK 元数据 `versionName=4.26.5` 一致。
pub const OFFICIAL_VERSION_NAME: &str = "4.26.5";

/// 官方 versionCode。
///
/// 证据：`rn.java:22` 的 `A = 174`（BuildConfig.VERSION_CODE），与 APK 的
/// `versionCode=174` 一致。当前 UA 不包含它，保留给需要版本号的签名参数。
pub const OFFICIAL_VERSION_CODE: u32 = 174;

/// 一次请求要用的客户端环境（由 `ClientEnv` 派生）。
///
/// 之所以不直接把 `ClientEnv` 塞给 Adapter：Provider 只需要「拼好的三个值」，
/// 不需要知道 `Build.MANUFACTURER` 之类的字段，避免 Adapter 误用与自己无关的环境。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct NutstoreProfile {
    /// `NutstoreApp-Android-{RELEASE}-{MODEL}-{versionName}`。
    pub user_agent: String,
    /// `zh_CN` 或 `en_US`（二分规则，不是系统 Locale 原样）。
    pub accept_language: String,
    /// 安装级设备标识（Base64 的 UUID 16 字节）。
    pub machine_name: String,
}

impl NutstoreProfile {
    /// 从平台环境派生。缺字段直接报错，**不回落占位值**。
    pub fn from_env(env: &ClientEnv) -> Result<Self, NetdiskError> {
        env.validate()?;
        Ok(Self {
            user_agent: nutstore_wire::user_agent(
                &env.os_release,
                &env.device_model,
                OFFICIAL_VERSION_NAME,
            ),
            accept_language: env.accept_language(),
            machine_name: env.machine_name.clone(),
        })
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
            machine_name: "AAAAAAAAAAAAAAAAAAAAAA==".to_string(),
        }
    }

    #[test]
    fn user_agent_follows_the_official_formula() {
        let profile = NutstoreProfile::from_env(&env()).expect("应能派生");
        assert_eq!(profile.user_agent, "NutstoreApp-Android-14-Pixel 8-4.26.5");
    }

    #[test]
    fn user_agent_uses_the_official_version_not_our_own() {
        let profile = NutstoreProfile::from_env(&env()).expect("应能派生");
        assert!(profile.user_agent.ends_with("-4.26.5"));
        assert!(!profile.user_agent.contains("0.1.0"));
        assert!(!profile.user_agent.contains("netdiskhub"));
    }

    #[test]
    fn production_profile_never_contains_placeholders() {
        let profile = NutstoreProfile::from_env(&env()).expect("应能派生");
        for placeholder in ["-android-", "0.0.0", "unknown", "netdiskhub"] {
            assert!(
                !profile.user_agent.contains(placeholder),
                "UA 里出现了占位值 {placeholder}：{}",
                profile.user_agent
            );
        }
    }

    #[test]
    fn accept_language_comes_from_the_system_locale() {
        let mut value = env();
        assert_eq!(
            NutstoreProfile::from_env(&value)
                .expect("应能派生")
                .accept_language,
            "zh_CN"
        );
        value.locale_language = "en".to_string();
        value.locale_country = "US".to_string();
        assert_eq!(
            NutstoreProfile::from_env(&value)
                .expect("应能派生")
                .accept_language,
            "en_US"
        );
    }

    #[test]
    fn missing_environment_is_rejected_instead_of_falling_back() {
        let mut broken = env();
        broken.os_release = String::new();
        assert!(NutstoreProfile::from_env(&broken).is_err());
    }

    #[test]
    fn machine_name_is_carried_through_untouched() {
        let profile = NutstoreProfile::from_env(&env()).expect("应能派生");
        assert_eq!(profile.machine_name, "AAAAAAAAAAAAAAAAAAAAAA==");
    }
}
