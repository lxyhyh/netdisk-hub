package com.netdiskhub.app

import com.netdiskhub.core.ClientEnv

/**
 * 仪器测试用的固定运行环境。
 *
 * 数值取真实设备上可能出现的形状（Android 14 / Pixel 8 / 简体中文 / 东八区），
 * 但**不是** runner 的真实值 —— 它的用途是把「环境从 Kotlin 传进 Rust」这条链
 * 固定下来，让断言可重复。真实值的读取逻辑由 AndroidClientEnvironment 负责，
 * 并在 androidEnvironmentReadsRealBuildValues 里单独验证。
 */
internal object TestEnv {
    const val MACHINE_NAME: String = "dGVzdC1tYWNoaW5lLW5hbWU="

    fun of(): ClientEnv = ClientEnv(
        osRelease = "14",
        sdkInt = 34u,
        deviceModel = "Pixel 8",
        deviceManufacturer = "Google",
        deviceBrand = "google",
        localeLanguage = "zh",
        localeCountry = "CN",
        timeZone = "Asia/Shanghai",
        machineName = MACHINE_NAME,
    )
}