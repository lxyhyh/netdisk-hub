package com.netdiskhub.app.platform

import android.content.Context
import android.os.Build
import com.netdiskhub.core.ClientEnv
import com.netdiskhub.core.machineNameFromUuid
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * 一次平台快照：只包含官方客户端真正会读进请求的字段。
 *
 * 与 [ClientEnv] 分开是为了能在宿主机 JVM 上直接构造并测试组装逻辑，
 * 不需要 android.os.Build 的真值。
 */
data class PlatformSnapshot(
    val osRelease: String,
    val sdkInt: Int,
    val deviceModel: String,
    val deviceManufacturer: String,
    val deviceBrand: String,
    val localeLanguage: String,
    val localeCountry: String,
    val timeZone: String,
)

/** 把平台快照与安装级标识组装成跨语言的运行环境。纯函数。 */
fun clientEnvOf(snapshot: PlatformSnapshot, machineName: String): ClientEnv = ClientEnv(
    osRelease = snapshot.osRelease,
    sdkInt = snapshot.sdkInt.toUInt(),
    deviceModel = snapshot.deviceModel,
    deviceManufacturer = snapshot.deviceManufacturer,
    deviceBrand = snapshot.deviceBrand,
    localeLanguage = snapshot.localeLanguage,
    localeCountry = snapshot.localeCountry,
    timeZone = snapshot.timeZone,
    machineName = machineName,
)

/**
 * 决定这次该用哪个 machine_name：已存且非空白就复用，否则用 [generate] 生成一次。
 *
 * 抽成纯函数是为了让「复用还是生成」这条分支能在宿主机 JVM 上被测到；
 * 读 SharedPreferences 与写回都由 [AndroidClientEnvironment] 负责。
 */
internal fun resolveMachineName(stored: String?, generate: () -> String): String =
    if (stored != null && stored.isNotBlank()) stored else generate()

/** 平台字段统一转成非空字符串：null 就留空，由 Rust 侧 ClientEnv::validate 报错。 */
internal fun textOf(value: String?): String = value.orEmpty()

/**
 * 把原始平台字段组装成快照。纯函数，宿主机 JVM 可直接测。
 *
 * 不在这里兜底：空值原样保留，缺失必须由 Rust 侧拒绝，
 * 否则 android / unknown 之类的占位值会静默进入生产请求。
 */
internal fun platformSnapshot(
    osRelease: String?,
    sdkInt: Int,
    deviceModel: String?,
    deviceManufacturer: String?,
    deviceBrand: String?,
    localeLanguage: String?,
    localeCountry: String?,
    timeZone: String?,
): PlatformSnapshot = PlatformSnapshot(
    osRelease = textOf(osRelease),
    sdkInt = sdkInt,
    deviceModel = textOf(deviceModel),
    deviceManufacturer = textOf(deviceManufacturer),
    deviceBrand = textOf(deviceBrand),
    localeLanguage = textOf(localeLanguage),
    localeCountry = textOf(localeCountry),
    timeZone = textOf(timeZone),
)

/**
 * Android 侧的真实运行环境读取与安装级标识持久化。
 *
 * 三条约束：
 * 1. 只用系统已有能力（Build / Locale / TimeZone / SharedPreferences / UUID），不引入任何依赖。
 * 2. 标识缺失时才生成一次，之后整个安装周期复用，不随账号切换、不每请求重算。
 * 3. 任何字段都不得回落到 android / unknown / 0.0.0 之类的占位值——宁可让调用方拿到
 *    明确的失败，也不要让请求看起来像官方客户端却不是。
 */
object AndroidClientEnvironment {

    private const val PREFS_NAME: String = "netdiskhub-client-env"
    private const val KEY_MACHINE_NAME: String = "machine_name"

    /** 读真实环境并补齐 machine_name。只在设备上调用，宿主机测试用 [clientEnvOf]。 */
    fun load(context: Context): ClientEnv = clientEnvOf(snapshotOf(), machineNameOf(context))

    /** 读真实 Build / Locale / TimeZone，组装成快照。只在设备上调用。 */
    fun snapshotOf(): PlatformSnapshot {
        val locale = Locale.getDefault()
        val zone = TimeZone.getDefault()
        return platformSnapshot(
            osRelease = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            deviceModel = Build.MODEL,
            deviceManufacturer = Build.MANUFACTURER,
            deviceBrand = Build.BRAND,
            localeLanguage = locale.language,
            localeCountry = locale.country,
            timeZone = zone.id,
        )
    }

    /**
     * 安装级标识。首次调用生成 UUID 并按官方算法编码，之后一直复用同一个值。
     *
     * 与官方一致：同一安装内所有账号共用同一个 machine_name，重启后不变。
     */
    fun machineNameOf(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val stored = prefs.getString(KEY_MACHINE_NAME, null)
        val name = resolveMachineName(stored) {
            machineNameFromUuid(UUID.randomUUID().toString())
        }
        if (name != stored) {
            prefs.edit().putString(KEY_MACHINE_NAME, name).apply()
        }
        return name
    }
}
