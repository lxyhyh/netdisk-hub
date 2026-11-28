// T-004 探针：验证 pl.droidsonroids.pitest 0.3.0 能否与 AGP 9.3.1 + Gradle 9.7.0 同处一个构建。
//
// 为什么单独建工程而不是直接加到仓库的 :app：
//   - 探针失败不应污染产品构建；
//   - T-004 只做工具兼容性验证，不引入产品依赖；
//   - 插件版本与 AGP 版本一旦不兼容，这里炸掉不会影响 build.yml。
//
// 只用 Java 源码：把 Kotlin 编译链排除在变量之外，本次要验的是插件与 AGP 的兼容性。

plugins {
    id("com.android.library") version "9.3.1"
    id("pl.droidsonroids.pitest") version "0.3.0"
}

android {
    namespace = "com.netdiskhub.pitestprobe"
    compileSdk = 37

    defaultConfig {
        minSdk = 31
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        getByName("debug") {
            // 让 AGP 挂上内置 JaCoCo，产出 XML 报告；
            // 用它验证 scripts/tool-compat/crap_from_jacoco.py 这条 Kotlin 侧 CRAP 替代链路。
            enableUnitTestCoverage = true
        }
    }
}

dependencies {
    testImplementation("org.junit.jupiter:junit-jupiter:5.14.5")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.14.5")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

pitest {
    // 版本全部显式写死，不用插件的默认值，避免“默认值悄悄变了”导致结论漂移。
    pitestVersion.set("1.22.1")
    junit5PluginVersion.set("1.2.2")
    targetClasses.set(listOf("com.netdiskhub.pitestprobe.*"))
    threads.set(2)
    outputFormats.set(listOf("XML", "HTML"))
}
