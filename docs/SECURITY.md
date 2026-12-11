# 安全（SECURITY）

- 状态：草案 v0.1
- 产出任务：T-001
- 最后更新：2026-12-11（新增第 7 节会话持久化）

## 1. token 本地存储

**方案：Android Keystore。**

- 由 Kotlin 侧封装读写，**Rust 侧不持有持久化 token**
- 使用 Keystore 支持的加密能力（如 AES 密钥存 Keystore，密文存私有存储）
- token 不落明文到 SharedPreferences / 普通文件 / 日志
- 不使用第三方向导库（属新增依赖，需 ADR）
- 卸载 App 即失效，不做跨设备同步

## 2. 日志脱敏规则

必须脱敏的字段（**用固定占位替换，不截断保留片段**）：

| 类别 | 字段 | 处理 |
|---|---|---|
| 凭据 | token、access_token、refresh_token、session、cookie、authorization | `<REDACTED>` |
| 密码 | password、passwd、pwd、pin | `<REDACTED>` |
| 验证码 | sms_code、captcha、otp | `<REDACTED>` |
| 账号 | 手机号、邮箱、UID | 中间打码：`137****6789` |
| 设备 | IMEI、Android ID、MAC、序列号、GAID | `<REDACTED>` |
| 路径 | 本地绝对路径 | 只保留相对文件名 |
| 链接 | 含签名的下载/上传 URL | 去掉 query 中的签名字段 |

规则：

1. 脱敏在**写入日志之前**执行，不是事后过滤
2. 日志脱敏默认开启，MVP 不允许关闭
3. 网络请求日志只记 method + 去参路径 + 状态码 + 耗时
4. 禁止在异常堆栈里带出请求体

## 3. 凭据不进仓库、不进 agent 上下文

- `reverse/` 在 .gitignore，不进 Git
- `*.cookie` / `*.token` / `.env` 在 .gitignore
- 真实账号、token、cookie 一律不提交
- **不把真实凭据贴进 agent 对话上下文**
- 不把真实抓包原样放进 docs/

## 4. 测试用 mock 或脱敏样本

- 单元测试用 mock，不打真实接口
- 契约测试用固定响应样本，样本必须先脱敏
- 脱敏样本放 `docs/evidence/`（不进 `raw/`）
- 需要真实响应的探索性测试，在 `docs/evidence/raw/`（已 gitignore）进行，
  结果必须脱敏后才能引用

## 5. 登录方式安全约束

登录必须是 APP 内原生登录（详见 PROJECT_CHARTER.md「登录方式」）。
禁止 OAuth、WebView 抓 cookie、手动粘贴 token、网页端会话复用。
这类方案不仅功能不合格，也会把凭据暴露在不可控的中间层。

## 6. 公开仓库 CI 安全

仓库为公开仓库，Actions 日志和 artifact 默认对所有人可见。

硬约束：
1. CI 日志中不得出现真实 token / cookie / 账号 / 手机号
2. 测试数据必须是脱敏样本，不得含真实用户信息
3. 必须使用真实凭据的 step，凭据走 GitHub Secrets，且该 step 日志显式屏蔽输出
4. artifact 上传前检查：APK 不得打包真实凭据，测试报告不得含敏感字符串
5. docs/evidence/ 下的索引文件：涉及密钥时只写来源定位，不写密钥值本身

CI workflow 审查清单（T-002e 搭建时逐条核对）：
- [ ] 所有 secrets 通过 `${{ secrets.XXX }}` 引用，无硬编码
- [ ] 日志中无 echo 敏感变量
- [ ] artifact 上传前有脱敏检查步骤
- [ ] 测试 mock 数据已脱敏
- [ ] commit message 无"破解 / 绕过 / 封堵"类描述

## 7. 会话持久化（ADR-007，2026-12-11）

第 1 节写了 token 存 Android Keystore，但此前只存在内存，进程一死就没了。ADR-007 把这条要求真正落地，边界如下。

### 7.1 存的是什么

存的是 Rust 导出的不透明字节（nutstore_resume::encode 的产物），不是 token 本身的可读形态，也不是 SessionHandle。字节里包含 token / user_name / uid / machine_name —— machine_name 必须一起存，否则拼不出 Authorization 前两段。

```text
magic 8B + version 1B + count 1B + (len u32 + bytes) x 4 + crc32 4B
```

CRC 不是安全边界，只用于尽早拒绝明显损坏；防篡改靠 AES-GCM 认证标签。Kotlin 侧任何解密失败都按「本地不可恢复」处理：删文件、当作没有会话，绝不把损坏数据交给 Rust。

### 7.2 怎么加密

| 项 | 取值 |
|---|---|
| 算法 | AES/GCM/NoPadding |
| 密钥 | AndroidKeyStore，别名 netdiskhub-session-v1，256 位，不可导出 |
| IV | 每次加密随机 12 字节，存于文件头 |
| 认证标签 | 128 位，跟在密文尾部 |
| AAD | providerId（把密文绑定到 Provider，跨 Provider 挪文件必然解密失败） |
| 文件 | filesDir/session/<sanitized(providerId)>.bin |
| 明文生命周期 | save 先 copyOf 出一份内部副本，finally 里抹掉副本；调用方的数组保持有效，避免被存储层悄悄清空 |

不新增依赖：只用 javax.crypto 与 android.security.keystore，没有引入 androidx.security:security-crypto。

### 7.3 什么时候删

| 触发 | 动作 |
|---|---|
| 用户主动退出登录 | 立即删除 |
| 服务端明确返回 AuthFailed / InvalidSession | 删除，回登录页 |
| Network / RateLimited / InvalidArgument / NotFound / Internal | 保留，给提示与「重试」 |
| Keystore 解密失败 / 标签校验失败 / 文件长度不足 | 删除坏文件，按无会话处理 |

第 3 条是这条设计的关键：一次断网不代表 token 失效，把网络错误当登录过期会让自动恢复变成随机失效的功能。

### 7.4 不进哪些地方

- 不进 AppUiState、不进 Compose 参数、不进日志与异常文案。
- 不进测试报告与 GitHub：仪器测试用的是自己生成的假字节，不是真实凭据。
- 不进 SessionHandle：句柄只是本地索引，不是凭据。

### 7.5 仍未验证

- 真实坚果云 token 恢复是否被服务端接受（同理：getUserInfoV3 是否是充分的存活判定）。
- 真实设备上的 Keystore 行为（模拟器与 CI 与用户手机可能不同，尤其是密钥被系统清除时）。
- 进程被系统杀死后 Android 是否会重新走 AppViewModel.init。