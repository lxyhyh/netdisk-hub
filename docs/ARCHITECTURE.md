# 架构（ARCHITECTURE）

- 状态：草案 v0.4
- 产出任务：T-001；v0.4 增加 §2.1「技术模型与用户展示模型的边界」（2026-12-11）
- 最后更新：2026-12-11（工具链基线已锁定，见 ADR-003）

## 1. Android 分层

```
Compose (UI)
    ↓ UiState / Intent
ViewModel (Kotlin)
    ↓
UseCase (Kotlin)
    ↓
UniFFI interface        ← 跨语言边界，只在这里
    ↓
Rust 核心
    ├── core/          统一模型、调度、错误
    └── providers/     各网盘 Adapter（签名/指纹/分片/验证码全在这层）
```

依赖方向单向：UI 不碰网盘细节，Kotlin 不知道任何网盘特有参数。

## 2. Provider 深模块草图

### UniFFI interface（必须小、通用）

```rust
// 通用操作，不含任何网盘特有概念
interface NetdiskProvider {
    Session connect(AuthInput auth);
    Page list(Session s, RemotePath path, ListOptions opts);
    void download(Session s, RemotePath from, LocalPath to, TransferOpts opts);
    void upload(Session s, LocalPath from, RemotePath to, TransferOpts opts);
    void remove(Session s, RemotePath path);
    void rename(Session s, RemotePath from, RemotePath to);
    void mkdir(Session s, RemotePath path);
    Quota quota(Session s);
}

interface Session { /* 不透明句柄，不暴露 token */ }
interface RemoteFile { name, size, modified, isDir, id }
interface AuthInput { /* 账号密码 / 短信验证码 / 扫码 三种形态 */ }
```

### 明确不进 interface 的东西

网盘特有的一切都**藏在 Rust Adapter 内部**，Kotlin 侧完全不可见：

- 签名参数、签名算法
- 设备指纹、UA、版本号、包名模拟
- TLS 指纹
- 分片协议、分片大小、并发数细节
- 验证码流程、滑块、短信风控
- 各网盘专有的 API 路径、header、字段名
- token 刷新细节
- 秒传 / 离线下载 / 分享等单网盘独有能力

### 真 seam 判定

**至少两个 Adapter 实现后才算验证通过。** 只有一个实现时，接口不算验证过。

### 2.1 技术模型与用户展示模型的边界

Provider 接口描述的是**技术模型**，它服务于协议还原与跨网盘抽象，**不是界面信息架构**。
两者必须由展示层适配隔开。

| 层 | 结构 | 归属 | 变更约束 |
|---|---|---|---|
| 技术模型 | `Account → Provider → Space → Remote Path` | Rust Provider + UniFFI | 按协议还原需要演进；不得为了 UI 方便而改语义 |
| 展示模型 | 虚拟根目录 → 空间根目录（spaceId）→ 空间内目录（spaceId, path） | Kotlin 展示层 | 由用户任务决定；不得直接暴露技术结构 |

三条边界：

1. **Compose 不承担协议层结构的展示职责。** 界面不读 `Space` 列表去做并列导航，
   只消费展示层给出的「当前目录 + 条目列表 + 位置信息」。
2. **展示层适配不得破坏底层语义。** 把多个 Space 映射成虚拟根目录下的文件夹，
   是**展示**虚拟出来的节点；不得把多个真实远端目录误当成同一个目录，
   也不得在没有远端目录的位置伪造可写路径。
3. **适配逻辑要可测。** 导航态（虚拟根 / 空间根 / 空间内目录）、返回目标、条目来源
   这类判断必须是普通函数或状态类型，不能埋在 `@Composable` 里。

导航态的建议表达（语义定义，具体类型名由实现决定）：

| 导航态 | 含义 | 返回目标 |
|---|---|---|
| `HubRoot` | 虚拟根目录，列出可用空间 | 退出应用 |
| `SpaceRoot(spaceId)` | 某个空间的根目录 | `HubRoot` |
| `RemoteDirectory(spaceId, path)` | 空间内的普通目录 | 上一级，逐级回到 `SpaceRoot` 再回 `HubRoot` |

UI 层的长期交互约束见 `docs/design/UI_DIRECTION.md` 第 3 节；产品原则见 `AGENTS.md` 第 16 条。

#### 条目类型与会话能力的边界（2026-12-12 补充）

技术模型里没有「虚拟根目录」这个概念，它只存在于展示层。因此展示层必须区分两种条目类型，
并让**可用操作由类型与该 Provider 的真实能力共同决定**，不能从外观推断：

| 展示层条目 | 来自 | 本质 | 允许的操作 |
|---|---|---|---|
| `SpaceEntry` | `ProviderBackend::spaces()` 返回的 `Space` | 展示层虚构的入口，不是远端目录 | 只有「进入」；管理类操作需 Provider 提供空间管理能力并经产品范围确认 |
| `RemoteDirectoryEntry` | `list()` 返回的 `RemoteFile`（目录） | 真实远端目录 | 按该 Provider 与界面已开放的能力决定 |

边界：

1. **不能因为长一样就同权。** 空间条目不得继承远端目录的重命名 / 移动 / 删除等操作；
   也不得把针对空间的操作写成对某个远端路径的调用。
2. **能力必须可查询，不能靠猜。** 某个空间是否支持写操作，要由 Provider 侧已有的权限信息
   或显式能力声明决定；不得用「先试试看，失败再说」代替能力判断，也不得默认所有空间一致。
3. **能力缺失要显式表达。** 现有 `Space` 只有 `id / name / is_default`，没有写权限位；
   展示层若需要按空间过滤可用操作，得先让 Rust 侧把能力暴露出来（属接口变更，需先提 ADR）。
   在此之前，只能按「已开放操作 + 已知权限」的保守规则处理，不得假装支持。

#### 搜索范围不得越界

- 搜索是**展示层能力**还是**协议能力**必须写清：当前实现是展示层对已加载条目做过滤，
  不产生任何网络请求，因此它的范围天然等于「当前已加载的那一页目录」。
- 展示层不得把局部过滤的结果呈现成「整个空间」或「全部网盘」的搜索结果。
- 跨空间 / 跨账号搜索属于协议能力：需要 Provider 提供搜索接口，
  且要单独评估分页、限流、结果定位（回到具体空间与路径）后才可纳入范围，必须走 ADR。
- 任何搜索结果都必须能还原成 `(spaceId, path)`，否则无法在界面上正确定位；
  没有空间与路径信息的结果不得进入展示层。

## 3. Rust Adapter 组织

实际目录（2026-12-09，随 T-201/T-206 落地后的真实形状）：

```
rust/
├── core/
│   ├── model.rs         统一模型（RemoteFile / RemotePath / Session / ClientEnv ...）
│   ├── error.rs         统一错误分类
│   ├── provider.rs      ProviderBackend trait + 契约测试
│   ├── http.rs          HTTP 传输层抽象（execute / send_file / download_to）
│   ├── ureq_transport.rs ureq 3.5.2 生产实现
│   ├── local_file.rs    流式上传下载与临时文件替换
│   ├── client_env.rs    【公共】Android 运行环境 + 校验 + Locale 映射
│   ├── nutstore_profile.rs 【Provider 专有】坚果云客户端画像
│   ├── nutstore_identity.rs 【Provider 专有】machine_name 生成
│   ├── nutstore_auth.rs / nutstore_backend.rs / nutstore_files.rs / nutstore_wire.rs
│   ├── mock_alpha.rs / mock_beta.rs / mock_common.rs
│   └── ffi.rs           UniFFI 导出
└── uniffi-bindgen/      绑定生成器（锁版本，不进 PATH）
```

规划中的 `providers/<网盘名>/` 多 crate 拆分**尚未发生**：目前所有 Provider 都在 `core` 内
以 `nutstore_*` / `mock_*` 前缀的模块共存，一个 `cdylib` 产物。等到第三家真实 Provider
落地、模块边界真的需要物理隔离时再拆，属于架构变更，须先出 ADR。

## 4. 登录相关模块归属

- **登录流程编排**：Kotlin ViewModel + UseCase
- **登录协议实现**：Rust Adapter 内部 `auth` 模块
- **客户端环境模拟**（UA、版本号、包名、设备标识、签名、TLS 指纹）：
  分两层，见 §4.1
- **token 存储**：Android Keystore，Kotlin 侧封装，**Rust 侧不持有持久化 token**
- **UniFFI interface 只暴露** `connect(auth: AuthInput): Session` 这类通用方法，
  **不暴露任何 OAuth、WebView、cookie 相关方法**
- **Kotlin 层不知道**任何网盘特有的登录参数、签名、设备指纹逻辑

### 4.1 公共运行环境与 Provider 专有画像（T-206）

环境参数必须分两层，不能混在一起：

| 层 | 内容 | 归属 | 实现 |
|---|---|---|---|
| 公共运行环境 | Android Release、SDK Int、MODEL、MANUFACTURER、BRAND、Locale（语言 + 国家）、TimeZone、安装级 machine_name | Android 平台读取 → Kotlin 组装 → UniFFI 传值 | `app/.../platform/ClientEnvironment.kt`；Rust 侧 `client_env.rs` 的 `ClientEnv`（`uniffi::Record`） |
| Provider 专有画像 | 官方客户端版本号、UA 构造规则、设备标识生成算法、安装标识、请求头规则、设备参数、请求环境参数 | 各 Provider Adapter 自己 | 坚果云：`nutstore_profile.rs` + `nutstore_identity.rs` |

数据链：`android.os.Build` / `Locale` / `TimeZone` → `PlatformSnapshot` → `clientEnvOf()` →
`ClientEnv`（UniFFI Record）→ `NetdiskClient(providerId, env)` → `ProviderAdapter` 的画像构造。

三条硬约束：

1. **公共环境只由 Android 平台层读取**，Rust 不自己猜 Build 值，Kotlin 不在 Compose 里硬编码网盘协议字段。
2. **环境在创建客户端时读一次**（`AppViewModel.Factory`），不每请求重读——否则同一次会话里 UA 与
   machine_name 有机会不一致。
3. **缺字段就让创建失败**，不允许回落到 `android` / `unknown` / `0.0.0` 之类占位值；
   `client_env.rs` 的 `validate()` 负责拒绝，`netstore_profile::from_env` 在其后构造。

Provider 专有的构造公式不得跨网盘复用。坚果云的 `NutstoreApp-Android-{RELEASE}-{MODEL}-{versionName}`
与百度的 `netdisk;...` / `android_{RELEASE}_{MODEL}_bd-netdisk_{渠道}` 是两套完全不同的规则。

审计准入见 `AGENTS.md` 第 13 条与 `docs/evidence/provider-client-environment-template.md`。


### 4.2 会话生命周期与会话持久化（ADR-007）

会话是**不透明句柄**，不是凭据。内存里三层各持一份索引，跨语言的唯一标识是句柄 id：

| 层 | 持有者 | 内容 |
|---|---|---|
| Android UI | `AppController.session: SessionHandle?` | `handleId`（形如 `kh-3`）+ `providerId` |
| Kotlin UseCase | `ProviderUseCases.sessions: LinkedHashMap<String, SessionEntry>` | 句柄 id → (providerId, `NetdiskClient`, UniFFI `Session`) |
| Rust Adapter | `NutstoreBackend.sessions: BTreeMap<String, SessionState>` | 会话 id → (`NutstoreCredentials`, `UserInfo`, 当前空间) |

`SessionHandle` 只是本地索引，**不是 token**，因此不能靠它恢复；真正的可恢复凭据只存在于 Rust 内部。

持久化链路（ADR-007）：

```text
登录成功
  └─ AppController.formatSession(handle)
       └─ gateway.resumeBlob(handle)               // Kotlin 只拿到不透明 ByteArray
            └─ NetdiskClient.resumeBlob(session)
                 └─ ProviderBackend::export_session_secret  // Rust 内部序列化
       └─ sessionStore.save(providerId, blob)      // Keystore AES-GCM，AAD = providerId

冷启动
  └─ AppViewModel.init → controller.restoreNow()
       └─ sessionStore.exists(providerId)          // 同步块内只判文件存在，不解密
       └─ submit { performRestore(...) }           // 解密与恢复都在后台线程
            └─ gateway.restoreSession(providerId, secret)
                 └─ NetdiskClient.restoreSession(secret)
                      └─ ProviderBackend::restore_session  // 只发 getUserInfoV3
```

三条边界：

1. **Kotlin 全程见不到 token**，只经手不透明字节；字节在 save 后立即 fill(0)。
2. **恢复只发一次 getUserInfoV3**，不重发 loginV2：登录拿到的 token 已可用，重复登录既多余又更容易触发风控与人机验证。
3. **恢复与退出用 generation: AtomicLong 隔离**：退出后迟到的恢复结果必须被丢弃，并 closeSession 掉那个没人认领的会话，防止「退出后又悄悄写回凭据」。

错误分流的判据只有一条：**是不是服务端给出的认证结论**。AuthFailed / InvalidSession 删本地会话；Network / RateLimited / InvalidArgument / NotFound / Internal 一律保留并提供重试。Keystore 解密或标签校验失败属本地不可恢复，删坏文件后当作没有会话，绝不把损坏数据交给 Rust。

## 5. 工程基线

平台：Android 原生，minSdk = 31（Android 12），compileSdk = 37，targetSdk = 37

语言：Kotlin 2.4.21（UI/编排） + Rust 1.100.0（核心逻辑）

桥接：UniFFI 0.32.2，通过自定义 Gradle Exec 任务调用 uniffi-bindgen 生成 Kotlin 绑定
  - 不使用 Gobley，改用 cargo-ndk 4.1.2 做 Rust 交叉编译

构建：Gradle 9.7.0（Kotlin DSL） + AGP 9.3.1 + JDK 17 + Build Tools 36.0.0 + NDK r30
  - ndkVersion 必须显式设为 "30.0.16248370"，不依赖 AGP 默认值
  - AGP 9.3.1 默认启用内置 Kotlin，必须按内置 Kotlin 机制显式固定 KGP 2.4.21
  - 不得重复应用 org.jetbrains.kotlin.android

Kotlin 测试：JUnit 5.14.x + JaCoCo 0.8.14

Rust 测试：cargo test / cargo nextest

CRAP：cargo-crap 0.10.0（Rust 侧）+ Kotlin 侧待 ADR-001 定稿

Kotlin 变异：pl.droidsonroids.pitest 0.3.0（ADR-002）

Rust 变异：cargo-mutants 27.1.0

UI：Jetpack Compose + Material 3

## 6. 版本兼容性

版本兼容性声明（已锁定）：

AGP 9.3.1 要求 Gradle ≥ 9.5.0，当前 Gradle 9.7.0 满足。

Kotlin 官方兼容性表明确支持：
- KGP 2.4.21：Gradle 7.6.3～9.7.0
- KGP 2.4.21：AGP 8.5.2～9.3.1

因此 AGP 9.3.1 + Gradle 9.7.0 + Kotlin 2.4.21 属于官方完全支持组合。
文档中不得再出现"Kotlin/Gradle/AGP 兼容性待验证"类表述。

UniFFI 0.32.2 没有官方 Gradle 版本兼容矩阵。
UniFFI 集成验证属于阶段1前置任务，不是版本选型待办，见 TASKS.md T-003。

NDK r30 需在 build.gradle.kts 中显式锁定，不依赖 AGP 默认值。

结论：本基线视为已锁定。UniFFI 集成验证属于阶段1前置任务，不是版本选型待办。

## 7. 构建链

构建链组成：
- Gradle 9.7.0 + AGP 9.3.1 + JDK 17 + Build Tools 36.0.0
- cargo-ndk 4.1.2 交叉编译 Rust 到 Android ABI
- 自定义 Gradle Exec 任务调用 uniffi-bindgen 0.32.2 生成 Kotlin 绑定
- 不用 Gobley，不用第三方 UniFFI Gradle 插件
- KGP 2.4.21 按 AGP 内置 Kotlin 机制固定，不重复应用 kotlin.android 插件

### 7.1 支持的 ABI（明确声明）

**当前原生核心只支持两个 ABI：`arm64-v8a` 与 `x86_64`。其余 ABI 不支持、不承诺。**

| 项 | 值 |
|---|---|
| 支持 | `arm64-v8a`（`aarch64-linux-android`）、`x86_64`（`x86_64-linux-android`） |
| 不支持 | `armeabi`、`armeabi-v7a`、`mips`、`mips64`、`x86` |
| 声明位置 | `app/build.gradle.kts` 的 `defaultConfig.ndk { abiFilters += listOf("arm64-v8a","x86_64") }` |
| 依据 | ADR-004 批准 JNA 5.19.1@aar 时同步批准 ABI 收敛 |
| 校验 | CI 的 `scripts/verify-apk-native-libs.py` 做 APK 内 `lib/` 条目严格清单比对，多一条即失败 |

影响：JNA AAR 自带 7 个 ABI 的 `libjnidispatch.so`，其中 5 个会被 `abiFilters` 裁掉，
APK 内只剩两个 ABI 各 3 个库。若日后要支持 32 位设备，需先改这里与 ADR-004 的决策。

## 8. 质量门禁

| 门禁项 | 阶段 1 | 阶段 2 | 阶段 3+ |
|---|---|---|---|
| CRAP | ≤6（CI 硬门禁） | ≤6 | 目标 ≤4，CI 硬门禁 ≤4 |
| Kotlin 变异 | 不强制 | 核心模块 ≥90% | Provider 核心 100%，等价变异体显式抑制 |
| Rust 变异 | 不强制 | 核心模块 ≥90% | Provider 核心 100%，CI 对未 triage 存活体报错 |
| lint/typecheck/test | 全绿 | 全绿 | 全绿 |

**100% 变异覆盖率不是阶段 1 硬门禁。**

## 9. CI-first 开发约束

开发机不具备本地编译条件，所有编译、构建、测试、打包必须在 GitHub Actions 完成。
本地只做：代码编写、静态分析、Git 操作、文档编辑。

影响：
- 任何需要验证编译的任务（包括 T-003 UniFFI 集成验证、T-004 工具兼容性复核、
  所有测试、CRAP 门禁、变异测试），都在 CI 上执行
- 本地不可完成的验证，不得写成"已本地验证"
- agent 每完成一批改动即 push，等 CI 反馈，不假设改动正确

CI 基础设施要求：
- GitHub Actions workflow 至少覆盖：Kotlin 编译、Rust 交叉编译、UniFFI 绑定生成、
  APK 打包、单元测试、CRAP 门禁、变异测试
- Ubuntu runner 需安装：JDK 17、Android SDK（compileSdk 37 / Build Tools 36.0.0）、
  NDK r30、Rust 1.100.0、cargo-ndk 4.1.2
- workflow 分档：
  - 日常 push：build + test
  - PR / 手动触发：quality-gate（CRAP + 变异测试）
  - 文档改动：paths 过滤，不触发 build
- workflow 产物（APK / AAB / 测试报告 / CRAP 报告 / 变异报告）可下载

CI 验证结果作为唯一编译验证依据。本地无法编译不得作为"跳过验证"的理由。
