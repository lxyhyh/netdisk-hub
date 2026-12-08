# Provider 客户端环境审计模板（v1.0）

> 依据：AGENTS.md 第 13 条（2026-12-09 新增）。任何新 Provider 在写生产网络协议代码之前，
> 必须先把官方 Android 客户端的运行环境审计写进本模板的实例章节；审计未完成的 Provider
> 状态只能是「待审计」，不得在 PROVIDERS.md 里标为环境复刻完成。

## 0. 使用说明

### 0.1 为什么要单独审计环境

只复刻 JSON 字段不等于复刻客户端。服务端看到的是一整个请求：UA、语言、设备标识、
请求顺序、HTTP 客户端行为、TLS 参数。任何一项与官方客户端不一致，都可能被识别成
「不像官方 App 的客户端」，进而触发人机验证、风控或直接拒绝。

### 0.2 硬性规矩

1. 每条结论必须带来源定位（`文件:行号` 或 `类#方法`），否则不写。
2. 可信度只能三档：**已验证**（静态代码或实测可复现）/ **推测**（有间接证据）/ **待确认**（无证据）。
3. 「未发现」必须写搜索方式（grep 表达式、搜索范围），不能只写一句没有。
4. 不得用「看起来一样」代替证据。字段同形不代表同源。
5. 不得把本项目的版本号、包名、标识当成官方值。
6. 不得跨 Provider 复用设备标识生成算法；算法相似也要各自取证。

### 0.3 与其它文档的关系

| 文档 | 关系 |
| --- | --- |
| `docs/evidence/index-<网盘名>.md` | 单网盘反编译索引，本模板的实例章节引用它，不重复抄接口清单 |
| `docs/evidence/index-template.md` | 反编译索引模板；本模板是其第 1 节的展开 |
| `docs/PROVIDERS.md` | 记录各 Provider 的环境审计状态（待审计 / 审计中 / 已审计） |
| `docs/API_FACTS.md` | 记录协议事实；环境参数属于协议事实的一部分 |

## 1. 客户端身份

| 项目 | 取值 | 来源定位 | 可信度 |
| --- | --- | --- | --- |
| 官方包名 | | | |
| versionName | | | |
| versionCode | | | |
| APK SHA-256 | | | |
| APK 大小（字节） | | | |
| 客户端版本是否进入请求 | | | |
| 进入哪个字段 | | | |

注意：官方版本号必须进请求（UA、公共参数或 device info），但**不能**用本项目版本号代替。

## 2. 系统环境

| 字段 | 官方取值来源 | 是否进入请求 | 进入哪个字段 | 可信度 |
| --- | --- | --- | --- | --- |
| Android Release | `Build.VERSION.RELEASE` | | | |
| SDK Int | `Build.VERSION.SDK_INT` | | | |
| MODEL | `Build.MODEL` | | | |
| DEVICE | `Build.DEVICE` | | | |
| MANUFACTURER | `Build.MANUFACTURER` | | | |
| BRAND | `Build.BRAND` | | | |
| Locale | `Locale.getDefault()` | | | |
| TimeZone | `TimeZone.getDefault()` | | | |
| 其它 Build 字段 | | | | |

采集原则：只采集官方客户端真正读进请求的字段。为了字段数量而采集无用信息属于噪音，
并且会扩大隐私面。

### 2.1 Locale 映射规则

必须逐接口确认，不同代码路径可能不同：

| 接口 / 链路 | 原始来源 | 映射规则 | 最终 Header 值 | 可信度 |
| --- | --- | --- | --- | --- |

常见差异：有的链路用 `Locale.getDefault().toString()` 原样，有的链路做二分（语言含某值就
固定成某个地区码，否则固定成另一个）。同一 App 内两条链路规则不同是正常的，不要擅自统一。

## 3. 设备与安装标识

每个标识都要回答十问：生成算法 / 生成时机 / 持久化位置 / 生命周期 / 作用域（安装级或账号级）/
首次取值 / 缺失时的兜底 / 是否每请求重算 / 是否随登录重生成 / 在请求里的使用方式。

| 标识 | 生成算法 | 生成时机 | 持久化 | 生命周期 | 作用域 | 使用位置 | 可信度 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Device ID | | | | | | | |
| Install ID | | | | | | | |
| Machine Name | | | | | | | |
| Client ID | | | | | | | |
| 其它 | | | | | | | |

判定要点：

- 生成时机通常绑在登录成功回写的路径上，不是 App 启动时。
- 作用域决定同一安装多账号是否共用，写错会导致服务端把两个账号认成同一设备或同一账号认成两台设备。
- 「每请求重算」是明确的反模式：会立刻暴露成设备漂移。

## 4. 请求环境

| 项目 | 官方行为 | 本项目实现 | 差异 | 修复状态 | 可信度 |
| --- | --- | --- | --- | --- | --- |
| User-Agent | | | | | |
| Accept-Language | | | | | |
| Authorization | | | | | |
| Cookie | | | | | |
| Content-Type | | | | | |
| Accept | | | | | |
| Accept-Encoding | | | | | |
| Connection | | | | | |
| 时间戳 | | | | | |
| 签名 | | | | | |
| Query 参数 | | | | | |
| Body 字段 | | | | | |
| 请求顺序 | | | | | |
| 重试规则 | | | | | |

### 4.1 Authorization 复核要点

- 字段来源：用户名、设备标识、token 分别是哪来的。
- 编码规则：Base64 带不带填充、用哪种字符集、有没有换行。
- 字段顺序与分隔符：`A-B:C` 与 `A:B-C` 是两种协议。
- 阶段差异：登录前不带、登录后带；取票据请求与文件请求是否同一套。
- 接口差异：不要只看一个 API 的实现就认定全部共用同一个公式。

## 5. 网络环境

| 项目 | 官方客户端 | 本项目 | 差异是否可能影响识别 | 可信度 |
| --- | --- | --- | --- | --- |
| HTTP 客户端 | | | | |
| HTTP 版本 | | | | |
| TLS 版本 | | | | |
| 密码套件 | | | | |
| ALPN | | | | |
| 连接复用 | | | | |
| DNS | | | | |
| 代理 | | | | |
| 重定向 | | | | |
| Timeout | | | | |
| 压缩与解压 | | | | |

硬性要求：能对照的写对照结论；不能对照的写「无法静态比较」并说明原因，
**不得**在没有证据时断言「TLS 指纹必然导致验证码」。

## 6. 登录与风控

| 项目 | 官方行为 | 本项目实现 | 状态 | 可信度 |
| --- | --- | --- | --- | --- |
| 登录前置请求 | | | | |
| 设备注册 | | | | |
| 设备验证 | | | | |
| 验证码触发字段 | | | | |
| 验证码组件来源 | | | | |
| 验证结果字段 | | | | |
| 验证结果如何进入登录请求 | | | | |
| 失败 / 取消 / 超时处理 | | | | |
| 二次验证 | | | | |
| 风控错误码及处理链 | | | | |

### 6.1 人机验证的判定口径

按 AGENTS.md 第 9 条与 9.1 例外：

- 用 WebView 完成**整个网页登录** → 禁止。
- 用与官方同一个验证组件完成**一次人机交互**，把一次性 ticket/randstr 交回原生协议 → 允许，
  但必须同时满足 9.1 的五条边界。
- 把「服务端要求人机验证」直接当成「协议不可行」→ 不允许，这是漏实现，不是不可行。

## 7. 状态汇总

| Provider | 客户端身份 | 系统环境 | 设备标识 | 请求环境 | 网络环境 | 登录风控 | 总体状态 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 坚果云 | | | | | | | |
| 百度网盘 | | | | | | | |
| 天翼云盘 | | | | | | | |
| 夸克网盘 | | | | | | | |
| 阿里云盘 | | | | | | | |
| 123 云盘 | | | | | | | |

总体状态取值：**待审计** / **审计中** / **已审计**。只有六项全部有结论才可标已审计。

## 8. 实例：坚果云（nutstore.android 4.26.5）

### 8.1 客户端身份

| 项目 | 取值 | 来源定位 | 可信度 |
| --- | --- | --- | --- |
| 官方包名 | `nutstore.android` | `rn.java:20`（BuildConfig 的 M 字段） | 已验证 |
| versionName | `4.26.5` | `rn.java:24`（BuildConfig 的 e 字段） | 已验证 |
| versionCode | `174` | `rn.java:22`（BuildConfig 的 A 字段） | 已验证 |
| APK SHA-256 | `6a4ab9c7a48dbfac0410d36059ff679c8e2676dafa82e0ab389355ed3d81304c` | 本地 sha256sum | 已验证 |
| APK 大小 | 60329002 字节 | `ls -l` | 已验证 |
| 版本是否进入请求 | 是，进 UA 末段 | `connection/HttpConfig.java:32-34` | 已验证 |

**关键**：UA 末段是官方客户端的 versionName（4.26.5），不是本项目版本号。本项目早先使用
`0.0.0` 与占位设备字段，属于「把自己伪装成官方 App」却没伪装对，已在 T-206 移除。

### 8.2 系统环境

| 字段 | 官方取值来源 | 是否进入请求 | 进入哪个字段 | 可信度 |
| --- | --- | --- | --- | --- |
| Android Release | `Build.VERSION.RELEASE` | 是 | User-Agent 第 3 段 | 已验证 |
| SDK Int | `Build.VERSION.SDK_INT` | 否（只用于分支） | — | 已验证 |
| MODEL | `Build.MODEL` | 是 | User-Agent 第 4 段 | 已验证 |
| DEVICE | `Build.DEVICE` | 否 | — | 已验证 |
| MANUFACTURER | `Build.MANUFACTURER` | 否 | — | 已验证 |
| BRAND | `Build.BRAND` | 否 | — | 已验证 |
| Locale | `Locale.getDefault()` | 是 | Accept-Language | 已验证 |
| TimeZone | `TimeZone.getDefault()` | 否 | — | 已验证 |

UA 公式：`NutstoreApp-Android-{RELEASE}-{MODEL}-{versionName}`。
来源：`nutstore/android/connection/HttpConfig.java:32-34` 与旧链路 `connection/o.java:14`，两条链路同值。

### 8.3 Locale 映射

| 接口 / 链路 | 原始来源 | 映射规则 | 最终 Header 值 | 可信度 |
| --- | --- | --- | --- | --- |
| `/mcmd/**` 与 `/cmd/**`（apache 链路） | `zl.D().getResources().getConfiguration().getLocales().get(0)` | 语言含 `zh` → `zh_CN`；否则 → `en_US` | 二值之一 | 已验证 |
| okhttp 链路（`v2/g.java`） | `Locale.getDefault()` | `toString()` 原样 | 例如 `zh_CN` / `en_US` / `ja_JP` | 已验证 |

本项目只走 `/mcmd/**` 与 `/cmd/**`，因此按二分规则实现；实现位置 `rust/core/src/client_env.rs` 的
`accept_language()`。**不能**无条件写死 `zh_CN`——英文系统会被识别成语言不一致。

### 8.4 设备与安装标识

| 标识 | 生成算法 | 生成时机 | 持久化 | 生命周期 | 作用域 | 使用位置 | 可信度 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Machine Name | `Base64(大端 16 字节 UUID)`，标准 Base64 带 `=` 填充，24 字符 | 登录成功回写时若为空才生成 | SQLite `dao.d`，键 `machine_name` | 安装级，重启不变 | 同安装全账号共用 | `Authorization` 第二段 | 已验证 |
| 其它设备标识 | 未发现 | — | — | — | — | — | 已验证 |

生成链：`utils/ja.java:39-49` → `utils/y.java:97-99` → `:102-110`（ByteBuffer 大端 putLong×2）→
`:112-114` → `common/za.java` 的 `m2427D`（标准 Base64，不追加换行）。

「其它设备标识未发现」的搜索方式：`grep -rn -e getDeviceId -e ANDROID_ID -e getSerial -e oaid`
在 `reverse/nutstore/sources/sources/nutstore/` 下 0 命中。

本项目实现：`rust/core/src/nutstore_identity.rs` 的 `machine_name_from_uuid`；Android 侧只在
`AndroidClientEnvironment.machineNameOf` 里生成一次并写 SharedPreferences。

### 8.5 Authorization

形态：`Base64(userName) + "-" + Base64(machine_name) + ":" + token`。
来源：`connection/i.java:1291-1293`（`/mcmd/**` 实际使用的 `h()`）。`HttpConfig.getAuthorization`
（`HttpConfig.java:36-43`）公式相同，但 `/mcmd/**` 不走它。
登录前的请求（取票据、loginV2）不带 Authorization。

### 8.6 网络环境

| 项目 | 官方客户端 | 本项目 | 差异是否可能影响识别 | 可信度 |
| --- | --- | --- | --- | --- |
| HTTP 客户端 | apache `DefaultHttpClient` + `ThreadSafeClientConnManager`（每路由 6 连接） | ureq 3.5.2 + rustls | 未知 | 已验证 / 待确认 |
| HTTP 版本 | 1.1 | 1.1 | 否（同为主流版本） | 已验证 |
| TLS 版本 | 系统 TLS（Android 平台） | rustls（TLS 1.2/1.3） | 无法静态比较 | 待确认 |
| 密码套件 | 由系统协商 | 由 rustls 决定 | 无法静态比较 | 待确认 |
| ALPN | 未观察到显式配置 | 由 rustls 决定 | 无法静态比较 | 待确认 |
| 连接复用 | 有，每路由 6 | 有，ureq 连接池 | 否 | 已验证 |
| DNS | 系统解析 | 系统解析 | 否 | 已验证 |
| 代理 | 未观察到 | 显式关闭（`proxy(None)`） | 未知 | 已验证 / 待确认 |
| 重定向 | 显式关闭（`setRedirecting(false)`） | `max_redirects(0)` | 否（两边都不跟随） | 已验证 |
| Timeout | 连接 10 秒（`o.java` 静态初始化） | 解析 10s / 连接 20s / 发送 30s / 接收 60s | 未知 | 已验证 / 待确认 |
| 压缩 | 请求带 `Accept-Encoding: gzip` | 同 | 否 | 已验证 |

### 8.7 登录与人机验证

| 项目 | 官方行为 | 本项目实现 | 状态 | 可信度 |
| --- | --- | --- | --- | --- |
| 登录前置请求 | `GET /mcmd/getLoginCaptchaV2?un={账号}` | 同 | 已实现 | 已验证 |
| 验证码触发字段 | 响应 `needRealCaptcha=true` | 同 | 已实现 | 已验证 |
| 验证码组件来源 | 内置 `assets/TencentCaptchaH5.html`，官方腾讯验证 appid `2052433447` | 同一份 HTML、同一 appid | 已实现 | 已验证 |
| 验证结果字段 | `ticket` / `randstr` | `HumanChallenge.ticket` / `.token` | 已实现 | 已验证 |
| 结果如何进入登录请求 | 挑战后走 `D(账号,密码,一步码,ticket,randstr,null,null,null,null)`，只带 ticket+randstr | `CaptchaTicket::from_challenge`，custom_ticket 组整体省略 | 已实现 | 已验证 |
| 失败 / 取消 / 超时 | 回调 ret 非 0 都回到登录错误处理 | 同 | 已实现 | 已验证 |
| 5xx 回退 | 取票据失败且状态码 ≥500 才回退到无票据登录 | 同 | 已实现 | 已验证 |

### 8.8 结论

- 客户端身份：已审计。
- 系统环境：已审计（UA 两段 + Locale 二分）。
- 设备标识：已审计（machine_name 全链）。
- 请求环境：已审计。
- 网络环境：**部分待确认**——TLS 指纹、密码套件、ALPN 无法静态比较，需真机抓包才能对照。
- 登录与风控：已审计（含人机验证）。
- 总体状态：**已审计（网络环境待动态验证）**。

## 9. 实例：其它 Provider

### 9.1 百度网盘

已有 `docs/evidence/baidu-login-deep-dive.md` 的大量取证，这里只做索引，不重复抄。

| 项目 | 已有证据位置 | 状态 |
| --- | --- | --- |
| User-Agent | `kd/_____.java:16-27`（`a()`）与 `:41-46`（`_____()`）两种形态；注入链 `kd/______.java:41` → `ew/C_.java:75` | **已取证（本节新增）** |
| 公共参数 | deep-dive §2、`httpwrap/Utils.java:5-25` | 已取证 |
| cuid 与 `i(cuid)` | deep-dive §16（`cesium/h.java:168-186`） | 已取证 |
| zid / sf_zid | deep-dive §17 | 已取证，真实值依赖闭源 native |
| t_cuid / t_appname | deep-dive §16.1 | 已取证 |
| di 40 字段 | deep-dive §3 | 已取证 |
| hostDeviceId | deep-dive §15 | 已取证（官方恒为 null） |
| 签名 sig | deep-dive §2.3 | 已取证 |
| 登录三条路径 | deep-dive §12 | 已取证 |

**本轮（T-206 工作 H）新增的 UA 证据（已验证）**

百度有两条 UA 形态，都存在 `kd/_____.java`（`RequestCommonParamsCreator` 的实现类）：

| 方法 | 形态 | 行号 |
| --- | --- | --- |
| `a()` | `netdisk;{会员等级};{URL 编码的 Build.MODEL};android-android;{URL 编码的 Build.VERSION.RELEASE};{渠道};jointBridge;1.1.0;` | `kd/_____.java:16-28` |
| `_____()` | `android_{Build.VERSION.RELEASE}_{Build.MODEL}_bd-netdisk_{渠道}` | `kd/_____.java:41-46` |

注意两者的差异：`a()` 对 MODEL 与 RELEASE 做 `URLEncoder.encode`（`RequestCommonParams.__()` 与 `___()`，`classes6/sources/com/baidu/netdisk/network/request/RequestCommonParams.java:44-58`），
`_____()` 不做编码、直接拼 Build 值。**不能假定两条路径等价**。

渠道字段来源：`ew.C_.c` 与 `ew.C_.d`，由 `ew.C_.____(application, str, str2, j2, str3, str4)`（`classes2/sources/ew/C_.java:75-82`）
在启动期注入，实参来自 `kd/______.java:41`：`str` 与 `str2` 由 `kd/______.m2309_` 的调用方给出（`channel` 与渠道号），
`str__` 默认值常量是 `kd/______.java:11` 的 `"1057578n"`，可被 APK 内 `assets/channel` 文件覆盖（`kd/______.java:50-53` 读取该 assets）。

结论：**审计中**。缺的是把这些字段按本模板第 1–6 节逐项归位，以及网络环境一节（百度用
自家网络栈，尚未逐项对照）。UA 一节本轮已补齐，可以进入第 1–6 节归位。这一步不改动任何代码。

### 9.2 天翼云盘 / 123 云盘 / 夸克网盘 / 阿里云盘

这四个的 APK 主体是 Flutter，dex 里没有协议代码，只有一个壳桩。
已有 `docs/evidence/index-天翼.md`、`index-123云盘.md`、`index-夸克.md`、`index-阿里云盘.md`
记录了技术栈判定与加固情况。

结论：**待审计**。所有环境字段标待确认，理由统一写：
「业务逻辑在 `libapp.so`（Dart AOT），静态不可读；需要动态分析或抓包才能取证。」

**不得**因为请求格式看起来相似就套用坚果云或百度的环境参数。

## 10. 变更记录

| 日期 | 变更 |
| --- | --- |
| 2026-12-09 | 新建。依据 T-206 工作 H；含坚果云完整实例与其它 Provider 的状态归位。 |
