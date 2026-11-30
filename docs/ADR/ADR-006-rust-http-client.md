# ADR-006：Rust 侧生产 HTTP 传输层选型

- 状态：**已批准**（提案 2026-11-29，用户批准 2026-11-30）
- 提案原文（第 1–7 节）原样保留；第 8 节记录批准后已发生的实施结果。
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

## 8. 实施结果（批准后落地，2026-11-30）

> 本节由实施者填写，只记录**已经发生**的事实。第 6 节的四项未验证事项在 CI 跑通前继续标注为待验证。

### 8.1 依赖锁定

| 包 | 版本 | 来源 |
|---|---|---|
| ureq | 3.5.2 | `rust/core/Cargo.toml` 显式 `=3.5.2`，`default-features = false`，`features = ["rustls", "gzip"]` |
| rustls | 0.23.46 | ureq 的 rustls feature 传递依赖 |
| ring | 0.17.14 | ureq 的 `_ring` feature 传递依赖（TLS 实现） |
| webpki-roots | 1.0.12 | ureq 的 `rustls-webpki-roots` feature 传递依赖 |
| rcgen | 0.14.10 | 仅 `[dev-dependencies]`，生产产物不含 |

`Cargo.lock` 一并提交，所有 Cargo 命令带 `--locked`。

### 8.2 实际生效的传输层配置

源码：`rust/core/src/ureq_transport.rs`（`UreqTransport::build`）

| 项 | 取值 | 对应要求 |
|---|---|---|
| `https_only` | `true` | 仅 HTTPS，明文请求在建立连接前即被拒 |
| `disable_verification` | `false`（无任何可关闭它的入口） | 证书校验恒定开启 |
| 信任根 | `RootCerts::WebPki`（内置根证书） | 不依赖系统/用户 CA，抓包根证书无法冒充服务端 |
| `max_redirects` | `0` + `max_redirects_will_error` | 不跟随重定向；3xx 由本项目映射为错误，绝不当成功 |
| `redirect_auth_headers` | `Never` | Authorization 不会流向任何跳转目标 |
| `proxy` | `None` | 不读环境代理变量 |
| `http_status_as_error` | `false` | 4xx/5xx 以响应原样交给 Adapter 解析错误信封（含 304 语义） |
| 超时 | resolve 10s / connect 20s / send_request 30s / send_body 600s / recv_response 60s / recv_body 600s / global 默认不设 | 每个阶段都有明确上限 |
| 元数据响应体上限 | 8 MiB（`MAX_METADATA_BODY`） | 列目录、getUserInfo、登录响应 |
| 下载错误体上限 | 8 KiB（`http::MAX_ERROR_BODY`） | 失败响应只留前 8 KiB 供映射业务码 |

### 8.3 错误映射口径

**只按错误种类给固定中文文案，不拼接 ureq 的 Display。** ureq 的 `RequireHttpsOnly`、`BadUri`、`ConnectProxyFailed` 等变体的 Display 都带完整 URL（可能含 query 里的 path 与签名参数），一律丢弃。

io 层错误按 `ErrorKind` 分类（`classify_io_error`）：`InvalidData` → TLS 握手失败或证书校验不通过；`TimedOut`/`WouldBlock` → 请求超时；`ConnectionRefused` → 无法建立连接；`UnexpectedEof`/`ConnectionAborted`/`ConnectionReset` → 连接在传输完成前关闭；其余 → 网络请求失败。

### 8.4 本地回环 HTTPS 测试（已实测）

`rust/core/src/ureq_transport/tests.rs`，23 个用例，用 rcgen 现场签发 CA 与服务端证书、rustls 起本机回环服务端，**不访问任何真实域名**。

| 要求 | 用例 |
|---|---|
| 普通 HTTP 被拒 | `plain_http_is_rejected_before_any_connection` |
| 证书校验成功 | `trusted_root_completes_a_request` |
| 证书校验失败 | `untrusted_certificate_fails_verification`、`empty_trust_store_never_means_trust_everything` |
| 重定向不跟随 | `redirect_is_reported_and_never_followed`、`redirect_on_download_is_reported`（断言服务端只收到 1 个请求） |
| 超时 | `slow_response_header_times_out` |
| HTTP 错误状态保留 | `error_status_is_preserved_for_the_adapter`（4xx/5xx 不当网络错误） |
| 元数据超上限 | `metadata_body_over_limit_stops_reading` |
| 下载超额 / 截断 / 写盘失败 | `download_over_limit_is_reported_before_writing`、`download_truncated_body_is_reported`、`download_write_failure_is_reported` |
| 大文件流式上传 | `upload_streams_file_body_with_content_length`（3 MiB，服务端校验 Content-Length 等于文件大小，非 chunked） |
| 流式下载不整块入内存 | `download_is_streamed_in_bounded_chunks`（1 MiB 响应，每次 write ≤ 64 KiB） |
| 错误与日志不泄漏敏感值 | `errors_never_leak_headers_paths_or_hosts`、`display_of_a_transport_error_has_no_request_details` |

本机结果：`cargo test --workspace --locked` → **150 passed / 0 failed**（既有 127 + 新增 23）。

### 8.5 仍未验证的事项

1. 第 6 节的四项（ring 的 NDK 交叉编译、16 KB 对齐、编译时长、APK 体积）**必须等 CI 结果**，本机 host 测试通过不代表 Android 可构建。
2. 真实坚果云服务端是否接受本传输层发出的请求——本任务书禁止发起任何真实请求，此项**从未验证**。
3. `pup=1` 覆盖上传语义与 Range 续传是否被服务端接受——仍为 `Unsupported`，本次未放开。

