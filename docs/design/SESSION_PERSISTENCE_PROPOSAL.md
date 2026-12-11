# 任务 B 方案：登录状态持久化与自动恢复（调查 + 设计，未实现）

- 状态：**方案待审查**，本文件不含生产代码改动，未新增依赖，未发送任何真实登录请求。
- 基准提交：`0a40538ea8b3ec0e29ad86ad532b877d5caac5b3`。
- 约束来源：`docs/SECURITY.md` §1（Keystore、Rust 侧不持有持久化 token）、`docs/ARCHITECTURE.md` §2（UniFFI 接口必须小且通用）、`AGENTS.md` 第 9 条（禁 WebView 登录 / cookie 提取）。

---

## 1. 结论先行

可行，而且**不需要改动 Provider 协议、不需要新增依赖、不需要把 token 变成 Kotlin 里的明文字符串**。

核心做法是给 UniFFI 加**两个新方法**，传的是**不透明字节串（resume blob）**：

```
fun resumeBlob(session: Session): ByteArray        // Rust → 一段不透明字节
fun restoreSession(blob: ByteArray): Session       // 字节 → Rust 内部会话
```

Kotlin 只做两件事：把 ByteArray 用 Android Keystore 里的 AES-GCM 密钥加密后写私有目录；下次启动读回、解密、交回 Rust。**Kotlin 从不解析 blob，也从不把 token 当字符串持有。**

---

## 2. 当前登录生命周期（现状，含代码位置）

```
用户点「登录」
   │  AppController.login()                          ui/AppController.kt:65
   ▼
submit → performLogin(account, password)             ui/AppController.kt:260
   │  gateway.openSession(providerId, AuthInput.Password)   usecase/ProviderGateway.kt
   ▼
ProviderUseCases.openSession → clientFor(providerId) → NetdiskClient(providerId, env)
   │                                                  usecase/ProviderUseCases.kt:227
   ▼
Rust: NetdiskClient::connect → NutstoreBackend::connect   ffi.rs:186 / nutstore_backend.rs
   │  NutstoreAuth::connect_with_password → 取票据 → loginV2 → getUserInfoV3
   ▼
SessionState { credentials(token), info, sandbox }    nutstore_backend.rs:37-41
   │  store_session → sessions: Mutex<BTreeMap<String, SessionState>>
   ▼  mint_session_id → "nutstore-1"
SessionContext { id }  ──UniFFI──▶  Session（不透明）  ──▶  SessionHandle("kh-1")
   │                                                  usecase/ProviderUseCases.kt remember()
   ▼
AppController.session = handle（**仅内存**）             ui/AppController.kt:34, 313
```

**进程结束 → 全部丢失**：`AppController.session`、`ProviderUseCases.sessions`、`NutstoreBackend.sessions` 三者都只在内存。全仓没有 token 持久化代码，也没有 Keystore 使用。

退出登录（`AppController.logout()`，`AppController.kt:209-219`）：置空 `session`、`AppUiState()` 重置、`gateway.closeSession(handle)` 关 Rust 会话 —— 没有任何持久化需要清理（因为本来就没有）。

---

## 3. 目标登录生命周期

### 3.1 首次登录（新增第 ⑤ 步）

```
① 用户点登录 → ② Rust 登录成功 → ③ store_session 返回 Session
④ onLoginSuccess(handle)（已有，不改）
⑤ **submit { blob = gateway.resumeBlob(handle); sessionStore.save(providerId, blob) }**  ← 新增
```

### 3.2 进程重启 / App 冷启

```
AppViewModel.Factory.create()
   │  AppController(...) 构造完成后，init 里调用一次 controller.restore()   ← 新增（唯一入口）
   ▼
restore():  blob = sessionStore.load(MVP_PROVIDER_ID)
   │
   ├─ 无 blob ──▶ 保持登录页（不显示任何"恢复中"痕迹）
   │
   └─ 有 blob ──▶ uiState.restoringSession = true
            submit { gateway.restoreSession(providerId, blob) }
              │
              ├─ Success(handle)      → onLoginSuccess(handle)，**不再重复 save**（blob 未变）
              ├─ Failure(NETWORK)     → 保留 blob；restoringSession=false；登录页 + 提示「网络不可用，无法恢复上次登录」+「重试恢复」
              ├─ Failure(INVALID_SESSION / AUTH_FAILED) → **清除 blob**；登录页 + 提示「登录已过期，请重新登录」
              └─ Failure(其他)        → 保留 blob；登录页 + 普通错误提示（不清理，避免一次解析异常毁掉凭据）
```

### 3.3 主动退出

```
logout(): 关会话（已有）→ **sessionStore.clear(providerId)**  ← 新增
```

### 3.4 运行中会话失效

已有路径：任一次列表/下载调用返回 `ErrorKind.INVALID_SESSION`。本轮只追加一步：识别到该错误时 `sessionStore.clear(providerId)` 并回到登录页（现有代码只在列表区显示错误，不清会话 —— 这一处需要改，见 §5.4）。

---

## 4. 当前缺失的接口与数据链

| # | 缺失项 | 现状 | 后果 |
|---|---|---|---|
| 1 | 导出可恢复凭据 | `ffi.rs` 只有 `connect` / `connect_with_challenge`；`NutstoreCredentials` 不跨 FFI | Kotlin 拿不到任何可持久化的东西 |
| 2 | 从凭据重建会话 | `load_state(credentials)` 存在但只在 `connect` 内部用（`nutstore_backend.rs:500`），**没有对外入口** | 进程重启后无法重建 |
| 3 | 持久化存储 | 无 `SessionStore`、无 Keystore 代码 | 无处落盘 |
| 4 | 启动恢复触发点 | `AppViewModel.Factory.create()` 只装配对象（`AppViewModel.kt`） | 冷启后停在登录页 |
| 5 | 恢复态 UI | `AppUiState` 没有 `restoringSession` 字段 | 恢复期间会闪一下登录页 |
| 6 | 网关方法 | `ProviderGateway` 只有 8 个方法，无恢复相关 | UseCase 层无法被调用 |
| 7 | 失效清理 | `applyListFailure` 只显示错误，不清会话 | 失效凭据会被反复重试 |

---

## 5. 推荐的最小改动方案

### 5.1 Rust：接口只加两个方法，blob 不透明

`rust/core/src/provider.rs` 的 `ProviderBackend` trait 增加两个**带默认实现**的方法（默认返回 `Unsupported`，这样不影响任何现有 Provider，也符合「不假装支持」的一贯做法）：

```rust
fn resume_blob(&self, _session: &SessionContext) -> Result<Vec<u8>, NetdiskError> {
    Err(NetdiskError::Unsupported { detail: "该 Provider 不支持会话恢复".to_string() })
}
fn restore_session(&self, _blob: &[u8]) -> Result<SessionContext, NetdiskError> {
    Err(NetdiskError::Unsupported { detail: "该 Provider 不支持会话恢复".to_string() })
}
```

`ffi.rs` 的 `NetdiskClient` 增加：

```rust
pub fn resume_blob(&self, session: &Session) -> Result<Vec<u8>, NetdiskError>;
pub fn restore_session(&self, blob: Vec<u8>) -> Result<Arc<Session>, NetdiskError>;
```

`nutstore_backend.rs` 的实现（全部复用已有代码，无新协议）：

```rust
fn resume_blob(&self, session: &SessionContext) -> Result<Vec<u8>, NetdiskError> {
    let state = self.with_session(session, |s| Ok(s.credentials.clone()))?;   // 已有 with_session
    Ok(nutstore_resume::encode(&state))                                        // 新增小模块
}
fn restore_session(&self, blob: &[u8]) -> Result<SessionContext, NetdiskError> {
    let credentials = nutstore_resume::decode(blob)?;
    let state = self.load_state(&credentials)?;   // 已有的 load_state（fetch_user_info + default_sandbox）
    self.store_session(state)
}
```

**新增文件 `rust/core/src/nutstore_resume.rs`**（纯序列化，可完整单测）：

| 项 | 设计 |
|---|---|
| 格式 | `magic(6 字节) | version(1) | crc32(4) | 字段数(1) | 每字段 { u16 长度 + UTF-8 字节 }` |
| 字段顺序 | `token`, `user_name`, `uid`, `machine_name`（**machine_name 必须在内**：它参与 Authorization 前两段 Base64） |
| 拒绝条件 | magic 不符 / version 未知 / 长度越界 / CRC 不符 / 字段数不符 / 任一字段为空 → `InvalidArgument{detail:"会话恢复数据已损坏"}`，**不回显内容** |
| 大小上限 | 总长 ≤ 8 KiB（token 实际几百字节，留足冗余） |
| 日志 | 只记 `blob_len`，不记内容 |

### 5.2 为什么用不透明字节而不是导出字段

| 方案 | 违反的安全边界 |
|---|---|
| 导出 `{token, userName, uid, machineName}` 结构体 | token 成为 Kotlin 里的 `String`，可被误放进 `AppUiState`、`toString()`、日志、Compose 参数 |
| 直接用 `SessionHandle` 当凭据 | 它是内存句柄（`"kh-1"`），跨进程无意义 —— 用户明确禁止 |
| **不透明 blob（推荐）** | Kotlin 只持有 `ByteArray`，既不能当字符串打印出语义，也不进 UI；`AppUiState` 完全不需要 token 字段 |

### 5.3 Kotlin：Keystore 存储（不新增依赖）

新增 `app/src/main/kotlin/com/netdiskhub/app/data/SessionStore.kt`：

```kotlin
interface SessionStore {
    fun load(providerId: String): ByteArray?
    fun save(providerId: String, blob: ByteArray)
    fun clear(providerId: String)
}
```

新增 `data/KeystoreSessionStore.kt`：

| 项 | 设计 |
|---|---|
| 密钥 | `KeyStore.getInstance("AndroidKeyStore")` + `KeyGenParameterSpec.Builder("netdiskhub-session-v1", PURPOSE_ENCRYPT or PURPOSE_DECRYPT).setBlockModes(GCM).setEncryptionPaddings(NO_PADDING).setKeySize(256).build()`；首次使用时生成，之后复用 |
| 存储位置 | `context.filesDir/session/<providerId>.bin`（App 私有目录，不需要外部权限） |
| 密文格式 | `iv(12 字节) | ciphertext+tag`（GCM 自带 16 字节 tag） |
| 附加认证 | GCM 的 AAD 用 `providerId`，防止把 A 网盘的 blob 挪给 B 网盘用 |
| 读取失败 | 文件缺失 → null；解密异常（密钥失效 / 文件损坏）→ **删除文件并返回 null**，不抛给 UI |
| 卸载 | 随 App 私有目录与 Keystore 条目一起消失，符合 `SECURITY.md` §1「卸载即失效」 |
| 日志 | 不打印 blob、不打印文件路径之外的信息；异常只记类型 |

**依赖确认**：`javax.crypto`、`android.security.keystore` 全是平台 API（minSdk 31 已满足 GCM + `KeyGenParameterSpec` 要求），**不需要 `androidx.security:security-crypto`**，因此不触发新依赖审批。

### 5.4 Kotlin：网关与 UseCase 扩充（2 个方法）

| 文件 | 改动 |
|---|---|
| `usecase/ProviderUseCases.kt` | 新增 `resumeBlob(handle): UseCaseResult<ByteArray>`（`client.resumeBlob(session)`）、`restoreSession(providerId, blob): UseCaseResult<SessionHandle>`（`clientFor(providerId)` → `client.restoreSession(blob)` → 复用现有 `remember()`） |
| `usecase/ProviderGateway.kt` | 接口同步加这两个方法（**这是接缝从 8 个方法扩到 10 个**，与上次 `openSessionWithChallenge` 同一性质） |
| `usecase/UseCaseProviderGateway.kt` | 纯透传 |
| `ui/AppUiState.kt` | 新增 `restoringSession: Boolean = false`（不放 token、不放 blob） |
| `ui/AppController.kt` | 构造参数加 `sessionStore: SessionStore`；新增 `restore()`（带 `AtomicBoolean restoreStarted` 保证只跑一次）；`onLoginSuccess` 增加可选 `persist: Boolean = true` 并在其内 submit 保存；`logout()` 内 `sessionStore.clear`；`applyListFailure` 遇到 `INVALID_SESSION` 时清 blob |
| `ui/AppViewModel.kt` | `init { controller.observe {...}; controller.restore() }`；`Factory.create` 里 `KeystoreSessionStore(application)` 注入 |
| `ui/NetdiskHubApp.kt` | `when` 增加首支 `state.restoringSession -> RestorePanel(重试/取消)`；登录页底部在 `restoreError != null` 时显示提示条 |

**关键：恢复只触发一次。** `restore()` 在 ViewModel 的 `init` 里调用，不在任何 `@Composable` 或 `LaunchedEffect` 里；再加 `AtomicBoolean` 双保险。Compose 重组不会再次进入构造，也就不会重复请求。

### 5.5 错误分流表

| 场景 | Rust 返回 | Kotlin 处理 | blob |
|---|---|---|---|
| 首次登录成功 | Ok(Session) | onLoginSuccess + 保存 blob | 写入 |
| 冷启恢复成功 | Ok(Session) | onLoginSuccess（不再写 blob） | 保留 |
| 冷启时无网络 | `Network` | 显示「网络不可用，无法恢复上次登录」+ 重试 | **保留** |
| 冷启时 token 过期 | `InvalidSession` | 清 blob + 「登录已过期，请重新登录」 | 清除 |
| 冷启时账号异常 | `AuthFailed` | 同上 | 清除 |
| blob 损坏 / 版本不符 | `InvalidArgument` | 清 blob + 静默回登录页（不吓用户） | 清除 |
| Provider 不支持恢复 | `Unsupported` | 清 blob + 回登录页 | 清除 |
| 运行中列表返回 InvalidSession | `InvalidSession` | 清 blob + 关会话 + 回登录页 + 提示 | 清除 |
| 运行中网络错误 | `Network` | 仅列表区显示错误（现状不变） | **保留** |
| 用户主动退出 | — | 关会话 + 清 blob | 清除 |

**"网络故障 ≠ 登录过期"** 就落在最后一列：只有 `InvalidSession` / `AuthFailed` / `InvalidArgument` 清 blob，`Network` 一律保留。

---

## 6. 涉及文件清单

### 6.1 Rust（5 改 1 新）

| 文件 | 改动 |
|---|---|
| `rust/core/src/nutstore_resume.rs` | **新增**：`encode(&NutstoreCredentials) -> Vec<u8>` / `decode(&[u8]) -> Result<NutstoreCredentials, NetdiskError>` + 单测 |
| `rust/core/src/lib.rs` | 加 `pub mod nutstore_resume;` |
| `rust/core/src/provider.rs` | trait 增加 `resume_blob` / `restore_session`（默认 `Unsupported`） |
| `rust/core/src/nutstore_backend.rs` | 实现这两个方法（复用 `with_session` / `load_state` / `store_session`） |
| `rust/core/src/ffi.rs` | `NetdiskClient` 增加 `resume_blob` / `restore_session` 两个 `#[uniffi::export]` |
| `rust/core/src/mock_alpha.rs`、`mock_beta.rs` | 实现这两个方法（内存会话 id 往返），让 JVM/仪器测试能在无网络下跑通全链路 |

### 6.2 Kotlin（2 新 7 改）

| 文件 | 改动 |
|---|---|
| `data/SessionStore.kt` | **新增** 接口 |
| `data/KeystoreSessionStore.kt` | **新增** Keystore 实现 |
| `usecase/ProviderUseCases.kt` | +2 方法 |
| `usecase/ProviderGateway.kt` | +2 方法 |
| `usecase/UseCaseProviderGateway.kt` | 透传 |
| `ui/AppController.kt` | +`restore()`、+保存/清理、+失效清理 |
| `ui/AppViewModel.kt` | init 调用 restore、Factory 注入 store |
| `ui/AppUiState.kt` | +`restoringSession`、+`restoreError` |
| `ui/NetdiskHubApp.kt` | 恢复中面板 + 登录页提示条 |

### 6.3 文档与门禁

`docs/TASKS.md`（新任务卡）、`docs/SECURITY.md`（§1 补充 blob 存储细节）、`docs/ARCHITECTURE.md`（§4 补会话恢复数据流）、`docs/PROVIDERS.md`（各 Provider 恢复能力支持表）、`CHANGELOG.md`、`docs/ADR/ADR-007-session-resume.md`、`scripts/verify-rust-tests.py`（MIN_PASSED）、`scripts/verify-jvm-tests.py`（MIN_TESTS + 用例名）。

---

## 7. 安全风险与测试方案

### 7.1 风险表

| # | 风险 | 缓解 | 残余 |
|---|---|---|---|
| S1 | token 落盘后被 root 设备读出 | Keystore 生成的 AES-256 密钥不可导出，密文单独无用 | 已 root 且能注入进程的设备无法防护（个人自用，接受） |
| S2 | blob 被挪用到其它 Provider | GCM 的 AAD 绑定 `providerId` | 低 |
| S3 | 日志/异常带出 token | blob 只以 `ByteArray` 存在；`SessionStore` 不实现 `toString`；Rust `Debug` 已只打 `token_len` | 低 |
| S4 | 备份把密文带到别的设备 | `allowBackup=false`（`AndroidManifest.xml` 已设） | 低 |
| S5 | 恢复循环（每次冷启都失败重试） | `restore()` 只跑一次；失败后必须用户点「重试」 | 低 |
| S6 | 用户退出后仍能恢复 | `logout()` 同步 `clear`，且 `clear` 在关会话之前 | 低 |
| S7 | 恢复期间用户已经在输密码 | `restoringSession` 显示独立面板，登录表单在恢复结束前不可提交 | 低 |
| S8 | 多账号（未来）互相覆盖 | 文件名按 `providerId`，`load/save/clear` 都带 providerId | 中：当前 MVP 单账号单 Provider，多账号需再设计 |

### 7.2 测试方案（全部走 CI，不在本机跑）

**Rust 单测（新增约 10 条）**

1. `encode`/`decode` 往返相等。
2. magic 错误 → `InvalidArgument`，且 `detail` 不含任何字段内容。
3. version 未知 → 拒绝。
4. 长度截断 → 拒绝（不 panic、不越界）。
5. CRC 不符 → 拒绝。
6. 字段为空 → 拒绝。
7. 超过 8 KiB → 拒绝。
8. `mock_alpha`：`resume_blob` → `restore_session` 得到等价会话，`list` 可用。
9. `nutstore`：`restore_session` 只发 1 次 `getUserInfoV3`（`RecordingTransport` 断言请求数），不重发登录。
10. `restore_session` 遇到 token 失效响应 → `InvalidSession`。

**JVM 单测（新增约 12 条）**

11. 无 blob 启动：不发恢复调用、停在登录页。
12. 有 blob 且恢复成功：进入列表、`restoringSession` 落回 false、不再二次保存。
13. 有 blob 但 `Network`：**blob 仍在**、显示重试入口。
14. 有 blob 但 `InvalidSession`：**blob 被清除**、回登录页。
15. 登录成功后写入 blob（断言 `FakeSessionStore` 记录）。
16. 主动退出清 blob。
17. 运行中列表返回 InvalidSession → 清 blob + 回登录页。
18. `restore()` 重复调用只执行一次。
19. 恢复中登录表单不可提交。
20. `AppUiState` 无 token 字段（源码级断言：`AppUiState` 的 `toString()` 不含测试 token 字面量）。
21. `KeystoreSessionStore` 的 filename 规则（纯函数 `sessionFilePath(providerId)` 可测）。
22. 未知 Provider 的 blob 不被接受。

**仪器测试（新增约 4 条）**

23. 真机 Keystore 往返：save → load 得到同一 blob。
24. 篡改密文文件 → `load` 返回 null 且文件被删除。
25. `clear` 之后 `load` 返回 null。
26. 写入后直接读文件字节，**断言不包含明文 token 片段**（证明真的加密了）。

### 7.3 不需要做的事（明确列出，避免被当成漏项）

- 不做跨设备同步（`SECURITY.md` §1 明确不做）。
- 不做 token 刷新（坚果云静态证据里没有 refresh 协议；过期即重新登录）。
- 不把密码存进任何地方（只存 Rust 登录后返回的会话 blob）。
- 不存验证码与人机验证票据（`pendingChallenge` 保持仅内存）。

---

## 8. 是否需要 ADR

**需要，建议 ADR-007「会话持久化与冷启恢复」**。理由（按 `AGENTS.md` 第 3 条与 `SCOPE.md` §3）：

1. 扩充 UniFFI 对外接口面（新增 2 个导出方法），属于 `ARCHITECTURE.md` §2 的接口变更。
2. 新增跨进程持久化数据（密文文件 + Keystore 密钥条目），属于安全边界变更。
3. 引入"启动即自动发一次网络请求"的新行为 —— 这是对既有硬约束「只有用户主动点击才发请求」的一次**受控松绑**，必须显式记录并限定条件。

ADR 需要写清的三条边界：

- 自动恢复**只在存在有效 blob 时**发起，且只发 1 次 `getUserInfoV3`（不重发登录、不带密码）。
- 恢复请求失败不得删除 blob，除非错误属于 `InvalidSession` / `AuthFailed` / `InvalidArgument`。
- blob 视为凭据：不进日志、不进 `AppUiState`、不进 `Intent`、不进 `savedInstanceState`。

---

## 9. 后续实现任务拆分与验收标准

### T-207-a Rust 侧（约半天）

| 项 | 验收 |
|---|---|
| 新增 `nutstore_resume.rs` | encode/decode + 8 条单测全绿（含截断、CRC、超长） |
| trait 默认实现 | 现有 3 个 Provider 编译通过，默认 `Unsupported` |
| `nutstore` 与两个 Mock 实现 | 往返单测全绿；`restore_session` 不重发登录 |
| FFI 新增 2 方法 | 生成的 Kotlin 绑定出现 `resumeBlob` / `restoreSession` |
| CI | `rust` workflow 全绿；CRAP 无新增超标 |

### T-207-b Kotlin 存储与网关（约半天）

| 项 | 验收 |
|---|---|
| `SessionStore` + `KeystoreSessionStore` | 仪器测试 4 条全绿；密文不含明文 token |
| 网关 +2 方法 | JVM 假实现同步更新；现有 147 条 JVM 用例不回归 |
| CI | `test` workflow 全绿 |

### T-207-c 恢复流程与 UI（约半天）

| 项 | 验收 |
|---|---|
| `AppController.restore()` | 12 条 JVM 用例全绿（含 Network 保留 / InvalidSession 清除） |
| `restoringSession` 面板 | 截图 1 张；恢复中不可提交登录 |
| `logout` 清理 | 退出后重启不自动登录（仪器测试可验） |
| CI | `build`（含仪器）+ `quality-gate` 全绿 |

### T-207-d 真机验收（**必须由用户执行**）

| 步骤 | 期望 |
|---|---|
1. 安装新 APK，登录坚果云 | 进入文件列表 |
2. 从最近任务划掉 App，重新打开 | **直接进入文件列表**，不再要求输密码 |
3. 手机重启后打开 | 同上 |
4. 关掉 Wi-Fi 与移动网络后打开 | 显示「网络不可用，无法恢复上次登录」+ 重试；**联网后重试成功** |
5. 点退出登录 | 回到登录页 |
6. 再次冷启 | 停在登录页（blob 已清） |
7. 在坚果云网页端退出所有设备后冷启 | 提示「登录已过期」并回登录页 |

### 里程碑门禁

- 三个子任务的 CI 全部通过前，`docs/TASKS.md` 里状态只能是「进行中」。
- 真机 7 步未走完，不得声称「自动登录已可用」。

---

## 10. 需要用户先决定的三件事

| # | 问题 | 影响 |
|---|---|---|
| B-1 | 是否接受「冷启动时有 blob 就自动发 1 次 `getUserInfoV3`」这条例外？ | 不接受则只能做「启动后点一下继续」的半自动恢复 |
| B-2 | 恢复期间的表现：独立「正在恢复」面板，还是直接显示登录页并后台静默恢复？ | 面板更诚实，静默更快但失败时更困惑 |
| B-3 | 多账号是否现在就纳入（blob 按 providerId 存，多账号需再按 accountId）？ | 纳入会扩大范围；建议本任务只做单 Provider 单账号 |

以上三项不影响方案本身的可行性，只影响实现范围。
