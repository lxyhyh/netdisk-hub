# Agent 工作协议

1. 开始任务前先读：docs/PROJECT_CHARTER.md、docs/SCOPE.md、docs/ARCHITECTURE.md、当前任务卡。
2. 先复述：项目唯一目标、本阶段目标、本任务非目标、验收标准。不要直接写代码。
3. 只做任务卡范围内的事。新增依赖、改架构、扩大范围必须先写 ADR 提案，等我批准。
4. 接口必须写证据链：来源 APK 类/方法或网页 JS 文件/函数、请求、响应、错误码、可信度。
   可信度只能标：已验证 / 推测 / 待确认。推测必须显式标注，禁止编造字段。
5. 不提交真实 cookie/token/账号。日志脱敏。测试用 mock 或脱敏样本。
6. 每个任务结束更新：docs/TASKS.md、docs/PROVIDERS.md、docs/API_FACTS.md、CHANGELOG，并运行 lint/typecheck/test。
7. 输出 PR 式摘要：改了什么、为什么、怎么验证、风险、未解决问题。
8. 项目为个人自用；代码按可维护工程做，不把真实凭据散播出去。
9. 登录必须是 APP 内原生登录：账号密码 / 短信验证码 / 扫码，
   由 Rust Adapter 走官方客户端协议换取 token，存 Android Keystore。
   扫码登录的 token 必须由客户端协议换取，不得从 WebView 抓取。
   禁止 OAuth 第三方授权、WebView 登录、cookie 提取、手动粘贴 token、网页端会话复用。
   若某网盘原生登录不可行，记录为“不可行”并附证据，
   不得降级为 OAuth/WebView/cookie 方案，也不得静默跳过。

   9.1 例外（2026-12-09 起，针对 T-206）：官方客户端自己也用 WebView 承载**人机验证**时，
   允许内嵌与官方同一个验证组件，把服务端返回的一次性 ticket / randstr 交回原生协议登录。
   边界必须同时满足五条，缺一条即视为 WebView 登录而不是验证：
   - 同一个验证页面来源（官方 APK 内的 assets HTML 或官方声明的验证域名），不自建、不代理；
   - 同一个 appid / 参数映射，与官方客户端一致；
   - 不设置 CookieManager、不读取或写入任何 cookie、不注入账号密码或 token；
   - WebView 生命周期只覆盖一次验证交互，结束即 destroy，不创建网页会话、不复用会话；
   - 验证结果只用于紧接着的原生登录请求，登录本身仍由 Rust Adapter 发出。
   不满足上述边界时，仍按第 9 条判定为“不可行”，不得自行降级。

10. 本地不具备编译条件，所有编译、构建、测试、打包必须通过 GitHub Actions。
    不得声称"本地已编译通过"或"本地测试通过"。
    每完成一批改动即 commit + push，等 CI 结果，不假设改动正确。
    CI 失败时先看日志定位，不得盲目重试。

11. 任务卡中所有涉及"验证编译""验证测试""验证构建"的验收项，
    一律以 CI 运行结果为准。CI 未跑通的任务，状态不得标"已完成"。

12. 仓库为公开仓库。CI 日志、artifact、docs/evidence/ 索引均对所有人可见。
    不得在代码、日志、测试数据、索引文件中写入真实 token / cookie / 账号 / 手机号 / 密钥值。
    涉及密钥时只写来源定位（类#方法），不写值本身。
    commit message 不得写"破解""绕过""封堵"类描述。
13. 新 Provider 准入（客户端环境审计）：在写任何生产网络协议代码之前，必须先完成
    官方 Android 客户端的运行环境审计，并写入
    docs/evidence/provider-client-environment-template.md 的对应实例章节。
    审计至少要回答：官方包名与 versionName/versionCode、APK SHA256、UA 构造公式与
    真实运行参数、Locale 与时间环境映射、设备/安装标识的生成算法·持久化·生命周期·作用域、
    Authorization 与会话机制、主要请求的 Header/Query/Body、HTTP 客户端与网络环境差异、
    登录前置链与人机验证流程。每条都要标可信度（已验证/推测/待确认）。
    禁止行为：
    - 直接复制其他网盘的 User-Agent；
    - 把 android / unknown / 0.0.0 之类占位值放进生产请求；
    - 把本项目自身版本号当成官方客户端版本；
    - 所有网盘共用一个固定机器标识；
    - 未经取证随意填写设备 ID；
    - 只复刻 JSON 而忽略请求前置链；
    - 只改 UA 就宣布环境已复刻；
    - 遇到风控返回值就直接判定协议不可实现；
    - 只实现正常登录分支、不处理官方已有的验证流程；
    - 把静态复刻成功说成服务端已接受。
    审计未完成的 Provider，状态只能是“待审计”，不得标为环境复刻完成。
14. 会话持久化（2026-12-11 起，见 docs/ADR/ADR-007-session-persistence.md）：
    允许把「可重建会话的凭据」加密保存，冷启动时恢复，避免每次重开都重新登录。
    边界，缺一条即不得实现：
    - 只保存 Rust 导出的**不透明字节**；不得保存明文密码、验证码、ticket/randstr；
    - 不得持久化 SessionHandle，不得把 token 交给 Compose / AppUiState / 日志；
    - 必须用 Android Keystore + AES-GCM（认证标签是唯一完整性边界，CRC 不能代替），
      并把密文绑定到 Provider（AAD = providerId）；
    - 只有 AuthFailed / InvalidSession 才因服务端结论清除本地会话；
      Network / RateLimited / InvalidArgument / NotFound / Internal 必须保留并提供重试；
    - 解密或标签校验失败按「本地不可恢复」处理，删除坏文件，不得把损坏数据交给 Rust；
    - 恢复只在启动时尝试一次，成功走正常首屏目录加载；不得周期刷新、后台自动重登、无限重试；
    - 恢复与退出必须有竞态保护：退出后迟到的恢复结果必须被丢弃并关闭会话；
    - 保存失败必须如实提示用户「下次还要重新登录」，不得假装持久化成功。

15. 门禁与覆盖率口径：CRAP 阈值 6，Rust 与 Kotlin 都适用。
    只允许排除「纯框架壳、宿主机无可执行路径」的文件（@Composable 组件、
    依赖 Android 框架无法实例化的类、debug 预览源集），并且必须在
    .github/workflows/quality-gate.yml 里写明排除理由。
    禁止为了让数字变绿而：
    - 把含可测逻辑的文件整体排除（应把逻辑搬到可测文件再排除壳）；
    - 拆出没有实际语义的空函数；
    - 删掉真实断言或降低阈值。

16. 产品设计以用户任务为准（2026-12-11 起）：
    从用户的实际使用任务与成熟的软件交互习惯出发设计界面，不得拿后端数据结构反推导航层级。
    Provider / Space / Remote Path 是技术模型；根目录、路径、文件条目是用户展示模型，两者由展示层适配，不直接对应。
    现有架构妨碍合理体验时，提适配方案或 ADR，不得以「改动小、实现方便」为由牺牲体验。
    UI 验收必须覆盖真实用户任务与交互；CI 通过、用了 Material 3、截图生成成功都不等于体验达标。
    文件管理器交互模型以 docs/design/UI_DIRECTION.md 第 3 节为准。
