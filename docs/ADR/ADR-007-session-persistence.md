# ADR-007：会话持久化（Android Keystore + 不透明恢复字节）

- 状态：**已批准**（提案 2026-12-11，用户批准 2026-12-11）
- 决策范围：单 Provider、单账号（本轮只做坚果云）
- 相关：AGENTS.md 第 5、9、9.1、12 条；docs/SECURITY.md；ADR-004（JNA）；ADR-006（ureq 传输层）

## 1. 问题

当前会话只活在内存里：`AppController.session`、`ProviderUseCases.sessions`、
`NutstoreBackend.sessions` 三层都是内存表。进程一被杀（系统回收、手机重启、
事后清理后台），用户就得重新输入账号密码；坚果云还会因为重新登录而再次触发
人机验证。这是可用性问题，不是安全问题——但修复方式很容易变成安全问题，
所以必须先把边界写清楚。

## 2. 选项与取舍

### 选项 A：保存账号密码，启动时自动重新登录

直接把账号密码写进 SharedPreferences / Keystore，启动时再走一次登录。

- 否决理由 1：明文密码落盘是把「长期凭据」变成「永久凭据」，泄漏面最大。
- 否决理由 2：即使密码加密保存，重新登录仍然要重新取人机验证票据，
  每次冷启动都可能弹一次腾讯验证码——问题没有解决。
- 否决理由 3：每次启动都发一次 `loginV2`，在服务端看就是异常的高频登录。

### 选项 B：保存 cookie / 用 WebView 会话恢复

AGENTS.md 第 9 条明确禁止：不允许 cookie 提取、不允许网页会话复用。
而且坚果云官方 Android 客户端本身也不用 CookieStore（`connection/o.java` 是
无 cookie store 的 apache DefaultHttpClient），这条路既违规也没有协议依据。

### 选项 C（采用）：保存「一份可以重建会话的凭据」，加密落盘

把 `NutstoreCredentials { token, user_name, uid, machine_name }` 序列化成一段
不透明字节，交给 Android Keystore 加密后落盘；冷启动时解密、交给 Rust 重建会话，
Rust 只发一次 `getUserInfoV3` 验证凭据还有效，**不重发登录**。

采用的直接理由：

1. 不需要保存密码，泄漏面从「永久账号凭据」降到「一次性 token」。
2. 不重复登录，也就不会因为冷启动反复触发人机验证。
3. `machine_name` 必须一起保存——它参与 Authorization 前两段的 Base64
   （`nutstore_wire::authorization`），丢了就拼不出正确的请求头。

## 3. 决策

### 3.1 Rust 侧：导出/恢复是不透明字节

- `ProviderBackend` 新增两个方法，默认实现一律返回 `Unsupported`：
  - `export_session_secret(&SessionContext) -> Result<Vec<u8>, NetdiskError>`
  - `restore_session(&[u8]) -> Result<SessionContext, NetdiskError>`
  默认实现返回 `Unsupported` 是刻意的：没有可持久化凭据的 Provider（两个 Mock）
  必须显式拒绝，而不是被上层悄悄当成「支持但没数据」。
- 坚果云的实现：
  - 导出：`with_session` 取 `credentials` → `nutstore_resume::encode`。
  - 恢复：`nutstore_resume::decode` → `NutstoreCredentials` → `load_state`
    （只发一次 `getUserInfoV3`）→ `store_session`。
- 字节格式（`rust/core/src/nutstore_resume.rs`，大端）：

```text
magic    8B   "NDHRES01"
version  1B   1
count    1B   4
字段 ×4  len u32 + bytes（token / user_name / uid / machine_name）
crc32    4B   前面全部字节的 CRC-32（IEEE）
```

- 硬上限 `MAX_BLOB_BYTES = 8 KiB`。
- 任何不符合预期的输入（超长、过短、magic 错、版本或字段数错、CRC 不符、
  UTF-8 非法、读完后有剩余）统一返回
  `InvalidArgument { detail: "会话恢复数据已损坏，无法恢复" }`，**不回显输入内容**。

### 3.2 加密与完整性由 Android Keystore + AES-GCM 负责

上面的 CRC **不是**安全边界，只是尽早拒绝明显损坏（省一次解密）。真正的
防篡改靠 AES-GCM 的认证标签：密文被改一个字节，`doFinal` 直接抛异常。
因此规范上禁止把 CRC 当成完整性校验，也禁止在没有 GCM 校验的情况下把数据
交给 Rust。

### 3.3 Kotlin 侧：明文只活一次

- `SessionStore` 接口：`save / exists / load / clear`。
  - `exists` 只做文件存在性判断，用来在**主线程之外**决定是否显示「正在恢复」，
    避免先闪一下登录页。
- `KeystoreSessionStore`：
  - `AES/GCM/NoPadding`，密钥别名 `netdiskhub-session-v1`，256 位，密钥不可导出，
    只存在于 `AndroidKeyStore`。
  - `updateAAD(providerId)`：把密文绑定到 Provider，A 网盘的密文挪给 B 网盘用会解密失败。
  - 文件：`filesDir/session/<sanitized(providerId)>.bin`，内容 `iv(12) + ciphertext||tag`。
  - `save` 的 `finally` 里 `blob.fill(0)`；任何异常删文件并返回 false。
  - `load` 失败（标签不匹配、密钥被清、长度不足）删文件并返回 null。
- 只用 `javax.crypto` + `android.security.keystore`，**不新增依赖**
  （没有引入 `androidx.security:security-crypto`）。

### 3.4 错误分流：只有认证结论才删数据

| 错误 | 处理 |
| --- | --- |
| `AuthFailed`、`InvalidSession` | 服务端明确判定凭据作废 → 删除本地会话，回登录页 |
| `InvalidArgument`、`NotFound`、`Network`、`RateLimited`、`Internal` | **保留**本地会话，给出提示与「重试」 |
| Keystore/解密失败 | 本地不可恢复 → 删文件、当作没有会话；**不把损坏数据发给 Rust** |

这条规则的理由很直接：一次断网、一次限流、一次参数异常都不代表用户的 token 失效。
把「网络失败」当成「登录过期」会让自动恢复变成随机失效的功能。

### 3.5 启动恢复只跑一次，且与退出互斥

- `AppController.restoreNow()` 用 `restoreAttempted` 保证只执行一次
（`AppViewModel.init` 与 Activity 重建都会调它）。
- `generation: AtomicLong` 在登录成功与退出时自增；恢复请求带着发起时的
  `start` 值回来，若 `generation.get() != start`：
  - 把迟到的成功会话 `closeSession`（Rust 侧不留下无人认领的凭据）；
  - 不写回任何状态、不写回存储。
- 静默恢复失败后仍留在登录页，`restoreError` 与 `loginError` 是两个字段，
  手动登录不会被恢复提示干扰。

## 4. 不做什么

- 不保存明文密码，不保存验证码、ticket / randstr。
- 不持久化 `SessionHandle`（它只是本地句柄，不是凭据）。
- 不把 token 交给 Compose、不放进 `AppUiState`、不写日志。
- 不新建多账号存储（本轮单 Provider 单账号）。
- 不做周期刷新、后台自动重登、无限重试。

## 5. 后果

正面：

- 冷启动通常直接进目录，不再重新登录、不再反复触发人机验证。
- token 只在 Rust 内部与「加密后的文件」两处存在，Kotlin 全程只见到不透明 ByteArray。

代价与风险：

- 设备 root 或 Keystore 被破坏时，攻击者可解出该 token；这是持有 Keystore 的
  平台级风险，与「保存密码」相比仍然是更小的面（token 可被服务端吊销）。
- 用户换机器就要重新登录（密钥不可导出，属预期）。
- 解密失败要退化成「没有会话」，用户看到的是又一次手动登录，而不是崩溃。

## 6. 验证

- Rust：`nutstore_resume` 10 条编解码测试；`nutstore_backend` 4 条导出/恢复/
  损坏/失效测试（其中「损坏不得发请求」用 `request_count` 断言）。
- Kotlin JVM：`SessionRestoreTest` 11 条（恢复一次、网络失败保留、认证失败清除、
  非认证失败保留、保存失败如实提示、退出清空、恢复中退出丢弃迟到结果）。
- 真机仪器：`SessionStoreTest` 8 条（往返一致、磁盘无明文、篡改拒绝、截断拒绝、
  跨 Provider 拒绝、clear 幂等、路径穿越、缺失文件）。
- 仍未验证（必须在报告里如实标注）：真实坚果云 token 的恢复是否被服务端接受；
  进程被系统杀死后的恢复；真实 Keystore 在用户设备上的行为。

## 7. 变更记录

- 2026-12-11：用户批准立项；同日完成 Rust 与 Kotlin 实现并提交。
