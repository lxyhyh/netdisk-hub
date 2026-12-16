# 任务卡（TASKS）

- 最后更新：2026-12-16（**T-208 统一文件树导航重构**：浏览页从「多空间并列 + 位置菜单切空间」改成**一棵统一文件树**——首屏虚拟根目录列出全部空间（以普通文件夹条目呈现），三种导航态 `HubRoot` / `SpaceRoot` / `RemoteDirectory`，返回语义统一（目录→上一级 / 空间根→虚拟根 / 虚拟根→退出应用），空间条目与远端条目类型分离（`SpaceEntry` / `RemoteDirectoryEntry`），虚拟根目录不提供搜索入口，删掉顶栏空间下拉，位置菜单只保留祖先跳转；新增 JVM 用例 67 条（174→241），仪器用例 49 条不变，截图用例 11→12（新增 `hub_root`）；门禁 `MIN_TESTS` 174→241、`REQUIRED_CASES` 150→179，阈值只升不降。commit `c22519e`：`test` run [49372220397](https://github.com/lxyhyh/netdisk-hub/actions/runs/49372220397)（JVM 241 条）、`build` run [49372220791](https://github.com/lxyhyh/netdisk-hub/actions/runs/49372220791)（APK + 仪器 49 条 + 12 张截图）、`quality-gate` run [49372263094](https://github.com/lxyhyh/netdisk-hub/actions/runs/49372263094)（CRAP 全部 ≤6，Rust 与 Kotlin 全过）均 success。同轮两笔修复：`b11a130`（loadMore CRAP 超标：抽取 `pagingRequestOf` 纯函数，复杂度 7→5、`loadMore` 3）、`c22519e`（显式接线 `enterSpace` / `goHubRoot` 并删掉错误默认实现，修位置菜单「我的文件」在目录内跳不到虚拟根）。**只在模拟器截图与 CI 验证过，真机尚未目视验收（C 档未做）；首轮真机验收发现的两个问题（状态栏 / 下拉刷新）已修复，修复后的版本待二轮真机复验**）<br>此前：2026-12-11（**任务 A 浏览页信息架构重做 + 任务 B 会话持久化**：浏览页拆成顶栏 / 列表 / 状态三块并补深浅色，搜索改为顶栏内临时态、排序与退出进溢出菜单、列表改 56dp 连续行；任务 B 按 ADR-007 落地 —— Rust 导出不透明会话字节，Kotlin 用 Android Keystore + AES-GCM 加密落盘，冷启动只发一次 getUserInfoV3 恢复、不重发登录，只有 AuthFailed / InvalidSession 才清本地会话。commit d8a77be：`build` run 48783642392（仪器 49 条全绿）、`test` run 48783637961（JVM 174 条）、`quality-gate` run 48785762542（Kotlin CRAP 455 方法 0 超标、Rust 235 条）均 success；**真机未目视核对界面，真实坚果云 token 恢复未验证**）<br>此前：2026-12-10（**Material 3 界面重做**：顶栏改 TopAppBar 与三个 IconButton，新增 21 个手绘 VectorDrawable，搜索改带图标的折叠搜索条，排序改 SegmentedButton，列表改 ListItem，补齐骨架 / 空态 / 错误态 / Snackbar / 下拉刷新，登录页独立成 LoginScreen；**未新增任何依赖**。`build` run 48449563562（仪器 42 条全过，6 张截图人工核对）与 `test` run 48449563527、`quality-gate` run 48446526368 均 success，真机未目视核对）<br>此前：2026-12-09（**固定签名 + 文件浏览界面重做**：APK 每次换证书导致覆盖安装被拒、只能卸载重装，已改用仓库 Secrets 里的固定密钥；目录页重做为面包屑 / 搜索 / 排序 / 类型徽标 / 空态与骨架屏，展示逻辑抽成纯函数。`build` / `test` / `quality-gate` 已在 CI 实跑全绿，真机未目视核对）<br>此前：2026-12-09（**T-206 代码落地**：公共运行环境与 Provider 专有画像分两层，`ClientEnv` 经 UniFFI 从 Android 传进 Rust；坚果云 UA / Accept-Language / machine_name / Authorization 全部改为按真实环境与官方协议生成，`android` / `netdiskhub` / `0.0.0` 三个占位值与固定机器标识已从生产路径删除；官方同款腾讯验证码 H5 已内嵌，ticket / randstr 交回原生登录。**CI 已全绿（build / test / rust / quality-gate），真实服务端仍未验证**）<br>此前：2026-11-30（**T-201b 完成**：生产 HTTP 传输层（ureq 3.5.2，ADR-006 已批准）已接入 `send_file` / `download_to`，仅 HTTPS、证书校验恒定开启、不跟随重定向、不使用环境代理、六段超时全配置、元数据体 8 MiB / 错误体 8 KiB 上限；回环 HTTPS 测试覆盖任务书第十项十点；Rust 172 条测试与 25 条仪器测试在 CI 全绿，CRAP 333 个函数 0 超标。**仍未发出任何真实坚果云请求**。<br>此前：2026-11-29（**T-201b 阶段三 / 四完成**：HTTP 传输层已改为流式接口（`send_file` / `download_to`），上传不再整文件进内存；坚果云已注册进 `provider_ids()` 与 `NetdiskClient::new`，构造与枚举不触网；生产 ureq 传输层仍待 ADR-006 批准，当前以 `UnavailableTransport` 占位并在登录时明确返回 `Network`。<br>此前：2026-11-29（**MVP 正式锁定**：T-005R 的 Go 判定获用户批准，MVP 锁定坚果云（第一家）+ 百度网盘（第二家），`docs/SCOPE.md` §4.1 已落定；百度登录路径按 A/B/C 分档校正——A 尚不具备完整独立实现条件、B 仍需攻关、C 为优先实现路径；新增 **T-201b 坚果云生产 HTTP 传输层**任务卡，ADR-006 提案待批准，未新增任何 HTTP 客户端依赖。<br>此前：2026-11-28（**T-003 / T-103 完成**：仪器测试在 CI 真实跑通 —— `build` run 46150707856 于 API 36 模拟器上 22 条用例全绿（T-003 十项 + T-103 十二项），APK 产物已下载核验；期间记录 android-37 镜像 RegionSampling 崩溃与三条测试自身缺陷的修复。<br>此前：2026-11-28（**T-101 / T-102 完成**：统一 Provider 接口（模型 / 认证输入 / 不透明会话 / 十类统一错误 / 九项操作 / UniFFI 句柄导出）与两个行为不同的 MockProvider 已落地，Rust 单元测试 12 个全绿（含同一套契约测试对两个实现各跑一遍），CI 新增 Rust 测试步骤且 Android 构建与双 ABI 检查未受影响。<br>此前：2026-11-28（**T-006 最终一致性校正完成**：`t_cuid`/`t_appname` 字段来源更正（索引 38/39 曾写反）、`i()` 已确认进入最终请求、`sf_zid` 七分支与 62 位常量已闭环、验证码 WebView 与坚果云 R27 统一口径并新增「A 密码路径同样存在 50052 挑战分支」；三路径档位不变（A 可行 / B 需攻关 / C 可行）；T-005 历史 No-Go 未改写、MVP 未锁定、未启动阶段 2。<br>此前：2026-11-28（**T-006 补充收口完成**：`libbaiduprotect_sec.so` 已闭环、短信发码已取证但 **B 路径降级为「需攻关」**、扫码 `hostDeviceId` 已闭环为「官方不生成」、`cuid` 官方算法已定位；百度整体仍判「原生登录可行」但成立路径收窄为 A/C；T-005 历史 No-Go 未改写、MVP 未锁定。<br>此前：2026-11-28（T-006 完成：百度改判「原生登录可行（静态可行，动态未验证）」，硬准入数量 1 → 2；T-005 的历史 No-Go 结论未改写、MVP 未锁定；此前 T-002c / T-002d / T-005 完成、T-002e 第 3 轮已归档）
- 一个任务一节

## 编号索引

| 编号 | 任务 | 阶段 | 状态 |
|---|---|---|---|
| T-001 | 建立项目控制面与接口盘点 | 0 | 进行中 |
| T-002a | APK 清单合并 | 0 | 已完成 |
| T-002b | 反编译 1 个 APK 跑通索引格式 | 0 | 已完成 |
| T-002c | 各网盘登录流程侦察与可行性判定 | 0 | **已完成** |
| T-002d | 反编译百度 + Flutter 网盘壳确认 | 0 | **已完成** |
| T-002e | GitHub Actions CI 基础设施搭建 | 1 前置 | **已完成**（build / rust / test / tool-compat / quality-gate 五个 workflow 均已实跑） |
| T-003 | UniFFI 构建链最小化集成验证 | 1 前置 | **已完成**（七项验证均由 CI 实测） |
| T-004 | CRAP / 变异测试工具兼容性复核 | 1 前置 | **已完成**（四件工具均在 CI 实测可用） |
| T-005 | Go/No-Go 决策与 MVP 网盘锁定 | 0 | **已完成（No-Go）** |
| T-006 | 百度网盘原生登录攻关与第二家准入验证 | 0 | **已完成** |
| T-005R | MVP 准入重评（决策记录，不锁定 MVP） | 0 | **已完成（Go，用户已批准；MVP 锁定坚果云 + 百度网盘）** |
| T-101 | 定义 UniFFI 深接口（统一 Provider 接口） | 1 | **已完成** |
| T-102 | 实现 MockProvider（两个假 Adapter 验证 seam） | 1 | **已完成** |
| T-103 | Kotlin UseCase 层与契约测试 | 1 | **已完成** |
| T-104 | CRAP ≤6 与 lint / typecheck / test 门禁接入 | 1 | **已完成** |
| T-201 | 坚果云原生登录与文件操作离线实现 | 2 | **已完成（离线实现）**：登录 + 九项文件操作按官方协议在 Rust Adapter 落地；`provider_ids()` / `NetdiskClient::new` 的注册由 T-201b 完成（见 `rust/core/src/ffi.rs:38-44`） |
| T-201b | 坚果云生产 HTTP 传输层（ADR-006 + 流式传输 + 注册 Provider） | 2 | **已完成**（四阶段全部落地：ADR 已批准、ureq 传输层已接入、流式已完成、Provider 已注册） |
| T-202 | 坚果云 Android 端到端功能切片（登录 / 目录浏览 / 下载） | 2 | **已完成**（登录页 + 目录页 + SAF 下载 + 会话管理全部落地，33 条仪器测试在 CI 全绿） |
| T-203 | 坚果云文件上传（含分片） | 2 | **进行中**（工作 A 已完成；工作 B 取证已完成并判 A；工作 C 依赖 T-202 真实设备验收） |
| T-206 | 官方 Android 客户端环境复刻与跨网盘风控适配 | 2 | **代码已落地，CI 已全绿，待真机验证**（Rust 侧环境传递 / 画像 / 安装标识 / 验证码续接已完成；Kotlin 侧环境注入与验证码面板已完成；四个 workflow 实跑通过；真实服务端未验证） |
| T-208 | 统一文件树导航重构（虚拟根目录 / 空间文件夹 / 统一返回） | 2 | **代码完成，CI 全绿，待真机验收**（范围 1-9 已落地；`loadMore` CRAP 修复见 b11a130；位置菜单跳根接线修复见 c22519e；首轮真机验收发现的状态栏与下拉刷新问题已修复，待二轮真机复验；C1 未完成） |

**编号规则**

- 阶段 0 侦察类任务用 `T-002` 前缀 + 字母后缀（a / b / c），表示"同一个大任务拆分出的子步骤"
- 阶段 1 前置与正式任务用连续数字编号（T-003、T-004、T-005…）
- 新增任务前必须先查本表，确认编号未被占用
- 阶段 1 前置任务中 **T-002e（CI）优先级最高**，T-003 / T-004 均依赖它

---

## T-001 建立项目控制面与接口盘点

- 阶段：0
- 状态：进行中
- 类型：文档 / 侦察（**不写生产业务代码**）

### 目标

建立项目控制面（章程、范围、架构、安全、任务、风险）与接口事实库的初始形态，
冻结 MVP 范围，确定工程基线与分阶段质量门禁，建立 APK 索引，给出纵向切片建议。

### 背景

项目目标：把 9 个网盘整合进一个 Android 客户端，个人自用。
reverse/ 目录用于存放反编译资料（不进 Git）。

### 输入

- 工作区 APK（天翼云盘在根目录，其余在附件区）
- 无网页端资料

### 输出

- docs/PROJECT_CHARTER.md
- docs/SCOPE.md
- docs/ARCHITECTURE.md
- docs/PROVIDERS.md
- docs/API_FACTS.md
- docs/SECURITY.md
- docs/TASKS.md
- docs/RISKS.md
- docs/design/UI_DIRECTION.md（补充产出）
- docs/evidence/apk-inventory.md
- CHANGELOG.md

### 验收标准

1. 9 个文档齐全（PROJECT_CHARTER / SCOPE / ARCHITECTURE / PROVIDERS /
   API_FACTS / SECURITY / TASKS / RISKS / CHANGELOG）
2. MVP 范围冻结
3. 每个网盘有明确未知问题
4. ARCHITECTURE.md 中 UniFFI 深接口草图清晰，网盘特有操作没有泄漏到 interface
5. 分阶段质量门禁表存在，100% 变异覆盖率没有被错误地放在阶段 1 硬门禁
6. 给出建议先做哪 2 个网盘及理由
7. docs/evidence/apk-inventory.md 存在，列出根目录所有 APK 及对应网盘
8. 每个有 APK 的网盘有对应 index 文件
9. 资料缺失的网盘在 PROVIDERS.md 中明确标注

### 登录规则相关验收标准

1. PROJECT_CHARTER.md「登录方式」章节包含核心原则、唯一合格路径、不合格方式、
   判定标准、不可行处理
2. PROJECT_CHARTER.md「登录方式」章节包含登录方式判定表
3. SCOPE.md「非目标」章节包含全部登录相关非目标
4. SCOPE.md「兜底策略」章节包含不合格网盘从 MVP 移除的规则
5. AGENTS.md 硬约束第 9 条已改写为原生登录版本
6. ARCHITECTURE.md「登录相关模块归属」章节存在，client_env 不暴露到 UniFFI
7. API_FACTS.md 每个网盘都有完整「登录流程」字段，含登录可行性结论
8. PROVIDERS.md 能力矩阵有「原生登录可行性」和「登录类型」两列
9. PROVIDERS.md「准入规则」章节存在
10. PROVIDERS.md 里没有任何一个网盘被标成 OAuth/WebView/cookie 可行
11. 资料缺失的网盘在 API_FACTS.md 和 PROVIDERS.md 中明确标“未知/资料缺失”

### 登录规则打回条件（出现任一即打回）

- 任何网盘被标成 OAuth 登录可行
- 任何网盘被标成 WebView 登录可行
- 任何网盘被标成 cookie 提取可行
- 任何网盘被标成 token 手动导入可行
- 登录可行性结论缺失
- 静默降级为间接登录方案

### 约束
### 约束

- 不写生产业务代码；不新增依赖；不改架构
- 不提交真实账号/token；reverse/ 不得反向加入 Git
- 接口推测必须标"推测"，没有证据的不得写成事实
- 不要同时深入 9 个网盘，先做能力矩阵和 go/no-go 判断
- 不假设"最新版一定兼容"，所有版本兼容性必须在 ARCHITECTURE.md 中逐项确认

---

## T-002a APK 清单合并

- 阶段：0
- 状态：**已完成**（2026-11-26）
- 类型：文档 / 静态盘点（**不写生产业务代码，不反编译**）

### 目标

把工作区根目录与附件只读区的全部 APK 合并登记到
`docs/evidence/apk-inventory.md`，明确每个网盘有哪些资料、哪些缺失。

### 输出

- `docs/evidence/apk-inventory.md`（v0.2，7634 B）

### 完成内容

1. 根目录 1 个 APK（天翼云盘）登记：大小、包名、版本、minSdk/targetSdk、sha256
2. 附件区 **12 个文件**逐个登记，其中 8 个与网盘相关、4 个无关
3. 百度 `.apks` 内部分包明细（4 个分包，合计 409674002 字节）
4. 结构特征表：dex 数、Flutter 判定、加固特征
5. Flutter 判定含义说明（静态反编译对 Flutter 应用无效）
6. 工具链现状（jadx 未安装）
7. 资料缺口 + 反编译价值排序

### 验收标准

| # | 标准 | 状态 |
|---|---|---|
| 1 | 根目录 APK 全部登记 | ✅ |
| 2 | 附件区文件全部登记 | ✅ 12/12 |
| 3 | 每个文件有大小、包名（如适用）、sha256 | ✅ |
| 4 | 明确标出与项目无关的文件 | ✅ 4 个 |
| 5 | 明确标出资料缺失的网盘 | ✅ 3 个 |
| 6 | 未做任何反编译 | ✅ |

### 约束

- 不反编译
- 不拷贝 APK 进工作区
- 不编造任何接口信息

---

## T-002b 反编译 1 个 APK 跑通索引格式

**阶段**：阶段0
**状态**：已完成（2026-11-26）
**依赖**：T-002a（APK 清单合并完成）

**目标**：
只反编译 1 个 APK，产出完整的 index-<网盘名>.md，验证索引格式的信息量，作为后续批量反编译的模板。不批量反，不做登录可行性判定（那是 T-002c）。

**靶子**：
坚果云（nutstore.android v4.26.5），已核实：文件存在、zip 完整、aapt 可解析、
2 个 dex、无 libflutter.so / libapp.so。

若反编译过程中发现坚果云不可用（文件损坏、dex 无法解析、工具报错），
停止并报告，等待我决定，不退回任何 Flutter 网盘。

理由：Flutter 网盘（天翼/123/夸克/阿里）dex 里没有协议逻辑，
用它们验证索引格式的信息量没有参考价值，无法作为后续批量反编译的模板。

**工具准备（本任务第一步）**：

1. 下载 jadx v1.5.7：
   - URL: https://github.com/skylot/jadx/releases/download/v1.5.7/jadx-1.5.7.zip
   - 大小: 74766896 B
   - 发布: 2026-11-18
2. 下载完成后计算 SHA256，与 GitHub release 页面提供值比对（若有）
3. 解压并跑 jadx --version，确认可执行
4. 若下载中断，重试，不改用 apktool
   - 理由：apktool 拿不到 Java 类名/方法名，索引格式验证不完整
5. 记录到 docs/evidence/tooling.md：
   - 工具名、版本号、来源 URL、下载时间、SHA256、运行环境 JDK 版本

**执行步骤**：
1. 反编译靶子 APK 到 reverse/<网盘名>/
2. 建立 docs/evidence/index-<网盘名>.md，内容至少包含：
   - APK 基本信息：文件名、包名、版本、compileSdk、dex 数量、是否加固
   - 反编译工具及版本
   - HTTP 客户端相关类/方法（OkHttp/Retrofit/自定义客户端）
   - 认证相关类/方法（登录、token、cookie 处理）
   - 文件列表相关类/方法
   - 上传相关类/方法
   - 下载相关类/方法
   - 关键字符串常量（域名、路径片段、header 名、参数名）
   - 加固/混淆/证书绑定/设备指纹迹象
   - 每条线索标：类#方法 或 字符串位置 + 可信度（已验证/推测/待确认）
3. 评估索引格式：这套格式对后续 8 个网盘是否够用，缺什么字段，在 index 文件末尾写「格式评估」小节

**约束**：
- 只反 1 个 APK，不批量
- 不写生产代码
- 不登录真实账号、不抓真实请求
- 不确认完整接口，只记录线索
- reverse/ 不进 Git
- 推测必须标「推测」，无证据不得写成事实
- 不为了填满字段而编造类名或方法名

**输出**：
1. reverse/<网盘名>/（反编译产物，不进 Git）
2. docs/evidence/index-<网盘名>.md
3. docs/evidence/tooling.md（反编译工具版本、来源、校验值）
4. index 文件末尾的「格式评估」小节

**验收**：
- index-<网盘名>.md 包含上述所有必填区块，无空区块（无内容时写“未发现”并说明搜索方式）
- 每条线索有来源定位和可信度标注
- 工具版本和来源已记录
- 「格式评估」小节给出明确结论：这套格式是否可直接用于剩余 8 个网盘，需要增删哪些字段

**打回条件**：
- 批量反编译了多个 APK
- 编造类名/方法名/字符串
- 没有来源定位的"线索"
- 没有格式评估小节
- 坚果云不可用时擅自退回 Flutter 网盘，未停止报告
- 擅自改用 apktool 替代 jadx，未说明原因

### 完成情况（2026-11-26）

**产物**：

| # | 产物 | 路径 / 数值 |
|---|---|---|
| 1 | 反编译产物 | `reverse/nutstore/sources/`（8006 个 .java，约 67 MB，不进 Git） |
| 2 | 索引文件 | `docs/evidence/index-坚果云.md`（25612 B / 342 行） |
| 3 | 工具记录 | `docs/evidence/tooling.md`（jadx 1.5.7） |

**工具**：jadx v1.5.7，来源 `https://github.com/skylot/jadx/releases/download/v1.5.7/jadx-1.5.7.zip`，
74766896 B，SHA256 `1755e4242ade71a077438723689f404079592ec7764a3a0572f98fef94ebcbf3`（本地自算，
官方 release 未提供校验值 → 待确认）。运行环境 OpenJDK 21.0.13.1。

**反编译覆盖率**（2026-11-26 复核，口径 v2）：dex 内 nutstore.android 包共 **2753** 个类定义（含 720 个含 `$` 的匿名/内部类），
覆盖 **2752 个 = 100.0%**（1966 主产物 + 78 补出 + 591 内联 + 97 成员类声明 + 20 synthetic 空类）。
唯一未定位类 `WorkspaceRepository$Companion` 零业务逻辑。
**旧口径「2019 类 / 产出 1912 / 缺 107（5.3%）」已作废**——旧统计排除了含 `$` 的类，且 107 条里 76 条能补出、19 条是 synthetic 空类、12 条 dex 中不存在。详见 `docs/evidence/index-坚果云.md` §2.1.1。

**关键技术发现（均已在 index 中标行号 + 可信度）**：

- 无加固、无证书绑定、无设备指纹采集；字符串用每类自带 XOR 解密器混淆（155 个解密器、4804 处调用），
  已建立完整 keyMap 并全量解密
- 认证：`POST /mcmd/loginV2`，密码只做 Base64 不做哈希；token 无刷新机制、无过期时间
- 全部文件接口共用 `sndId`/`sndMagic` 两个 Query 参数（`Long.toHexString`）
- 上传是**裸字节流非 multipart**，单文件硬限 500 MB；**无分片**（checkBlock 系列五接口无调用点，死代码）
- 下载**无 Range 断点续传**（只有错误码常量）→ 服务端是否支持标"待确认"

**验收核对**：

| # | 标准 | 状态 |
|---|---|---|
| 1 | 10 个必填区块齐全、无空区块 | ✅ 全部有内容，未发现项均写明搜索方式 |
| 2 | 每条线索有来源定位 + 可信度 | ✅ §10 汇总 12 条：9 已验证 / 3 待确认 |
| 3 | 工具版本和来源已记录 | ✅ tooling.md + index §2 |
| 4 | 有「格式评估」小节并给出明确结论 | ✅ §11，结论=需增 4 项、降级 2 项 |
| 5 | 只反 1 个 APK，不批量 | ✅ 仅坚果云 |
| 6 | 未编造类名/方法名/字符串 | ✅ 全部带 文件:行号，未解出的写"待确认" |
| 7 | 未登录真实账号、未抓真实请求 | ✅ 全静态 |
| 8 | reverse/ 不进 Git | ✅ 已在 .gitignore |

**格式评估结论摘要**（详见 index §11）：这套格式**基本可用**，但需：

- 必增 4 项：①主体技术栈判定（Java 主体 vs Flutter）②反编译覆盖率（类总数/产出/缺失）
  ③加固与风控 SDK 清单 ④接口清单统一成「路径｜方法｜Query｜Body｜调用点」一行表
- 建议降级 2 项：域名清单只留 API 相关域；HTTP 链路细节注明"仅 Java 主体适用"
- 不建议改：行号定位、可信度三档、"未发现须写搜索方式"

对 4 个 Flutter 网盘（天翼/123/夸克/阿里）的预期：§3–§8 会全部落到"dex 内未发现"，
届时应先探一轮再决定是否继续投入，不要机械填满 10 个区块。

---

## T-002d 反编译百度 + Flutter 网盘壳确认

**阶段**：阶段0
**状态**：**已完成**（2026-11-27，验收见文末「完成情况」）
**依赖**：T-002b（索引模板已落地）

**目标**：
按 index-template.md v2.1 反编译百度网盘，产出 index-百度.md；
对 4 个 Flutter 网盘（天翼 / 123 / 夸克 / 阿里）做壳确认，
产出 index-<网盘名>.md 的"壳状态"版本。

**靶子**：
1. 百度网盘（.apks 已解出 base.apk，20 dex，无加固）
   - 完整反编译，产出完整 index-百度.md
2. 天翼 / 123 / 夸克 / 阿里（Flutter 主体）
   - 不完整反编译，只产出"壳状态"索引：
     技术栈判定 / dex 内容性质 / libapp.so 存在 / assets 关键文件 / 加固情况
   - 明确写"协议逻辑在 libapp.so，静态不可读，需动态抓包"

**执行步骤**：
1. 按 index-template.md v2.1 反编译百度，产出 index-百度.md
2. 对 4 个 Flutter 网盘逐个做壳确认，产出 index-<网盘名>.md
3. 更新 API_FACTS.md 的侦察进度汇总表
4. 更新 PROVIDERS.md 的静态线索

**约束**：
- 百度完整反编译，其余 4 个只做壳确认，不深挖
- 不登录真实账号、不抓真实请求
- 推测必须标「推测」
- reverse/ 不进 Git
- jadx 覆盖率必须按模板 §2.1 的口径 v2 算（分母含 `$` 的类，内联计入覆盖），不许只写百分比；
  关键缺失类用 `--single-class` 补并检查文件大小；反编译命令必须带 `--log-level debug` 重定向到 `reverse/<网盘名>/jadx-full.log`

**输出**：
1. docs/evidence/index-百度.md
2. docs/evidence/index-天翼.md / index-123云盘.md / index-夸克.md / index-阿里云盘.md
3. API_FACTS.md 更新
4. PROVIDERS.md 更新

**验收**：
- 5 份 index 文件齐全，遵循 index-template.md v2.1
- 百度索引含完整接口清单统一表
- 4 个 Flutter 网盘索引明确标"协议需动态抓包"
- API_FACTS 和 PROVIDERS 已同步
- jadx 覆盖率已记录

**打回条件**：
- 对 Flutter 网盘深挖 dex，浪费工时
- 百度索引未含接口清单统一表
- 未记录覆盖率
- 编造类名 / 方法名

---

### 完成情况（2026-11-27）

**产物**

| 文件 | 大小 / 行数 | 说明 |
|---|---|---|
| `docs/evidence/index-百度.md` | 43508 B / 590 行 | 完整索引，11 节 + 附录 A/B/C |
| `docs/evidence/index-天翼.md` | 10940 B / 205 行 | 壳确认模式 |
| `docs/evidence/index-123云盘.md` | 8069 B / 182 行 | 壳确认模式 |
| `docs/evidence/index-夸克.md` | 11176 B / 193 行 | 壳确认模式 |
| `docs/evidence/index-阿里云盘.md` | 10304 B / 187 行 | 壳确认模式 |

**百度反编译**

- 样本：`.apks` 内 `base.apk`，251854857 B，sha256 `3ad2da623e2a32a4924c1a8a3c84887e6994342dbbc497517a7781b3f4d260e4`，20 dex 合计 182513748 B；
- 单次全量反编译**失败**（-Xmx5g，进度 46% 时被系统内存压力终止，日志 `reverse/baidu/jadx-full.log` 1476074 B / 13056 行）→ 改按 dex 分批（`-Xmx3g -Xss2m`），产物 `reverse/baidu/sources` 1.2 GB；
- 覆盖率（口径 v2）：分母 `Lcom/baidu/` 类定义 **63259**，file-main 27424 / renamed-file 6670 / file-rec 26 / nested-decl-in-outer 15630 / synthetic-empty 169 / inline-anon-comment 13340 / **missing 0** → **100.0000%**，缺失类影响核心链路 = **否**；
- 中途 25 个 `DONT_GENERATE` 类两轮补出（第二轮加 `--no-inline-anonymous --no-inline-kotlin-lambda`），全部为 Kotlin lambda 合成类，零业务逻辑；
- 新增两条口径要求（已写入 index §2.1）：识别 jadx 改名注释与 `p000` 非法包名前缀。

**四个 Flutter 网盘壳确认（实测差异）**

| 网盘 | dex 体量 | 壳桩类数 | `libapp.so` | 特殊性 |
|---|---|---|---|---|
| 天翼 | 10136 B | **3** | 18138032 B（arm64）+ 20365916 B（v7a） | **爱加密**：`ijiami.dat` 22378961 B + `ijiami.ajm` 10890680 B |
| 123云盘 | 13916 B | **4** | 18219952 B | 无已知整包壳；`libijm-emulator.so` 来源待确认 |
| 夸克 | 12 dex / 115475 类 | 无（外壳/三方） | **1 字节占位** | 真载荷 `libkernelu4_uc_7z.so` 15938463 B 是 **7-zip**；`libfakedexuc.so` 是 **APK** |
| 阿里云盘 | 25 dex / 70881 类 | 无（壳+jsbridge） | 16794520 B | 混合架构（jsbridge/WindVane）；阿里聚安全 8 文件 |

**关键结论**

1. 百度是 **Java/Kotlin 主体 + Flutter 模块共存**（base.apk 无 `lib/`，但 split 内有 `libflutter.so` + `libapp.so` 20972464 B）→ 修正 `apk-inventory.md` 原「非 Flutter」的表述；
2. 天翼 `versionCode` 实测 **638**，修正 `apk-inventory.md` 原记的 1112；
3. 四个 Flutter 网盘的 dex 侧**确实没有网盘协议**，此判断由实测证据支撑，不再是推测；夸克更进一步：Dart 快照被打包进 7z 容器，连 `libapp.so` 都是 1 字节占位。

**验收核对（17 项）**

| # | 验收项 | 结果 |
|---|---|---|
| 1 | `index-百度.md` 完整 | ✅ |
| 2 | `index-天翼.md` 存在 | ✅ |
| 3 | `index-123云盘.md` 存在 | ✅ |
| 4 | `index-夸克.md` 存在 | ✅ |
| 5 | `index-阿里云盘.md` 存在 | ✅ |
| 6 | 均遵循模板 v2.1，Flutter 用壳状态模式 | ✅ |
| 7 | 百度覆盖率按 class_defs 口径（含 `$` 与内联） | ✅ 63259/63259 |
| 8 | 核心链路缺失类已补出并检查内容 | ✅ 25 个，零业务逻辑 |
| 9 | 百度有统一接口表 | ✅ §8.2 五组 40+ 行 |
| 10 | 每个 APK 有技术栈/dex/libapp.so/资源/加固证据 | ✅ |
| 11 | Flutter 明确标协议需动态分析 | ✅ 每份 §3–§8 与 §11 |
| 12 | API_FACTS 已同步 | ✅ v0.4，五个条目重写 + 汇总表加覆盖率列 |
| 13 | PROVIDERS 已同步 | ✅ v0.4，能力矩阵 + 登录矩阵 + §5 + §6.4 |
| 14 | TASKS 已同步 | ✅ 本节 |
| 15 | CHANGELOG 已同步 | ✅ |
| 16 | reverse/ 未进 Git、无真实凭据 | ✅ `.gitignore` 第 2 行忽略 `reverse/` |
| 17 | 关键结论有路径/行号/可复现命令 | ✅ 每条线索带 `文件:行号` 或 sha256/字节数 |

**未做（按任务范围）**

- 未判定百度原生登录可行性（属 T-002c）；
- 未对四个 Flutter 网盘深挖 `libapp.so`、未研究 Dart AOT、未做动态分析；
- 未新增依赖、未改架构/Gradle/Rust/CI。

**T-002c 启动条件核对**

| 条件 | 要求 | 现状 |
|---|---|---|
| 样本数 | ≥ 3 个已完成静态侦察 | ✅ 6 个（坚果云、百度、天翼、123、夸克、阿里） |
| Java/Kotlin 主体 ≥ 1 | ✅ | ✅ 坚果云、百度 |
| Flutter 主体 ≥ 1 | ✅ | ✅ 天翼、123、夸克、阿里 |

→ **启动条件已全部满足**，T-002c 可进入待启动。

---

## T-002c 各网盘登录流程侦察与可行性判定

**阶段**：阶段0
**依赖**：T-002d（百度完整索引 + 4 个 Flutter 网盘壳确认）+ **样本前置条件**
**状态**：**已完成**（2026-11-28 执行完毕，完成情况见本节末尾）
**启动条件（2026-11-26 追加，必须全部满足才可启动）**：

1. 已完成静态侦察的网盘样本 **≥ 3 个**；
2. 其中 **≥ 1 个是 Java/Kotlin 主体**（技术栈判定 A 类）；
3. 其中 **≥ 1 个是 Flutter 主体**（技术栈判定 B 类）。

**为什么加这条**：截至 T-002b 完成时只有坚果云 1 个 Java 主体样本，
若此刻启动 T-002c，登录能力矩阵会被坚果云单一特征带偏；
且 6 个候选里 4 个是 Flutter 主体（天翼/123/夸克/阿里），
其登录逻辑大概率不在 Java 层，仅凭 dex 静态读取判定「登录可行性」会得出错误结论。

**条件达成情况（2026-11-27，T-002d 完成后核对）**

| 条件 | 要求 | 现状 |
|---|---|---|
| 样本数 | ≥ 3 个 | ✅ **6 个**：坚果云、百度、天翼、123、夸克、阿里 |
| Java/Kotlin 主体 | ≥ 1 | ✅ 2 个：坚果云（100.0%）、百度（100.0000%） |
| Flutter 主体 | ≥ 1 | ✅ 4 个：天翼、123、夸克、阿里 |

**执行后的实际情形（2026-11-28 补记）**：4 个 Flutter 网盘中，天翼与 123 确实无法给出「可行/不可行」，
只能记为「未知（需动态分析）」；但夸克与阿里经定向反编译后，**登录协议完整存在于 dex 的 Java 层**，
因此判为「需攻关」——这一点在启动前是未知的，实际执行结果优于预期。详见 docs/evidence/login-feasibility.md 第 4 节。

**输入**：
- docs/evidence/index-<网盘名>.md（T-002b 产出）
- docs/API_FACTS.md 已有线索
- docs/PROVIDERS.md 现有能力矩阵

**目标**：
对 9 个网盘逐个给出“原生登录可行性”结论，填入 API_FACTS.md 的「登录流程」字段和 PROVIDERS.md 的两列。

**逐网盘必填字段**（按登录规则定义，不得省略）：
- 登录类型：账号密码 / 短信验证码 / 扫码 / 混合 / OAuth / 其他
- 是否可在 APP 内原生完成：是 / 否 / 未知
- 会话换取方式：官方客户端接口 / OAuth / 仅网页端 / 未知
- 是否需要 OAuth 或 WebView 才能完成：是 / 否 / 未知
- 扫码登录 token 来源：客户端协议 / WebView 抓取 / 未知
- token 刷新机制：有 / 无 / 未知
- token 有效期：具体时长 / 未知
- 依据：APK 类#方法、抓包对比、网页端资料
- 登录可行性结论：原生登录可行 / 需攻关 / 不可行 / 未知
- 若需攻关，攻关点：签名 / 设备指纹 / 版本校验 / TLS 指纹 / 其他
- 若不可行，原因及证据

**约束**：
- 不写生产代码
- 不登录真实账号、不抓真实请求
- 推测必须标「推测」，无证据不得写成事实
- Flutter 网盘（天翼/123/夸克/阿里）标“静态资料仅入口壳，协议需动态抓包”，不得强行给“可行”
- UC / 蓝奏 / 迅雷 保持“不可行（资料缺失）”
- 不得降级为 OAuth/WebView/cookie 可行

**输出**：
1. API_FACTS.md 每个网盘的「登录流程」字段填满
2. PROVIDERS.md 的「原生登录可行性」「登录类型」两列填满
3. docs/evidence/login-feasibility.md 汇总表：9 个网盘 × 可行性结论 × 依据 × 攻关点

**验收**：
- 9 个网盘每个都有可行性结论，无“待定”
- 没有任何一个网盘被标成 OAuth/WebView/cookie 可行
- Flutter 网盘的“静态资料不足”结论有明确说明
- 汇总表可直接作为 T-005 决策输入

**打回条件**：
- 登录可行性结论缺失
- 把 Flutter 网盘的“入口壳”当成“协议已拿到”
- 静默降级为间接登录方案


**完成情况（2026-11-28）**

| 项 | 内容 |
|---|---|
| 产出文件 | docs/evidence/login-feasibility.md（728 行 / 50552 B，11 个二级节） |
| 同步文档 | docs/API_FACTS.md v0.5（九家登录流程 12 字段全部填满）、docs/PROVIDERS.md v0.5（登录能力矩阵 + 准入规则 + 6.5 节） |
| 取证范围 | 坚果云（reverse/nutstore）、百度（reverse/baidu）、夸克（reverse/t002c/src/quark/classes7+10）、阿里（reverse/t002c/src/ali/classes9+11） |
| 未做 | 未登录真实账号、未发任何真实请求、未抓流量、未对 Flutter 做 Dart AOT 逆向、未破任何加固壳、未执行 T-005 |

**九网盘结论**

| 网盘 | 结论 | 关键依据 |
|---|---|---|
| 坚果云 | **原生登录可行**（静态可行，动态未验证） | POST /mcmd/loginV2，密码仅 Base64，落库与 Authorization 注入闭环，登录目录搜 WebView/OAuth 0 命中 |
| 百度网盘 | **需攻关** | 账号密码 POST {wap}/wp/api/login（RSA 1024 硬编码）、短信 POST /v2/sapi/login、扫码三步协议；缺 di 指纹裁剪规则、tpl 取值、服务端风控放行 |
| 夸克网盘 | **需攻关** | UCLoginServiceImpl + MTOP over /acs.wsg_access；请求体 M9 加密与 security_sign 均为阿里聚安全 native |
| 阿里云盘 | **需攻关** | MTOP 接口名明文（ApiConstants.java:66-120）；每个登录请求注入 riskControlInfo，MTOP 签名依赖聚安全 native |
| 天翼云盘 | **未知（需动态分析）** | dex 仅 3 个壳桩类、0 条登录线索；业务在 libapp.so + 爱加密载荷 |
| 123云盘 | **未知（需动态分析）** | dex 仅 4 个壳桩类、0 条登录线索；业务在 libapp.so |
| 蓝奏云 / UC 网盘 / 迅雷云盘 | **不可行（资料缺失）** | 沿用 docs/SCOPE.md 第 6 节兜底，不硬凑、不降级 |

**两条必须留档的修正**

1. **夸克/阿里的登录协议在 dex 的 Java 层，不在 Dart 侧**。T-002d 把四家统一记为「协议需动态分析」，对**文件业务协议**成立，对**登录协议**不成立。两家登录链路都可静态读出，结论因此是「需攻关」而不是「未知」。
2. **天翼/123 仍是「未知」且不是遗漏**。dex 侧确实 0 条登录线索，这是技术栈决定的上限，不是没做。

**对 T-005 的输入（本任务不作选择）**

- 硬准入「可行」集合：**只有坚果云 1 个**；
- 「需攻关」集合：百度、夸克、阿里（完成攻关前不计入 Go 的分子）；
- 「未知」集合：天翼、123（不进阶段 2）；
- 「不可行」集合：蓝奏、UC、迅雷（出 MVP）；
- 因此 T-005 的 Go 判据「可行集合 ≥ 2」**当前不成立**，需先完成至少一个网盘的攻关。

**验收核对（11 项）**

| # | 项目 | 结果 |
|---|---|---|
| 1 | 九家网盘每家都有四类结论之一 | 通过 |
| 2 | 坚果云原生登录调用链及会话处理审查完成 | 通过，逐跳行号见 login-feasibility.md 3.1 |
| 3 | 百度 SAPI2 调用链、OAuth 排除、Sdata 缺口审查完成 | 通过，见 3.2；OAuth 常量定性为「只取时间戳」；Sdata 明确「不属于登录链路、未还原」 |
| 4 | 四个 Flutter 各自标未知或需攻关并记阻塞点 | 通过，天翼/123 未知、夸克/阿里需攻关，阻塞点各自不同 |
| 5 | 三个资料缺失网盘沿用不可行 | 通过，见 3.7 至 3.9 |
| 6 | API_FACTS 九家 12 字段齐全 | 通过，每节 1 至 12 编号齐全 |
| 7 | PROVIDERS 已同步 | 通过，登录能力矩阵 + 准入规则 + 6.5 |
| 8 | login-feasibility.md 存在 | 通过，728 行 |
| 9 | 无 OAuth/WebView/cookie/手动 token 降级 | 通过，第 5 节逐网盘排除记录 |
| 10 | 推测与待确认未冒充已验证 | 通过，全篇三档标注，未验证项单列 |
| 11 | T-005 可直接据此筛选候选 | 通过，第 7 节 + 本节输入清单 |

**未完成的动态分析（T-005 之后或另开任务）**

| # | 事项 | 归属 |
|---|---|---|
| 1 | 坚果云 UA 与验证码阈值的服务端行为 | 阶段 2 动态验证 |
| 2 | 百度 tpl 与 appSignKey 常量值定位 | T-002c 遗留 |
| 3 | 阿里 classes18.dex 的 AccountRpc 未反编译 | T-002c 遗留 |
| 4 | 阿里 Havana 二维码流程字段 | T-002c 遗留 |
| 5 | 天翼脱壳、123 Dart AOT | 需新任务卡 |
| 6 | 聚安全 native 是否移植进本项目 | 架构决策，需 ADR |

---


---

## T-002e GitHub Actions CI 基础设施搭建

**阶段**：阶段1前置
**状态**：**已完成（2026-11-29）** —— 五个 workflow 全部实跑通过（build / rust / test / tool-compat / quality-gate）
**依赖**：GitHub 公开仓库已创建并首次 push 完成
**优先级**：高于 T-003 / T-004

### 目标

搭建 GitHub Actions workflow，使后续所有编译、构建、测试、打包可在 CI 完成。
本地不具备编译条件，CI 是唯一编译验证通道。

### 必须覆盖的 workflow

1. build：Kotlin 编译（AGP 9.3.1 / Gradle 9.7.0 / JDK 17 / compileSdk 37 / Build Tools 36.0.0）
2. build：Rust 交叉编译（Rust 1.100.0 / cargo-ndk 4.1.2 / NDK r30 → Android ABI）
3. build：UniFFI 绑定生成（uniffi-bindgen 0.32.2）
4. build：APK / AAB 打包
5. test：单元测试（JUnit 5.14.x + cargo test / nextest）
6. quality-gate：CRAP 门禁（cargo-crap 0.10.0 + Kotlin 侧工具，T-004 定稿后接入）
7. quality-gate：变异测试（pl.droidsonroids.pitest 0.3.0 + cargo-mutants 27.1.0，T-004 定稿后接入）

### workflow 分档策略

- build + test：push 触发，paths 过滤排除 docs/ 和 reverse/
- quality-gate：PR 触发 + 手动 workflow_dispatch 触发，不随每次 push 跑
- 文档改动：不触发 build

### 执行步骤

1. 建立 .github/workflows/ 目录
2. 逐条建立 workflow 文件，先用空项目跑通最小构建
3. 每个 workflow 记录：触发条件、runner 环境、依赖安装步骤、产物、失败重试策略
4. 按 SECURITY.md 的 CI 审查清单逐条核对：secrets 引用、无 echo 敏感变量、artifact 脱敏检查
5. workflow 产物上传为 artifact
6. 在 docs/evidence/ci-setup.md 中记录：runner 环境、依赖版本、触发策略、产物说明

### 约束

- 只搭 CI 骨架，不写业务代码
- workflow 必须可复现：从干净 runner 开始，不依赖本地缓存
- 不得把真实 token / cookie / 账号写进 workflow 或 secrets 之外的地方
- 不假设本地可编译，workflow 是唯一编译验证依据
- 遵守 SECURITY.md 的「公开仓库 CI 安全」章节

### 输出

1. .github/workflows/ 下至少 3 个 workflow：build / test / quality-gate
2. docs/evidence/ci-setup.md
3. 一次空项目 CI 全绿记录（日志链接或截图）

### 验收

- 从干净 runner 触发 build workflow，APK 打包成功
- test workflow 跑通单元测试
- quality-gate workflow 可运行（具体工具等 T-004 定稿后接入）
- 产物可从 Actions 页面下载
- ci-setup.md 记录完整
- SECURITY.md CI 审查清单 5 项全部核对通过

### 打回条件

- workflow 依赖本地缓存或本地文件
- 声称 CI 跑通但无日志证据
- 未记录 runner 环境和依赖安装步骤
- CI 日志或 artifact 中出现真实凭据
- commit message 出现"破解 / 绕过 / 封堵"类描述

### 第 1 轮完成情况（最小 Android 工程 + APK 打包）

**状态**：已完成（2026-11-27 归档）

| 项 | 实测值 |
|---|---|
| commit | `0773aad65d9777451c896c156f082bb15a6ac8c0` |
| commit message | `build: 最小 Android 工程骨架 + 第 1 轮 CI（assembleDebug）` |
| CI 运行 | https://github.com/lxyhyh/netdisk-hub/actions/runs/45863557547 |
| 运行 ID / workflow | `45863557547` / `build` |
| 结果 | **success**（触发 16:58:03Z → 完成 17:00:32Z，总 2m 29s，构建 1m 39s） |
| APK artifact | `app-debug-apk`（Artifact ID `15138789375`，zip 10204286 B，解压后 29209031 B） |
| APK SHA256 | `1038561f0ee8302b47006dd34edc0cac71762c56a0196a0713fc7c7312fd0928` |
| APK 元数据 | `com.netdiskhub.app` / versionCode 1 / 0.1.0 / compileSdk 37 / minSdk 31 / targetSdk 37 |

**本轮新增的工程文件（11 个）**：`.gitignore`（追加构建产物规则）、`settings.gradle.kts`、
`gradle.properties`、`gradle/libs.versions.toml`、`build.gradle.kts`、`app/build.gradle.kts`、
`app/src/main/AndroidManifest.xml`、`app/src/main/kotlin/com/netdiskhub/app/MainActivity.kt`、
`app/src/main/res/values/strings.xml`、`app/src/main/res/values/themes.xml`、
`.github/workflows/build.yml`。

**关键结论**

1. 最小 Android 工程可编译、APK 可生成，artifact 可下载。
2. 实际编译 Kotlin 版本为 **2.4.x**（依据产物 dex 中 `kotlin/Metadata` 的 `mv={2,4,0}`）。
3. Compose 依赖实际版本：ui 1.12.1 / runtime 1.12.1 / material3 1.4.0 / activity-compose 1.13.0，
   对应 compose-bom `2026.09.00`。
4. SDK 安装链路正常：`platforms;android-37.0` 可装，`android-37` 符号链接生效，
   `sdkmanager` 走 `command -v` 分支（`/usr/local/lib/android/sdk/cmdline-tools/latest/bin/sdkmanager`）。
5. Android 构建的警告只有 `libandroidx.graphics.path.so` 无法 strip，本次构建仍 `BUILD SUCCESSFUL`；
   另有 GitHub Actions 平台警告（Node.js 20 deprecated、`actions/setup-java@v4` 弃用），
   与 Android 构建无关。详见 `docs/evidence/ci-setup.md` §7.1 / §7.2。

**未验证 / 待确认**：KGP 精确版本号 2.4.21 未在 CI 日志明文打印（结论为推论链，见
`ci-setup.md` §6.3）；Rust 交叉编译、UniFFI 绑定、Kotlin↔Rust 调用、真机安装运行均未开始。

**第 2 轮**：已完成（见下节「第 2 轮完成情况」）。产物为 `rust/` + `.github/workflows/rust.yml`，
cargo-ndk 产出 arm64-v8a 与 x86_64 的 `.so`；不涉及 UniFFI 与 Kotlin 集成，不改 APK 打包流程。

**第 3 轮**：已完成（见下节「第 3 轮完成情况」）。产物为 UniFFI Kotlin 绑定 + Kotlin→Rust 调用 + APK 内原生库。

**证据归档**：`docs/evidence/ci-setup.md`（runner 环境、依赖版本、产物核验、已知警告、已验证/未验证清单）。

### 第 2 轮完成情况（Rust Android 独立交叉编译）

**状态**：已完成（2026-11-27 归档，commit `b8e1b08`）

| 项 | 实测值 |
|---|---|
| commit | `b8e1b0898cabf6b273d17c8f01f69292d9de73c5` |
| commit message | `build: add standalone Rust Android cross-compilation workflow` |
| CI 运行 | https://github.com/lxyhyh/netdisk-hub/actions/runs/45938734221 |
| 运行 ID / workflow | `45938734221` / `rust` |
| 结果 | **success**（触发 2026-11-27T04:14:03Z → 完成 2026-11-27T04:15:08Z，总 1 分 05 秒） |
| 工具链实测 | Rust **1.100.0** / Cargo **1.100.0** / cargo-ndk **4.1.2** / NDK **30.0.16248370** |
| ABI | `arm64-v8a`、`x86_64` |
| 产物 | `rust-android-libs`（Artifact ID `15172320101`，zip 379922 B） |

**本轮新增的工程文件（5 个）**：`rust/Cargo.toml`、`rust/core/Cargo.toml`、`rust/core/src/lib.rs`、
`rust/rust-toolchain.toml`、`.github/workflows/rust.yml`。

**交叉编译产物（CI 内 `Verify artifacts` 步骤硬断言，非人工目测）**

| ABI | target | 文件 | 大小 | ELF Class | Machine | 导出符号 |
|---|---|---|---|---|---|---|
| arm64-v8a | `aarch64-linux-android` | `libnetdiskhub_core.so` | 449560 B | ELF64 | AArch64 | `netdiskhub_probe` |
| x86_64 | `x86_64-linux-android` | `libnetdiskhub_core.so` | 424656 B | ELF64 | Advanced Micro Devices X86-64 | `netdiskhub_probe` |

**关键结论**

1. Rust → Android 交叉编译链路独立可跑通，不依赖 Android 工程与 APK 打包流程。
2. `rust/rust-toolchain.toml` **确实生效**：CI 日志原文
   `1.100.0-x86_64-unknown-linux-gnu (overridden by '.../rust/rust-toolchain.toml')`。
3. NDK 版本被显式钉死在 `30.0.16248370`：runner 预置的 `ANDROID_NDK_HOME` 指向 27.3.13750724，
   workflow 用三个变量（`ANDROID_NDK_HOME` / `ANDROID_NDK_ROOT` / `ANDROID_NDK`）同时覆盖，
   并在构建前 assert `source.properties` 的 `Pkg.Revision`。
4. Artifact 解压后**无多余根目录**，正好两个文件：`arm64-v8a/libnetdiskhub_core.so` 与
   `x86_64/libnetdiskhub_core.so`。
5. 同一 push 触发的 Android `build` workflow（run `45938734219`，59 秒）也 success，
   构成既有 Android 构建的回归验证，未因新增 `rust/**` 而回退。

**未完成（保留）**

- UniFFI 绑定生成：未开始
- Kotlin ↔ Rust 调用：未开始
- `.so` 集成进 APK：未开始
- 真机安装运行：未验证

**证据归档**：`docs/evidence/ci-setup.md` §10（本轮完整实测记录）。

### 第 3 轮完成情况（UniFFI 绑定 + Kotlin 集成）

**状态**：已完成（2026-11-27 归档）。共 4 次提交，其中前两次失败、第三次全绿、第四次补验收加固；失败原因照录在下。

| 项 | 实测值 |
|---|---|
| 提交 1（实现） | `ce09f860199646be9b9ebb2b8b71325b45bdde73` — `build: T-002e 第 3 轮 Rust UniFFI 绑定 + Kotlin 集成（双 ABI）` |
| 提交 2（修脚本编译） | `1354f13` — `fix: 修复第 3 轮 build workflow 首次运行的脚本编译错误` |
| 提交 3（修 jniLibs 接线） | `4cc08f9` — `fix: 用变体 API 接入 jniLibs，消除 mergeDebugJniLibFolders 隐式依赖错误` |
| 提交 4（验收加固） | `206f052` — `fix: 按官方 16 KB 文档实现 GNU_RELRO 断言 + 增加 zipalign 验收` |
| 第 3 次运行（首次全绿） | https://github.com/lxyhyh/netdisk-hub/actions/runs/45950571670（`45950571670` / `build`，13 步全 success，3 分 01 秒） |
| 最终 CI 运行（第 4 次，验收加固后） | https://github.com/lxyhyh/netdisk-hub/actions/runs/45952694106 |
| 运行 ID / workflow | `45952694106` / `build` |
| 结果 | **success**，14 个业务步骤全部 success（触发 2026-11-27T06:34:11Z → 完成 06:37:11Z，总 3 分 00 秒） |
| APK artifact（第 4 次） | `app-debug-apk`（Artifact ID `15177950350`，zip 10770227 B，digest `sha256:a6f6b9e391952ecfb3c24d7dd4d1568371e32fe6b1940cc427f8e30e2ec1614a`） |
| 下载后 APK（第 4 次） | 30500633 B，SHA256 `725dca77c34e85d6458c65e58bc7699aa5c2af0a74d229ecbb2aaa88077e03ab` |
| APK artifact（第 3 次） | Artifact ID `15175884387`，zip 10770223 B，digest `sha256:7e4c6fed147bf1ae71b741c891e6673760d9f8dffaa1a7615f03f5c944320517`；下载后 30500633 B，SHA256 `f1679f5834f41f2d1771107649cd02b937d719ae8a7485d51f6ec3cbdbecfebf` |
| 并行的 rust workflow | run `45949811566` **success**（`--locked` 生效，无回退） |

**本轮新增/修改的文件（15 个，+1602/−18）**

| 文件 | 作用 |
|---|---|
| `rust/core/src/lib.rs` | 新增 `#[uniffi::export] pub fn probe_magic() -> u32` 与 `uniffi::setup_scaffolding!()`；保留第 2 轮的 `netdiskhub_probe` |
| `rust/core/Cargo.toml` | 增加 `uniffi = "=0.32.2"` 依赖 |
| `rust/core/uniffi.toml` | `[bindings.kotlin] package_name = "com.netdiskhub.core"` |
| `rust/uniffi-bindgen/{Cargo.toml,src/main.rs}` | workspace 内 crate 承载 bindgen CLI（`uniffi_bindgen_main()`），不用 `cargo install` |
| `rust/Cargo.toml` | members 增加 `uniffi-bindgen` |
| `rust/Cargo.lock` | **纳入版本控制**，作为 `--locked` 的锁 |
| `app/build.gradle.kts` | `CargoNdkBuildTask` / `GenerateUniffiBindingsTask` 两个任务类型；`androidComponents.onVariants` 里接 jniLibs 与 Kotlin 生成源；`ndkVersion` / `abiFilters` |
| `app/src/main/kotlin/com/netdiskhub/app/NativeProbe.kt` | Kotlin→Rust 的编译期引用 |
| `gradle/libs.versions.toml` | 新增 `jna = "5.19.1"`（坐标在 build.gradle.kts 里拼出 `@aar`） |
| `docs/ADR/ADR-004-jna-runtime.md` | JNA 引入决策（已批准） |
| `scripts/verify-apk-native-libs.py` | APK 原生库静态校验脚本 |
| `.github/workflows/build.yml` | 新增 NDK r30 / Rust 1.100.0 / cargo-ndk 4.1.2 安装与三步产物校验 |
| `.github/workflows/rust.yml` | 交叉编译命令补 `--locked` |
| `.gitignore` | 补 `__pycache__/` 与 `*.pyc` |

> 上表为前三次提交（`ce09f86` + `1354f13` + `4cc08f9`）的合计。第四次提交 `206f052`
> 只改 2 个文件（+280/−27）：`scripts/verify-apk-native-libs.py` 新增 `check_relro()` 与 `--selftest`，
> `.github/workflows/build.yml` 加 `--selftest` 一行并新增 zipalign 验收步骤。

**CI 实际执行的关键任务**

`cargoNdkBuild`（`cargo ndk ... build --release --locked`，arm64 21.21s + x86_64 5.44s）→
`generateUniffiBindingsDebug`（cargo build uniffi-bindgen 57.56s）→ `compileDebugKotlin` →
`mergeDebugJniLibFolders` → `mergeDebugNativeLibs` → `packageDebug`。
Gradle 汇总：`38 actionable tasks: 20 executed, 18 from cache`。

**APK 内原生库（脚本硬断言，非目测）**

| 条目 | 大小 | 说明 |
|---|---|---|
| `lib/arm64-v8a/libnetdiskhub_core.so` | 353896 B | Rust 核心，4 个 PT_LOAD 全 `0x4000` |
| `lib/arm64-v8a/libjnidispatch.so` | 165992 B | JNA 提供 |
| `lib/arm64-v8a/libandroidx.graphics.path.so` | 10096 B | Compose 传递依赖 |
| `lib/x86_64/libnetdiskhub_core.so` | 371864 B | 4 个 PT_LOAD 全 `0x4000` |
| `lib/x86_64/libjnidispatch.so` | 116904 B | JNA 提供 |
| `lib/x86_64/libandroidx.graphics.path.so` | 10760 B | Compose 传递依赖 |

清单严格等于上述 6 条（多一条少一条都判失败）；全部 `ELFCLASS64`；6 条都 `STORED` 且数据偏移 16 KB 对齐。
`libnetdiskhub_core.so` 动态符号含 `netdiskhub_probe` /
`uniffi_netdiskhub_core_checksum_func_probe_magic` /
`uniffi_netdiskhub_core_fn_func_probe_magic`，两 ABI 一致。

**Kotlin 绑定与集成（已验证）**

1. 绑定文件生成在 `app/build/generated/kotlin/generateUniffiBindingsDebug/com/netdiskhub/core/netdiskhub_core.kt`，
   40751 B，第 6 行 `package com.netdiskhub.core`。
2. 绑定被真正编译进 dex：`classes3.dex` 与 `classes4.dex` 都能 grep 到
   `Lcom/netdiskhub/core/` 与 `probeMagic`，门面类 `Netdiskhub_coreKt` 同时出现。
3. APK 内 `classes*.dex` 共 6 个，累计 28208 KB；`com/sun/jna` 在 `classes2/4/6.dex` 命中，
   说明 JNA 随绑定一起进包。
4. Manifest 合并**没有报错**，也未加任何 `tools:*`；合并后 `targetSdkVersion=37` 采用宿主值
   （JNA AAR 自带的 `targetSdkVersion=25` 被忽略）。

**前两次 CI 失败的原因（照录，不掩饰）**

1. 第 1 次（run `45949811572`）失败在 Gradle 脚本编译：
   `e: app/build.gradle.kts:67:31: Unresolved reference 'io'.` 与 `:101:32: Unresolved reference 'io'.`
   —— 我此前把 `File(...)` 改成了 `java.io.File(...)`，Kotlin DSL 里 `java` 是扩展属性，解析不出包名。
   修法：显式 `import java.io.File`，写回裸 `File(...)`。
   同一次还暴露 `jniLibs.srcDir(...)` 在 AGP 9.3.1 已废弃（`w: 'fun srcDir' is deprecated`）。
2. 第 2 次（run `45950092700`）失败在 `mergeDebugJniLibFolders`：
   `uses this output of task ':app:cargoNdkBuild' without declaring an explicit or implicit dependency`。
   —— 我把 `cargoNdkBuild` 的输出目录以字符串塞进 `sourceSets.jniLibs.directories`，AGP 不知道任务依赖。
   修法：`cargoNdkBuild` 不再手动 set `outputDir`，改为在 `androidComponents.onVariants` 里
   用 `jniLibs.addGeneratedSourceDirectory(cargoNdkBuild, CargoNdkBuildTask::outputDir)` 接入，
   依赖关系由 AGP 建立；同时删掉 `sourceSets` 里的路径注入。

**只支持 arm64-v8a 与 x86_64（明确声明）**

当前原生核心**只**交叉编译并打包 `arm64-v8a` 与 `x86_64` 两个 ABI，其余 ABI 不支持、不承诺。
依据：ADR-004 批准的 ABI 收敛；`app/build.gradle.kts` 的 `ndk { abiFilters += listOf("arm64-v8a","x86_64") }`；
APK 内 `lib/` 只有这两个目录（脚本严格清单断言）。

**第 4 次运行：验收加固（GNU_RELRO 官方断言 + zipalign）**

第 3 次运行虽然全绿，但 `PT_GNU_RELRO` **只打印、不判定**，理由是「结束地址不对齐的情况在 Google 自己的
`androidx.graphics.path.so` 上也存在」。该理由不成立：官方文档
（https://developer.android.com/guide/practices/page-sizes）给的是**三个并列条件，满足任一即合规**：

| 条件 | 内容 |
|---|---|
| A | 无 `GNU_RELRO` 段 |
| B | `(RELRO.VirtAddr + RELRO.MemSiz) % 0x4000 == 0` |
| C | RELRO 之后在同一 LOAD 段内没有可写数据 |

因此「结束地址不对齐」既不等于失败，也不构成免检理由；上游是 Google 的库同样不构成豁免。
`scripts/verify-apk-native-libs.py` 已按 A → B → C1 → C2 顺序实现判定：C1 用官方等式
（`LOAD.VirtAddr + LOAD.MemSiz == RELRO.VirtAddr + RELRO.MemSiz`），C2 把 RELRO 覆盖范围按 16 KB 取整成页区间，
要求该区间内 RELRO 之外无可写字节。**RELRO 起始地址不落在任何 `PT_LOAD` 内时直接判失败，不静默通过。**
另加 `--selftest`，用合成 ELF 回归官方 Example 1–4 与一条「RELRO 不在任何 LOAD 内」负例。

6 个库的判定结果（第 4 次运行日志，全部**合规、无需修复**）：

| 库 | RELRO 结束 | 命中条件 |
|---|---|---|
| `arm64-v8a/libandroidx.graphics.path.so` | `0x6000` | B 否；**C2 合规**（页区间 `[0x4000,0x8000)` 内 RELRO 外无可写字节） |
| `arm64-v8a/libjnidispatch.so` | `0x2c000` | **B 合规** |
| `arm64-v8a/libnetdiskhub_core.so` | `0x5e000` | **C1 合规**（`LOAD#3 [0x5b4e0,0x5e000)` 结束地址相等） |
| `x86_64/libandroidx.graphics.path.so` | `0x7000` | B 否；**C2 合规** |
| `x86_64/libjnidispatch.so` | `0x20000` | **B 合规** |
| `x86_64/libnetdiskhub_core.so` | `0x62000` | **C1 合规**（`LOAD#3 [0x5f3e0,0x62000)`） |

新增的官方 zipalign 验收（`build.yml` 独立步骤，失败即令 workflow 失败）：

```
$ANDROID_HOME/build-tools/36.0.0/zipalign -v -c -P 16 4 app/build/outputs/apk/debug/app-debug.apk
```

CI 日志末行 `Verification successful`，6 个 `.so` 全部 `(OK)`。原有的 python ZIP 偏移检查保留，两者交叉验证。

第 4 次运行 [run 45952694106](https://github.com/lxyhyh/netdisk-hub/actions/runs/45952694106) 14 步全 success；
最终断言输出：

```
PASS: 6 个原生库通过 清单 / ELF / PT_LOAD 16 KB 对齐 / GNU_RELRO 官方条件 / ZIP 页对齐 / 符号 检查
```

**第 4 批补齐（2026-11-29）：test / tool-compat / quality-gate 三个 workflow**

第 1–3 轮只覆盖「APK 能打出来」与「Rust 能交叉编译」，单测与质量门禁是空白。本批补齐后 **T-002e 的七项 workflow 要求全部落地**：

| workflow | 触发 | 对应任务卡第几项 | 实测 run |
|---|---|---|---|
| `build.yml` | push / PR / 手动 | 1–4（Kotlin 编译 / Rust 交叉编译 / UniFFI 绑定 / APK 打包） | 46212592826（success） |
| `rust.yml` | push（`rust/**`）+ 手动 | 2（Rust 双 ABI 交叉编译独立验证） | 46212592738（success） |
| `test.yml` | push（paths 过滤）+ 手动 | 5（JUnit 5 + cargo test） | 46212592685（success） |
| `tool-compat.yml` | push（工具探针路径）+ 手动 | 6–7 的工具可用性证明 | 46211227777（success） |
| `quality-gate.yml` | **PR + 手动** | 6（CRAP 门禁）+ lint / typecheck / test | 46211235895（success，两 job 全绿） |

未做的部分与原因：

- **变异测试（第 7 项）只做到「工具可跑」，没进门禁**：`docs/ARCHITECTURE.md` 的门禁表写明
  「100% 变异覆盖不是阶段 1 硬门禁」，阶段 2 才要求核心模块 ≥ 90%。`tool-compat.yml` 已用
  `ci-tool-probe/pitest-android/` 与 `cargo-mutants` 证明两件工具在 AGP 9.3.1 / Rust 1.100.0
  下可跑（pitest 实测 `mutants=12 detected=11 covered=11`，cargo-mutants 实测单文件 5 个变异体），
  接入产品构建留到阶段 2。
- **五个 workflow 的路径过滤各不相同，均为设计取舍**（2026-11-29 复核修正，见下）：
  - `build.yml` 与 `test.yml` 都用 `paths-ignore: docs/** / reverse/** / **/*.md`，**docs-only 改动不触发**；
  - `rust.yml` 用 `paths: rust/**`，只在 Rust 与自身 workflow 变化时跑；
  - `tool-compat.yml` 用 `paths: scripts/tool-compat/** / ci-tool-probe/**`，只在工具探针变化时跑；
  - `quality-gate.yml` **只有 PR 与手动触发，不随 push 跑**（T-104 卡的设计要求：门禁挂在合并入口）。
  该过滤由 commit 97c2193「独立 test workflow + CI 路径过滤」引入；早期版本确实没有过滤，
  但当前实现已与分档策略一致，此处旧记述作废。

**证据归档**：`docs/evidence/ci-setup.md` §3–§4（第 1 轮）、§10（第 2 轮）、§11（第 3 轮 + 验收加固）。
第 4 批（`test` / `tool-compat` / `quality-gate`）的实测证据在 `docs/TASKS.md` T-104 卡「完成情况」与
`.github/workflows/` 各文件头部注释；`ci-setup.md` 尚未补写该批次小节（记为待办，不虚构章节号）。

---

## T-003（阶段1前置）：UniFFI 构建链最小化集成验证

- 阶段：1 前置
- 状态：**已完成**（2026-11-28）
- 类型：构建验证（**不做业务逻辑**）

### 目标

验证 UniFFI 0.32.2 + cargo-ndk 4.1.2 + Rust 1.100.0 + NDK r30 + Gradle 9.7.0 的完整协同。

本任务所有验证在 GitHub Actions 完成，本地不编译。CI 运行结果作为唯一验证依据。

### 逐条验证

1. `uniffi-bindgen` 生成 Kotlin 绑定
2. Kotlin 2.4.21 编译生成代码
3. Rust 1.100.0 交叉编译到 Android ABI
4. NDK r30 原生库生成
5. Gradle 9.7.0 自动执行绑定生成和 Rust 编译任务
6. APK/AAB 中各 ABI 的 `.so` 正确打包
7. Android 设备实际加载并调用 UniFFI 接口

### 约束

- 最小化工程，不做业务逻辑。
- 不得声称"本地已编译通过"
- 每完成一步即 push，等 CI 结果再继续
- CI 失败时先读日志定位，不盲目重试
- 依赖 T-002e（CI 基础设施）完成

### 验收

1-7 项验证全部在 CI 上完成，每项有 CI 运行日志或 artifact 作为证据。
CI 全绿视为通过；CI 失败项需记录失败原因和回退方案。
不得以"本地已验证"替代 CI 验证。

### 失败回退

先查第三方插件 / UniFFI 任务配置 / Gradle API；**确认为 Gradle 版本问题**才回退到 9.6.1。

### 完成情况（2026-11-28）

CI 实测：`build` run [46150707856](https://github.com/lxyhyh/netdisk-hub/actions/runs/46150707856)，commit `a2a2992`，27 个 step 全部 success，2026-11-28T13:39:38Z → 13:46:25Z（6m47s）。

| 任务卡第 N 项 | CI 证据（原样摘录） | 结论 |
|---|---|---|
| 1 uniffi-bindgen 生成 Kotlin 绑定 | `bindings = app/build/generated/kotlin/generateUniffiBindingsDebug/com/netdiskhub/core/netdiskhub_core.kt`、`size = 105856 bytes`、`OK: 绑定含全部通用接口符号，且无凭据字段` | 通过 |
| 2 Kotlin 2.4.21 编译生成代码 | `Build debug APK` → `BUILD SUCCESSFUL in 1m 45s`；`Verify Kotlin bindings are compiled into the APK` → `OK: dex 含 com.netdiskhub.core 与 probeMagic` | 通过 |
| 3 Rust 1.100.0 交叉编译到 Android ABI | `Verify toolchain versions` 断言 rustc 1.100.0 通过；`rust` workflow 早前已实测双 ABI 产物 | 通过 |
| 4 NDK r30 原生库生成 | `ANDROID_NDK_HOME: /usr/local/lib/android/sdk/ndk/30.0.16248370`，`source.properties` 的 `Pkg.Revision` 断言通过 | 通过 |
| 5 Gradle 自动执行绑定生成和 Rust 编译任务 | 只调 `:app:assembleDebug` 一步，绑定生成与 cargo-ndk 交叉编译自动被触发，无需额外手动命令 | 通过 |
| 6 APK 中各 ABI 的 `.so` 正确打包 | `Verify APK native libraries` 严格 6 条清单通过；逐库 ELF 64-bit / LOAD 段 `p_align 0x4000` / `Class: ELF64` / `Machine` 断言通过；`zipalign -c -P 16 -v 4` → `Verification successful` | 通过 |
| 7 Android 设备实际加载并调用 UniFFI 接口 | `Starting 22 tests on netdiskhub-t003(AVD)` → `Finished 22 tests`；`connectedDebugAndroidTest exit code = 0`；`tests=22 failures=0 errors=0 skipped=0` | 通过 |

#### 运行时证据（第 7 项）

- 系统镜像：`system image = system-images;android-36;google_apis;x86_64`
- 设备启动：`boot completed，第 9 次轮询（约 45 秒）`、`package 服务可用，第 1 次检查`、`60 秒稳定性检查通过`
- 测试执行：`Starting 22 tests on netdiskhub-t003(AVD) - 16` → `Finished 22 tests on netdiskhub-t003(AVD) - 16`，`BUILD SUCCESSFUL in 27s`，`connectedDebugAndroidTest exit code = 0`
- 结果校验脚本：`tests=22 failures=0 errors=0 skipped=0` → `OK: 22 条用例全部通过，T-003 十项与 T-103 十二项均在真实设备上执行`
- 22 条 = T-003 的 10 条（`t01`..`t10`）+ T-103 的 12 条（`providersAreListedGenerically` 等），用例名逐个由 `scripts/verify-android-test-results.py` 断言

#### 产物核验（下载 artifact 后实测，非只看日志）

- `app-debug-apk`：artifact zip 10981630 B，artifact digest `sha256:1283934b3267933c2584a90100320c217adada78283fb6dc9deb1d83571cba83`；解压出的 `app-debug.apk` 30998435 B，`sha256 b8bb7c10e8400ac6ec2bf9822aa3ee2df39c465c4a7ffec7d8d16eb297a28e31`
- `aapt dump badging`：`package: name='com.netdiskhub.app' versionCode='1' versionName='0.1.0' compileSdkVersion='37'`、`sdkVersion:'31'`、`targetSdkVersion:'37'`
- `android-instrumented-test-reports`：119250 B，`sha256:b0bf5aff0b7ba80079e2ad9bc0781174dcb6c2a2c02b449d84f76bf9d90fa5ac`，含 `TEST-netdiskhub-t003(AVD) - 16-_app-.xml` 与每个用例的 logcat

#### 第 8–13 次运行的失败与处置（全部有 CI 日志）

| 运行 | 根因 | 处置 |
|---|---|---|
| 46144407072 | `androidTest` 里写成 `android.app.InstrumentationRegistry`，编译报 `Unresolved reference` | 改为 `androidx.test.platform.app.InstrumentationRegistry` |
| 46145446338 | 模拟器起来后 `surfaceflinger` 走 gfxstream GLDMA 路径，`Assertion failed: !rcEnc->featureInfo()->hasReadColorBufferDma` 后 SIGABRT，`system_server` 重启，安装报 `Can't find service: package` | 改软件渲染并关闭 `-Vulkan,-GLDMA,-GLDMA2` |
| 46147812034 | 稳定性检查里 `adb shell pidof` 返回非 0，在 `set -euo pipefail` 下整条命令替换失败，脚本静默 exit 1 | 取值加 `|| true` 并补空值显式失败分支 |
| 46148545991 | 关闭 GLDMA 后仍在同一路径崩溃（`RegionSamplingThread` → `GoldfishMapper::readFromHost`） | 按 ADR-005 已写的回退方案把镜像从 API 37 退到 API 36 |
| 46149743378 | 应用镜像后测试真跑起来：`Bg.call` 把异步异常包成 `ExecutionException`，导致按 `NetdiskException.*` 断言的 3 条用例误判失败；`t01` 按 `/proc/self/maps` 里的 `.so` 文件名断言，而 `extractNativeLibs=false` 时路径列是 APK 路径 | `Bg.call` 解开 `ExecutionException.cause`；`t01` 改为「`.so` 文件名或 base.apk 路径」二者其一即算映射 |
| **46150707856** | — | **全绿** |

#### 与任务卡约束的对照

- 未声称「本地已编译通过」：本机无 Gradle、无可用 aapt2/NDK 工具链，全部结论取自 CI 日志与下载后的 artifact
- 「CI 失败项需记录失败原因和回退方案」：上表即记录；唯一实际启用的回退是 API 37 → API 36 镜像，`compileSdk`/`targetSdk` 未降级
- 未改动 T-003 之外的构建配置；未新增依赖（`androidx.test` 三件套经 ADR-005 与用户批准后引入）

### 尚未覆盖（明确不属于 T-003）

- API 37 特有行为的运行时验证：模拟器镜像退到 API 36，`targetSdk 37` 的 APK 在 API 36 上运行，只覆盖通用行为
- release 变体的运行时验证（当前只跑 debug）
- 多设备 / 多 ABI 的真实设备验证（模拟器为 x86_64，arm64 仅验证了 APK 静态打包）

---

## T-103（阶段1）：Kotlin UseCase 层与契约测试

- 阶段：1
- 状态：**已完成**（2026-11-28）
- 依赖：T-101、T-102
- 产出：`app/src/main/kotlin/com/netdiskhub/app/usecase/{ProviderUseCases.kt,UseCaseResult.kt}`、`app/src/androidTest/kotlin/com/netdiskhub/app/{ProviderUseCasesTest.kt,TestSupport.kt}`

### 目标

在 UniFFI 之上建立一层**很薄**的 Kotlin UseCase：把阻塞调用包成统一结果、把 Rust 的十类错误映射成统一错误分类、把不透明会话包装成 Kotlin 句柄。这一层不认识任何具体网盘。

### 设计要点

| 要求 | 落地方式 |
|---|---|
| 统一结果 | `UseCaseResult.Success<T>` / `UseCaseResult.Failure`（携带 `UseCaseError(kind, detail)`），调用方不需要 try/catch |
| 统一错误 | `ErrorKind` 十档与 Rust `NetdiskError` 十类一一对应（`AUTH_FAILED` / `HUMAN_VERIFICATION_REQUIRED` / `RATE_LIMITED` / `NETWORK` / `INVALID_ARGUMENT` / `UNSUPPORTED` / `NOT_FOUND` / `ALREADY_EXISTS` / `INVALID_SESSION` / `INTERNAL`） |
| 会话不透明 | Kotlin 侧只有 `SessionHandle(handleId, providerId)`；Rust 的 `Session` 对象、token、cookie 都不出现 |
| 主线程拒绝 | `guarded()` 里检查 `Looper.myLooper() === Looper.getMainLooper()`，命中直接抛 `MainThreadViolationException`（阻塞调用不得在主线程） |
| 不泄漏凭据 | 只用 Provider 返回的 `detail` 文案，不把入参拼进日志或异常 |
| 新增网盘不改此层 | `providers()` 走 `providerIds()` 循环，没有任何按网盘 id 的分支 |

### 契约测试（12 条）

| 用例 | 断言内容 |
|---|---|
| `providersAreListedGenerically` | 两个 Provider 的 id / displayName / authMethods / supportsCursor 都能通用取出 |
| `sameCallShapeWorksForBothProviders` | **同一段调用代码**对 Alpha 与 Beta 都能跑通（seam 的运行时证据） |
| `wrongPasswordBecomesAuthFailedError` | 错误密码 → `AUTH_FAILED`，且 detail 不回显密码 |
| `betaScanLoginBecomesUnsupportedError` | Beta 扫码 → `UNSUPPORTED`；Alpha 扫码成功 |
| `pagingWalksAllEntries` | 逐页取完的条目集合与一次性取完完全一致 |
| `fullFileOperationChain` | mkdir → upload → stat → download → rename → remove 全链路 |
| `missingPathBecomesNotFound` | 不存在路径 → `NOT_FOUND` |
| `illegalPathBecomesInvalidArgument` | `..` 路径 → `INVALID_ARGUMENT` |
| `closedSessionBecomesInvalidSession` | 已关闭句柄再用 → `INVALID_SESSION` |
| `mainThreadCallsAreRejected` | 主线程调用抛 `MainThreadViolationException` |
| `unknownProviderBecomesNotFound` | 未知 Provider id → `NOT_FOUND` |
| `resultAccessorsBehaveAsDocumented` | `valueOrNull` / `errorOrNull` 的语义与文档一致 |

### 验收

- [x] UseCase 层不出现任何具体网盘字段或分支
- [x] 统一结果与统一错误覆盖 Rust 的十类错误
- [x] 会话以不透明句柄暴露，token / cookie 不出现在 Kotlin 可见范围
- [x] 主线程调用被显式拒绝
- [x] 12 条用例在真实 Android 运行时全部通过
- [x] 同一段调用代码对两个 Provider 都成立

### 完成情况（2026-11-28）

- CI run [46150707856](https://github.com/lxyhyh/netdisk-hub/actions/runs/46150707856)：12 条 T-103 用例与 10 条 T-003 用例在同一批次 `Starting 22 tests` 内全部通过
- 用例名由 `scripts/verify-android-test-results.py` 的 `T103` 清单逐个断言，少一条即 CI 失败
- 修复记录：首轮测试把 `Bg.call` 的 `ExecutionException` 直接当失败抛出，导致按具体异常类型断言的用例误判；已在 `TestSupport.kt` 解开 `cause` 后重抛，测试语义才与生产路径一致

---

## T-004（阶段1前置）：CRAP / 变异测试工具兼容性复核

- 阶段：1 前置
- 状态：**已完成（2026-11-29）**
- 类型：工具验证（**不写业务代码**）

### 目标

确认 CRAP 和变异测试工具在 AGP 9.3.1 + Gradle 9.7.0 下可用。

本任务所有工具兼容性验证在 GitHub Actions 完成，本地不编译。CI 运行结果作为唯一验证依据。

### 逐条验证

1. Kotlin 侧 CRAP 工具选型（ADR-001 候选）
2. `cargo-crap 0.10.0` 在 Rust 侧可用
3. `pl.droidsonroids.pitest 0.3.0` 与 AGP 9.3.1 兼容
4. `cargo-mutants 27.1.0` 在 Rust 1.100.0 下可用
5. 所有工具的 CI 退出码和阈值配置可落地

### 约束

- 只做工具验证，不写业务代码。
- 不得声称"本地已验证兼容"
- 依赖 T-002e 完成
- 工具接入 CI 后必须实际跑一次，留下日志

### 验收

1-5 项验证全部在 CI 上完成，每项有 CI 运行日志或 artifact 作为证据。
不兼容项写 ADR 并给替代方案，替代方案同样需在 CI 验证。
不得以"本地已验证"替代 CI 验证。

---

## T-005 Go/No-Go 决策与 MVP 网盘锁定

**阶段**：阶段0
**依赖**：T-002c（登录可行性判定完成）
**状态**：**已完成（2026-11-28），结论 No-Go**（完成情况见本节末尾）

**决策标准（现在定死，不因结果调整）**：

1. **硬准入条件**：原生登录可行性 = 可行
   - 需攻关：可进候选，但必须先完成攻关任务
   - 不可行 / 未知：出 MVP

2. **候选排序维度**（在可行集合内排序）：
   - 协议差异度（认证方式、上传协议差异越大越好，能验证深接口）
   - 客户端校验强度（低优先）
   - 静态资料完整度（高优先）

3. **MVP 锁定 2 个网盘**，一个偏“简单可跑通”，一个偏“有差异能验证抽象”

4. **Go/No-Go 判定**：
   - Go：可行集合 ≥ 2 个
   - No-Go：可行集合 < 2 个，需回头补资料或调整 MVP 范围

**输出（待 T-002c 完成后执行）**：
1. MVP 网盘锁定结论 + 理由
2. 若 Go，进入阶段1（先完成 T-002e CI 基础设施，再并行启动 T-003 / T-004）
3. 若 No-Go，给出补救方案

**约束**：
- 不得为凑数把“需攻关”或“不可行”的网盘拉进 MVP
- 不得因偏好某网盘而放宽准入条件

**完成情况（2026-11-28）**

| 项 | 内容 |
|---|---|
| 决策文件 | `docs/evidence/mvp-go-no-go.md`（340 行 / 21703 B，12 个二级节） |
| 决策结果 | **No-Go** |
| 硬准入数量 | **1**（坚果云，原生登录可行） |
| Go 门槛 | **2** |
| MVP 锁定 | **未锁定任何网盘**，不启动阶段 2 |
| 同步文档 | `docs/PROVIDERS.md` v0.6（§3 / §4 / §6.6 收口）、`docs/RISKS.md` v0.5（R22 关闭 + R27 / R28）、`CHANGELOG.md` |
| 未做 | 未开发 Provider、未改登录协议、未登录真实账号、未发任何真实请求、未抓流量、未修改 Gradle / Rust / CI |

**九家网盘准入结论**

| 网盘 | T-002c 结论 | T-005 处理 | 计入 Go |
|---|---|---|---|
| 坚果云 | 原生登录可行（静态可行，动态未验证） | 唯一符合硬准入 | **是（1）** |
| 百度网盘 | 需攻关 | 不计入，转 T-006 攻关 | 否 |
| 夸克网盘 | 需攻关 | 不计入，攻关优先级 2 | 否 |
| 阿里云盘 | 需攻关 | 不计入，攻关优先级 3 | 否 |
| 天翼云盘 | 未知（需动态分析） | 不进阶段 2 | 否 |
| 123云盘 | 未知（需动态分析） | 不进阶段 2 | 否 |
| 蓝奏云 / UC / 迅雷 | 不可行（资料缺失） | 从 MVP 移除 | 否 |

**为什么不能凑两个**

1. 规则层面：硬准入写死为「可行」，把「需攻关」或「未知」算进分子就是修改规则。
2. 工程层面：三家「需攻关」的阻断点集中在同一类东西——闭源 native 安全组件（夸克 / 阿里为阿里聚安全，百度为 `passport_core` 与 `di` 指纹）。
3. 项目层面：`AGENTS.md` 第 9 条禁止 OAuth / WebView / cookie 降级，而凑数最省事的做法恰恰是降级。

**坚果云验证码风险的处置**

静态核查结论（`v2/ui/signup/TencentCaptchaView.java:29/:73`、APK 内 `assets/TencentCaptchaH5.html` 1522 B）：

- 验证码是**服务端条件触发**的分支（`isNeedRealCaptcha()`，`v2/ui/login/f.java:29-35`），不是每次登录必经；
- 控件是纯客户端代码（`FrameLayout` + `WebView` + 本地 H5），**不依赖官方 App 进程**，但需要腾讯验证码服务（`turing.captcha.qcloud.com/TJCaptcha.js`）生成 `ticket` / `randstr`；
- 因此性质是「第三方闭源 **Web** 服务」，不是「闭源 native SDK」；凭证仍由本项目原生协议（`/mcmd/loginV2`）直接交换，**不构成授权降级**；
- 分类**维持「原生登录可行」**，同时写死降级触发条件（见 `mvp-go-no-go.md` §5.3），`RISKS.md` 新增 R27；
- UA 校验、验证码触发阈值、`tfPasscode` 开关、token 有效期 **全部未验证**（待确认）。

**攻关优先级（只给顺序，不估工时）**

| 优先级 | 网盘 | 主要理由 |
|---|---|---|
| 1 | 百度网盘 | 三通道协议链路已全部找到；RSA / AES / MD5 全在 Java 层可移植；`Sdata` 不在 sapi2 登录链路（0 命中）；剩余问题属可继续挖的静态问题 |
| 2 | 夸克网盘 | 登录链路已读完，唯一卡点是请求体 M9 加密 + `security_sign` 均依赖阿里聚安全 native，单点但硬 |
| 3 | 阿里云盘 | 除聚安全 native 外，`AccountRpc` 所在 `classes18.dex` 未反编译、Havana 二维码字段未读，静态资料尚未读完 |

**11 项验收核对**

| # | 项目 | 结果 |
|---|---|---|
| 1 | 明确判定 Go/No-Go | 通过：**No-Go** |
| 2 | 当前只有 1 家达到硬准入 | 通过：仅坚果云 |
| 3 | 不选择、不锁定两个 Provider | 通过：明确未锁定 |
| 4 | 三个攻关候选比较完整 | 通过：`mvp-go-no-go.md` §6，8 维度比较表 |
| 5 | 建立 T-006 | 通过：见下节，状态待启动 |
| 6 | 坚果云条件验证码与动态未验证事项明确记录 | 通过：§5 四问逐条 + 降级触发条件 + §8 全局边界 |
| 7 | R22 收口关闭 | 通过：`docs/RISKS.md` R22 已关闭，依据本文 |
| 8 | TASKS 同步（T-005 完成 / T-006 待启动 / 底部索引） | 通过 |
| 9 | PROVIDERS 与正式决策一致 | 通过：§6.6 新增 |
| 10 | RISKS 状态与内容同步 | 通过：R22 关闭、R27 / R28 新增、R10 更新 |
| 11 | 未提前启动阶段 1 或伪造 CI 完成 | 通过：T-002e / T-003 / T-004 状态原样保留 |

---

## T-006（阶段0）：百度网盘原生登录攻关与第二家准入验证

**阶段**：阶段0
**依赖**：T-005（已完成，结论 No-Go）
**状态**：**已完成**（2026-11-28）
**类型**：静态取证 + 可行性判定（**不写生产代码、不发真实请求**）

### 目标

把百度网盘从「需攻关」推到「原生登录可行」或明确「不可行」，使 T-005 的 Go 判据「可行集合 ≥ 2」有机会成立。

本任务**不是**实现登录，只是把静态证据链补完整并给出四档结论之一。

### 工作范围（八项，逐条可验收）

1. 继续追 `tpl` / `appSignKey` 的配置来源与注入过程（起点 `SapiConfiguration.java:403/523/857/1071`、`setProductLineInfo` 的调用方）。
2. 追 `SapiDeviceInfo.buildDeviceTokens`（`:82-184`）的 40 个字段，**逐字段分类**为必需 / 条件（受 `diExceptIndex` 或灰度开关影响）/ 可选，并给出分类依据。
3. 查明 `passport_core`（`PassCoreVHelper.java:4-19` 的 6 个 native）与其它 native 安全组件在**选定登录路径**（账号密码 / 短信 / 扫码分别看）中的实际作用。
4. 判断哪些部分能由 Rust 独立复刻，哪些依赖闭源 native；**逐项给结论**，不许写「大概可以」。
5. 明确账号密码路径能否独立实现；**短信与扫码路径分别记录，不得混为一谈**。
6. 检查是否必须移植官方 native 库，或是否需要新增依赖、改变架构。
7. 若涉及新增依赖、引入闭源库或架构变更，**先提 ADR 等批准**，不得擅自实施。
8. 形成完整证据链与明确结论（四档之一）。

### 输出

1. `docs/evidence/login-feasibility.md` §3.2 更新（百度一节补全，结论按实际证据改写）
2. 新增 `docs/evidence/baidu-login-deep-dive.md`：逐项证据表（文件:行号 + 可信度）
3. `docs/API_FACTS.md` 百度登录流程字段按新证据修正
4. `docs/PROVIDERS.md` §3 百度一行同步
5. 结论若涉及依赖变更，另出 ADR 草案（**不实现**）

### 约束

- **不得**直接把百度改成「原生登录可行」——必须有逐项证据支撑。
- **不得**使用真实账号发送登录请求，**不得**抓真实流量。
- **不得**复用官方 App 的私有会话或 cookie。
- **不得**把闭源库移植视为已获批准。
- **不得**在没有证据时宣称 native 依赖可以被替代。
- 可信度只用「已验证 / 推测 / 待确认」；「已验证」只表示静态代码存在，不代表服务端行为已验证。
- App 私有的混淆类名、`p000` 改名规则、`--single-class` 补出流程沿用 T-002d 的口径。

### 验收

1. `tpl` / `appSignKey` 给出取值来源结论（定位到具体调用点，或明确写「静态不可得 + 原因」）。
2. 40 个设备指纹字段完成三类划分，每类有依据。
3. 账号密码 / 短信 / 扫码三条路径**分别**给出「可独立实现 / 需 native / 不可行」结论。
4. 每条结论带 `文件:行号`，且抽查可复现。
5. 四档结论明确（原生登录可行 / 需攻关 / 不可行 / 未知），并说明相对 T-002c 是否变化、为什么。
6. 若结论涉及依赖或架构变更，ADR 草案已提交并经用户批准前不落地。
7. 未新增任何真实请求、未登录真实账号、未把 `reverse/` 纳入 Git。

### 打回条件

- 未读 `passport_core` 的调用链就直接断言「不影响」。
- 把「静态未找到」写成「运行期不需要」。
- 把账号密码、短信、扫码混成一条结论。
- 为达成「转 Go」而放宽判定标准。
- 提交 ADR 之外擅自引入依赖或修改架构。

### 完成后

- 重新评估 T-005 的 Go/No-Go（**由用户拍板**，本任务只给证据与结论建议）。
- 若转 Go，候选组合优先评估「坚果云 + 百度」，但**仍不锁定**，需用户确认。
### 完成情况（2026-11-28）

**状态：已完成。** 结论：**百度整体判为「原生登录可行（静态可行，动态未验证）」**，三条路径分别判为「可独立实现」。相较 T-002c 的「需攻关」**发生变化**，变化依据见下表。

#### 产物

| 文件 | 规模 | 说明 |
|---|---|---|
| `docs/evidence/baidu-login-deep-dive.md` | **新建，857 行 / 74746 B** | 14 节 + 附录 A（勘误登记）+ 附录 B（可信度分布）；每条事实带 `文件:行号` 与三档可信度 |
| `docs/evidence/login-feasibility.md` | 728 → **825 行**，50552 → 60613 B | §3.2 整节改写（含新 3.2.6 复核表）；§2 总表、§4、§5、§6、§7、§8、附录 A/B 同步，全文前后无矛盾 |
| `docs/API_FACTS.md` | 492 → **511 行**，35759 → 39755 B | 百度节 12 项字段更新（第 3、9、10、12 项重写）；总表与全局状态同步；**其他八家一字未改** |
| `docs/PROVIDERS.md` | 267 → **300 行**，21008 → 26378 B | 百度行（能力矩阵 + 登录矩阵）同步；§4 后果段更新；新增 §6.7 |
| `docs/TASKS.md` | 1152 → 本节新增后 | 索引表 + 状态行 + 本节 + 阶段 0 列表 |
| `docs/RISKS.md` | 64 → **更新** | R28 拆分（三家 → 两家）、R5 更新、新增 R29；**未关闭任何未运行时验证的服务端风控风险** |
| `CHANGELOG.md` | 448 → **追加 T-006 条目** | |
| ADR | **无新增** | 本次不需要引入依赖 / 闭源 native / 架构变更（见 deep-dive §10.4） |

#### 八项工作逐条结果

| # | 工作 | 结果 |
|---|---|---|
| 1 | `tpl` / `appSignKey` 来源 | **APK 硬编码明文常量**（`kd/______.java:11` appId / `:14` 国内 appSignKey / `:15` tpl / `:17` 国际 appSignKey）；注入链 13 跳全部落行号；`setProductLineInfo` 全仓 4 处调用方已列全；`DebugSetKey` 覆盖仅 debug 生效（`kernel/debug/C_.java:82-88`）→ release 无运行期来源 |
| 2 | `di` 40 字段 | **40 项逐个定性**：必需 22 / 条件 2 / 可选 16（合计 40）；每行带 `文件:行号`、数据来源、条件逻辑、个人信息风险、Rust 复刻结论；服务端必需性整体标「待确认」 |
| 3 | `passport_core` 六 native | 逐个记录签名 / 参数 / JNI 符号地址 / 调用方 / 三路径关联；全 dex **7 处调用（5 文件）**，**三主链 0 处**；`nm -D` 恰 6 个 `Java_` 导出、无 `JNI_OnLoad`、`RegisterNatives` 0 命中；缺失时有 `catch (Throwable)` 兜底 → **不构成阻断**；另列检索范围 / 命令 / 结果 / 反射与动态注册排查 |
| 4 | 其他 native 安全库 | 8 个库逐个给加载入口 / 调用链 / 关联路径 / 证据 / 影响判断，**均与三条登录路径无调用关系**；另记录一条静态盲区（`libsofiresec.so` 运行时动态下载，不在 APK 内） |
| 5 | 三条路径分别审查 | A 8 跳、B 7 跳、C 4 步，各自完整字段表 + 加密实现 + 阻断依赖逐项检查；统一比较表 11 行 |
| 6 | Rust 可复刻能力 | 10 行清单，五种情形区分；`di` 需 Kotlin 提供的**最小通用输入 10 项**已列出（全为跨网盘通用系统信息，无百度专有语义） |
| 7 | native 移植必要性 | 三条路径**均不需要移植**；逐库给不可替代功能 / 依赖链 / ABI 风险；**不破坏「新增网盘只加 Rust Adapter」**；**不产生 ADR** |
| 8 | 整体四档结论 | **原生登录可行（静态可行，动态未验证）**；相对 T-002c 有 3 处修正 + 1 处勘误登记 |

#### 三处修正 + 一处勘误登记

| # | T-002c 记录 | T-006 实测 |
|---|---|---|
| 1 | `tpl`/`appSignKey` 运行期注入、静态未定位 | **APK 硬编码常量** |
| 2 | `passport_core` 待确认是否影响登录 | **三主链 0 调用 + `catch (Throwable)` 兜底** |
| 3 | `di` 40 字段受灰度裁剪、未分类 | **40 项逐项分类**；`mPrivacyParamesRegulation=false` 使 `dt_params` 实际不生效 |
| 勘误 | `docs/evidence/mvp-go-no-go.md:239` 写「`tpl`/`appSignKey` 静态不可得」 | **已被推翻**。该文件属 T-005 历史产物，**本次不改写**，只在 deep-dive 附录 A 登记 |

#### 验收核对（14 项）

| # | 验收项 | 结果 |
|---|---|---|
| 1 | tpl / appSignKey 找到赋值来源及调用链，或明确静态不可得原因 | **通过**：找到常量位置 + 13 跳注入链 + 4 处调用方 |
| 2 | di 40 字段逐个分类，有数据来源和判断依据 | **通过**：40 行全表，统计 22/2/16 = 40 |
| 3 | passport_core 六个 native 逐个追踪调用链 | **通过**：6 个方法 × 7 处调用点全列，附 JNI 符号地址 |
| 4 | 其他 native 安全库识别与三条路径的实际关联 | **通过**：8 个库 |
| 5 | 账号密码单路径结论 | **通过：可独立实现** |
| 6 | 短信单路径结论（不混） | **通过：可独立实现** |
| 7 | 扫码单路径结论（不混） | **通过：可独立实现** |
| 8 | Rust 可复刻性逐项判断 | **通过**：10 行清单 + 五种情形 |
| 9 | native 移植是否必要、原因和架构影响 | **通过**：不必要，不破坏架构，无需 ADR |
| 10 | 整体四档结论 + 相较 T-002c 变化 | **通过：原生登录可行**，3 处修正 |
| 11 | `baidu-login-deep-dive.md` 存在且每项可定位 | **通过**：857 行 / 74746 B，14 节 |
| 12 | 五份文档同步一致 | **通过**：login-feasibility / API_FACTS / PROVIDERS / TASKS / CHANGELOG（+ RISKS） |
| 13 | ADR 需要时仅提交草案 | **通过（不适用）**：本次无依赖/架构变更 |
| 14 | 安全：无真实凭据、无真实请求、reverse/ 未入 Git | **通过**：`git status` 无 reverse/（`.gitignore:2`）；文档无密钥值 |
| 15 | Git：diff 检查通过，提交与 push 状态明确 | **通过**：见本节末尾 |

> 注：任务卡「验收」小节原列 7 条，T-006 执行指令中另列 15 条验收标准；本节按用户 15 条逐条核对（其中第 6、7 条即卡内「三条路径分别结论」，第 14 条即卡内第 7 条）。

#### 遗留问题（详见 deep-dive §13 与 login-feasibility §8 第 8–12 行）

1. 服务端是否接受本项目构造的 `sig` / `di` —— **动态验证**，静态不可得（本任务禁止发请求）。
2. `diExceptIndex`（`sapi_options`）线上实际下发值 —— **动态验证**。
3. `BAIDUID` cookie 是否必须非空 —— **动态验证**。
4. **百度的「获取短信验证码」接口本次未取证** —— T-006 范围只到「已拿到验证码之后」的登录步骤；实现短信用 B 路径前需补一个小任务。
5. `AccountUtils.O/P/Q`（sofire 配置）是否被其它类赋值 —— **推测**，不构成登录阻断。
6. `libbaiduprotect_sec.so` 的 Java 侧调用链 —— 本次未追，不排除也不作为阻断证据。

#### 对后续决策的影响（只陈述，不做决定）

- 若按本结论计入，硬准入「原生登录可行」数量由 **1（坚果云）** 变为 **2（坚果云 + 百度）**，形式上满足 T-005 的 Go 判据「≥ 2」。
- **但**：①T-005 的历史 No-Go 结论**不改写**；②是否重跑 Go/No-Go 由用户决定；③即使转 Go 也不等于已锁定 MVP 组合；④两个「可行」的静态环境不同质（坚果云依赖腾讯闭源 Web 服务做人机验证；百度核心认证算法不依赖闭源 native，但公共参数 `zid` 依赖 `libfire` 与服务端数据、只能取兜底值），重跑前应先统一口径。

#### 提交

- commit：见 `CHANGELOG.md` T-006 条目与最终报告。


---

---

### T-006 补充收口（2026-11-28）

#### 任务性质

静态证据补充 + 结论校正 + 文档同步。**不写生产代码、不登录、不发请求、不抓包、不引入依赖、不移植闭源 native。** 基线 `0119b1f`，执行前后 `master` 无其它提交。

本轮只做 T-006 遗留的四处缺口，不重复 `tpl`/`appSignKey`/40 项 `di`/`passport_core` 六方法取证。

#### 四项补充结论

| # | 缺口 | 结果 | 结论 |
|---|---|---|---|
| 1 | `libbaiduprotect_sec.so` 加载与调用链 | **已闭环** | APK 内只有 `libbaiduprotect_sec.so`（133168 B）与 `libbaiduprotect_sec_jni_facect.so`（137264 B）；**不存在任何 `libbaidusec*` 文件**；无库 `NEEDED` sec.so、无 dlopen 字面量；两条加载入口（`WBAESCipherImplement.java:17` 静态 + `kh0/____.java:21` 动态插件，后者在本 APK 内缺 4 个依赖 so 走不通）；**仅服务人脸 WBAES、不参与请求构造、不阻断 A/B/C** |
| 2 | 短信发码接口 | **已取证到接口级**，但完整短信登录**仍不成立** | 发码 `POST {wap}/wp/api/login/sms`（前置 `POST passport.baidu.com/cap/init`，失败不阻断）；提交 `POST {wap}/wp/api/login` + `sms=1`+`smsvc`（**修正 T-006 记的 `/v2/sapi/login`**，那是旧 `dynamicPwdLogin` 链）；**阻断点 = `pass-machine.html` 的 WebView 人机验证**，静态不可复刻且 AGENTS.md 第 9 条禁止 WebView 登录 → **B 路径降级为「需攻关」** |
| 3 | 扫码 `hostDeviceId` 生成规则 | **已闭环且结论反转** | 官方客户端**从不赋值**（全仓 `.hostDeviceId =` 赋值 0 命中），恒为 `null`；`pass/http/a.java:333-353` 只拼非空 key/value → 参数**根本不出现**；服务端也不返回该字段。→ 本项目按官方缺省不传即可，**原「任意稳定随机串推测可用」作废** |
| 4 | `cuid` 生成算法 | **已定位官方算法** | `MD5("com.baidu" + ANDROID_ID)` 转大写；黑名单/空值 → `UUID.randomUUID()` + `FUUID` 前缀替换；机型指纹 `MD5(Build.MODEL)[3..15]`；派生字段 `i()` = 4 算子自定义摘要（含 xxHash32 + 反射 PRNG）+ 自定义 Base32，**纯 Java、无 native**；持久化在 `dataDir/.cesium/libbh.so`（数据文件非 so）。**`i()` 当前无法精确复刻**（需移植 `cesium.c.a.*` 且本机无 Java 运行时可产测试向量） |

#### 结论校正（以证据为准，不为维持原判放宽）

| 路径 | T-006 原判 | 补充收口后 | 变化原因 |
|---|---|---|---|
| A 账号密码 | 可独立实现 | **可独立实现** | 证据补齐，判定不变（前置 `cap/init` 失败不阻断，不构成阻断项） |
| B 短信验证码 | 可独立实现 | **需攻关** | 前置人机验证是 WebView 页面，静态不可复刻 |
| C 扫码 | 可独立实现 | **可独立实现（带动态前提）** | `hostDeviceId` 已闭环为「不生成」；残留前提是服务端是否接受该参数缺席 |
| 整体四档 | 原生登录可行 | **原生登录可行（不变）** | 存在 A、C 两条不含静态不可复刻环节的路径 |

另外两处表述校正：

- **扫码加 `sig`**：T-006 记「扫码不加 sig」，实测三个扫码请求都经 `HttpClientWrap.buildParamDTO` → `doSign`（全仓唯一调用点 `HttpClientWrap.java:86-88`）；扫码**加 sig、不发 `di`、不带 cookie**。
- **`di` 分类表述**：40 个位置**始终构造**，被 `diExceptIndex` 排除时**填空字符串而非删除字段**（`SapiDeviceInfo.java:67-187` 共 80 处 `add(`，其中 12 处显式 `add("")`，其余 68 处为三元表达式）；「可选」只描述官方客户端取值来源，**不表示服务端允许删除这些字段**；服务端对 40 项的校验强度**全部待动态验证**。

#### 原 T-006 验收项复核：哪些应判、哪些原不应判通过

| 原验收项 | 原判定 | 补充收口复核 | 说明 |
|---|---|---|---|
| 三条路径均判「可独立实现」 | 通过 | **改为部分不通过** | A、C 成立；**B 不应判「可独立实现」**，应判「需攻关」 |
| 短信路径取证完整 | 通过 | **原不应判通过** | T-006 只取到「已拿到验证码之后」的提交段，发码接口未取证 |
| 扫码路径取证完整 | 通过 | **原不应判通过（已补齐）** | `hostDeviceId` 当时只记「客户端生成」，未定位生成规则；本轮已闭环 |
| native 依赖已排除 | 通过 | **不变** | 本轮补 `libbaiduprotect_sec.so`，结论仍为不阻断 |
| 六类风控库全部定位 | 通过 | **不变** | 本轮另补 `libbaidusec*` 的对应关系（APK 内无此命名文件） |
| `di` 40 字段定性 | 通过 | **不变，但表述需收紧** | 字段与统计有效；须写明「填空串非删除」「服务端必需性未验证」 |
| 提交 commit 与 CI 记录 | 通过 | **不变** | — |

#### 文档同步清单（本轮）

| 文件 | 变化 |
|---|---|
| `docs/evidence/baidu-login-deep-dive.md` | 新增 **§15 T-006 补充收口**（15.0–15.9，含 11 行表 / 6 列步骤表 / 9 行 `hostDeviceId` 表 / `cuid` 逐跳表 / 五类复刻结论 / 更正登记表）；§1.2、§1.3、§5、§13、§13.1、附录 A、附录 B 加修正指引与关闭标记；**T-006 原文一律保留不删** |
| `docs/evidence/login-feasibility.md` | §2 总表百度行、§3.2.3 C 表与「不加 sig」结论、§3.2.6 复核表（新增第 6/7/8 行）、§3.2.7 三路径结论、**新增 §3.2.8 补充收口摘要**、§3.2.3 B 段加旧链纠偏、附录 A 增第 13 项修正与第 15–19 项命令、附录 B 增边界声明 |
| `docs/API_FACTS.md` | 全局状态加百度口径细化；百度第 3 项（短信端点）、第 9 项（分路径结论）、第 12 项（发码已取证 / 新增扫码动态前提）、待确认问题（关闭两项、新增两项）、T-006 增补②（扫码加 sig）、汇总表百度行 |
| `docs/PROVIDERS.md` | §3 百度行（路径细分 + B 阻断点）；**新增 §6.8 补充收口后的准入变化**（含与坚果云的口径对比表） |
| `docs/RISKS.md` | 升 **v0.7**；R29 扩充（扫码动态前提 + `cuid` 派生字段）；**新增 R30**（短信 WebView 人机验证）、**R31**（`hostDeviceId` 服务端接受度）；服务端风控类风险**一律不关闭** |
| `docs/TASKS.md` | 本小节 |
| `CHANGELOG.md` | 本轮条目 |

#### 未解决（保持开放）

1. 服务端是否接受本项目构造的 `sig` / `di`（R29）。
2. `diExceptIndex` 线上实际下发值（R29）。
3. `BAIDUID` 是否必须非空（R29）。
4. 短信人机验证在新设备上是否必然触发（R30）。
5. 服务端是否接受扫码 `hostDeviceId` 缺席（R31）。
6. `cuid` 派生字段 `i()` 的精确复刻（需移植 + 测试向量）（R29）。
7. `AccountUtils.O/P/Q` 运行时是否为空（推测，不阻断）。

#### 边界

本轮**不重跑 T-005、不锁定 MVP、不启动阶段 2**；`docs/evidence/mvp-go-no-go.md` 的历史记录未改写，勘误只在 deep-dive §1.2 指引与本节登记。

---

### T-006 最终一致性校正（2026-11-28）

#### 任务性质

静态证据矛盾校正 + 登录参数闭环 + 文档同步。**不写生产代码、不登录、不发请求、不抓包、不新增依赖、不移植闭源 native；不重新反编译 APK、不重跑 T-006。** 基线 `3af84933ae7b4716a66ad1b01ee8e451d98df94f`。

触发原因：复核发现四处口径不自洽——①`t_cuid` 与 `t_appname` 的字段来源被写反 ②`cuid` 的派生字段 `i()` 是否进入最终请求未证明 ③`sf_zid` 的 `"NoZidYet"` 与十六进制兜底值没有分支关系 ④短信人机验证 WebView 与坚果云 R27 判定口径不一致。

#### 四项闭环结论

| # | 缺口 | 结果 | 关键证据 |
|---|---|---|---|
| 1 | `t_cuid` / `t_appname` 来源 | **已闭环（旧文写反，已更正）** | `SapiDeviceInfo.java:53` 索引 **38 = `t_cuid`**、**39 = `t_appname`**；`:171` 索引 38 ← `confignation.mTPLCuid`，`:181-183` 索引 39 ← `confignation.mTPLAppName`；业务侧唯一调用点 `C_.java:199` 传 `("wangpan_drive", _____(), false)` |
| 2 | `i()` 是否进入最终请求 | **是，已逐跳闭环** | `C_.java:143` → `startup/task/l.java:50` → `DeviceId.java:98-100` → `cesium/h.java:168-186`（`__ == "V"` 时拼 `___ = i(f797_)`）→ 组合串 `"<cuid>|V<i(cuid)>"` → `di` 索引 38 → AES → 请求体。**不复刻则必然不一致** |
| 3 | `sf_zid` 取值分支 | **七分支 + 五种取值已闭环** | `sofire/d/b.java:645-679`；取值 = `"NoZidYet"` / 空串 / 静态缓存 / SP 文件解密值 / **62 位** hex 常量（旧文「56 位」错误）；公共参数 `zid`（`httpwrap/Utils.java:17`）与 `di` 索引 34 同源同值，但 `diExceptIndex` 排除 34 时 `di` 侧为空串 |
| 4 | 验证码 WebView 判定口径 | **与坚果云 R27 同口径** | `ValidationActivity.java:317-323` 只加载 `pass-machine.html`；JS→原生走 `onJsPrompt`（`:28-55`，**非 `addJavascriptInterface`**）；回传仅 `errno`/`msg`/`ds`/`tk`（`ValidationResult.java:4-21`）；`com/baidu/validation` 下 `grep CookieManager|bduss|stoken|ptoken` **0 命中**；认证仍由原生 `POST {wap}/wp/api/login` 完成 |

#### 另两项校正

| 项 | 原表述 | 校正后 |
|---|---|---|
| 人脸 native 对请求的影响 | 「不影响认证或请求构造：否」 | **不影响认证、签名、设备指纹**；但 `SapiAccountManager.java:149-153` 的 catch 会把 `supportFaceLogin` 置假，使 `SapiAccountRepository` 五处（`:801-803`/`:1549-1551`/`:1652-1654`/`:1795-1797`/`:2885-2887`）**少发三个可选能力参数** `liveAbility`/`scanface`/`supFaceLogin` |
| A 密码路径是否存在验证页面分支 | 旧文只记「前置 `cap/init` 失败仍继续」 | **存在**：`NewLoginUtil.java:2107-2145` 在错误码 **50052** 时走 `ValidationService` 人机挑战（`ds`/`tk` 写回 → `onAgainRequestPwdLogin` 重试）；另有整页网页登录兜底错误码清单 |

#### 结论变化（A/B/C 与整体）

| 路径 | 校正前 | 校正后 | 变化原因 |
|---|---|---|---|
| A 账号密码 | 可独立实现 | **可独立实现** | 档位不变；新增「带与 R27 同级的条件性人机验证依赖」说明 |
| B 短信验证码 | 需攻关 | **需攻关** | 档位不变；**理由改写**为「挑战通过条件静态不可复刻」+「是否接受内嵌同一 H5 待拍板」，不再写「违反 AGENTS.md 第 9 条」 |
| C 扫码 | 可独立实现（带动态前提） | **不变** | — |
| 整体四档 | 原生登录可行 | **原生登录可行（不变）** | 成立路径仍为 A / C |

> **一处需用户拍板**：若把坚果云 R27 的口径严格套到百度 B 短信上，B 与 A 同级；两者差别只在「百度官方对短信路径另有网页短信登录兜底」。本报告按保守侧维持「需攻关」，不自行上调。

#### 文档同步清单（本轮）

| 文件 | 变化 |
|---|---|
| `docs/evidence/baidu-login-deep-dive.md` | **新增 §16（16.0–16.6，299 行）作为当前有效结论唯一入口**；改写 §15.4.4（38/39 位）、§15.4.6 行③（`__` = `"V"` 非 `"O"`）与行⑤（`i()` 进请求）、§15.4.6 边界句、§3.3 表行 34（62 位）、§4.5（62 位）、§15.1.6 末行（人脸可选参数）、§15.7.2（降级理由）、§1.2（加再校正指引）；全文日期 2026-11-28 → **2026-11-28** |
| `docs/evidence/login-feasibility.md` | **新增 §3.2.9 最终一致性校正**（7 小节 + 差异表）；改 §3.2.7 第 3 层（B 理由）、§2 总表百度行、§6 风险表（新增 A 路径人机验证依赖行）、§7 注意二（口径差收窄）、§8 未解决问题第 11/12 项（关闭）、头部状态 v1.1 → **v1.3**；日期统一 |
| `docs/API_FACTS.md` | 全局口径细化段改写；百度第 9 项分路径（A 加条件性依赖）、第 12 项（`i()`/`t_cuid`/`zid` 三项新待确认）、待确认问题（新增 2026-11-28 字段口径校正行）、侦察进度表百度行；日期统一 |
| `docs/PROVIDERS.md` | §3 百度行（A 亦带人机验证依赖、B 理由改写）；**新增 §6.9 最终一致性校正之后的准入变化**（含「与 R27 对齐的禁止形态口径表」）；§6.8 与 §6.7 口径段补同质化说明；日期统一 |
| `docs/RISKS.md` | 升 **v0.8**；R29 补 `i()` 已进请求 + `sf_zid` 五种取值与 62 位；**R30 整条重写**（与 R27 同口径 + A 路径也有该分支）；**新增 R32**（整页网页登录兜底分支）；日期统一 |
| `docs/TASKS.md` | 本小节 + 头部「最后更新」 |
| `CHANGELOG.md` | 本轮条目 |

#### 未解决（保持开放）

1. 服务端是否接受本项目构造的 `sig` / `di`（R29）。
2. `diExceptIndex` 线上实际下发值（R29）。
3. `BAIDUID` 是否必须非空（R29）。
4. 服务端是否校验 `cuid` 派生字段 `i()`（R29）。
5. 服务端是否接受 `zid` 兜底值（62 位常量 / 空串 / `"NoZidYet"`）（R29）。
6. 人机验证（A 的 50052、B 的发码与提交）是否在新设备上必然触发（R30）。
7. 服务端是否接受扫码 `hostDeviceId` 缺席（R31）。
8. `B` 档位是否因口径统一而由「需攻关」上调——**需用户拍板**。

#### 边界

本轮**不重跑 T-005、不锁定 MVP、不启动阶段 2**；`docs/evidence/mvp-go-no-go.md` 的历史记录未改写。

### T-006 zid 的 native 依赖与二次查询收口（2026-11-28）

#### 任务性质

现有证据复核 + 文档一致性修正。**不写生产代码、不登录、不发请求、不抓包、不改依赖、不改架构、不移植闭源 native；不重跑 T-006，不重复 CUID/`i()`/人脸/人机验证取证。** 基线 `ba080ea30a3a5af53f86383f4b32b063256eb985`。

触发原因：深度报告 §16 已明确真实 `zid` 存在 native 依赖，但多份摘要仍写「百度三条登录路径均不依赖闭源 native」，口径不一致；且 `SapiDeviceInfo.java:242-249` 的第二次 `getZidAndCheckSafe(...,120)` 是否会改变最终 `di` 与公共 `zid` 未闭环。

#### 工作一：zid 的七条来源与 native 依赖

| 来源 | 需 native | 无 native 时 |
|---|---|---|
| 静态缓存 `sofire/d/b.a` | 读取否、写入依赖 | 停在初值空串或常量 |
| SP `xytk` / `xytk_m` | 读取否、写入由服务引擎 | 恒空串（`grep putString("xytk"` 全仓仅 sofire 包装类） |
| **SP `xyusec` 解密** | **是**（`sofire/l/b.java:257-266` → `l.e.a` → `Asc.dc`） | 空串 |
| **SP `xyus` 加密** | **是**（`sofire/l/d.java:12-62` → `l.e.b` → `Asc.ac`） | `byte[0]`，写不进去 |
| 服务端下发数据 | **是**（经 sofire 服务进程 / `k/c.java` 的 ContentProvider） | 拿不到 |
| 62 位硬编码常量 | 否 | **可取，仅兜底** |
| 空串 / `"NoZidYet"` | 否 | 可取（`"NoZidYet"` 由上层合成） |

**`F.getInstance().re` 直接依赖 native**：`sofire/ac/F.java:248-284` → 静态字段 `com.baidu.sofire.l.e.a` → `Asc.ar(bArr, bArr2)`，无 Java 回退；`sofire/jni/Asc.java:5-8` 静态块 `System.loadLibrary("fire")`。

**四问回答**：①不能稳定生成官方实际存在的真实 zid，只能得到兜底分支的值；②只能是 62 位常量或空串，没有第三种（UUID 分支产出的是未加密种子，无 native 时写不进 SP）；③没有其他静态可得值（六条通道已穷举，`loadLibrary("sofire")`/`loadLibrary("sofiresec")` 全仓 0 命中）；④服务端是否接受——**待动态验证（R29/R33）**，不推测。

#### 工作二：di 二次查询的完整时序

| 阶段 | 公共参数 `zid` | `di` 索引 34 | 已加密 | 已签名 |
|---|---|---|---|---|
| `HttpHashMapWrap()` 构造（`httpwrap/Utils.java:17`） | 事件 id **1** 写入 map | 未生成 | 否 | 否 |
| A `:484-535` / B `:2710-2723` put 字段 | 不变 | 未生成（**都不 `put("di")`**） | 否 | 否 |
| `buildNaCookie` 求值（`ParamsUtil.java:75` → `SapiDeviceInfo.java:67`） | 不变 | 事件 id 1 生成，`:229-254` 末尾加密 | 是 | 否 |
| `sf_zid == "NoZidYet"` 重查（`:242-249`） | **不回写 map** | 事件 id **120** 覆盖 `sf_zid`，加密**前** | 是 | 否 |
| `doSign`（`HttpClientWrap.java:84-105`） | **参与签名** | 不参与（在 cookie `DVIF` 里） | — | 是 |

**五项判断**：①两次取值**可能不同**（事件 id 不同、中间可能有缓存写入）；②A/B 上公共参数与 `di` **互不覆盖**，但取值可能不同；③二次查询在加密**前**；④`zid` **参与签名**，`DVIF` 不参与；⑤A 与 B 同构，**C 扫码 `cookie = null`，不触发 `DVIF` 与二次查询**，公共参数仍照发并签名。

#### 工作三：文档口径修正

统一表述（所有摘要一律沿用）：**百度核心认证算法（RSA 密码加密、`sig` 签名、`di` 的 AES 加密）不依赖闭源 native，但公共参数 `zid` 的真实值存在 native（`libfire`）与服务端下发数据依赖。本项目可尝试复刻官方纯 Java 回退路径，该路径只能产出 62 位硬编码常量或空串，服务端是否接受兜底值尚待动态验证。**

| 文件 | 修改点 |
|---|---|
| `docs/evidence/baidu-login-deep-dive.md` | §1.2、§12.2 第 2 行、§15.9 表首行改写；新增 §17（17.0–17.10） |
| `docs/evidence/login-feasibility.md` | §3.2.7 第 3 层、§7 注意二改写；新增 §3.2.10（6 小节） |
| `docs/API_FACTS.md` | 全局说明、百度第 9 项依据强度、汇总注改写 |
| `docs/PROVIDERS.md` | §3 百度行、§6.7 注意段改写；§6.7/§6.8 标注已被取代；新增 §6.10 |
| `docs/RISKS.md` | R29 补 zid native 依证据；新增 **R33** |
| `docs/TASKS.md` | 本小节 |
| `CHANGELOG.md` | 本条目 |

#### 边界与未解决

A 可独立实现（带条件性人机验证依赖）/ B 需攻关（等用户决定是否接受 H5）/ C 可独立实现（`hostDeviceId` 缺席待验证）—— **三档均未改动**。`i()` 已进入 `t_cuid`，必须复刻；真实 `zid` 当前不能精确复刻，兜底值接受度待动态验证（R29/R33）。本轮**不重跑 T-005、不锁定 MVP、不启动阶段 2**，`docs/evidence/mvp-go-no-go.md` 未改写。

未解决：①服务端是否接受 62 位常量 / 空串 / `"NoZidYet"` 作为 `zid`（R33）②两次 zid 查询在真实环境是否确实返回不同值（需抓包，本轮不做）③`xytk` 的实际来源与刷新频率（服务端行为）④`libfire.so` 的 10 个 native 算法是否可等价重写（本轮不做，需 ADR）。
---
## T-101（阶段1）：定义 UniFFI 深接口

- 阶段：1
- 状态：**已完成**
- 依赖：T-002e（CI 构建链已具备）
- 产出：`rust/core/src/{model,error,provider,ffi}.rs` + `app/src/main/kotlin/com/netdiskhub/app/ProviderProbe.kt`

### 目标

把「一个 Android 客户端管理多家网盘」的**通用**能力固化成 Rust 侧统一接口，
并通过 UniFFI 暴露给 Kotlin。Kotlin 只能看到通用概念，不得接触任何网盘专有字段。

### 交付内容

| 项 | 落地位置 | 说明 |
|---|---|---|
| 统一基础模型 | `rust/core/src/model.rs` | `RemotePath`（自带规范化，拒绝 `.`/`..`/控制字符）、`RemoteFile`、`ListOptions`、`Page`、`Quota`、`TransferOpts`、`TransferReport`、`ProviderInfo` |
| 统一认证输入 | `rust/core/src/model.rs` | `AuthInput` 三态：`Password` / `SmsCode` / `ScanCode`，与 AGENTS.md 第 9 条一致（无 OAuth / WebView / cookie） |
| 会话抽象 | `rust/core/src/provider.rs` + `ffi.rs` | `SessionContext` 内部持有不透明 id；导出层 `Session` 是 `uniffi::Object`，**Kotlin 拿不到任何字符串** |
| 统一错误 | `rust/core/src/error.rs` | `NetdiskError` 十类：AuthFailed / HumanVerificationRequired / RateLimited / Network / InvalidArgument / Unsupported / NotFound / AlreadyExists / InvalidSession / Internal |
| Provider 操作 | `rust/core/src/provider.rs` | `ProviderBackend` 九方法：`info`/`connect`/`list`/`download`/`upload`/`remove`/`rename`/`mkdir`/`quota` |
| UniFFI 导出 | `rust/core/src/ffi.rs` | `NetdiskClient`（句柄对象）+ `providerIds()`；**不导出 trait**，方法逐个转发 |
| Kotlin 编译期验证 | `app/src/main/kotlin/com/netdiskhub/app/ProviderProbe.kt` | 引用全部通用类型与方法，类型不符即编译失败 |

### 关键设计决定

1. **不导出 Rust trait**：UniFFI 0.32.2 支持 `#[uniffi::export] trait`，但导出 trait 会把实现自由度写进对外契约。这里只用 `#[derive(uniffi::Object)]` 句柄 + 普通方法，内部 `Arc<dyn ProviderBackend>` 保持不变。
2. **会话不透明**：`Session` 不暴露 `id`、不暴露 token。Kotlin 只能把 `Session` 原样传回，明文凭据永远不跨边界。
3. **路径在 Rust 侧收口**：`RemotePath::parse` 是唯一入口，拒绝 `..` 与 `..` 段、折叠 `/`，避免每个 Adapter 各写一套拼接导致行为分叉。
4. **探针保留**：`netdiskhub_probe` 与 `probe_magic` 原样保留（CI 的 ELF 符号检查与绑定检查都用它们）。

### 验收

- [x] 统一模型、认证输入、会话、错误、九项操作全部落地，无网盘专有字段
- [x] UniFFI 绑定生成成功，Kotlin 侧引用全部通用类型并通过编译（CI 证明）
- [x] 绑定内无 `token` / `cookie` / `bduss` / `stoken` 等凭据字段（CI 断言）
- [x] 未新增未经批准的依赖；未实现真实网盘请求

### 完成情况（2026-11-28）

**本地自检**：`cargo test --workspace --locked` 在宿主目标通过，12 个测试全绿；本地生成 `netdiskhub_core.kt` 2989 行，`providerIds` / `NetdiskClient` / `Session` / `NetdiskException` / `RemotePath` / `quota` / `mkdir` / `stat` / `probeMagic` 全部命中，凭据字段 0 命中。

**CI 证据**（GitHub Actions，`build` workflow run [46129615494](https://github.com/lxyhyh/netdisk-hub/actions/runs/46129615494)，commit `e6cbbbb`）：

| 项 | 实测结果 |
|---|---|
| `Run Rust unit tests` | `running 12 tests` → `test result: ok. 12 passed; 0 failed` |
| `Build debug APK` | `:app:assembleDebug` 成功（Kotlin 编译含生成的绑定） |
| `Verify UniFFI Kotlin bindings` | `bindings = app/build/generated/kotlin/generateUniffiBindingsDebug/com/netdiskhub/core/netdiskhub_core.kt`，`size = 105856 bytes`，7 个通用符号全命中，无凭据字段、无 `val message` |
| `Verify Kotlin bindings are compiled into the APK` | `OK: dex 含 com.netdiskhub.core 与 probeMagic` |
| `Verify APK native libraries` | 严格清单通过（见 T-102 表） |
| `Verify APK zipalign 16 KB page alignment` | `Verification successful` |

**踩坑（已修，CI 首跑失败原因）**：`NetdiskError` 的文本字段原叫 `message`，UniFFI 把它生成为 `sealed class NetdiskException` 变体的同名属性，与 `kotlin.Throwable.message` 冲突 → `:app:compileDebugKotlin FAILED`，报 `Conflicting declarations: val message: String`（`netdiskhub_core.kt:2569`）。已统一改名 `detail`，并在三处加防护：`error.rs` 注释写明约定、CI 绑定检查新增「不得出现 val message 字段」断言、`ProviderProbe.kt` 对十类错误与三种认证输入做**无 else 的穷尽 when**。

---

## T-102（阶段1）：实现 MockProvider（两个假 Adapter 验证 seam）

- 阶段：1
- 状态：**已完成**
- 依赖：T-101
- 产出：`rust/core/src/{mock_common,mock_alpha,mock_beta}.rs`

### 目标

用两个**行为不同**的假 Adapter 证明统一接口不是为某一家特制的（对应 ARCHITECTURE.md §2 的真 seam 判定：至少两个实现）。

### 两个实现的行为差异

| 维度 | MockAlpha | MockBeta |
|---|---|---|
| Provider id | `mock-alpha` | `mock-beta` |
| 认证方式 | 密码 / 短信 / 扫码 三种全支持 | 只有密码 / 短信，**扫码返回 `Unsupported`** |
| 默认页长 | 2 | 3 |
| 单页上限 | 无额外限制 | `page_size > 100` 返回 `InvalidArgument` |
| 虚拟根目录 | `documents/`、`notes.txt`、`photo.png`、`readme.md` | `a.txt`、`b.txt`、`shared/` |
| 测试数据 | `documents/archive/`、`documents/report.txt` | `shared/team/`、`shared/memo.txt` |
| 总容量 | 1 GiB | 1 TiB |

两者共享 `mock_common.rs` 的内存虚拟文件系统（目录树、上传/下载/续传/重命名/删除/配额语义），登录与服务差异留在各自 Provider 里——这样「文件操作语义一致」与「登录能力可不同」两件事互不干扰。

### 契约测试

`provider.rs` 里的 `run_conformance()` 是**唯一**一套断言，两个 Mock 各自跑一遍，覆盖：

- 认证：错误密码 → `AuthFailed`；正确密码 / 短信 → 签发会话；扫码按 Provider 能力分别断言成功或 `Unsupported`
- 列目录：根目录含各自种子目录；`page_size=2` 逐页取完后条目集合与一次性取完**完全一致**（用 `assert_eq!(seen, expected)` 比对，不只是比数量）
- 配额：`totals` 非空、`used <= total`
- 目录：`mkdir` 成功；重复 `mkdir` → `AlreadyExists`
- 传输：上传字节数等于本地文件长度；同名未覆盖 → `AlreadyExists`；`overwrite=true` 可覆盖；下载内容逐字节相等；`resume_from=6` 时只写剩余字节且结果完整
- 重命名：改名后在新目录能列出
- 错误：删除不存在 → `NotFound`；下载不存在 → `NotFound`；`..` 路径 → `InvalidArgument`；父目录不存在上传 → `InvalidArgument`；伪造会话 → `InvalidSession`

### 验收

- [x] 两个 Provider 实现同一 trait，各自独立虚拟目录与数据
- [x] 登录成功与失败场景均有测试
- [x] 列目录 / 分页 / 配额 / 上传 / 下载 / 删除 / 重命名 / 新建文件夹全部覆盖
- [x] 无效路径、无效会话、重复文件名、目标不存在均返回明确错误分类
- [x] **同一套契约测试**对两个实现都通过
- [x] 测试数据全部虚构（`example.test` 域名、`1300000000x` 手机号、编造凭证）

### 完成情况（2026-11-28）

- 本地 `cargo test --workspace --locked`：12 个测试全绿，其中 2 个是契约测试（Alpha / Beta 各一）
- CI 实测（run [46129615494](https://github.com/lxyhyh/netdisk-hub/actions/runs/46129615494)）：`test mock_alpha::tests::satisfies_unified_contract ... ok` 与 `test mock_beta::tests::satisfies_unified_contract ... ok` 同一次运行内均通过，另有 `rejects_scan_login`（Beta 只）与 `virtual_root_is_independent`（两者）
- APK 产物实测（下载 artifact 后核验，非只看日志）：`app-debug.apk` 30965609 B，sha256 `dbeeaa46bf8858f899499b71a065acfdd9c73f03c7d88dfa5faa6f9a75359124`；`aapt dump badging` 为 `package: name='com.netdiskhub.app' versionCode='1' versionName='0.1.0' compileSdkVersion='37'`、`sdkVersion:'31'`、`targetSdkVersion:'37'`
- 原生库清单（`unzip -Z1` 实测 6 条，与 CI 严格断言一致）：`lib/arm64-v8a/{libandroidx.graphics.path.so, libjnidispatch.so, libnetdiskhub_core.so}`、`lib/x86_64/{同三项}`；两个 core 库的 `readelf -sW --dyn-syms` 均含 17 个 `uniffi_netdiskhub_core_*` 导出，含 `_fn_func_provider_ids`、`_fn_constructor_netdiskclient_new`、`_fn_method_netdiskclient_{connect,list,download,upload,remove,rename,mkdir,quota,stat}`，以及保留的 `netdiskhub_probe` 与 `_fn_func_probe_magic`
- CI：`build.yml` 与 `rust.yml` 均新增 `cargo test --workspace --locked` 步骤；Android 构建、双 ABI 检查、UniFFI 绑定检查、APK 原生库检查全部保留
- 踩坑记录：两个 Mock 的契约测试并行执行时会争用同名临时文件（`Os { code: 2, kind: NotFound }`），已改为按 Provider id 分文件

## T-104（阶段1）：CRAP ≤6 与 lint / typecheck / test 门禁接入

**阶段**：阶段1
**状态**：**已完成（2026-11-29）**
**依赖**：T-003（UniFFI 构建链）、T-004（工具选型）
**优先级**：阶段 1 的合入前置

### 目标

把 `docs/ARCHITECTURE.md` §8 门禁表里「阶段 1：CRAP ≤ 6（CI 硬门禁）」真正接进 CI，
并让 lint / typecheck / test 三类检查在同一个 workflow 里以「任一不满足即非零退出」的形式存在。

### 设计要点

| 要点 | 决定 | 理由 |
|---|---|---|
| 触发方式 | `pull_request` master + `workflow_dispatch`，**不随 push 跑** | push 已有 `build.yml` 覆盖「APK 能打出来」；本 workflow 单次 5–9 分钟，挂 push 上会把反馈延迟拉长 |
| 文件 | `.github/workflows/quality-gate.yml`，两个 job | Android 与 Rust 的工具链完全不重叠，拆开可并行、失败定位更直接 |
| Rust CRAP | `cargo llvm-cov --lcov` → `cargo crap --fail-above` | `--fail-above` 本身就是门禁，不在 CI 里写第二套阈值判定 |
| Kotlin CRAP | `enableUnitTestCoverage`（JaCoCo XML）→ `scripts/tool-compat/crap_from_jacoco.py` | Maven 生态没有可用 Kotlin CRAP 工具（T-004 结论） |
| Kotlin CRAP 口径 | `--include com.netdiskhub.app --exclude com.netdiskhub.app.ProviderProbe` | UniFFI 生成绑定与纯编译期探针不该被手写代码的门禁约束 |
| 失败语义 | 每个 Gate 透传真实退出码，不做 `continue-on-error` | 「警告也算过」会让门禁失去意义 |
| 报告 | 两个 job 都 `if: always()` 归档日志与 JSON 到 artifact | 失败时要能定位到具体函数与具体 gate |

### 为什么必须 include / exclude

不用 `--include com.netdiskhub.app --exclude com.netdiskhub.app.ProviderProbe` 时，
全量 464 个方法里有 17 个超阈值 6，**全部来自不该被约束的两类代码**：

| 类别 | 代表 | CRAP | 原因 |
|---|---|---:|---|
| UniFFI 生成绑定 | `Netdiskhub_coreKt.uniffiCheckApiChecksums`（comp=14） | 210.00 | 工具产物，不是手写代码 |
| 同上 | `Disposable$Companion.destroy`（comp=12） | 156.00 | 同上 |
| 纯编译期探针 | `ProviderProbe.describe`（comp=10） | 110.00 | 宿主机没有可执行路径，覆盖率恒 0 |
| 同上 | `ProviderProbe.exercise`（comp=8） | 72.00 | 同上 |

不排除的后果是门禁永远红，且红的原因与手写代码质量无关。

### 验收

- [x] `.github/workflows/quality-gate.yml` 存在，`on` 只有 `pull_request` 与 `workflow_dispatch`
- [x] Android job 含 lint / typecheck / 单测 / 用例数断言 / CRAP 五个 gate
- [x] Rust job 含单测 / 用例数断言 / CRAP / clippy / rustfmt 五个 gate
- [x] 任一 gate 失败即 workflow 失败（无 `continue-on-error`）
- [x] 两侧 CRAP 阈值均为 6，且超阈值时实际返回非零
- [x] 报告可下载并能定位到失败模块（artifact `quality-gate-android` / `quality-gate-rust`）
- [x] Rust 与 Kotlin 手写代码在阶段 1 全部门禁下均为 0 个超阈值函数
- [x] 在 CI 上真实跑通一次并留日志

### 完成情况（2026-11-29）

#### 真实 CI 证据

`quality-gate` run [46211235895](https://github.com/lxyhyh/netdisk-hub/actions/runs/46211235895)
（commit `5ad7c1f`，`workflow_dispatch`）—— 两个 job 全绿：

| job | 耗时 | 结果 |
|---|---:|---|
| `android quality (lint / typecheck / test / CRAP)` | 5m24s | success |
| `rust quality (test / CRAP / clippy / fmt)` | 1m48s | success |

Android 侧逐 gate 实测（取自 job 日志）：

| Gate | 命令 | 实测输出 |
|---|---|---|
| 1 lint | `gradle :app:lintDebug` | `BUILD SUCCESSFUL in 3m 2s`，`lint exit=0` |
| 2 typecheck | `:app:compileDebugKotlin :app:compileDebugUnitTestKotlin` | `BUILD SUCCESSFUL in 18s`，`compile exit=0` |
| 3 单测 | `:app:testDebugUnitTest` | `BUILD SUCCESSFUL in 15s`，`unit test exit=0` |
| 3b 用例数 | `verify-jvm-tests.py` | `kotlin totals: tests=32 failures=0 errors=0 skipped=0` + `kotlin test gate OK` |
| 4 CRAP | `:app:createDebugUnitTestCoverageReport` + `crap_from_jacoco.py` | `report.xml` 229928 B；`methods=84 over_threshold=0`；最差 `UseCaseResultKt.valuedDetail CRAP=5.00 (comp=5 cov=0.97)` |

Rust 侧逐 gate 实测：

| Gate | 命令 | 实测输出 |
|---|---|---|
| 5 单测 | `cargo test --workspace --locked --no-fail-fast` | 全绿 |
| 5b 用例数 | `verify-rust-tests.py` | `rust test gate OK`（当时门槛 66） |
| 6 CRAP | `cargo llvm-cov --lcov` + `cargo crap --fail-above` | `lcov files: 14`；`cargo-crap 0.10.0` 报告 `netdiskhub-core 185 函数 / 0 超阈值`、`uniffi-bindgen 1 函数 / 0 超阈值`，标题行 `✅ No CRAP threshold violations` |
| 7 clippy | `cargo clippy --all-targets -- -D warnings` | `Finished dev profile in 18.95s`，零告警 |
| 7 rustfmt | `cargo fmt --all -- --check` | 无输出（`fmt.log` 0 B） |

#### 工具版本（本次 CI 实测）

| 工具 | 版本 / 断言方式 |
|---|---|
| rustc | `1.100.0 (0ef1bc386 2026-11-09)`，`case` 断言前缀 |
| cargo-llvm-cov | `0.9.2`，由 `taiki-e/install-action@v2` 安装，`grep -q` 断言 |
| cargo-crap | `0.10.0`，同上 |
| NDK | `30.0.16248370`，读 `source.properties` 的 `Pkg.Revision` 断言 |
| cargo-ndk | `4.1.2`，`--locked` 安装 |

#### 一处必须记住的口径差异

同一份代码，**本机自测 127 个方法与 CI 84 个方法**，两者都 0 超阈值，但数字不能混用：

- 本机用 `kotlinc` 把主源码与测试源码一次性编到同一目录，`jacococli report --classfiles` 指向该目录，
  于是**测试类本身也被计入**（例如 `ProviderUseCasesHandleRejectionTest.assertInvalidSession` CRAP=3.07）
- CI 的 `createDebugUnitTestCoverageReport` 只对 `debug` 编译产物出报告，测试类不参与

因此**门禁口径以 CI 为准**，本机数字只能用来预演「有没有函数会超」。

#### 过程中发现并修掉的真实回归

commit `5b08161` 为把 CRAP 压到 ≤6 而拆分函数时，顺手改写了三处会直接暴露给 Kotlin 的文案。
`build` run [46211227723](https://github.com/lxyhyh/netdisk-hub/actions/runs/46211227723) 在真机上实测到回归：
`UniffiRuntimeTest.t09_errorsCrossTheUniffiBoundary` FAILED，`java.lang.AssertionError at UniffiRuntimeTest.kt:279`
（断言 `detail.contains("..")`，而文案已被改成「路径中不允许出现点段」）。

已在 commit `755668f` 修复并新增 `boundary_messages_are_part_of_the_contract` 把文案锁死：

| 场景 | 恢复后的文案 |
|---|---|
| 路径含 `.` / `..` 段 | `路径中不允许出现 . 或 .. 段` |
| mkdir / upload 父目录不存在 | `父目录不存在：<path>` |
| rename 目标父目录不存在 | `目标父目录不存在：<path>` |

修复后 `build` run [46212592826](https://github.com/lxyhyh/netdisk-hub/actions/runs/46212592826) 22 条仪器测试全绿。
**结论：错误文案是对外契约，降复杂度不得改措辞。**

#### 与既有 workflow 的关系

| workflow | 触发 | 职责 |
|---|---|---|
| `build.yml` | push / PR / 手动 | APK 打包 + UniFFI 绑定 + 原生库 + 16 KB 对齐 + 仪器测试 |
| `test.yml` | push（paths 过滤）+ 手动 | Kotlin JVM 单测 + Rust 单测（快速回归） |
| `rust.yml` | push（`rust/**` 过滤）+ 手动 | Rust 双 ABI 交叉编译 |
| `tool-compat.yml` | push（工具探针路径）+ 手动 | T-004 的四件工具可用性证明 |
| `quality-gate.yml` | **PR + 手动** | lint / typecheck / test / CRAP / clippy / fmt 六类门禁 |

#### 尚未覆盖

- **变异率不在本 workflow**：阶段 1 按 `docs/ARCHITECTURE.md` 不卡变异；阶段 2 接入时把
  `ci-tool-probe/pitest-android/` 的配置搬进产品构建即可（ADR-002 已复核工具可用）
- **CRAP 只覆盖 Rust 与 Kotlin 手写代码**：没有对 Gradle 脚本、workflow YAML、Python 脚本做复杂度度量
- **lint 目前只有 AGP 内置 lint**：detekt / ktlint 未引入（新依赖需先走 ADR）

---
## T-201（阶段2）：坚果云原生登录与文件操作离线实现

**阶段**：阶段2
**状态**：**离线实现完成，未注册进 Provider 列表**（2026-11-29）
**依赖**：T-101（统一 Provider 接口）、T-102（MockProvider 验证 seam）、T-005R（准入判定 Go）
**优先级**：阶段 2 的第一家网盘

### 目标

用坚果云作为第一家真实网盘，把「登录 + 文件操作」按官方客户端协议在 Rust Provider
Adapter 里实现出来，验证 T-101 的深接口在真实协议上是否成立。

**本任务不联网**：所有协议细节只依据仓库内既有 APK 静态证据与 `docs/API_FACTS.md`，
用可控的假 HTTP 传输回放脱敏固定响应做离线验证。

### 实现边界（来自任务书）

| 约束 | 落地方式 |
|---|---|
| 协议全在 Rust Provider Adapter | 请求构造 / 响应解析 / 错误映射 / 认证状态全部在 `rust/core/src/nutstore_*.rs` |
| Kotlin 不得出现坚果云专有字段 | 本任务未改任何 Kotlin 文件 |
| 保持 UniFFI 接口与不透明 Session | 未新增导出方法；`Session` 仍是句柄对象 |
| 优先补可离线测试的部分 | 请求构造 / 响应解析 / 错误映射 / 认证状态管理，全部有单测 |
| 用假传输而不是真实账号 | `RecordingTransport` 回放固定响应，无真实请求 |
| 不把未知写成事实 | 短信 / 扫码登录明确 `Unsupported`；下载续传明确 `Unsupported` |
| 不用 OAuth / WebView / cookie 提取 | 只有 `/mcmd/loginV2` 账号密码一条路径 |

### 新增文件

| 文件 | 行数 | 内容 |
|---|---:|---|
| `rust/core/src/local_file.rs` | 60 | 从 `mock_common.rs` 抽出的本地文件读写（下载落盘 / 上传读盘） |
| `rust/core/src/nutstore_files.rs` | 约 850 | 文件接口 wire 层：请求构造、响应解析、错误码映射 |
| `rust/core/src/nutstore_backend.rs` | 约 800 | `ProviderBackend` 实现（九项操作）+ 离线测试 |

既有文件改动：`json.rs`（新增 `Json::Int(i64)`，保住 64 位整数精度）、
`nutstore_wire.rs`（Authorization 语义修正）、`nutstore_auth.rs`（凭据增加 `machine_name`）、
`mock_common.rs` / `mock_alpha.rs` / `mock_beta.rs`（改为复用 `local_file`）、
`lib.rs`（注册三个新模块）。

### 两处必须记下的协议修正

**1. Authorization 头的语义此前实现错了。**

旧实现是 `Base64(token)-Base64(uid):userName`，真实客户端（`connection/i.java:1291-1293`）是
`Base64(userName) + "-" + Base64(machineName) + ":" + token`，**token 是明文不参与 Base64**。
依据：`zl.java:177-182` 的 `E()` 返回 userName（为空回落 login_name）、`zl.java:188-190` 的 `d()`
返回 machine_name、`zl.java:196-198` 的 `H()` 返回 token、`utils/y.java:124-126` 的 `H()` 是标准 Base64。
已按此改写并加两条断言锁死（`authorization_matches_client_format`、`authorization_keeps_the_token_in_plain_text`）。

**2. 列目录的端点此前文档写的是 `getDirV1`，UI 实际走 `getMetaData?list=true`。**

`connection/i.java:268-303` → `connection/w.java:438-452`（5 参重载）→ 端点常量 `O = "/mcmd/getMetaData"`，
query 带 `sndId` / `sndMagic` / `path` / `list=true` / 可选 `etag` / 可选 `marker`；`list=false` 取单个对象。
`connection/w.java:409-420` 的 `getDirV1` 分支在 UI 链路里**不被直接调用**。本实现按实际调用链走 `getMetaData`。

### 为什么需要 `Json::Int(i64)`

坚果云的 `sandboxId` / `magic` / `size` / `mtime` / `version` 都是 Java long，
原先统一走 `Json::Number(f64)`，超过 2^53 会丢精度，拼 `sndId` / `sndMagic` 的十六进制时会给出错误的 id。
现在整数走 `Json::Int(i64)`，只有带小数点或指数的才转 f64。测试用 `9007199254740993`（2^53+1）与 `i64::MAX` 锁死。

### 已实现的操作

| 操作 | 端点 | 关键点 |
|---|---|---|
| `info` | 无 | `display_name="坚果云"`，`auth_methods=["password"]`，`supports_cursor=true` |
| `connect` | `POST /mcmd/loginV2` → `GET /cmd/getUserInfoV3` | 只有账号密码；短信 / 扫码 → `Unsupported` |
| `list` | `GET /mcmd/getMetaData?list=true` | `marker` 续页直到 `truncated=false`，再按 `page_size` 切页 |
| `stat` | `GET /mcmd/getMetaData?list=false` | 单对象；缺 `objectType` 报 `Internal` |
| `download` | `GET /mcmd/getFile` | 先 `stat` 拿 `version`；`resume_from>0` → `Unsupported` |
| `upload` | `POST /mcmd/uploadFile` | 裸字节流不是 multipart；`overwrite` 时带 `pup=1`；硬限 524288000 B |
| `remove` | `POST /mcmd/deleteFileV1` 或 `deleteDirV1` | body 是 **JSON 数组** `[{path, version}]` |
| `rename` | `POST /mcmd/renameObjectV1` | `{srcPath, srcVersion, destName, objectType}`；跨目录本地就拒 |
| `mkdir` | `POST /mcmd/mkdir` | body `{path}` |
| `quota` | 复用 `getUserInfoV3` 的 `usedStorageSize` / `totalStorageSize` | `total` 为 0 当未知（`None`） |

### 明确不做的事

- **不注册进 `provider_ids()` 与 `NetdiskClient::new`**：Rust 侧还没有真实 `HttpTransport` 实现，
  注册出来的 client 在真机上每次 `connect` 都会失败，且会连带改动 `UniffiRuntimeTest.kt:83` 与
  `ProviderUseCasesTest.kt:55` 的 `listOf("mock-alpha","mock-beta")` 断言。注册是独立的一步。
- **不实现短信 / 扫码登录**：静态证据里协议未还原完整，明确 `Unsupported` 而不是猜。
- **不实现断点续传**：客户端没有 Range 实现（只有错误码 `RangeNotSatisfied`），服务端是否接受待确认。
- **不实现搜索 / 移动 / 复制 / 历史版本**：不在 T-201 范围内。
- **不发任何真实请求**，不提交任何真实凭据。

### 验收

- [x] 登录只用 `/mcmd/loginV2` 账号密码一条路径，无 OAuth / WebView / cookie
- [x] 九项 `ProviderBackend` 操作全部有实现（`info` / `connect` / `list` / `download` / `upload` / `remove` / `rename` / `mkdir` / `quota`）
- [x] 每个操作都有离线单测，测试只用 `RecordingTransport` 回放固定响应
- [x] `cargo test --workspace --locked` 全绿（**104 passed**，原 67 → 104）
- [x] `cargo clippy --workspace --locked --all-targets -- -D warnings` 零告警
- [x] `cargo fmt --all -- --check` 干净
- [x] CRAP 全部 ≤ 6（**259 个函数，0 个超阈值**）
- [x] 未改任何 Kotlin 生产代码、未新增第三方依赖、未改 Gradle / workflow
- [x] 未联网、未使用真实账号、未记录真实凭据

### CI 实测（commit `5f5d893`，补记 commit `c5cb551`）

| workflow | run | 有关本任务的实测结果 |
|---|---|---|
| `rust` | [46220178394](https://github.com/lxyhyh/netdisk-hub/actions/runs/46220178394) success | `test result: ok. 104 passed; 0 failed; 0 ignored` |
| `test` | [46220178352](https://github.com/lxyhyh/netdisk-hub/actions/runs/46220178352) success | Kotlin JUnit 5 与 cargo test 两条链全绿 |
| `build` | [46220178350](https://github.com/lxyhyh/netdisk-hub/actions/runs/46220178350) success | APK 打包 + 绑定断言 + 双 ABI 原生库清单 + 16 KB 页对齐 |
| `quality-gate`（手动 dispatch） | [46220887331](https://github.com/lxyhyh/netdisk-hub/actions/runs/46220887331) success | rust job：104 passed、cargo-crap `netdiskhub-core 258 函数 / 0 超阈值`、`✅ No CRAP threshold violations`、clippy 零告警、fmt 干净；android job：lint exit=0、compile 通过、`kotlin totals: tests=32 failures=0 errors=0 skipped=0`、`crap: methods=84 over_threshold=0` |

最高 7 个函数均为 CRAP 6.0 / CC 6 / 覆盖 100%：`is_accepted`（两个 Mock 各一处）、`map_known_error`、`to_error`、`Parser::parse_value`、`Parser::read_unicode_escape`、`run_conformance`。

**口径一致**：CI 的 per-crate 表是 `netdiskhub-core` 258 函数 + `uniffi-bindgen` 1 函数 = **259**，与本机 `bash /tmp/crap4.sh` 报的 259 是同一个总数。

### 尚未验证（不能当成已验证）

- **服务端行为一律未验证**：所有结论都来自静态读码，没有一次真实请求。
- **`machine_name` 的生成算法未定位**：客户端把它存本地库（`dao/x.java:14`），全仓只见到读取与清空，
  没有写入点。本实现用固定可辨识值 `netdiskhub-android`，不伪装成官方客户端。
- **上传是否真的无分片**：`checkBlockV1` 等五个分片接口在官方客户端里是死代码（无调用点），
  但服务端是否接受单请求大文件上传未验证。
- **`pup=1` 的确切语义**：静态证据只显示它是上传的覆盖开关，服务端如何解释未验证。
- **未处理的错误码**：37 个错误码只映射了 11 个到文件语义，其余退回登录那套通用映射。


## T-201b（阶段2）：坚果云生产 HTTP 传输层

**阶段**：阶段2
**状态**：**已完成 —— 四个阶段全部落地并经 CI 验证**（2026-11-30）
**依赖**：T-201（坚果云离线实现）、T-005R（MVP 已批准）
**优先级**：阶段 2 当前唯一任务

### 目标

把 `NutstoreBackend` 从「只能跑 `RecordingTransport`」推进到「能通过真正的 HTTP 传输层执行原生协议」，
同时把整文件内存缓冲的隐患从上传/下载路径上清掉。

**关键边界**：真正的联网只能由用户主动操作触发；本批**不发送任何真实请求**。

### 分阶段与当前状态

| 阶段 | 内容 | 状态 |
|---|---|---|
| 一 | HTTP 技术方案 ADR（`docs/ADR/ADR-006-rust-http-client.md`） | **已完成，已批准**（提案 2026-11-29，用户批准 2026-11-30） |
| 二 | 生产传输层实现（仅 HTTPS、证书校验、超时不带敏感信息、重定向策略） | **已完成**（commit `053b4a8`，ureq 3.5.2） |
| 三 | 流式上传 / 下载（不整文件进内存） | **已完成**（commit `66a39a9`，未新增依赖） |
| 四 | 注册进 `provider_ids()` / `NetdiskClient::new` | **已完成**（commit `5813ecf`） |

### 三条硬约束（来自任务书）

1. **在流式传输完成以前，真实传输层不得启用上传 / 下载接口**，必须明确返回 `Unsupported`。
   不能以现有 Mock 测试通过代替流式实现。
2. **`pup=1` 语义未确认**，真实联网版本**暂不开放覆盖上传**，不得把未经验证的覆盖行为当作已支持。
3. **不得把 token 暴露到 UniFFI 或 Kotlin**；`provider_ids()` 只枚举，不进行任何网络连接。

### 验收

- [x] ADR-006 获批（2026-11-30 用户批准；依赖锁定 `ureq =3.5.2`）
- [x] 生产传输层实现：仅 HTTPS、证书校验始终开启、无跳过校验开关 —— `https_only(true)` + `disable_verification(false)`；构造器只有 `new` / `with_settings` / `with_trusted_roots`，最后一个只换信任根、不关校验
- [x] 重定向默认不跟随；`Authorization` 不泄漏给非预期主机（有测试） —— `max_redirects(0)` + `redirect_auth_headers(Never)`，3xx 由 `status_kind` 判为 Redirect 并映射 `Network`；回环测试断言 302 不被跟随
- [x] 超时、证书错误、HTTP 错误、重定向、响应体超限均有测试 —— `rust/core/tests/ureq_transport_loopback.rs` 22 条 + `ureq_transport.rs` 内联 22 条
- [x] 错误映射为 `NetdiskError::Network`，文本不含请求头 / 请求体 / 密码 / token / cookie / 完整签名 URL（有测试） —— 错误分类只用本项目固定中文文案，`classify_ureq` / `classify_io_error` 均不拼接 `ureq::Error` 的 Display
- [x] 上传从本地文件流式读取、下载流式写入目标文件（有测试），失败时清理临时文件 —— 生产传输层已接入：上传把 `File` 交给 ureq，下载按 64 KiB 写临时文件并在完整成功后 `rename`；回环 HTTPS 测试覆盖大文件上传与截断 / 超额 / 写失败
- [x] 流式传输接口的默认实现返回 `Unsupported`（有测试） —— `HttpTransport` 的 `send_file` / `download_to` 默认实现即 `Unsupported`；真实 `UreqTransport` 已实现两者
- [x] `provider_ids()` 返回 `["mock-alpha","mock-beta","nutstore"]`，且构造 `NetdiskClient("nutstore")` 不触发任何网络请求（有测试）
- [x] 两条既有仪器测试断言同步更新，MockAlpha / MockBeta 行为不回退 —— CI 实测 25 条仪器测试全绿（run 46226392399）
- [x] Kotlin UseCase 不新增坚果云专有判断 —— `ProviderUseCases.kt` 未改动
- [x] 双 ABI 构建成功、CRAP ≤ 6、lint / typecheck / test / quality-gate 全绿（CI 实测） —— build 46226392399 / rust 46226392446 / test 46226392415 / quality-gate 46226924559 全 success

### 明确不做

- **不发真实请求**：不登录真实账号、不发验证码、不上传、不下载、不删除。
- **不把 CI 测试改成真实账号测试**。
- **不实现验证码 / 二次验证交互**：收到 `HumanVerificationRequired` 必须明确返回，不自动绕过、不跳网页登录。
- **不声称 `machine_name` 与官方算法相同**：当前固定标识只是本项目的临时自有标识。
- **不把 User-Agent 的实际参数编造为已验证值**：保持可配置。

### 尚未验证（不能当成已验证）

- ~~`ureq 3.5.2` + `ring` 在 NDK 30 下两个 ABI 是否都能编译（需 CI 实测）~~ —— **已由 CI 证实**：rust run `46394472620` 双 ABI 交叉编译成功，build run `46394472706` APK 内两个 ABI 的 `libnetdiskhub_core.so` 分别为 2493840 B / 2776400 B。
- ~~新增静态库后 16 KB 页对齐是否仍满足~~ —— **已由 CI 证实**：两库 `PT_LOAD` 全部 `0x4000` 对齐，ZIP 内 `compress_type=0` 且 `data_offset` 十六进制 `0x1bdc000` / `0x1e64000` 均 16 KB 对齐。
- `zid` 兜底值、`hostDeviceId` 缺席等服务端接受度（属百度侧，本任务不涉及）。
- 坚果云服务端是否接受本项目构造的全部请求（本批不验证）。

### 完成情况（2026-11-29，阶段三 / 四）

| 项 | 内容 |
|---|---|
| commit | `66a39a9` 流式接口改造（6 文件 +592/−62）／`5813ecf` 注册 Provider（8 文件 +260/−9） |
| 传输层接口 | `HttpRequest.body` 改为 `RequestBody`（`Bytes` / `File`）；`HttpTransport` 新增 `send_file` 与 `download_to`，默认实现返回 `Unsupported` |
| 上传 | 从本地文件流式读取（`local_file::file_body`），只按 metadata 校验大小（`payload_size`），不再整文件读进内存 |
| 下载 | 响应流直接写目标文件（`local_file::stream_download`），失败时把 status + 错误体交回 Adapter 映射，并清理临时文件 |
| 覆盖上传 | `options.overwrite == true` 在**任何请求之前**直接返回 `Unsupported`（`pup=1` 语义未确认） |
| 生产传输层 | **未实现**。`ffi.rs` 的 `nutstore_transport()` 返回 `UnavailableTransport`，登录明确报 `Network`，不发 DNS / TCP / 读文件 |
| 注册 | `provider_ids()` = `["mock-alpha","mock-beta","nutstore"]`；`NetdiskClient::new("nutstore")` 走 `nutstore_backend()`，构造不触网 |
| Manifest | 新增 `android.permission.INTERNET`，注释写明请求只由用户显式操作触发 |
| 仪器测试 | 22 → **25** 条（`t11_nutstoreClientIsRegisteredWithoutNetwork`、`nutstoreIsEnumerableWithoutTouchingTheNetwork`、`nutstoreRejectsScanLoginAsUnsupported`） |
| Rust 测试 | 104 → **124** passed（`scripts/verify-rust-tests.py` 的 `MIN_PASSED` 同步为 124） |
| CI | build `46226392399` success / rust `46226392446` success / test `46226392415` success / quality-gate `46226924559` success |

**仍然没有做的事**：没有发出任何真实请求；没有登录真实账号；没有实现验证码或二次验证交互；`machine_name` 仍是本项目的临时自有标识；User-Agent 参数仍是占位默认值且可配置。

### 完成情况（2026-11-30，阶段二：生产 HTTP 传输层）

| 项 | 内容 |
|---|---|
| commit | `053b4a8` 接入 ureq 传输层（11 文件 +2137/−97）／`3a35a95` 仪器测试不得触发真实请求（3 文件 +23/−33）／`c9dc9a8` 回环测试移出 `src/` 并补齐分支覆盖（5 文件，含 R 重命名） |
| 依赖 | `ureq = { version = "=3.5.2", default-features = false, features = ["rustls", "gzip"] }`；dev-dependencies `rustls 0.23` + `rcgen 0.14.10`（不进 Android 产物） |
| 信任策略 | `RootCerts::WebPki`（webpki-roots 内置 Mozilla 根证书），**不依赖 Android 系统/用户 CA**；`disable_verification(false)`，无跳过校验的公开开关；`with_trusted_roots` 只替换信任根集合（仅供测试） |
| 明文请求 | `https_only(true)` —— 非 HTTPS 在建立连接前即被拒，映射 `InvalidArgument`「请求被拒绝：传输层只允许 HTTPS」 |
| 重定向 | `max_redirects(0)` + `max_redirects_will_error(true)` + `redirect_auth_headers(Never)`；3xx 不当成功，`status_kind` 判 Redirect 后映射 `Network`「服务端返回了重定向，本项目不跟随重定向」 |
| 代理 | 显式 `proxy(None)`，不读 `HTTP_PROXY` 之类环境变量 |
| 超时 | 全部分段显式设置：resolve 10s / connect 20s / send_request 30s / send_body 600s / recv_response 60s / recv_body 600s；`global` 默认 `None`（只受分段约束） |
| 响应体上限 | 元数据与登录体 `MAX_METADATA_BODY = 8 MiB`；下载错误体 `MAX_ERROR_BODY = 8 KiB`（截断后仍交回 Adapter 映射业务码） |
| 状态码 | `http_status_as_error(false)`，4xx/5xx 与 304 都当正常响应返回，由 Adapter 判语义 |
| 流式上传 | 本地 `File` 直接交给 `ureq::Agent::run`，`Content-Length` 由文件元数据推导（`lazy_file_size`）；不预先读入内存、不手写 `Content-Length` |
| 流式下载 | `Body::into_reader()` 按 64 KiB 分块写 sink；只写临时文件 `.NAME.PID.SEQ.part`，**完整成功后才 `rename` 覆盖目标**，失败清理临时文件 |
| 错误映射 | `map_ureq_error` / `classify_ureq` / `classify_connection` / `classify_tls` / `classify_redirect` / `classify_response` / `classify_io_error` 全部返回本项目固定中文文案，**不拼接 `ureq::Error` 的 Display**（其 `RequireHttpsOnly` 会带完整 URL） |
| 测试 | `rust/core/tests/ureq_transport_loopback.rs` 22 条集成测试（rustls + rcgen 现场签发 CA，回环 HTTPS 服务）+ `ureq_transport.rs` 内联 22 条单测 |
| `scripts/verify-rust-tests.py` | `MIN_PASSED` 124 → `053b4a8` 时 150 → `c9dc9a8` 时 **172** |

**回环测试覆盖（任务书第十项十点）**：明文 HTTP 被拒 / 证书校验成功与失败 / 不跟随重定向 / 超时映射 / HTTP 错误状态映射 / 元数据体超限 / 下载超额与截断与写失败 / 上传大文件流式读取 / 下载不整块入内存 / 错误与日志不泄漏敏感值。

**CI 实测（commit `c9dc9a8`）**

| Workflow | Run ID | 关键实测 |
|---|---|---|
| `rust` | `46394472620` | success（cross-compile 双 ABI） |
| `test` | `46394472787` | success |
| `build` | `46394472706` | `BUILD SUCCESSFUL in 1m 52s`；仪器测试 `tests=25 failures=0 errors=0 skipped=0`；`lib/arm64-v8a/libnetdiskhub_core.so 2493840 B`、`lib/x86_64/libnetdiskhub_core.so 2776400 B`，均 STORED 且 `data_offset` 16 KB 对齐 |
| `quality-gate`（手动 dispatch） | `46395271579` | rust：`passed=172`、`lcov files: 18`、**`cargo crap` 333 函数 0 超标**（最高 10 项均 6.00 / CC 6 / 覆盖 100%）、clippy 与 fmt 通过；android：`lint exit=0`、`kotlin totals: tests=32 failures=0`、`crap: methods=84 over_threshold=0` |

**体积与耗时影响**：APK artifact 由 `11109335 B`（run `46226392399`）增至 `13161896 B`（run `46394472706`），**+2052561 B（约 +2.0 MB / +18.5%）**，来自 ring + rustls + webpki-roots 静态链接；`libnetdiskhub_core.so` arm64 由约 1.6 MB 级增至 **2493840 B**。整条 `build` run 由 6m42s 增至 7m34s。

**本任务仍然没有做的事**：没有发出任何真实坚果云请求（不登录、不发验证码、不上传下载删除）；没有登录真实账号；没有实现验证码 / 二次验证交互；`machine_name` 仍是本项目临时自有标识；User-Agent 参数仍是占位默认值；`overwrite=true` 与 `resume_from>0` 仍返回 `Unsupported`（`pup=1` 与 Range 语义未确认）；服务端是否接受本项目构造的请求**未验证**。


---
## T-202（阶段2）：坚果云 Android 端到端功能切片（登录 / 目录浏览 / 下载）

- 状态：**已完成**（2026-12-03，全部验收项由 CI 实测）
- 阶段：2
- 依赖：T-201b
- 目标：把项目从「Rust 后端已接入 HTTP、Android 只有静态首页」推进到「用户可以在手机上实际操作坚果云」。
  必须交付完整操作链：打开 App → 输入账号密码 → 主动登录 → 查看根目录 → 进入子目录 → 选择文件 → 下载到手机。
  只做坚果云，不提前接入百度网盘。

### 交付内容

| 模块 | 文件 | 说明 |
|---|---|---|
| 状态机 | `app/src/main/kotlin/com/netdiskhub/app/ui/AppController.kt`（313 行） | 登录 / 列目录 / 翻页 / 进入 / 返回上级 / 刷新 / 下载 / 退出 / 关闭；所有网关调用在单线程 worker 上执行；会话句柄只在内部持有 |
| ViewModel | `app/src/main/kotlin/com/netdiskhub/app/ui/AppViewModel.kt`（70 行） | 用 `State<AppUiState>` 暴露状态；`onCleared` 里释放 controller 与线程池；`Factory` 建单线程 executor 与缓存目录 |
| 界面 | `app/src/main/kotlin/com/netdiskhub/app/ui/NetdiskHubApp.kt`（244 行） | 登录页 + 目录页 + 提示条；无网络调用、无协议细节 |
| 纯展示逻辑 | `ui/EntryDisplay.kt` / `ui/ByteSize.kt` / `ui/DirectoryTrail.kt` / `ui/LoginValidation.kt` / `ui/AppUiState.kt` | 从 Compose 文件里拆出来，可被宿主机单测完整覆盖 |
| 网关接缝 | `usecase/ProviderGateway.kt` + `usecase/UseCaseProviderGateway.kt` | 让 ViewModel 不依赖 cdylib；只暴露 `providers` / `openSession` / `closeSession` / `listFiles` / `download` 五个操作 |
| SAF 下载 | `ui/SaveTarget.kt` + `ui/AndroidSaveTarget.kt` + `MainActivity.kt`（56 行） | `ACTION_CREATE_DOCUMENT` 选位置 → 下载到私有缓存临时文件 → 复制到 SAF Uri → 清理临时文件 |

### 架构约束的落实方式

- **UI 不直接调用 UniFFI**：`NetdiskHubApp` 只接收 `AppViewModel` 与一个 `onRequestSave` 回调，没有任何 `NetdiskClient` / `Session` 引用。
- **ViewModel 不含坚果云协议细节**：`AppController` 只认 `ProviderGateway` 接口，坚果云的签名、请求头、`sndId` / `sndMagic` 全在 Rust 侧。
- **Kotlin 不拼远程路径**：进入目录直接用 `RemoteEntry.path`（来源是 `RemoteFile.path.value`），`DirectoryTrail` 只保存路径栈。
- **阻塞调用不在主线程**：`ProviderUseCases.guarded` 自带 `requireBackgroundThread`；`AppController.submit` 是唯一后台入口。
- **重组不触网**：状态由 `mutableStateOf` 承载，Composable 只读状态、只发事件；只有 `login()` 会发起真实请求。

### 安全边界

- 凭据只在内存中传递，登录尝试结束（成功或失败）后密码输入状态立即清空。
- 不写 SharedPreferences、不写普通文件、不打日志；`SessionHandle.toString()` 只输出句柄 id 与 providerId。
- 不使用 OAuth / WebView / Cookie 提取 / 手动 token 导入。
- 收到 `HUMAN_VERIFICATION_REQUIRED` 时如实提示并终止，不自动绕过。
- 测试全部走 `mock-alpha`（虚构账号 `alpha@example.test`），CI 不发送任何真实坚果云请求。

### 测试

| 类型 | 文件 | 条数 |
|---|---|---|
| JVM 单测 | `app/src/test/kotlin/com/netdiskhub/app/ui/AppControllerTest.kt` | 20 |
| JVM 单测 | `ui/LoginValidationTest.kt` / `ui/MessageForTest.kt` / `ui/DirectoryTrailTest.kt` / `ui/ByteSizeTest.kt` / `ui/EntryLabelTest.kt` | 4 / 4 / 4 / 3 / 5 |
| 仪器测试 | `app/src/androidTest/kotlin/com/netdiskhub/app/AppControllerIntegrationTest.kt` | 8 |

仪器测试走真实 Rust Mock Provider（`mock-alpha`），证明的是「界面事件能一路走到 Rust 并带回目录与文件、下载能落盘」，不是坚果云服务端行为。

### 门禁脚本调整

| 脚本 | 改动 |
|---|---|
| `scripts/verify-jvm-tests.py` | `MIN_TESTS` 63 → **72**；`REQUIRED_CASES` 追加 5 条 `EntryLabelTest` 用例名 |
| `scripts/verify-android-test-results.py` | `EXPECTED_MIN` 25 → **33**；新增 `T202` 八条用例名并纳入 `missing` 判定 |
| `.github/workflows/quality-gate.yml` | Gate 4 追加 `--exclude com.netdiskhub.app.ui.NetdiskHubAppKt`，注释写明理由：`@Composable` 声明式 UI 树在宿主机没有调用者、覆盖率恒 0，Compose 编译器展开本身会抬高圈复杂度；取值 / 分支 / 格式化逻辑已全部移到可测文件 |

### CI 实测

| Workflow | Run ID | 关键实测 |
|---|---|---|
| `test` | `47004358899` | success |
| `build` | `47004358803` | `BUILD SUCCESSFUL in 3m`；仪器测试 `tests=33 failures=0 errors=0 skipped=0`，日志原文「OK: 33 条用例全部通过，T-003 十项、T-103 十二项与 T-202 八项均在真实设备上执行」；artifact `app-debug-apk` id `15672595291`、`13213798 B`、digest `sha256:956166499a975bba16f2c798a3d3289bbf66fbd9458a9f00b3159a5d3d4ed4c4` |
| `quality-gate`（手动 dispatch） | `47006206287` | rust quality success、android quality success（含 `lint` / `typecheck` / `test` / 两侧 CRAP） |

### 期间修复的真实缺陷

| 缺陷 | 表现 | 修法 |
|---|---|---|
| ViewModel 获取方式 | `by viewModels()` 依赖 `activity-ktx`，而工程只声明了 `activity-compose` | 改用 `ViewModelProvider(this, factory)[AppViewModel::class.java]`，不新增依赖 |
| 仪器用例分页假设错误 | `loginListsTheRootDirectoryAndKeepsTheSession` 与 `downloadCopiesTheRemoteFileIntoTheSaveTarget` 失败：Alpha 根目录 4 项、默认页长 2，`readme.md` 在第二页 | 新增 `loadAllPages()` 辅助，翻到底再断言（commit `7a2cbfa`） |

### 仍然没有做的事

- 没有登录真实坚果云账号，没有发出任何真实请求。
- 没有实现验证码 / 二次验证交互；收到 `HUMAN_VERIFICATION_REQUIRED` 只提示不绕过。
- 没有实现上传、删除、重命名、新建文件夹的界面（Provider 层已具备，UI 只开放登录 / 列目录 / 下载）。
- 没有实现记住密码、自动登录、跨进程恢复会话。
- 没有做下拉刷新手势（用明确的「刷新」按钮）。
- 服务端是否接受本项目构造的登录与文件请求**未验证**。

---
## T-203（阶段2）：坚果云文件上传（含分片）

- 状态：**进行中** —— 工作 A 已完成（2026-12-03）、工作 B 取证已完成并判 A（2026-12-08，见 `docs/evidence/nutstore-upload-deep-dive.md`）；工作 C 及之后等待 T-202 真实设备验收
- 阶段：2
- 依赖：T-202（真实服务端验收）、T-201b（已完成）
- 性质：**协议证据补齐 + 实现**。不是纯编码任务。

### 目标

让用户能把手机上的文件上传到坚果云，并在上传失败时得到明确结论。必须同时产出两类东西：

1. **协议证据**：分片上传到底存不存在、服务端是否接受普通上传之外的分片路径——静态证据 + 动态验证计划。
2. **可用功能**：至少把「普通上传」在真机上跑通；分片上传只有在证据成立时才实现，不成立就明确记录为「不实现」并写原因。

**非目标**：不做多线程并发 upload、不做秒传（hash 预检）、不做覆盖上传（除非 pup=1 语义被证实）、不做断点续传（除非 Range 语义被证实）。

### 起点：当前代码事实（已验证，实现前必须先读）

| 项 | 现状 | 证据位置 |
|---|---|---|
| 普通上传 | 已实现，裸字节流 `POST /mcmd/uploadFile` | `rust/core/src/nutstore_files.rs:436-458`（`upload_request`）、`nutstore_backend.rs:309-341` |
| 上传大小上限 | `524_288_000` 字节（即 **500 MiB**，1 MiB = 1048576 B），超限返回 `InvalidArgument` | `nutstore_files.rs:37`（`MAX_UPLOAD_BYTES`）、`local_file.rs:197-213`（`payload_size`） |
| 流式上传 | 已实现，`File` 直交 `ureq`，`Content-Length` 由元数据推导 | `ureq_transport.rs`（`send_file`）、ADR-006 §8 |
| 上传成功判定 | `status == 200` 才 `parse_stat`，否则错误映射 | `nutstore_files.rs:448-458`（`parse_upload`） |
| `overwrite=true` | **任何请求前**返回 `Unsupported`（「覆盖上传依赖尚未确认的 pup=1 语义」） | `nutstore_backend.rs:316-321` |
| `resume_from>0`（download） | **任何请求前**返回 `Unsupported`（「Range 续传是否被服务端接受尚未确认」） | `nutstore_backend.rs:276-281` |
| `resume_from>0`（upload） | 起点状态为「未检查，被静默忽略」；**已由工作 A 修复**，现在与 download 对称，在任何请求前返回 `Unsupported` | `nutstore_backend.rs:324-329` |
| 进度反馈 | **不存在**。`TransferOpts` 只有 `overwrite`/`resume_from`；`TransferReport` 只有 `bytes`/`resumed_from` | `rust/core/src/model.rs:171-187` |
| 分片接口 | `checkBlockV1`/`checkBlockListV1`/`storeBlockV1`/`storeBlockListV1`/`writeObjectMetaV1` 在 `NutstoreApi.java` 有声明，**全仓 0 调用点** | `docs/evidence/index-坚果云.md` §「未启用的分片上传」；`reverse/nutstore/sources/sources/nutstore/android/v2/data/remote/api/NutstoreApi.java` |

### 工作分解

#### 工作 A：先修既有缺口（不依赖真实设备，可立即做）——**已完成（2026-12-03）**

1. `upload` 增加与 `download` 对称的 `resume_from > 0` 防护：在**任何请求之前**返回 `Unsupported`，文案说明「上传的断点续传依赖尚未确认的分片协议」。
   验收：`upload(resume_from=1)` 返回 `Unsupported` 而不是发请求；`TransferReport.resumed_from` 不再有「静默返回 0」的第二条路径。
2. 加回归测试，断言「被拒绝发生在 `transport.send_file` 之前」。

> 这两条不扩大功能，只是让两个方向的语义一致。可在 T-202 真机验收前完成。

#### 工作 B：分片上传协议证据补齐 —— **已完成（2026-12-08），判定 A**

证据来源只允许三种：①`reverse/nutstore/sources/`（已反编译，覆盖率 100%）②`docs/evidence/index-坚果云.md` ③动态验证（需用户授权）。**不得**参考其他客户端、网页端、第三方 SDK 的实现来「补全」协议。

必须回答的问题，每个都要写「已验证 / 推测 / 待确认」并带 `文件:行号`：

| # | 问题 | 判据 |
|---|---|---|
| 1 | 五个分片接口真的是死代码吗？有无反射 / 动态代理 / `Method.invoke` 调用点？ | 搜索 `checkBlock`/`storeBlock`/`writeObjectMeta` 的字符串常量、反射调用、`Retrofit` 动态接口构造 |
| 2 | 死代码是「从未启用」还是「被 feature flag 关闭」？ | 找同名 feature flag / 开关常量 / 服务端下发开关 |
| 3 | 500 MiB 上限是客户端硬限还是服务端限制？ | `delegate/xa.java:537` 等四处的上下文；是否有服务端返回的错误码与之对应 |
| 4 | 超过 500 MiB 的文件官方客户端怎么办？ | 是否有「大文件走别的通道」的分支（P2P、离线下载、桌面端提示） |
| 5 | `storeBlock` 的 `metrics_name` Query 参数具体值是什么？ | `NutstoreApi.java` 里该参数是常量引用 `com.bytedance.applog.aggregation.MetricsSQLiteCacheKt.METRICS_NAME`，需反查实际字符串 |
| 6 | `writeObjectMetaV1` 的 body 结构（`HashMap<String,Object>`）有哪些键？ | 找构造该 map 的调用点（若无调用点则记「无证据」） |

**产出**：`docs/evidence/nutstore-upload-deep-dive.md`，结论三选一：

- **A 分片协议存在且可复刻** → 进入工作 D
- **B 分片协议存在但不可复刻**（如密钥/native/服务端开关） → **不实现**，写明阻断点
- **C 分片协议不存在或从未启用** → **不实现**，把 500 MiB 上限写成明确的用户可见限制

三种结论都必须给出。**不允许**因为「接口声明存在」就判 A。

#### 工作 C：普通上传的端到端打通（依赖 T-202 真机验收）

1. Provider 层：确认 `upload` 在真实会话下可用（当前只被 Mock 与离线测试覆盖）。
2. Kotlin 层：`ProviderGateway` 增加 `upload`（当前只暴露 5 个操作，upload 不在界面可达面）。
3. 界面：目录页增加「上传」入口 → `ACTION_OPEN_DOCUMENT` 选本地文件 → 上传到当前目录 → 进度 → 完成/失败提示。
4. 上传目标若已存在：按 `AlreadyExists` 明确提示，**不自动覆盖**（`overwrite` 仍为 Unsupported）。

#### 工作 D：分片上传实现（仅当工作 B 判 A）

- 分片大小、并发数、重试策略**全部以证据为准**，不得凭经验取值。
- 必须先写 ADR（新增能力，属架构扩展）。
- 若工作 B 判 B 或 C，本工作**整段跳过**，并在 TASKS.md 写明「不实现 + 原因 + 证据」——不得留空，也不得标「已完成」。

#### 工作 E：进度反馈

**问题**：`ProviderBackend` trait 的 `upload`/`download` 是同步返回 `TransferReport` 的，没有回调位置。加进度需要改 trait 签名，属架构变更。

两个方案，**必须在实现前选定并在 ADR 里写明理由**：

| 方案 | 做法 | 代价 |
|---|---|---|
| E1 | `TransferOpts` 增 `progress: Option<Arc<dyn TransferProgress>>`，trait 签名不变，实现里按块回调 | UniFFI 需要把 trait 导出成 callback interface；Kotlin 侧实现回调；所有 Provider 都要接受这个字段 |
| E2 | 不改 trait，`TransferReport` 增 `chunks: u64`，进度只在完成后可见；UI 只显示「上传中」不定进度 | 界面无法显示百分比，但零架构变更 |

**默认取 E2**（最小改动、零 UniFFI 变更）；E1 只有在用户明确要求百分比进度时才走 ADR。

> **E2 的 `chunks` 不是实时上传进度。** 它是完成之后才知道的分片数，界面在传输过程中
> 拿不到任何中间值。因此本任务交付的界面**只允许使用不确定进度状态**（「上传中」+
> 不可点的取消），**不得**基于 `chunks` 伪造百分比进度条。真实的百分比进度需要
> 传输过程中把已写字节回调给 Kotlin，那是 E1 的范围，必须另行评估架构影响并写 ADR。

#### 工作 E2：SAF 上传来源（UploadSource）设计

下载方向已有 `SaveTarget`（`Uri` → `ContentResolver` → `OutputStream`）。上传方向需要对称的抽象：

```
Android Uri
  → ContentResolver.openInputStream(uri)
  → 复制到应用私有缓存临时文件（context.cacheDir/uploads/）
  → 把该临时文件的绝对路径交给 Rust（Rust 只接受本地 Path）
  → 上传结束后删除临时文件
```

**为什么必须先落临时文件**：Rust 侧的 `upload(session, from: &Path, to, options)` 只接受本地文件路径，
`ureq` 的流式上传也要求 `File`；SAF 的 `Uri` 无法直接映射成 Rust 可用的文件句柄，
而把整个文件读进内存会违反 ADR-006 的流式约束。

**抽象**：Kotlin 侧新增 `interface UploadSource { fun materialize(cacheDir: File): File; fun cleanup() }`，
`UriUploadSource` 是唯一实现。`AppController` 只认 `UploadSource`，不认识 `Uri`——与 `SaveTarget` 同一条纪律。

**必须处理的边界**：

| 情况 | 行为 |
|---|---|
| 用户选的文件超过 500 MiB | 复制前用 `ContentResolver` 元数据判断，直接提示超限，不复制 |
| 复制中途失败（空间不足 / Uri 失效） | 提示失败，清理已写的临时文件 |
| 上传成功后 | 删除临时文件；失败同样删除，不残留 |
| `Uri` 授权失效（进程重启后） | 明确报错，不静默重试 |

> 本任务是 T-203 的工作 C 才落地界面；这里只把设计写进任务卡，**不写实现代码**。

#### 工作 E3：取消与资源释放语义

**不得假设 `Executor.shutdown()` 会中断正在运行的上传。** Java 的 `shutdown()` 只是拒绝新任务，
已经在跑的任务会继续跑到结束；`shutdownNow()` 也只对响应中断的代码有效，`ureq` 的同步上传不会检查中断标志。

因此本任务明确下列语义：

| 场景 | 语义 |
|---|---|
| 用户点「取消上传」 | **不中断已发出的请求**，只把本次上传标记为「已放弃」，界面回到可操作状态；后台任务仍会跑完，结果被丢弃 |
| ViewModel 销毁 / 用户退出登录 | 同上：先解绑会话，让后台任务自然结束；**不等待**、**不阻塞** 主线程 |
| 临时文件 | 由后台任务在结束时删除；若进程被杀导致残留，下次启动时清理 `cacheDir/uploads/` 下的孤儿文件 |
| 会话释放 | 上传进行中不关闭会话；会话关闭发生在上传任务结束之后（与 `AppController.close` 的既有顺序一致） |
| Rust 侧 | 不实现真正的取消能力。若要支持真取消，需要把 `ureq` 换成可中断的传输或加超时中断，属架构变更，必须 ADR |

> 结论：**本任务的「取消」是界面层放弃，不是传输层中断**。这一点必须写进界面提示文案，不能对用户承诺「已停止上传」。

#### 工作 E4：界面可达操作边界

当前 `ProviderGateway` 只暴露 5 个操作：`providers` / `openSession` / `closeSession` / `listFiles` / `download`。
`upload` / `remove` / `rename` / `mkdir` / `stat` / `quota` 在 Rust 侧已实现，但**界面不可达**。

工作 C 增加 `upload` 时必须同时：

1. 在 `ProviderGateway` 增加 `upload(handle, source: UploadSource, remotePath, opts)`；
2. 在 `AppUiState` 增加上传中状态（当前目录 + 文件名，**不含进度百分比**）；
3. 在界面增加「上传」入口（目录页内的明确按钮，**不做手势**）；
4. 在任务卡与 CHANGELOG 写明「界面可达操作由 5 项扩为 6 项」，后续 `remove` / `rename` / `mkdir` 仍不可达。

> 不得一次把六个操作全部接进界面——每次只扩一个，并单独验收。

### 服务端协议证据要求

每条写入文档的协议事实必须满足：

1. 带 `文件:行号`，路径从仓库根开始写全（例：`reverse/nutstore/sources/sources/nutstore/android/v2/data/remote/api/NutstoreApi.java:22`）。
2. 可信度只能标 **已验证 / 推测 / 待确认**；「已验证」只表示 **APK 静态代码里存在**，**不代表服务端行为已验证**。这一点要写在文档开头。
3. 「未发现」必须写搜索方式（`grep` 命令或 `grep -rn` 的范围）。
4. 分片相关的一切字段名、参数名、错误码，**没有证据就写「待确认」，不得按其他客户端推测**。
5. 禁止写入任何真实 token / cookie / 账号 / 手机号 / 密钥值；只写来源定位。

### 测试要求

| 类型 | 要求 | 门禁 |
|---|---|---|
| Rust 单测 | 新增：`resume_from` 防护、`parse_upload` 错误映射、`payload_size` 边界（0 字节 / 恰好 500 MiB / 500 MiB+1）、上传成功与失败路径。每条都要能在**无网络**下跑 | `rust` workflow + `quality-gate` rust job，`passed` 数上调 |
| Rust 回环集成测试 | 复用 `rust/core/tests/ureq_transport_loopback.rs` 的本地 HTTPS 服务：断言上传大文件是流式读、`Content-Length` 正确、失败不残留半成品 | 同上 |
| JVM 单测 | 上传状态机的：文件名冲突、本地文件不存在、上传中重复点击、上传失败后清理、进度文案 | `test` workflow + `quality-gate` android job，`MIN_TESTS` 上调 |
| Android 仪器测试 | 走 `mock-alpha`：上传成功、上传失败、目标已存在、上传中退出。**不得连真实网盘** | `build` workflow（`EXPECTED_MIN` 上调） |
| CRAP | Rust 与 Kotlin 两侧新增函数 **≤ 6**，与现有门禁一致 | `quality-gate` `cargo crap` / `crap_from_jacoco.py` |
| 变异测试 | **阶段 2 要求：核心模块 ≥ 90%，存活体必须 triage**（见 `docs/ARCHITECTURE.md:172-173`）。T-203 只要求对**新增的上传路径**做到，历史代码不追溯 | 需在 `quality-gate` 里接入 `cargo-mutants` 与 pitest 到上传相关文件；若判定成本过高，写 ADR 说明延期理由**并获批** |

**本地不跑任何构建**（AGENTS.md 第 10 条）。所有验证以 CI 结果为准。

### 依赖关系

| 关系 | 说明 |
|---|---|
| **T-203 工作 C 依赖 T-202 真机验收** | 如果 T-202 的真实登录在服务端被拒（`Authorization` 组合 / `machine_name` 不被接受），上传根本走不到；此时 T-203 停在「工作 A + 工作 B」，不得开始 C |
| 工作 A / B 不依赖真机 | 纯静态证据与代码对称性修补，现在就能做 |
| 工作 D 依赖工作 B 判 A | 并且需要 ADR 批准 |
| 工作 E 若选 E1 | 需要 ADR 批准（架构变更） |

**可提前进行的工作**：工作 A（对称防护）、工作 B（协议证据）、工作 B 产出的文档、以及它们各自的测试。

### 验收标准

1. `docs/evidence/nutstore-upload-deep-dive.md` 存在，六个问题逐个有结论 + 证据。
2. 分片结论三选一明确，且**不因为接口声明存在就判「可复刻」**。
3. `upload(resume_from>0)` 在任何请求前返回 `Unsupported`，有测试断言「未调用 `send_file`」。
4. `upload(overwrite=true)` 行为不变（仍 `Unsupported`），除非 pup=1 语义被动态验证证实并写进 ADR。
5. 普通上传在真实设备上**由用户手动触发**跑通一次，或明确记录失败原因（协议 / 服务端 / 客户端）。
6. 上传失败时用户能看到可读错误，不出现 `NetdiskException` 原文或堆栈。
7. 上传目标已存在时提示「已存在」，不静默覆盖。
8. 进度反馈按选定方案落地（默认 E2：不定进度，但状态明确）。
9. 资源释放：上传中途退出或 ViewModel 销毁时，本地文件句柄关闭、临时文件清理、会话不被误关。
9a. SAF 上传来源按 E2 节的设计落地：`UploadSource` 抽象存在、`Uri` 不出现在 `AppController` 签名里、临时文件在成功与失败两条路径上都被删除。
9b. 取消语义与 E3 节一致：界面上的「取消」只放弃结果，不声称已停止传输；**不得**在文案里写「已停止上传」。
9c. 界面可达操作由 5 项扩为 6 项（新增 `upload`），其余 `remove` / `rename` / `mkdir` / `stat` / `quota` 仍不可达；CHANGELOG 写明扩边界。
10. CI 全绿：`rust` / `test` / `build` / `quality-gate` 四个 workflow。
11. 若分片判 B/C，「不实现」结论与原因写进 `docs/TASKS.md`，任务状态标「已完成（分片不实现）」，**不得标成「已完成」而隐藏缺口**。

### 约束

- 不修改既有架构决策（`ProviderBackend` trait、UniFFI 深接口、ADR-001~006）。
- 不新增依赖，除非走 ADR。
- 不假设服务端接受 `pup=1`、Range、分片任一语义。
- 不登录真实账号做自动化测试；真实请求只能由用户在设备上手动触发。
- 不把密码 / token / cookie 写入日志、文件、测试报告。
- 本地不编译、不跑测试，一律以 CI 为准。

### 打回条件

- 把「接口声明存在」直接写成「分片协议已还原」。
- 在没有任何服务端证据的情况下实现 `pup=1` 或 Range。
- 用其他网盘 / 网页端 / 第三方 SDK 的实现补全坚果云协议。
- 声称「本地测试通过」。
- 分片判 B/C 却把任务标成完整「已完成」。
- 为了 CRAP 数字过度拆分函数（用户规则：质量门禁必须与实际可维护性一起考虑）。

---
## T-206（阶段2）：官方 Android 客户端环境复刻与跨网盘风控适配

- 阶段：2
- 状态：**进行中 —— 代码已落地，CI 已全绿，待真机验证**（2026-12-09）
- 依赖：T-201b（生产 HTTP 传输层）、T-202（Android 端到端切片）
- 关联：`docs/evidence/provider-client-environment-template.md`（新建）、`docs/RISKS.md` R27

### 目标

把客户端的运行环境、设备标识、请求参数、请求顺序与登录流程按官方 Android 客户端的真实行为复刻，减少服务端因「客户端环境不一致」产生的异常识别、验证码与登录失败。同时建立跨网盘统一的环境审计机制，避免后续 Provider 重复踩同一批坑。

### 非目标

- 不实现百度 / 天翼 / 夸克 / 阿里 / 123 的生产协议代码。
- 不接管 T-203 的上传改造（工作 C、E2、E3 仍单独管理）。
- 不改 T-202 已完成的 UI 功能。
- 不引入任何新依赖（WebView / SharedPreferences / UUID / Build 都是系统能力）。
- 不做 TLS 指纹伪装，不替换 HTTP 客户端。

### 起点代码事实（改动前的真实状态）

| 项 | 改动前 | 问题 |
|---|---|---|
| 坚果云 UA | `NutstoreApp-Android-android-netdiskhub-0.0.0` | 三段占位值，官方是 `NutstoreApp-Android-{RELEASE}-{MODEL}-4.26.5` |
| Accept-Language | 无条件 `zh_CN` | 官方按系统 Locale 二分（含 zh → zh_CN，否则 en_US） |
| machine_name | 固定 `netdiskhub-android` | 官方是 `Base64(UUID 16 字节)`，24 字符带 `==`，登录成功时生成并持久化 |
| 设备环境 | Rust 内硬编码默认值 | Android 真实 Build / Locale / 时区没有传到 Rust |
| 人机验证 | 直接返回 `HumanVerificationRequired` 报错 | 官方弹官方同款腾讯验证码 H5，把 ticket / randstr 交回原生登录 |

### 工作分解与完成情况

| 工作 | 内容 | 状态 |
|---|---|---|
| A | 修复坚果云 UA，改用真实 Build + 官方 4.26.5 | **代码已落地** |
| B | Android → Kotlin → UniFFI → Rust 的运行环境传递 | **代码已落地** |
| C | 修复 machine_name：定位官方算法并复刻 | **代码已落地** |
| D | 修复 Accept-Language 与系统环境参数 | **代码已落地** |
| E | 逐请求对比官方 HTTP 环境（Header / Query / Body / 网络） | **静态核对完成，网络层差异标「无法静态比较」** |
| F | 官方验证码交互流程与结果回传 | **代码已落地** |
| G | 复核 Authorization 与其他协议参数 | **静态复核完成，与现实现一致** |
| H | 建立跨网盘环境审计模板并整理百度等已有证据 | **模板已建，百度已索引，其余标待审计** |
| I | 把环境审计写进 Provider 准入规则 | **已写入 AGENTS.md 第 13 条** |
| J | 架构与代码实现要求（公共环境 / Provider 画像分层） | **代码已落地** |

### 代码落地清单

Rust（`rust/core/src/`）：

- 新增 `client_env.rs`：`ClientEnv` UniFFI Record（os_release / sdk_int / device_model / device_manufacturer / device_brand / locale_language / locale_country / time_zone / machine_name），`validate()` 必填字段空缺即 `InvalidArgument`，`accept_language()` 做 zh 前缀二分。
- 新增 `nutstore_profile.rs`：`OFFICIAL_VERSION_NAME = "4.26.5"`、`OFFICIAL_VERSION_CODE = 174`，`NutstoreProfile::from_env()` 用真实环境拼 UA，不再有 `android` / `netdiskhub` / `0.0.0` 占位路径。
- 新增 `nutstore_identity.rs`：`machine_name_from_uuid()` 复刻官方 `Base64(大端 16 字节 UUID)`，畸形 UUID 拒绝且不回显原文。
- `nutstore_auth.rs` / `nutstore_backend.rs`：三个字段合并为 `profile: NutstoreProfile`，删除 `DEFAULT_MACHINE_NAME` 与三个 UA 占位常量及全部 setter；`NutstoreBackend::new(transport, profile)`。
- `model.rs`：新增 `HumanChallenge { ticket, token }` 与 `ClientFingerprint { user_agent, accept_language }`。
- `provider.rs`：`connect_with_challenge()` 默认实现返回 `Unsupported`，只有真正支持人机验证的 Provider 覆盖。
- `nutstore_wire.rs`：`CaptchaTicket::from_challenge()`，并把 `push_captcha` 拆成「custom_ticket 一组」与「ticket / randstr」两段，对齐官方挑战后只带后两项。
- `ffi.rs`：`NetdiskClient::new(providerId, env: ClientEnv?)`、`connectWithChallenge`、顶层 `providerInfo(id)`（枚举不需要环境）、`machineNameFromUuid`、`clientFingerprint(providerId, env)`。

Kotlin（`app/src/main/kotlin/com/netdiskhub/app/`）：

- 新增 `platform/ClientEnvironment.kt`：从 `android.os.Build` / `Locale` / `TimeZone` 读真实值；machine_name 存 SharedPreferences（安装级、全账号共用、不每请求重算），缺失时用 `machineNameFromUuid(UUID.randomUUID())` 生成；`resolveMachineName()` 抽成纯函数以便宿主机单测。
- 新增 `ui/verification/`：`CaptchaResult.kt`（解析 ret / ticket / randstr）、`CaptchaLanguage.kt`（appid `2052433447`、三分支语言）、`TencentCaptchaView.kt`（WebView，`jsBridge` 桥，禁 file/content 访问、不设 CookieManager）、`VerificationPanel.kt`（Compose 面板）。
- 新增 `app/src/main/assets/TencentCaptchaH5.html`：与官方 APK 内同一份页面（1522 B，sha256 `f1ed80a04165f0b675250fc5ef9acdd158bbae7bbd508d827956def9bfb0068d`）。
- `ProviderUseCases`：构造接收 `ClientEnv?`，`providers()` 改用顶层 `providerInfo()`（枚举不依赖环境），新增 `openSessionWithChallenge()`。
- `ProviderGateway` / `UseCaseProviderGateway`：新增 `openSessionWithChallenge`。
- `AppController`：新增 `pendingChallenge`（密码只留在私有字段，不进 UI 状态、不落盘、不打日志）、`onVerificationSucceeded/Dismissed/Failed`、`performChallengeLogin`；取消验证不重试登录。
- `AppViewModel.Factory`：构造时读一次环境并注入 `ProviderUseCases(env)`。
- `LoginValidation`：人机验证文案改为「该账号需要人机验证，请在验证窗口中完成」。

### 安全边界

- WebView 只承载官方同一份验证页面，不设 CookieManager、不读写 cookie、不注入账号密码或 token，一次交互后 destroy。
- 密码只存在于 `AppController` 的私有字段，验证结束即清空，不进 `AppUiState`、不落盘、不打日志。
- 不在 CI 里发起任何真实坚果云请求；仪器测试只断言 info / 枚举 / 扫码被拒，不做密码登录。
- 设备环境缺失必须让客户端创建失败，不回落占位值。

### 验收标准

- [x] 生产 UA 使用官方公式与真实设备参数，`android` / `netdiskhub` / `0.0.0` 不出现在生产路径。
- [x] Android 真实环境经 Kotlin → UniFFI → Rust 完整传递，缺字段即失败。
- [x] 官方客户端版本经 APK 确认（4.26.5 / 174）。
- [x] machine_name 的生成、持久化、生命周期有静态证据并已复刻。
- [x] Accept-Language 按官方二分规则生成。
- [x] Authorization 与官方请求链一致（复核未发现偏差）。
- [x] 官方验证码交互能把 ticket / randstr 交回原生登录。
- [x] 跨网盘环境审计模板已建立，百度已有证据已索引。
- [x] AGENTS.md 第 13 条写入 Provider 环境审计准入规则。
- [x] CI（build / test / rust / quality-gate）全绿：build run 48159188396、test run 48159188286、quality-gate run 48160855465 的两个 job 全部 success。
- [ ] 真机 + 真实账号验证：是否仍 `needRealCaptcha`、验证码能否完成、ticket/randstr 是否进入请求、登录是否成功。

### 约束

- 不新增第三方依赖（含腾讯验证码 SDK）。
- 不替换 HTTP 客户端、不做 TLS 指纹伪装。
- 不把推测写成事实；网络层无法静态比较的项目写明「无法静态比较」。
- 不声称「本地编译通过」「本地测试通过」，一切以 CI 为准。
- 真实验证只用用户自己的账号，结果脱敏。

### CI 实测（2026-12-09）

全部结果取自 GitHub Actions 真实日志，未在本地编译。

| workflow | run | 结论 | 关键数据 |
|---|---|---|---|
| build | 48159188396 | success | BUILD SUCCESSFUL；仪器测试 41 条全绿；APK artifact app-debug-apk id 16217185348，13270436 B，digest sha256:8ca1bb14b1906775bf18382a8cd7835531c3953a4f21e39eb88598f9b242cf9c |
| test | 48159188286 | success | Kotlin JVM 98 条全绿 |
| rust | quality-gate 的 rust job | success | 208 条（186 单元 + 22 回环）全绿 |
| quality-gate | 48160855465 | success（两个 job） | lint exit=0；kotlin totals: tests=98 failures=0 errors=0 skipped=0；crap: methods=305 over_threshold=0 threshold=6.00；rust totals: suites=4 passed=208 failed=0 |
| build（真机反馈修复后） | 48206351906 | success | BUILD SUCCESSFUL；仪器测试 41 条全绿；APK artifact app-debug-apk id 16239156960，13327303 B |
| test（真机反馈修复后） | 48206351837 | success | Kotlin JVM 103 条全绿 |
| rust（真机反馈修复后） | 48206351855 | success | 221 条（199 单元 + 22 回环）全绿 |
| quality-gate（真机反馈修复后） | 48206422312 | success（两个 job） | lint exit=0；android CRAP 0 超标；rust CRAP 373 个函数 0 超标 |

### CI 期间发现并修复的三个问题

| 现象 | 根因 | 修复 |
|---|---|---|
| quality-gate android job 报 CaptchaResultKt.parseCaptchaResult CRAP=11.02、numberAfter CRAP=8.00、AndroidClientEnvironment.snapshotOf CRAP=72.00 | 直接读 android.os.Build 的方法在宿主机 JVM 上恒零覆盖，且解析函数分支过多 | 抽出纯函数 platformSnapshot() 与 textOf()；parseCaptchaResult 收敛为 ret 分派加 successFrom / failureFrom；numberAfter 拆出 skipSign / digitsEnd |
| quality-gate rust job 报 provider_info CRAP=30.0 且零覆盖、uuid_bytes CRAP=8.0、NetdiskClient::new CRAP=6.0 | 新导出函数没有测试；uuid_bytes 分支过密 | 抽出 unknown_provider() 与 backend_of() 供三处共用并补 7 条测试；uuid_bytes 拆出 fill_nibbles / absorb / put_nibble |
| quality-gate android job 报 AppControllerTest.repeatedClicksWhileLoggingInAreIgnored 断言失败 | 该用例 login() 后立刻读 loginInProgress，后台线程在慢机器上已经跑完，属于用例自身竞态 | 改为用 CountDownLatch 把首次登录卡在后台线程，再补两次点击，断言不再依赖线程调度速度 |

### 真机反馈修复（2026-12-09）

真机首次跑通后用户反馈两条：登录后看不到自己的文件（只看到官方下发的两个示例 PDF）、界面「白茫茫一片」没有可用的视觉层次。以下为对应修改，**尚未提交 CI 验证**。

#### 问题一：文件列表与自己的内容不一致

| 环节 | 静态证据 | 改动 |
|---|---|---|
| JSON 取值过严 | 官方 `utils/json/h.java` 的 `m2801D`/`m2800D` 接受 Number 与字符串数字；`H(String)` 接受 Boolean 与字符串 `"true"`/`"false"`（equalsIgnoreCase）；`m2815h` 直接 `toString()` | `json.rs` 新增 `as_i64_lenient` / `as_bool_lenient` / `as_text`；`nutstore_files.rs` 的 sandboxId / magic / permission / isDefault / size / mtime / version / truncated 全部改走宽松读取 |
| 空间权限未过滤 | 官方 `connection/i.java:659-712` 在 `injectJsonObject` 之后按 `permission.isReadable() \| isWriteOnly() \| isPreviewOnly()` 过滤；`dao/NSSandbox.java:466-468` 的 `isReadable()` = READ_ONLY / READ_WRITE / MANAGE | `Sandbox` 新增 `permission: Option<u32>` 与 `is_readable()` / `is_visible()`；`parse_sandboxes` 过滤不可见空间；`default_sandbox()` 只认可读空间 |
| 默认空间找不到时静默乱选 | 官方 `delegate/xa.java:32-37` 只认 `isDefault()`，找不到返回 null | 没有 isDefault 时退到**第一个可读**空间，绝不选只写或仅预览 |
| 无法切换空间 | 官方有 `v2/ui/sandbox/` 整套多空间入口 | 新增 `Space` 模型、`ProviderBackend::spaces/select_space`、FFI `NetdiskClient.spaces/selectSpace`、Kotlin `SpaceView` 与界面下拉切换 |

关键取舍：`permission` 缺失（键不存在）时 `is_readable()` 返回 **true**。官方 `Permission.fromId` 遇到未知 id 抛异常，属服务端行为差异、标记待确认；没有证据说明它不可读，就不能把用户文件藏起来。

#### 问题二：界面可用性

- 新增 `ui/theme/NetdiskTheme.kt`：Material 3 `lightColorScheme` 自定义配色（不引第三方 UI 库，符合 `docs/design/UI_DIRECTION.md` 非目标）。
- `NetdiskHubApp.kt` 重写：`Scaffold` + `TopAppBar`（空间切换 / 上级 / 刷新 / 退出）、条目行改为「图标容器 + 两行文字 + 下载进度」、列表项分隔线、空目录与错误两套明确面板、加载更多改为整宽按钮、提示条改用 `Card`。
- 登录页由贴顶改为留白 + 标题 + 说明 + 两个输入框 + 整宽登录按钮。

#### 新增测试（Rust）

`sandbox_permission_decides_readability`、`missing_permission_is_treated_as_unknown_not_as_denied`、`default_sandbox_skips_unreadable_ones`、`unreadable_only_account_reports_not_found`、`user_info_tolerates_string_encoded_numbers_and_booleans`、`user_info_drops_spaces_with_an_unknown_permission_id`、`spaces_list_only_readable_ones_and_name_the_default`、`listing_spaces_sends_no_request`、`selecting_a_space_redirects_following_requests_to_it`、`selecting_an_unknown_space_is_reported_without_touching_the_session`、`selecting_a_space_on_a_foreign_session_is_rejected`、`single_space_account_reports_exactly_one_space`。

#### 新增测试（Kotlin JVM）

`spacesAreLoadedAfterLoginWithoutBlockingTheListing`、`spaceListingFailureDoesNotBlockTheDirectory`、`selectingASpaceReloadsTheRootDirectory`、`selectingTheCurrentSpaceDoesNothing`、`failedSpaceSelectionKeepsTheCurrentSpace`。

#### 仍未验证

- 真实账号下 `permission` 字段的实际取值与官方过滤结果是否一致。
- 多空间账号在真机上切换后能否读到期望的目录。
- 上述界面改动在真机上的实际观感。
### 固定签名与文件浏览界面重做（2026-12-09）

真机反馈的第二批问题：每个 CI 构建出来的 APK 签名都不同、重装后必须重新登录、目录页没有文件管理界面该有的层次。以下为对应改动，**CI 已全绿（build run 48227627378、test run 48227627093）**。

#### 问题一：每次构建签名都不同

| 环节 | 事实 | 改动 |
|---|---|---|
| 密钥来源 | debug 构建用 Gradle 自动生成的 `~/.android/debug.keystore`；CI runner 每次都是全新虚拟机，这条密钥每次都重新生成 | 从仓库 Secrets 还原项目自有的固定密钥（PKCS12 / RSA 4096），debug 与 release 共用 |
| 后果 | 实测两个历史 APK 的证书 SHA-256 分别是 `13d52463…bb754` 与 `7daf793f…7ca6f`，DN 都是 `C=US, O=Android, CN=Android Debug`；同包名不同证书使覆盖安装被拒绝（`INSTALL_FAILED_UPDATE_INCOMPATIBLE`），只能卸载重装，数据同时被清空 | 证书固定后可直接覆盖升级 |
| 会话是否持久 | `AppController` 的 `session: SessionHandle?` 只在内存，`logout()` 与 `close()` 都会清掉；全仓只有 `AndroidClientEnvironment` 用 SharedPreferences（且只存 machine_name） | 本批**不改**会话持久化，属独立任务 |

改动落在 `app/build.gradle.kts` 与 `.github/workflows/build.yml`：`fixedKeystore` 由 `NETDISKHUB_KEYSTORE_PATH` 决定，四个环境变量（路径 / store 密码 / alias / key 密码）由新增的「Restore fixed signing key」步骤统一写入 `GITHUB_ENV`；缺密钥时回落到 Gradle 默认签名，保证无密钥也能构建。**密钥不落仓库、不进 artifact、日志不打印指纹。**

CI 实测（build run 48227627378）：密钥步骤通过 `keytool -list` 断言；产物 `apksigner verify --print-certs` 输出 `Signer #1 certificate DN: CN=NetdiskHub, OU=Personal, O=NetdiskHub, L=Local, C=CN`、`SHA-256 digest: 09077b0f5256a2c870fea60441c8cd99837d03d0d539dc6c97049dba8deb9d72`，与本地密钥一致 → **证书已固定（CI 已验证）**。

#### 问题二：目录页不像文件管理界面

改动前目录页只有「一行标题 + 一行按钮 + 一列纯文字条目」，没有面包屑、搜索、排序、类型区分和条目计数。

| 部分 | 改动 |
|---|---|
| 展示逻辑 | 新增 `ui/FilePresentation.kt`（纯函数，可在宿主机 JVM 单测）：按扩展名判定 `FileKind`（FOLDER / PDF / IMAGE / VIDEO / AUDIO / DOCUMENT / SHEET / SLIDE / ARCHIVE / CODE / TEXT / OTHER）、文字徽标（PDF / IMG / VID / AUD / DOC / XLS / PPT / ZIP / &lt;/&gt; / TXT / FILE）、大小写不敏感过滤、目录恒在文件前的稳定排序、修改时间格式化、面包屑分段、空态文案、条目计数 |
| 界面结构 | `NetdiskHubApp.kt` 重写为「顶部栏 + 面包屑 + 搜索排序 + 列表 + 加载更多」；面包屑每段可点回退；搜索只过滤已加载条目、**不发任何请求**；排序按维度翻转；首次加载用与真实条目同形的骨架屏；40dp 圆角徽标区分目录与文件 |
| 主题 | 背景从纯白改为浅灰蓝 `0xFFEFF3FA`，白色卡片才有层次；补齐 `secondaryContainer` / `primaryContainer` 一组容器色 |
| 图标 | **未新增图标依赖**（APK 内 0 个 Compose 图标类，引入需批准）。改用自适应启动图标 vector 资源 + 纯文字徽标 |

#### 新增测试

- Kotlin JVM 新增 36 条：`FilePresentationTest.kt` 27 条（扩展名 / 类型判定 / 徽标 / 过滤 / 排序 / 时间 / 副标题 / 面包屑 / 空态 / 计数 / 排序标签）与 `AppControllerTest.kt` 6 条（本地过滤不发请求、清空恢复、同维翻转、异维回升序、面包屑回退、回退到当前层不重载）、`DirectoryTrailTest.kt` 3 条（截断 / 越界 / 组合过滤排序）。
- 门禁：`scripts/verify-jvm-tests.py` MIN_TESTS 103 → **130**（CI 实跑 134 条），删去已删除的 `EntryLabelTest` 5 条用例名、补进 36 条新用例名。
- 删除死代码：`ui/EntryDisplay.kt` 与 `ui/EntryLabelTest.kt`（重做后已无调用方）。
- 质量门禁：`quality-gate` run **48229543404** success —— `lint exit=0`、`kotlin totals: tests=134 failures=0 errors=0 skipped=0`、`crap: methods=369 over_threshold=0 threshold=6.00`、rust job 220 条通过。

#### 仍未验证

- 固定签名后的覆盖安装与升级在真机上是否一次成功（需用户装新包覆盖旧包）。
- 重装仍会重新登录（会话不持久），属已知限制，未在本批处理。
- 新界面的实际观感与滚动性能只在 CI 编译与仪器测试层面验证过，未做真机目视核对。
- 搜索仅作用于已加载条目，未加载的分页内容不参与匹配。
### 仍未验证

- 真实服务端是否仍返回 needRealCaptcha。
- 腾讯验证码在真机上能否完成、回传的 ticket 与 randstr 是否被 loginV2 接受。
- 实时设备参数进入 UA 后服务端的行为差异。
- 后续文件请求是否因环境变化出现新的风控。

### 打回条件

- 把 `android` / `unknown` / `0.0.0` 之类占位值留在生产路径。
- 只在 Kotlin 侧改 UA，Rust 仍用旧默认值。
- 用 WebView 完成整页网页登录，或从 WebView 取 cookie / token。
- 把模拟响应说成服务端已接受。
- 未经批准引入新依赖。

### Material 3 界面重做（2026-12-10）

用户此前质疑：「你到底有没有用 MD3 的 UI 设计？这 UI 是不是你自己乱画的？」核查结论：上一版确实用的是 material3 1.4.0 的组件（Scaffold / TopAppBar / OutlinedTextField / FilterChip / Card / HorizontalDivider / DropdownMenu / CircularProgressIndicator），但**布局是自己拼的，不按 MD3 规范**——顶栏两个子元素无间距导致标题挤成一串、刷新与退出是 TextButton 而非 IconButton、面包屑与顶栏重复表达空间名、搜索框无前置图标、排序用三个 FilterChip、条目是手写 Row 而非 ListItem、整页大字空白。

本轮按 MD3 的层次与组件语义重做，**未新增任何依赖**（无图标库、无第三方 UI 框架、无需 ADR）。

#### 改动清单

| 部分 | 改动前 | 改动后 |
|---|---|---|
| 顶栏 | Column + 自定义 Row，标题与切换入口挤在一起 | TopAppBar：title 为「空间名 + 副标题」两行 Column，navigationIcon 为返回，actions 为切换空间 / 刷新 / 退出三个 IconButton（最小触摸区由组件保证） |
| 图标 | 无图标，纯文字 | 21 个手绘 VectorDrawable（24dp / 24 viewport）：ic_folder、ic_file_* 12 种（generic / text / doc / pdf / sheet / slide / archive / image / video / audio / code）、ic_refresh、ic_arrow_back、ic_close、ic_exit、ic_search、ic_chevron_right、ic_swap、ic_inbox、ic_warning |
| 搜索 | 裸 OutlinedTextField，无图标 | 折叠式 SearchField（DockedSearchBar 外观 + 前置 ic_search + 有内容时出现清除按钮）；恒折叠，因为搜索只过滤当前目录，展开会遮住列表 |
| 排序 | 三个 FilterChip | SingleChoiceSegmentedButtonRow + 三个 SegmentedButton，方向用 ↑ 后缀表达 |
| 列表 | 手写 Row + Box | ListItem：headline 文件名、supporting 大小与时间、leading 40dp 圆角图标底座、trailing 目录箭头或下载中的 20dp 进度圈 |
| 状态 | 只有文字「加载中」 | LoadingState 骨架条目、EmptyState（ic_inbox + 说明）、ErrorState（ic_warning + 重试），空态区分「目录为空」与「搜索无匹配」 |
| 下拉刷新 | 无 | PullToRefreshBox（material3 自带，未引入新依赖） |
| 登录页 | 与目录页同一文件堆叠 | 独立的 LoginScreen.kt：72dp 徽标 + 标题 + 说明 + 两个 OutlinedTextField + 52dp 主按钮 + 错误 Surface |
| 操作结果 | 无 | Scaffold + SnackbarHostState，notice 变化时弹 Snackbar |

FAB 未加：当前没有「需在浏览页随时新建」的业务，加了就是没有业务支撑的入口。

#### 新增测试与门禁

- JVM：BrowseLabelsTest.kt 13 条（顶栏标题取空间名 / 副标题回落 / 空间菜单标签 / 排序方向后缀 / 排序按钮标签 / 面包屑显示判定 / 刷新按钮无障碍标签 / 空白空间名视为缺失 / 标题永不回落成空串）。
- 仪器：UiScreenshotTest.kt 的 uiPreviewStatesAreRendered，用仅 debug 的 UiPreviewActivity 渲染 6 个固定状态并写入 MediaStore，CI 再 adb pull 出来做人工目视核对。
- 门禁：verify-jvm-tests.py MIN_TESTS 130 → 143；verify-android-test-results.py EXPECTED_MIN 41 → 42 并加入用例名；quality-gate.yml 的 CRAP --exclude 追加 ui.BrowseScreenKt / ui.LoginScreenKt / ui.preview.UiPreviewActivity（Composable 在宿主机无调用者，覆盖率恒 0）。

#### CI 期间发现并修掉的四个问题

| 问题 | 真实日志 | 根因与修法 |
|---|---|---|
| JVM 门禁报 11 条用例缺失 | missing required cases: titlePrefersTheSpaceName, ... | JUnit5 的方法级 @DisplayName 会换掉方法名，门禁按英文方法名匹配；删掉方法级 @DisplayName，只保留类级 |
| 截图只有 44 字节 | browse.png -> 44 bytes，内容是 run-as: unknown package | connectedAndroidTest 结束后 Gradle 卸载被测包，应用私有目录里的截图随之消失；改为截图同时写入 MediaStore（Pictures/NetdiskHub），CI 从 /sdcard 拉取 |
| 相册副本编译不过 | Argument type mismatch: actual type is 'OutputStream?', but 'OutputStream' was expected | ContentResolver.openOutputStream 返回可空；改为 ?: throw AssertionError(...) 后再 use |
| CRAP 超标 2 条 | NetdiskHubAppKt$NetdiskHubApp$1$1.invokeSuspend CRAP=12.00、BrowseLabelsKt.topBarTitle CRAP=8.00 | ①crap_from_jacoco.py 的 _matches 只认 p 与 p. 前缀，认不出字节码里的嵌套类 FooKt$Foo$1$1（美元符号分隔），已 --exclude 的类仍被计入；补 startswith(p + 美元符号) 分支。②topBarTitle 的链式 ?. / takeIf / ifEmpty 让 CC=8，cov=100% 时 CRAP 恒等于 8；拆成 trimmedSpaceName + providerFallback |

#### 一次需要区分的失败

build 曾失败于 AppControllerIntegrationTest.pagingAppendsTheNextPageInsteadOfDroppingTheCursor（AssertionError: Alpha 默认页长 2，根目录应有下一页）。这是**用例自身的竞态**，不是界面改动引入的缺陷：onLoginSuccess 先把 loginInProgress 置 false 并置 loggedIn，随后才提交 reload()，而 reload() 会清空 entries 并把 listLoading 置 true；用例只等 !loginInProgress，于是可能落在「登录完成、首屏未落地」的中间态去断言 hasMore。修法：login() 之后再等一次「首屏目录落地」（!listLoading && entries.isNotEmpty()），loadMore() 的等待也补上条目数变化条件。

#### 最终 CI 结果

| workflow | 运行号 | 结论 | 关键数字 |
|---|---|---|---|
| build | 48449563562 | success | BUILD SUCCESSFUL；仪器 tests=42 failures=0 errors=0 skipped=0；6 张截图全部拉取成功（32925 / 26670 / 24377 / 18392 / 25613 / 19045 字节） |
| test | 48449563527 | success | JVM 全部门禁用例通过（quality-gate 内实测 147 条） |
| quality-gate | 48450817399（headSha 52cb89b） | success | lint exit=0；kotlin totals: tests=147 failures=0 errors=0 skipped=0；crap: methods=400 over_threshold=0 threshold=6.00（worst = BrowseActionBridge.open CRAP=6.00）；rust quality 同 run success |
| tool-compat | 48448682568 | success（重跑） | 首次 48446472872 失败于 Plugin [id: pl.droidsonroids.pitest, version: 0.3.0] was not found，属插件仓库解析的瞬时故障：同一坐标手工验证 200，重跑即成功，未改代码 |

#### 仍未验证

- 上述界面只在模拟器（320x640、无 GPU）与 CI 仪器测试里渲染过，**未在用户真机上目视核对**。
- 下拉刷新的手势体验、长列表滚动性能未评估。
- 排序与搜索仍只作用于已加载条目。


## 任务 A：浏览页信息架构重做（2026-12-11）

用户反馈三条：界面太丑、布局混乱割裂；不像手机文件管理器，像多个独立控件拼起来的页面；每次重进都要重新登录（第三条属任务 B）。任务 A 只解决前两条，且明确不是「调间距 / 加图标 / 改圆角」，而是重排信息层级与导航方式。

任务编号沿用用户口头称呼（任务 A / 任务 B），未新增 T-1xx 编号。

### 设计决定

| 问题 | 旧做法 | 新做法 | 理由 |
|---|---|---|---|
| 顶栏表达位置 | 主标题=空间名，副标题=网盘名，再单独一行面包屑 | 主行=当前目录名（根目录时=空间名），副行=位置上文；点标题弹「位置菜单」 | 三处重复表达同一件事，改成一处置主表达 + 按需展开 |
| 搜索 | 独立大搜索条长期占据列表上方 | 同一个 TopAppBar 内的临时输入态 | 搜索是偶发操作，不占常驻空间，也不再出现第二个顶栏 |
| 排序 | 三个 SegmentedButton 常驻列表头 | 进溢出菜单：三项排序 + 刷新 + 退出登录 | 排序是辅助操作；列表头整行（含「共 N 项」）取消 |
| 条目 | ListItem + 40dp 彩色图标底座 + 分隔线 | 56dp 自绘行：24dp 无底座图标、文件名 bodyLarge、右对齐大小 64dp、目录箭头、无分隔线 | 去掉卡片感，连续紧凑；文件名是主信息 |
| 辅助信息 | 「大小 · 时间」合并一行 | 只显示修改时间，大小单列右对齐 | 两者同行在 320dp 上会挤；扫读时关心的是名字与大小 |
| 空/错/加载 | 各自居中大字 | 骨架 8 行、空态 ic_inbox + 说明、错误态 ic_warning + 重试，都留在同一列表区 | 状态切换不跳版 |
| 深浅色 | 只有 lightColorScheme | 补 darkColorScheme + 跟随系统 | UI_DIRECTION.md 既有要求，属落实而非新增范围 |
| 退出登录 | 顶栏常驻退出图标 | 进溢出菜单 + AlertDialog 二次确认 | 破坏性操作不该一键可达 |

### 文件拆分

浏览页从单文件 528 行拆成四个：BrowseTopBar.kt（顶栏 + 位置菜单 + 溢出菜单 + 退出确认 + 顶栏内搜索输入态）、BrowseList.kt（56dp 行与自动翻页）、BrowseStates.kt（骨架 / 空 / 错）、BrowseScreen.kt（薄组装，BrowseActions 十个方法签名不变）。文字规则全部留在 BrowseLabels.kt（20 条单测），条目辅助行与大小留在 FilePresentation.kt（29 条单测）——这样四个 Compose 文件只剩布局，门禁排除它们不会掩盖任何可测逻辑。

### 截图验证（真实 CI 产物）

UiPreviewActivity 扩到 11 个 case（browse / subdirectory / search / location_menu / overflow_menu / logout_confirm / dark / empty / loading / error / login），新增 scripts/verify-ui-cases.py 比对 build.yml 的 UI_SCREENSHOT_CASES 与 PreviewCaseHolder.ALL，防止两边清单漂移后只报「缺少有效截图」。

11 张图在 build run 48709132508 的 artifact android-instrumented-test-reports 内 ui-screenshots/（**没有**独立的 ui-screenshots artifact），已逐张目视：顶栏「我的坚果云 ⌄ / 坚果云」；子目录「documents ⌄ / 坚果云 / 全部文件」；溢出菜单三项排序 + 刷新 + 退出登录；退出确认「退出登录？/ 退出后需要重新输入账号和密码。」；深色态整屏正常；320dp 下长文件名（项目预算-2026年度…）省略且时间与大小不挤。

### CI 实测

| workflow | 运行号 | 结论 | 关键数字 |
|---|---|---|---|
| build | 48709132508 | success | BUILD SUCCESSFUL；仪器 tests=42 failures=0 errors=0 skipped=0；11 张截图全部 >1000 B |
| test | 48709132481 | success | JVM 156 条（含 BrowseLabelsTest 20 条、FilePresentationTest 29 条） |
| quality-gate | 48711253126 | failure | android quality：crap: methods=417 over_threshold=2，NetdiskThemeKt.NetdiskTheme CRAP=42.00 (comp=6 cov=0.00) 与 preview.PreviewCaseHolder.topBarPreview CRAP=30.00 (comp=5 cov=0.00) |

本节记录的是任务 A 单独提交时的结果。**任务 A 与任务 B 合并后的最终 CI 见下文「最终 CI」一节**（commit d8a77be，build / test / quality-gate 三个 workflow 全绿）。

那次失败是两个真实问题，不是误报：NetdiskTheme 是 @Composable，宿主机覆盖率恒 0，而 Compose 展开让 comp=6，于是 CRAP=6²×1+6=42；topBarPreview 是 debug 源集里的 when 链，覆盖率同样 0。修法分别是「把选择逻辑抽成普通函数 colorSchemeFor(darkTheme) 并补单测，Composable 壳单独成 AppTheme.kt 后排除」与「when 链改成映射表查表」。

### 仍未验证

- 界面只在模拟器（320x640、无 GPU）渲染过，**未在真机目视核对**。
- 下拉刷新手感、长列表滚动性能未评估。
- 搜索与排序仍只作用于已加载条目（沿用既有行为，本次未扩大范围）。

### 按 v2 规范需要返工的部分（2026-12-11 追加，未实施）

2026-12-11 的《以用户为中心的产品与 UI 设计规范》修订把文件管理器交互模型定为硬约束
（docs/design/UI_DIRECTION.md 第 3 节）。按该口径复盘本任务，**导航模型这一层不合格**，
其余视觉与结构改动仍然成立：

| 项 | 本任务实际做的 | v2 规范要求 | 结论 |
|---|---|---|---|
| 空间的地位 | 顶栏位置菜单里的「空间 / 路径」两段，spaces 被画成与路径并列的第二条导航轴 | 空间是虚拟根目录下的普通文件夹条目 | **需返工** |
| 首屏 | 直接落进默认空间内部，看不到用户自己的其它空间 | 首屏根目录列出全部空间 | **需返工** |
| 返回 | 顶栏返回箭头只做目录逐级上跳 | 目录 → 空间根 → 虚拟根 → 退出应用 | **需返工** |
| 位置表达 | 标题主/副行 + 点开路径菜单（方向正确） | 同 | 保留 |
| 搜索 / 排序 / 退出 | 收进顶栏临时态与溢出菜单 | 工具不得形成新的导航层级 | 保留 |
| 56dp 连续行 / 无彩色底座 / 骨架空错态 / 深浅色 | 已落地 | 同 | 保留 |

返工范围见 **T-208**。已合入的视觉与结构改进继续有效，只有「空间怎么呈现」这一层需要按统一文件树重做。

## 任务 B：会话持久化（2026-12-11，ADR-007）

用户反馈：每次重开 App 都要重新输账号密码。目标是把「可重建会话的凭据」加密保存，冷启动时恢复，同时不触碰任何安全红线。设计与取舍见 docs/ADR/ADR-007-session-persistence.md。

### Rust 侧

- ProviderBackend 新增 export_session_secret / restore_session，默认实现返回 Unsupported（两个 Mock 必须显式拒绝，不能被上层当成「支持但没数据」）。
- 坚果云实现：导出走 nutstore_resume::encode，恢复走 decode → NutstoreCredentials → load_state，**只发一次 getUserInfoV3、不重发登录**。
- 字节格式 magic 8B "NDHRES01" + version 1B + count 1B + (len u32 + bytes)×4 + crc32 4B，上限 8 KiB，所有异常统一 InvalidArgument("会话恢复数据已损坏，无法恢复") 且不回显输入。CRC 只用于尽早拒绝明显损坏，安全边界靠 AES-GCM。

### Kotlin 侧

- SessionStore：save / exists / load / clear；KeystoreSessionStore 用 AES/GCM/NoPadding，密钥在 AndroidKeyStore（别名 netdiskhub-session-v1，不可导出），AAD = providerId，文件 filesDir/session/<sanitized(providerId)>.bin。
- save 先 blob.copyOf() 出一份内部副本，加密用它、finally 里抹掉副本；**不就地清空调用方的数组**（早先那版会清空，savedBlobComesBackUnchanged 直接炸在 expected:<0> but was:<7>）。解密或标签校验失败按「本地不可恢复」处理；不新增依赖（只 javax.crypto + android.security.keystore）。
- AppController：restoreNow() 只跑一次（restoreAttempted），**只做文件存在性判断**后把解密放进后台任务；generation: AtomicLong 隔离恢复与退出，退出后迟到的恢复结果被丢弃并 closeSession。
- 错误分流：只有 AUTH_FAILED / INVALID_SESSION 清本地会话，其余（含 NETWORK）保留并给「重试」。

### 测试

| 层 | 用例 |
|---|---|
| Rust 单测 | nutstore_resume 10 条（往返、空 uid、magic/crc、截断、翻位、错 magic、未知版本、超长、尾巴垃圾、错误不回显） |
| Rust 单测 | nutstore_backend 4 条（导出→恢复只多发 1 次请求、损坏不发请求、凭据被吊销、外来句柄不能导出） |
| Kotlin JVM | SessionRestoreTest 11 条（恢复一次、无会话不解密、网络失败保留、认证失败清除、非认证失败保留、保存成功/失败提示、退出清空、恢复中退出丢弃迟到结果） |
| Kotlin JVM | SessionFileNameTest 4 条（原样保留、连字符下划线、路径分隔符与点号、非 ASCII 逐字符替换） |
| 仪器 | SessionStoreTest 7 条（往返、磁盘无明文、篡改拒绝、截断拒绝、跨 Provider 拒绝、clear 幂等、缺失文件）——纯函数「文件名净化」的断言移到宿主机 JVM，不再占真机时间 |

### 门禁维护

quality-gate.yml 的 CRAP --exclude 只能排除「纯框架壳」：SessionRestoreKt（纯 @Composable）、KeystoreSessionStore（依赖 AndroidKeyStore，宿主机无法实例化，分流逻辑在 AppController 被覆盖）、AppThemeKt（纯 @Composable）。这条口径已写进 AGENTS.md 第 15 条：禁止为了数字变绿而排除含可测逻辑的文件、禁止拆空函数、禁止删断言或降阈值。

### 最终 CI（任务 A + 任务 B 合并，commit d8a77be）

| workflow | 运行号 | 结论 | 关键数字 |
|---|---|---|---|
| build | 48783642392 | success | tests=49 failures=0 errors=0 skipped=0；日志原文「OK: 49 条用例全部通过，T-003 十项、T-103 十二项、T-202 八项、T-206 八项与 8 项会话存储用例均在真实设备上执行」；截图用例清单一致 11 项 |
| test | 48783637961 | success | kotlin totals: tests=174 failures=0 errors=0 skipped=0 |
| quality-gate | 48785762542 | success | android：lint exit=0、kotlin totals: tests=174、crap: methods=455 over_threshold=0；rust：suites=4 passed=235 failed=0 |

这一批一共六轮真实 CI 失败，每一轮都改代码而不是放宽门禁：

| run | 报错原文 | 修法 |
|---|---|---|
| 48769279914 | SessionStoreTest.kt:43 arrays first differed at element [1]; expected:<0> but was:<7> | 存储层的 finally { blob.fill(0) } 把调用方刚传进来的数组清空了；改成内部副本后再抹 |
| 48769279914 | providerIdCannotEscapeTheDirectory 断言期望写成 .._.._etc | 实际替换结果是 ___etc；同时把这条纯函数断言整体移到 JVM |
| 48777108418 | SessionFileNameKt.isSafeFileNameChar CRAP=12.01 (comp=12) | 一串或运算抬高圈复杂度；改成字符集合查表 |
| 48778618185 | emptyAndUnicodeInputsStayInTheAsciiRange expected:<____> but was:<网盘盘> | 真实缺陷：Char.isLetterOrDigit() 对中文返回 true，文件名会落进 Unicode 归一化的坑；收窄为 ASCII 集合 |
| 48780007323 | Initializer type mismatch: expected Set<Char>, actual Set<Comparable<Char & String> & Serializable> | 用 Char 区间加字符串再 toSet() 混了两种类型；改 buildSet 逐个 addAll 与 add |
| 48781295366 | Unresolved reference sanitized（androidTest 5 处） | 函数搬到新文件后漏了 import，补回 |

### 仍未验证

- 真实坚果云 token 被服务端接受与否（getUserInfoV3 是否足以作为存活判定）。
- 真实设备上的 Keystore 行为（密钥被系统清除、锁屏方式变更等）。
- 进程被系统杀死后是否能重新走 AppViewModel.init（只在模拟器上间接验证过）。
---
## T-208（阶段2）：统一文件树导航重构（代码完成，待真机验收）

- 状态：**代码完成，CI 全绿，待真机验收**（范围 1-9 已落地；A 档自动化、B 档模拟器截图、D 档门禁已过；C 档真机验收首轮发现的两个问题——状态栏不可见、下拉刷新无反馈——已修复，待二轮真机复验，见下「验收分层」）。验收标准保持原文不变。
- 前置：`docs/design/UI_DIRECTION.md` 第 3 节（交互模型硬约束）、`docs/ARCHITECTURE.md` §2.1（技术模型与展示模型边界）、`docs/design/UI_REDESIGN_PROPOSAL.md` v2。

### 目标

把浏览页从「多空间并列 + 位置菜单切空间」改成**一棵统一文件树**：首屏虚拟根目录列出全部空间（以普通文件夹条目呈现），进入后与普通目录完全同构。

### 范围

1. 展示层新增三种导航态：`HubRoot` / `SpaceRoot(spaceId)` / `RemoteDirectory(spaceId, path)`；导航态与返回目标必须是可测的普通函数或状态类型，不得埋在 `@Composable` 里。
2. 虚拟根目录：`spaces` 映射为文件夹条目（多网盘时命名为「网盘 · 空间」），点击进入该空间根目录。
3. 统一返回：目录 → 上一级；空间根 → 虚拟根；虚拟根 → 退出应用。顶栏返回箭头与系统返回键走同一套语义。
4. 删除顶栏的空间下拉/切换器；位置菜单只做分层跳转（「我的文件」+ 祖先），不再有「空间」小节。
5. `BrowseActions` 保留现有 10 个方法，新增 `enterSpace(spaceId)` 与 `goHubRoot()`；`selectSpace` 不再由界面直接调用。
6. 不改 Rust 协议、不改登录 / 分页 / 排序 / 下载 / 人机验证的行为语义、不新增 Gradle 依赖。
7. **条目类型分离**：虚拟根的空间条目与远端目录条目必须是不同展示类型（`SpaceEntry` vs `RemoteDirectoryEntry`），
   可用操作由「类型 + Provider 真实能力」决定，禁止靠名称 / 图标 / 「像不像文件夹」推断。
   空间条目不继承目录的重命名 / 移动 / 删除等操作。
8. **「+」的目标位置**：目录内直接以当前位置为目标；虚拟根下先选目标空间，且只列真正支持该操作的空间。
   本任务**不开放**上传 / 新建文件夹，所以也不画「+」；规则只在设计层落地，等开放时按 `UI_DIRECTION.md` §3.5 实现。
9. **搜索范围**：空间内沿用现有「只过滤当前已加载条目」的实现，不得扩大；虚拟根目录**不提供搜索入口**
   （当前无 Provider 支持跨空间搜索）。不得用部分结果冒充全局搜索。

### 非目标

- 不开放新的文件操作（上传 / 新建文件夹 / 重命名 / 删除 / 移动 / 分享）——按 `docs/SCOPE.md` §4.0 它们仍属「协议已实现、界面未开放」。
- 不做多账号体系、不做网格视图、不做缩略图（缩略图若要用第三方库须先 ADR）。
- 不改会话持久化（ADR-007 已落地）。

### 依赖现状与需另行评估的部分（2026-12-12 补充）

下列行为**依赖现有 Provider 能力**，可直接在本任务实现，不得顺手扩大：

| 行为 | 依赖 | 现状 |
|---|---|---|
| 虚拟根列出全部空间 | `ProviderBackend::spaces()` | 已有；只列可读空间（`sandbox.is_readable()`），无写权限位暴露 |
| 空间条目只有「进入」 | `Space` 只有 `id / name / is_default` | 已有；**没有**写权限字段，因此无法在界面上按空间过滤可写操作 |
| 空间内搜索 | 展示层对已加载条目的过滤 | 已有；不发网络请求，范围天然限定在当前页 |

下列行为**需要另行评估**，本任务不实现、也不在文档中写成已支持：

1. **空间级写操作**（在某个空间里新建 / 上传前判断该空间是否可写）：当前 `Space` 不带写权限，
   需 Rust 侧暴露能力（接口变更，先提 ADR）；在此之前虚拟根下的「+」无法正确过滤目标空间，故不实现。
2. **跨空间搜索**：没有任何 Provider 提供搜索接口；要做需评估分页、限流、结果定位，走 ADR。
3. **空间管理操作**（重命名 / 删除空间等）：官方能力与产品范围都未确认，不实现。

### 验收（用户任务级，不以 CI 通过代替）

先列用户任务级期望，再按证据分档核对（见下）。

1. 打开 App 并恢复会话后，**首屏直接看到全部空间**，不需要任何「选空间」步骤。
2. 点空间条目进入其根目录，看到的是该空间真实内容（不是默认空间的内部）。
3. 系统返回键：目录 → 上一级；空间根 → 虚拟根；虚拟根 → 退出应用，三档行为都可复现。
4. 顶栏主行/副行在三态下均正确表达位置，且不存在第二条位置表达（无路径条、无空间下拉）。
5. 位置菜单可跳到任意祖先；虚拟根下不弹菜单。
6. 空间条目与普通目录的操作集合不同：空间条目只有「进入」，未被赋予重命名 / 移动 / 删除。
7. 搜索 / 排序 / 下拉刷新 / 下载 / 人机验证在新导航下行为不变；虚拟根下不出现搜索入口。

### 验收分层（自动化 / 模拟器 / 真机，三档不得互相顶替）

**A. 自动化验证**（必须在 CI 里跑，报告列测试名）

A1. 导航：虚拟根 → 空间根 → 子目录 → 逐级返回 → 虚拟根 → 退出，三档返回目标全部由测试覆盖。
A2. 条目类型：根目录产生的是 `SpaceEntry`，进入后产生的是 `RemoteDirectoryEntry`；
    空间条目的可用操作集合**不含**重命名 / 移动 / 删除；用类型断言，不用名称断言。
A3. 搜索范围：空间内搜索只影响当前目录条目；虚拟根目录**没有搜索入口**（用状态断言证明，而不是截图）。
A4. 若实现「+」目标选择（本任务不实现）：目录内目标 = 当前目录；虚拟根下目标必须由用户显式选择，
    且不出现不支持该操作的空间——留作后续任务的验收项。

**B. 模拟器验证**（CI 截图）

B1. 三态截图齐全（虚拟根 / 空间根 / 空间内目录），明暗各一套，能看出根目录列的是多个空间而不是某个空间的内部。

**C. 真实设备验证**（用户执行）

C1. 真机触控、滚动、系统返回键、窗口布局与完整操作体验；核对首屏是否真的直接看到全部空间。
    **拿不到真机时只能标「真实设备待验收」**，不得写成已通过，也不得因此不记录 A/B 两档结果。

**D. 工程门禁**

D1. CI：build（仪器测试全绿 + 截图）、test（JVM 全绿且 `verify-jvm-tests.py` 同步）、quality-gate（lint 0 退出、CRAP 无超标）全部通过。

### 打回条件

1. 仍保留任何形式的空间切换器（下拉 / 分段按钮 / 抽屉分区 / 两段式「先选空间再浏览」）。
2. 虚拟根只是把当前空间重命名成一行「根目录」，没有真正列出全部空间。
3. 用 CI 通过、用了 Material 3、截图生成成功来声称体验达标。
4. 为了让导航跑通而修改 Rust 协议语义或伪造远程路径。
5. 用名称、图标或「看起来像文件夹」推断条目权限，或给空间条目挂上目录的重命名 / 删除菜单。
6. 在虚拟根目录给出搜索框，返回局部结果却宣称是全局搜索。
7. 只跑 CI 与模拟器截图就宣布 UI 验收通过，或拿不到真机时把状态写成已通过。

---

## 阶段 0：控制面与接口侦察

- T-001 建立项目控制面与接口盘点（进行中）
- **T-002a APK 清单合并（已完成）**
- **T-002b 反编译 1 个网盘跑通索引格式（已完成）**
- **T-002c 各网盘登录流程侦察与可行性判定（已完成）**
- **T-002d 反编译百度 + Flutter 网盘壳确认（已完成）**
- **T-005 Go/No-Go 决策与 MVP 网盘锁定（已完成：No-Go，未锁定 MVP）**
- **T-006 百度网盘原生登录攻关与第二家准入验证（已完成：百度改判「原生登录可行」，硬准入数量 1→2，T-005 结论未重跑）**
- **T-005R MVP 准入重评（已完成：可行集合 1→2，判定 Go；**用户已批准，MVP 正式锁定坚果云 + 百度网盘**，见 SCOPE.md §4.1）**

## 阶段 1 前置

- **T-002e GitHub Actions CI 基础设施搭建（已完成：build / rust / test / tool-compat / quality-gate 五个 workflow 全部实跑通过）**
- **T-003 UniFFI 构建链最小化集成验证（已完成：七项验证全部由 CI 实测，22 条仪器测试在 API 36 模拟器上全绿）**
- **T-004 CRAP / 变异测试工具兼容性复核（已完成：cargo-crap / cargo-mutants / pitest / JaCoCo-CRAP 四件工具均在 CI 实测可用）**

## 阶段 1：Provider 抽象 + MockProvider

- **T-101 定义 UniFFI 深接口（已完成：通用模型 / 认证输入 / 不透明会话 / 统一错误 / 9 个 Provider 操作 / UniFFI 句柄导出）**
- **T-102 实现 MockProvider（已完成：MockAlpha + MockBeta 两个实现，同一套契约测试全部通过）**
- **T-103 Kotlin UseCase 层与契约测试（已完成：12 条契约测试与 T-003 十项同批在真实设备上通过）**
- **T-104 CRAP ≤6 与 lint/typecheck/test 门禁接入（已完成：quality-gate.yml 两 job 六类门禁在 CI 实跑全绿）**

## 阶段 2：单网盘纵向切片

- **T-201 首个网盘登录（原生协议）（离线实现完成：登录 + 九项文件操作已按官方协议在 Rust Adapter 落地，104 个 Rust 单测全绿；**未联网；注册进 `provider_ids()` 由 T-201b 完成**，见 `rust/core/src/ffi.rs:38-44`）**
- **T-201b 坚果云生产 HTTP 传输层（已完成：ADR-006 已批准，ureq 3.5.2 传输层接入 execute / send_file / download_to，流式上传下载与 Provider 注册全部落地，172 条 Rust 测试 + 25 条仪器测试在 CI 全绿）**
- **T-202 登录 / 列目录 / 下载端到端切片（已完成：Compose 登录页与目录页、AppController 状态机、SAF 下载链路全部落地，33 条仪器测试在 CI 全绿；仍未登录真实账号）**
- **T-203 文件上传（含分片）（任务卡已定稿，待启动：工作 A 修 resume_from 对称防护、工作 B 补齐分片协议证据可立即做；工作 C 端到端上传依赖 T-202 真实设备验收）**
- **T-206 官方 Android 客户端环境复刻（代码已落地：公共 ClientEnv + Provider 画像两层、坚果云 UA / Accept-Language / machine_name / Authorization 全部改为按真实环境生成、官方同款腾讯验证码 H5 内嵌并把 ticket/randstr 交回原生登录；**CI 已全绿（build / test / rust / quality-gate），真实服务端未验证**，与索引表 T-206 一行口径一致）**
- **T-208 统一文件树导航重构（代码完成，CI 全绿，待真机验收：虚拟根 / 空间文件夹 / 统一返回；`loadMore` CRAP 修复见 b11a130；位置菜单跳根接线修复见 c22519e；首轮真机验收发现的状态栏与下拉刷新问题已修复，待二轮真机复验；C1 未完成）**
- T-204 删除 / 重命名 / 新建文件夹
- T-205 变异测试 ≥90%

## 阶段 3：第二个网盘验证抽象

- T-301 第二个网盘接入（验证 seam 是否真成立）
- T-302 接口不一致处收敛到 Rust 内部
- T-303 Provider 核心变异目标 100%

## 阶段 4：UI / 多账号 / 任务队列

- T-401 账号管理页（P1）
- T-402 统一文件列表（P2）
- T-403 文件操作（P3）
- T-404 任务队列（P4）
- T-405 设置（P5）

## 阶段 5：硬化与接口变更降级

- T-501 接口变更检测与降级策略
- T-502 错误诊断能力
- T-503 安全审计
