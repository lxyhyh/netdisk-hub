# ADR-006：Rust 侧生产 HTTP 传输层选型

- 状态：**提案，待批准**（2026-11-29）
- 关联任务：T-201b（坚果云生产 HTTP 传输层）
- 决策人：用户
- 影响范围：`rust/core/Cargo.toml` 新增依赖、`rust/core/src/http.rs` 新增实现、`.github/workflows/build.yml` 与 `rust.yml` 的构建时长

## 1. 背景与问题

`NutstoreBackend`（T-201）已完成登录与九项文件操作的离线实现，但它依赖的 `HttpTransport` trait
目前只有两个测试实现（`RecordingTransport` 回放固定响应、`FailingTransport` 永远失败），
**Rust 核心没有任何真实网络能力**。要让坚果云 Adapter 真正可执行协议，必须加一个生产传输层。

当前 `rust/core/Cargo.toml` 的唯一依赖是 `uniffi = "=0.32.2"`。按 AGENTS.md 与 SCOPE 第 3 节，
**新增依赖必须先写 ADR 并获批**。本 ADR 只做提案与证据记录，**在获批前不新增任何 HTTP 客户端依赖**。

## 2. 约束（来自任务书与既有工程事实）

| # | 约束 | 来源 |
|---|---|---|
| C1 | 必须支持 Android `arm64-v8a` 与 `x86_64` 交叉编译（cargo-ndk 4.1.2 + NDK 30.0.16248370） | 既有 CI 事实 |
| C2 | 必须 Rust 1.100.0 可编译（`rust/rust-toolchain.toml` 锁定） | 既有事实 |
| C3 | 仅 HTTPS，证书校验始终开启，**不提供跳过校验的开关** | 任务书 二.2 |
| C4 | 默认不跟随不安全重定向，禁止把 `Authorization` 泄漏给非预期主机 | 任务书 二.3 |
| C5 | 不输出请求头 / 请求体 / 密码 / token / cookie / 完整签名 URL | 任务书 二.4 |
| C6 | 网络错误统一映射为 `NetdiskError::Network`，不得带出敏感请求数据 | 任务书 二.5 |
| C7 | 需要明确的连接 / 读 / 总超时与响应体大小限制 | 任务书 二.6 |
| C8 | 上传要从本地文件流式读、下载要流式写盘，**不得整文件进内存** | 任务书 二.3 阶段 |
| C9 | 依赖体积、维护状态可控；`--locked` 构建可复现 | 既有 CI 事实 |
| C10 | 应用启动 / Provider 枚举 / 客户端构造**不得**发送任何网络请求 | 任务书 二.8 |

## 3. 候选方案

### 3.1 方案 A：ureq 3.5.2（推荐）

同步阻塞 HTTP 客户端，无 async runtime。实测事实（全部来自 `static.crates.io` 的 3.5.2 发布包，非文档推测）：

- `Cargo.toml`：`edition = "2024"`、**`rust-version = "1.85"`**（满足 C2 的 1.100.0）、`license = "MIT OR Apache-2.0"`。
- 默认特性 `default = ["rustls", "gzip"]`；`rustls = ["rustls-no-provider", "_ring", "rustls-webpki-roots"]`，
  即默认走 **rustls + ring + webpki-roots（内置 Mozilla 根证书）**，不需要任何系统 `openssl`。
- 流式请求体：`SendBody::from_reader(&mut dyn Read)` / `SendBody::from_owned_reader(impl Read + 'static)`
  （`src/send_body.rs:29-40`）→ 满足 C8 的上传侧。
- 流式响应体：`Body::into_reader() -> BodyReader`（`src/body/mod.rs:261`）→ 满足 C8 的下载侧。
- 响应体大小限制：`body.with_config().limit(u64)`（`src/body/mod.rs:422`、`:509`）→ 满足 C7。
- 仅 HTTPS：`ConfigBuilder::https_only(true)`（`src/config.rs:528`）；
  重定向：`max_redirects(u32)`（`:583`），`redirect_auth_headers()` 默认 **`Never`**（`:346-352` 注释原文：
  "`Never` (the default) means the authorization header is never attached to a redirected call"）→ 满足 C3 / C4。
- 超时：`timeout_global` / `timeout_per_call` / `timeout_connect` / `timeout_send_request` /
  `timeout_recv_response` / `timeout_recv_body`（`src/config.rs:761-924`）→ 满足 C7。
- 依赖面：`base64`、`percent-encoding`、`utf8-zero`、`log`、`ureq-proto`，加 rustls 树与 `ring`。

**代价**：`ring` 含 C 与汇编，交叉编译需要 NDK 的 clang。已核实 cargo-ndk 4.1.2 会设置 `cc` crate 认的
`CC_<triple>` / `CFLAGS_<triple>` / `AR_<triple>` / `RANLIB_<triple>`（`src/cargo.rs:88-113`，
`cc_env` 同时认 `CC_<triple>`、`CC_<triple_underscored>`、`TARGET_CC`、`CC`），所以这条路可行，
**但构建时长会明显增加，且必须由 CI 实测确认**（本机无 NDK，不能声称已验证）。

### 3.2 方案 B：reqwest 0.13.5（blocking）

- `Cargo.toml` 实测默认特性 `default = ["default-tls", "charset", "http2", "system-proxy"]`，
  `default-tls = ["rustls"]`；`blocking` 是单独特性。
- 能力上满足 C1–C10（blocking API + `Body::wrap_stream`、`read_timeout`、`redirect(Policy)`）。
- **不推荐的原因**：依赖树显著更大（tokio、hyper、tower、h2、tower-http 等），编译时间与二进制体积代价高；
  而本项目只需要「发一个请求、拿一个流」，用不到连接池并发与 HTTP/2 之外的任何东西。
  在手机 proot 环境与 CI 免费额度下，这属于用复杂度换用不到的能力。

### 3.3 方案 C：hyper + rustls 手工拼装

- 能力最全、依赖最可控（只取用到的 crate），但需要自己处理连接建立、TLS 握手、HTTP/1.1 编解码、
  重定向与超时组合，**属于自研 HTTP 客户端**。违反「个人自用按可维护工程做」的定位，且
  安全边界（请求走私、header 注入、chunked 解析）都要自己保证。**不采用**。

### 3.4 方案 D：JNI 调 Android `HttpURLConnection`

- 不用新 Rust 依赖，但要在 Kotlin 侧写通用 HTTP 桥、把字节流经 JNI 往返，
  与「保持 UniFFI 接口与逻辑留在 Rust」的既有约束方向相反，且 JNI 边界难做流式与超时。
  另外会让离线测试脱离真实实现路径。**不采用**。

## 4. 决策

**采用方案 A：`ureq = { version = "=3.5.2", default-features = false, features = ["rustls", "gzip"] }`**，
并配套 `Agent` 配置：

| 配置项 | 取值 | 理由 |
|---|---|---|
| `https_only` | `true` | C3 |
| `max_redirects` | `0`（不自动跟随）或「仅同主机 + 仅 https」 | C4：默认零重定向最保守，需要时按主机白名单放宽 |
| `redirect_auth_headers` | `Never`（默认值保持） | C4 |
| `timeout_connect` | 10 s | C7 |
| `timeout_recv_response` | 30 s | C7 |
| `timeout_recv_body` | 按操作区分（元数据 30 s，文件流按大小） | C7 |
| 响应体上限 | 元数据 8 MiB；下载走流式不设整体上限，但单次读缓冲固定 | C7 / C8 |
| TLS 根证书 | `webpki-roots` 内置 Mozilla 根 | 不依赖设备 CA 库；**注意：Android `network_security_config` 不作用于 Rust TLS**，用户自装 CA 也不会被信任（更严格，符合 C3） |

**版本锁定**：`=3.5.2` 精确等于，并提交 `rust/Cargo.lock`，所有构建继续 `--locked`。

## 5. 后果

**正面**

- 只需一个依赖即可拿到：仅 HTTPS、证书校验、超时、重定向控制、流式上传下载、响应大小限制。
- 同步阻塞模型与现有 `HttpTransport` trait（同步 `execute`）天然匹配，不需要引入 async runtime。
- 内置根证书，行为与设备状态无关，测试与 CI 可复现。

**负面 / 风险**

| 风险 | 影响 | 缓解 |
|---|---|---|
| `ring` 交叉编译需要 NDK clang，构建时长增加 | CI 时间与失败面变大 | 在 CI 里显式断言两个 ABI 都产出 `.so` 且 `nm` 里有 `netdiskhub_probe`（既有检查已覆盖）；首次接入单独一轮运行观察时长 |
| 二进制体积增加（ring + rustls） | APK 变大 | 实测后记录；必要时评估 `aws-lc-rs` 之外的裁剪（本 ADR 不预设） |
| `webpki-roots` 与系统根证书可能不同步 | 服务端换 CA 时需要升版本 | 记录为维护项，随 `ureq`/`webpki-roots` 版本更新 |
| 重定向策略过严可能影响某些网盘 | 后续网盘接入受限 | 按主机白名单放宽，**不做全局放开** |

## 6. 未验证事项（必须在 CI 实测，不得写成已验证）

1. `ureq 3.5.2` + `ring 0.17.14` 在 NDK 30.0.16248370 下对 `aarch64-linux-android` 与 `x86_64-linux-android` 是否都能编译通过。
2. 两个 ABI 的 `.so` 是否仍满足 16 KB 页对齐（新增静态库可能影响）。
3. 编译时长增加多少（当前 `rust` workflow 约 1m05s、`build` 约 7 分钟）。
4. `ureq` 的错误类型映射到 `NetdiskError::Network` 时，错误文本是否可能带出 URL（含 query 里的 `path`）——
   需要在实现里显式只取错误「类别」与 HTTP 状态码，不 `Display` 整个错误。

## 7. 批准前的边界

未获批前：**不新增 `ureq` 或任何 HTTP 客户端依赖**；可以继续做不依赖新库的工作
（传输接口的流式设计、现有代码整理、离线测试补强）。
