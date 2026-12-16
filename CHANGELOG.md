# 更新日志（CHANGELOG）

本项目遵循「一个任务一条记录」的粒度。

## [未发布]

### T-208：统一文件树导航重构（虚拟根 + 空间文件夹）（2026-12-16）

**结论：把浏览页从「多空间并列 + 位置菜单切空间」改成一棵统一文件树 —— 首屏虚拟根目录列出全部空间（以普通文件夹条目呈现），进入后与普通目录完全同构。三种导航态 `HubRoot` / `SpaceRoot(spaceId)` / `RemoteDirectory(spaceId, path)` 全部是展示层可测的状态类型；返回语义统一为「目录 → 上一级；空间根 → 虚拟根；虚拟根 → 退出应用」；空间条目与远端条目类型分离（`SpaceEntry` vs `RemoteDirectoryEntry`），可用操作由类型决定；虚拟根目录不提供搜索入口；删掉顶栏的空间下拉，位置菜单只保留祖先跳转。CI 三项全绿（commit `c22519e`）；用户首轮真机验收发现的状态栏与下拉刷新两个问题已修复（见「真机反馈修复」），修复后的版本**真机复验待做**。**

#### 新增

- `app/src/main/kotlin/com/netdiskhub/app/ui/NavigationState.kt`：`NavState`（`HubRoot` / `SpaceRoot` / `RemoteDirectory`）、`BackTarget`（`ExitApp` / `Navigate`）、`backTarget()`、`canSearch()`（虚拟根恒 `false`）、`spaceIdOf()`、`parentRemotePath()`。
- `app/src/main/kotlin/com/netdiskhub/app/ui/HubEntry.kt`：`HubEntry` 密封接口、`RemoteDirectoryEntry`、`RemoteEntry.asRemoteDirectoryEntry(spaceId)`、`EntryAction` 与 `availableActions()`（空间条目只有 `ENTER`，远端目录 `ENTER`，远端文件 `DOWNLOAD`）。
- `app/src/main/kotlin/com/netdiskhub/app/ui/Paging.kt`：`PagingRequest` 与 `pagingRequestOf(state)`，把 `loadMore` 的提前返回条件抽成纯函数（`b11a130`）。
- 测试：`NavigationContractTest`（JVM 24 条）、`AppNavigationTest`（JVM 21 条）、`PagingTest`（JVM 7 条）、`BrowseLabelsTest` 新增 15 条。
- 截图用例 `hub_root`（虚拟根，列出多个空间）：`PreviewCaseHolder.ALL` 与 `.github/workflows/build.yml` 的 `UI_SCREENSHOT_CASES` 同步为 12 项。

#### 修改

- `AppUiState.kt`：新增 `nav`、`navError` 与派生 `navEntries`（界面只渲染它，不自己判层级）；`SpaceEntry` 实现 `HubEntry`。
- `AppController.kt`：`enter()` / `up()` / `jumpTo()` 写入导航态；新增 `enterSpace()` / `goHubRoot()`；登录成功（含会话恢复）一律停在 `HubRoot`（单空间 Provider 自动进入其根目录）；虚拟根下 `refresh()` 只刷新空间列表、`loadMore()` 不发目录请求。
- `BrowseTopBar.kt` / `BrowseList.kt` / `BrowseScreen.kt` / `BrowseStates.kt` / `FilePresentation.kt`：删掉顶栏空间下拉；位置菜单只保留祖先跳转；列表改读 `navEntries`；三态顶栏文案与空 / 错 / 加载态。
- `BrowseLabels.kt`：`spaceMenuLabel` 改为 `hubEntryLabel`（保留「（默认）」标记）；新增 `locationText` / `locationMenuItems` / `backActionLabel` / `emptyTitle` / `emptyDetail`。
- `DirectoryTrail.kt`：新增 `providerPathOf(nav)` 与 `navStateForTrail(trail, spaceId)`。
- `UiPreviewActivity.kt`：适配新契约并新增 `hub_root` 用例；`docs/SCOPE.md` §4.0 按 `ProviderGateway` 10 个方法校正。

#### 修复（本任务内发现并修掉的两处）

| 提交 | 问题 | 修法 |
|---|---|---|
| `b11a130` | `quality-gate` 的 Kotlin CRAP 只超一个方法：`AppController.loadMore` CRAP=7.09（复杂度 7，阈值 6）；复杂度 7 时即使覆盖率 100% 仍为 7 | 把提前返回条件收敛成纯函数 `pagingRequestOf(state)`（复杂度 5），删掉与 `providerPathOf` 语义重复的 HubRoot 分支，`loadMore` 降到复杂度 3；新增 `PagingTest` 7 条 |
| `c22519e` | `BrowseActionBridge` 未覆盖 `enterSpace` / `goHubRoot`，走的是接口默认实现：`goHubRoot() = back()` 使空间内目录点位置菜单「我的文件」只回到上一级、到不了虚拟根（违反验收第 5 条）；`enterSpace` 默认走 `selectSpace` 绕过空间校验 | `BrowseActionBridge` 与 `AppViewModel` 显式转发 `enterSpace` / `goHubRoot`；删除两个语义错误的默认实现，改成抽象方法由编译器强制接线 |

#### 真机反馈修复（t8 / t9 / t10）

用户首轮真机验收（C 档）发现两个问题，均已修复；**二轮真机复验待做**。

1. **状态栏白色区域 / 图标不可见**（属既有缺陷，非 T-208 引入：基线 `789808b` 的 `MainActivity` 同样没有 `enableEdgeToEdge()`）
   - `MainActivity` 与 debug 预览 `UiPreviewActivity` 的 `onCreate` 增加 `enableEdgeToEdge()`。
   - 预览壳的 `LoginScreen` 补 `Modifier.statusBarsPadding()`，与生产里 `Scaffold` 为状态栏留出的 insets 一致（浏览预览由 `TopAppBar` 自带 windowInsets 处理）。
2. **下拉刷新无反馈**（既有实现把指示器绑在 `listLoading && entries.isNotEmpty()`，刷新时既不置位、空目录下也永远看不到）
   - `AppUiState` 新增 `refreshing: Boolean`，与 `listLoading` 分开：刷新期间保留旧列表、不显示骨架屏。
   - `AppController.refresh()` 同步置 `refreshing = true` 再走后台（虚拟根刷新空间列表、空间内刷新当前目录），成功/失败/无会话等所有出口都必须把 `refreshing` 清回 `false`。
   - 刷新失败保留旧列表，错误走 Snackbar（`notice`），不写 `listError`。
   - `BrowseScreen` 的 `PullToRefreshBox.isRefreshing = state.refreshing`；`BrowseTopBar` 溢出菜单刷新项的文案、进度图标与 `enabled` 改用 `state.refreshing`。
   - 测试：`RefreshStateTest`（JVM 6 条）覆盖同步置位、保留旧列表、空目录反馈、虚拟根刷新、失败清除与无会话出口。
   - 门禁：`scripts/verify-jvm-tests.py` 的 `MIN_TESTS` 241 → **247**，`REQUIRED_CASES` 179 → **185**（追加 6 条刷新状态用例）；只升不降。
   - 本批改动尚在本地工作区、未提交也未跑 CI，**CI 结果以提交后为准**。

#### 测试与门禁（截至真机反馈修复为 JVM 247 条）

- JVM：174 → **247**（+73：导航契约 24、状态层接线 21、分页纯函数 7、呈现文本 15、刷新状态 6）。
- 仪器：**49 条不变**（`UiScreenshotTest` 仍只有 1 个 `@Test`，内部循环 12 个截图用例）。
- 截图用例：11 → **12**（新增 `hub_root`；`browse` 复用为空间根目录；`location_menu` 保留原名、预期改为只有「位置」小节）。
- 门禁：`scripts/verify-jvm-tests.py` 的 `MIN_TESTS` 174 → **247**、`REQUIRED_CASES` 150 → **185**（等价改名 `defaultSpaceIsMarkedInTheMenu` → `defaultSpaceIsMarkedInHubRoot`，新增导航契约 16 条、状态层接线 7 条、分页 6 条、刷新状态 6 条）；`EXPECTED_MIN = 49` 不变；阈值只升不降。
- CI（commit `c22519e`，全部 success）：
  - `test` run [49372220397](https://github.com/lxyhyh/netdisk-hub/actions/runs/49372220397)（JVM 241 条）
  - `build` run [49372220791](https://github.com/lxyhyh/netdisk-hub/actions/runs/49372220791)（APK + 仪器 49 条 + 12 张截图）
  - `quality-gate` run [49372263094](https://github.com/lxyhyh/netdisk-hub/actions/runs/49372263094)（CRAP 全部 ≤6，Rust 与 Kotlin 全过）
- 相关提交：`a2a53da`（T-208 主实现）、`b11a130`（loadMore CRAP 修复）、`c22519e`（显式接线 enterSpace / goHubRoot）。

#### 未验证

- **真机复验待做**：用户首轮真机验收发现并修复了状态栏与下拉刷新两个问题（见上「真机反馈修复」），修复后的版本尚未在真机上做二轮复验；首屏是否直接看到全部空间、系统返回键三档行为、触控与滚动体验仍以真机复验为准。
- 真机反馈修复（t8/t9/t10）的本批改动尚未提交、未跑 CI，CI 结果以提交后为准。
- 真实坚果云账号下的空间列表与跨空间行为未验证（CI 不发真实请求）。

### 任务 A：浏览页信息架构重做；任务 B：会话持久化（2026-12-11）

**结论：任务 A 把目录页从「多个独立控件拼在一张白底上」改成一套有主次的信息架构 —— 一个顶栏表达位置、搜索改为顶栏内临时态、排序与退出进溢出菜单、列表改成 56dp 连续行、补齐深浅色。任务 B 立项并实现 ADR-007：Rust 导出不透明会话字节，Kotlin 用 Android Keystore + AES-GCM 加密落盘，冷启动恢复时只发一次 getUserInfoV3 而不重发登录。两批改动均在 CI 实测，界面只在模拟器上渲染过，真实服务端与真机 Keystore 行为仍未验证。**

#### 新增

- `docs/ADR/ADR-007-session-persistence.md`：会话持久化的决策、字节格式、加密边界、错误分流与未验证项。
- `rust/core/src/nutstore_resume.rs`：会话字节编解码（magic + version + count + 四字段 + crc32，上限 8 KiB，错误不回显输入）。
- `app/src/main/kotlin/com/netdiskhub/app/data/SessionStore.kt`：存储接口（save / exists / load / clear）与空实现。
- `app/src/main/kotlin/com/netdiskhub/app/data/KeystoreSessionStore.kt`：AES/GCM/NoPadding + AndroidKeyStore，AAD 绑定 providerId，明文用完清零。
- `app/src/main/kotlin/com/netdiskhub/app/ui/SessionRestore.kt`：恢复中的加载面板与恢复失败提示条。
- `app/src/main/kotlin/com/netdiskhub/app/ui/theme/AppTheme.kt`：主题入口单独成文件，选择逻辑抽到 `NetdiskTheme.kt` 的 `colorSchemeFor`。
- `app/src/main/kotlin/com/netdiskhub/app/ui/BrowseTopBar.kt`、`BrowseList.kt`、`BrowseStates.kt`：顶栏（含位置菜单 / 溢出菜单 / 退出确认 / 内联搜索）、56dp 列表行与自动翻页、骨架 / 空 / 错三态。
- 测试：`SessionRestoreTest`（JVM 11 条）、`SessionStoreTest`（仪器 8 条）、`NetdiskThemeTest`（JVM 3 条）、`nutstore_resume` 10 条与 `nutstore_backend` 4 条 Rust 单测。

#### 修改

- `BrowseScreen.kt` 从 528 行薄化到约 78 行，只做组装；`FilePresentation.kt` 用 `metaLine` / `sizeLabel` 取代 `subtitleOf`；`LoginScreen.kt` 去掉 72dp 居中徽标。
- `NetdiskTheme.kt` 补 `darkColorScheme`，`MainActivity` 无需改动即跟随系统深浅色。
- `rust/core/src/provider.rs`：`ProviderBackend` 增 `export_session_secret` / `restore_session`，默认 `Unsupported`。
- `rust/core/src/ffi.rs`：`NetdiskClient` 增 `resume_blob` / `restore_session`。
- `AppController`：新增 `restoreNow` / `retryRestore` / `dismissRestoreError`，用 `restoreAttempted` 保证只恢复一次、用 `generation` 丢弃退出后迟到的恢复结果；`logout` 清本地会话。
- 门禁维护：`quality-gate.yml` 的 CRAP 排除项新增 `SessionRestoreKt` / `KeystoreSessionStore` / `AppThemeKt`，并写明「只排除纯框架壳」的口径；`AGENTS.md` 新增第 14、15 条。

#### 修复（本轮 CI 暴露的真实问题）

| 问题 | 真实报错 | 修法 |
|---|---|---|
| 委托属性无法智能转换 | `NetdiskHubApp.kt:81:43 Smart cast to 'String' is impossible, because 'restoreError' is a delegated property` | 先取局部常量再判空 |
| 假实现漏了新接口方法 | `Class 'FakeSessionStore' is not abstract and does not implement abstract member` | 补 `exists`，并断言「没有会话时连解密都不该做」 |
| 主线程会碰 Keystore | 自查发现 `restoreNow` 在调用方线程直接 `load` | 拆成 `exists` 同步判断 + `loadAndRestore` 后台解密 |
| 删导入删过头 | `Unresolved reference 'SessionStore'` | 恢复导入（假实现仍在实现该接口） |
| Compose 壳拉高 CRAP | `NetdiskTheme CRAP=42.00 (comp=6 cov=0.00)` | 逻辑抽成普通函数并补单测，壳单独成文件后排除 |
| debug 源集 when 链 | `PreviewCaseHolder.topBarPreview CRAP=30.00 (comp=5 cov=0.00)` | 改映射表查表 |

#### 说明

- 任务 A / 任务 B 是用户口头命名，未新增 T-1xx 编号。
- 任务 A 的 `build` run 48709132508 与 `test` run 48709132481 为 success；quality-gate 48711253126 失败于两处 CRAP，已在后续提交修掉。
- 任务 A 与任务 B 合并后的最终 CI 在 commit `d8a77be`：`build` run 48783642392（仪器 49 条全绿）、`test` run 48783637961（JVM 174 条）、`quality-gate` run 48785762542（Kotlin CRAP 455 方法 0 超标、Rust 235 条）三个 workflow 全绿。期间六轮真实失败都改在代码上：会话保存曾就地清空调用方数组（expected:0 but was:7）、文件名净化用 Char.isLetterOrDigit() 把中文留进了文件名、一串或运算把圈复杂度顶到 12。
- 未在真机核对界面，未用真实账号验证 token 恢复。

### Material 3 界面重做（2026-12-10）

**结论：上一版用了 material3 组件但布局是手拼的，不符合 MD3 的层次与组件语义；本轮按 MD3 重做顶栏、搜索、排序、列表与状态反馈，全部图标为手绘 VectorDrawable，未新增任何依赖。`build` / `test` / `quality-gate` 三个 workflow 已在 CI 实跑全绿，界面只在模拟器与仪器测试中渲染过，未在真机目视核对。**

#### 新增

- `app/src/main/res/drawable/` 下 21 个手绘 `VectorDrawable`：`ic_folder`、`ic_file_generic` 与 11 个具体类型图标、`ic_refresh`、`ic_arrow_back`、`ic_close`、`ic_exit`、`ic_search`、`ic_chevron_right`、`ic_swap`、`ic_inbox`、`ic_warning`。
- `app/src/main/kotlin/com/netdiskhub/app/ui/icons/FileIcons.kt`：`FileKind` 到 drawable 的映射表与 `fileKindIcon(kind)`，用 `getOrDefault` 而非 `when`，避免无谓的分支抬高圈复杂度。
- `app/src/main/kotlin/com/netdiskhub/app/ui/BrowseLabels.kt`：顶栏标题 / 副标题 / 空间菜单标签 / 排序后缀 / 排序按钮标签 / 面包屑显示判定 / 刷新按钮无障碍标签，全部纯函数。
- `app/src/main/kotlin/com/netdiskhub/app/ui/BrowseScreen.kt`：`BrowseTopBar`（`TopAppBar` + 返回 / 切换空间 / 刷新 / 退出）、`SearchField`、`PathTrail`、`SortSelector`（`SingleChoiceSegmentedButtonRow`）、`PullToRefreshBox`、`BrowseBody` 四态、`EntryRow`（`ListItem`）。
- `app/src/main/kotlin/com/netdiskhub/app/ui/LoginScreen.kt`：从原 `NetdiskHubApp.kt` 拆出的独立登录页。
- `app/src/debug/kotlin/com/netdiskhub/app/ui/preview/UiPreviewActivity.kt` 与 `app/src/androidTest/kotlin/com/netdiskhub/app/UiScreenshotTest.kt`：仅 debug 的预览宿主，渲染 6 个固定状态并写入系统相册，供 CI 拉取后人工核对。
- `app/src/test/kotlin/com/netdiskhub/app/ui/BrowseLabelsTest.kt`：13 条 JVM 用例。
- `scripts/describe_pngs.py`：读 PNG 头输出尺寸与字节数，非 PNG 返回 1。

#### 修改

- `ui/NetdiskHubApp.kt`：改为 `Scaffold` + `SnackbarHostState` + `when { verificationVisible / loggedIn / else }`，展示层交给 `BrowseScreen` 与 `LoginScreen`。
- `.github/workflows/quality-gate.yml`：CRAP `--exclude` 追加 `ui.BrowseScreenKt`、`ui.LoginScreenKt`、`ui.preview.UiPreviewActivity`。
- `scripts/tool-compat/crap_from_jacoco.py`：`_matches` 补上嵌套类前缀匹配（字节码里嵌套类与匿名 lambda 用 `$` 连接，原实现只认 `.`，已 `--exclude` 的 `FooKt` 子类仍被计入 CRAP）。
- `scripts/verify-jvm-tests.py` MIN_TESTS 130 → 143；`scripts/verify-android-test-results.py` EXPECTED_MIN 41 → 42。

#### 修复

- `BrowseLabelsKt.topBarTitle` 的链式 `?.` / `takeIf` / `ifEmpty` 让圈复杂度达到 8，覆盖率 100% 时 CRAP 恒等于 8 仍超标；拆成 `trimmedSpaceName` 与 `providerFallback`。
- `AppControllerIntegrationTest` 的分页用例在登录后立刻断言 `hasMore`，而 `onLoginSuccess` 与 `reload()` 之间存在「登录已完成、首屏尚未落地」的中间态；`login()` 改为再等一次「首屏目录落地」，`loadMore()` 的等待补上条目数变化。

#### 测试与产物

- CI：`build` run **48449563562** success（`BUILD SUCCESSFUL`，仪器 `tests=42 failures=0 errors=0 skipped=0`，6 张截图全部拉取成功）；`test` run **48449563527** success；`quality-gate` run **48450817399**（headSha 52cb89b）success —— `lint exit=0`、`kotlin totals: tests=147`、`crap: methods=400 over_threshold=0 threshold=6.00`（worst = `BrowseActionBridge.open` CRAP=6.00）。
- `tool-compat` 首次 48446472872 失败于 `Plugin [id: pl.droidsonroids.pitest, version: 0.3.0] was not found`；同一坐标手工验证可解析（HTTP 200），重跑 48448682568 success，判定为插件仓库解析的瞬时故障，未改代码。
- APK artifact `app-debug-apk` 13375314 B。

#### 说明

- 未引入图标库、未引入第三方 UI 框架、未新增 Gradle 依赖，因此没有 ADR。
- 未添加 FAB：当前没有需要常驻的新建入口。
- 部署与真实网盘行为未涉及；本批只改界面与测试，登录 / 目录 / 分页 / 下载的业务逻辑未变。

### 固定签名与文件浏览界面重做（2026-12-09）

**结论：每个 CI 构建出来的 APK 都换了证书，导致覆盖安装被系统拒绝、只能卸载重装，数据随之清空 —— 这就是「每次重装都要重新登录」的直接原因。改为从仓库 Secrets 还原项目自有的固定密钥后，证书稳定为 `CN=NetdiskHub`（SHA-256 `09077b0f…b9d72`）。同时把目录页从「一行标题 + 一列纯文字」重做成面包屑 / 搜索 / 排序 / 类型徽标 / 空态与骨架屏的完整界面，展示逻辑抽成纯函数以便宿主机单测。`build` 与 `test` 两个 workflow 已在 CI 实跑全绿。**

#### 新增

- `app/src/main/kotlin/com/netdiskhub/app/ui/FilePresentation.kt`（226 行）：`FileKind` / `SortOption` 两个枚举、`extensionOf` / `kindOf` / `badgeLabel` / `filterEntries` / `sortEntries` / `formatModified` / `subtitleOf` / `breadcrumbLabel` / `emptyMessage` / `countLabel` / `sortLabel`。全部纯函数，不碰 Android 框架。
- `app/src/main/res/drawable/ic_launcher_foreground.xml`、`app/src/main/res/values/colors.xml`、`app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`：自适应启动图标（云 + 折角文件）。
- `app/src/test/kotlin/com/netdiskhub/app/ui/FilePresentationTest.kt`：27 条用例覆盖上述全部函数的分支。

#### 修改

- `app/build.gradle.kts`：新增 `signingConfigs` 的 `fixed` 配置（密钥路径取自 `NETDISKHUB_KEYSTORE_PATH`），`debug` 与 `release` 共用；无密钥时回落 Gradle 默认签名。
- `.github/workflows/build.yml`：新增「Restore fixed signing key」步骤，从四个 Secrets 还原密钥并用 `keytool -list` 断言可用，四个环境变量统一写入 `GITHUB_ENV`。
- `app/src/main/kotlin/com/netdiskhub/app/ui/NetdiskHubApp.kt`（628 行）：整份重写为 `BreadcrumbBar` + `SearchAndSortBar` + `DirectoryBody` + `PagingFooter`；`EntryRow` 用 40dp 圆角徽标 + 名称 + 副标题。
- `app/src/main/kotlin/com/netdiskhub/app/ui/theme/NetdiskTheme.kt`：背景改浅灰蓝 `0xFFEFF3FA`，补 `secondaryContainer` / `primaryContainer` 容器色。
- `app/src/main/kotlin/com/netdiskhub/app/ui/AppController.kt`：新增 `onQueryChanged` / `clearQuery` / `sortBy` / `jumpTo`，`toEntry` 透传 `modifiedMs`。
- `app/src/main/kotlin/com/netdiskhub/app/ui/AppUiState.kt`：新增 `query` / `sortOption` / `sortAscending` 与计算属性 `visibleEntries` / `searching`。
- `app/src/main/kotlin/com/netdiskhub/app/ui/DirectoryTrail.kt`：新增 `trailTo(trail, index)`。
- `app/src/main/AndroidManifest.xml`：`<application>` 补 `android:icon` 与 `android:roundIcon`。
- `scripts/verify-jvm-tests.py`：MIN_TESTS 103 → 130，同步替换必需用例名。

#### 修复

- 目录页原本没有面包屑、只能逐级「返回上级」，深层目录需要点多次；改为面包屑每段可直接跳回。
- 搜索此前完全不存在，长目录只能靠肉眼滚动；改为本地过滤且**不产生任何网络请求**（有用例断言调用数不变）。
- 条目行此前没有任何视觉区分，目录与文件只差一个前缀字符；改为徽标容器 + 副标题（大小 / 修改时间）。

#### 测试与产物

- CI：`build` run 48227627378 success（`BUILD SUCCESSFUL in 2m 31s`，仪器测试 `Starting 41 tests` / `Finished 41 tests` / `tests=41 failures=0 errors=0 skipped=0`）；`test` run 48227627093 success（Kotlin JVM 134 条）。
- APK：artifact `app-debug-apk`，35646865 B，sha256 `c42391855b6ee2f1ba53809a335de10dff6751c4e5f36a15923e04d883945bd4`；`apksigner verify --print-certs` 输出 `CN=NetdiskHub, OU=Personal, O=NetdiskHub, L=Local, C=CN` / `SHA-256 digest: 09077b0f5256a2c870fea60441c8cd99837d03d0d539dc6c97049dba8deb9d72`。

#### 说明

- **顺带回答「为什么重装要重新登录」的两个原因**：其一是签名变化使覆盖安装变成卸载重装；其二是 `AppController` 的会话只在内存、`logout()` 与 `close()` 都会清掉，全仓没有任何 token / session 持久化。前者已修复，后者属独立任务，本批未处理。
- 图标**没有**引入 `material-icons-extended`（APK 内 0 个 Compose 图标类，新增依赖需先出 ADR），改用 vector 资源与文字徽标。
- 密钥文件在 `reverse/keys/`（被 `.gitignore` 忽略），四个 Secrets 已写入仓库；日志与文档只写指纹前缀，不写密钥内容。
- 界面重做**未做真机目视核对**，仅在 CI 完成编译与仪器测试。

### 坚果云真机反馈修复：宽松 JSON 解析 + 空间权限过滤 + 界面重做（2026-12-09）

**结论：真机首次登录跑通后暴露两个问题 —— 只看到官方下发的示例文件、界面没有视觉层次。根因一半是协议侧：`json.rs` 的严格取值把官方宽松类型的响应（字符串数字、字符串布尔）读成 0 / false，导致 sandboxId 与 magic 变 0；同时完全没有解析 `permission`，官方的空间过滤没复刻。另一半是界面只做到「功能验证级」。本批补齐三件事：JSON 宽松读取、空间权限过滤与多空间切换、Material 3 主题化界面。**

#### 修复

- `json.rs` 新增 `as_i64_lenient` / `as_bool_lenient` / `as_text`，对齐官方 `utils/json/h.java` 的宽松类型语义。
- `nutstore_files.rs`：`Sandbox` 新增 `permission: Option<u32>` 与 `is_readable()` / `is_visible()`；sandboxId / magic / permission / isDefault / size / mtime / version / truncated 全部改走宽松读取；`parse_sandboxes` 过滤不可见空间；`default_sandbox()` 只选可读空间。

#### 新增

- `rust/core/src/model.rs`：`Space { id, name, is_default }`。
- `rust/core/src/provider.rs`：`spaces()` / `select_space()` 默认实现（单空间 Provider 返回空列表、切换报 `Unsupported`）。
- `rust/core/src/nutstore_backend.rs`：`space_id_of` / `space_list` / `space_name` 与实现；`DEFAULT_SPACE_NAME = 我的坚果云`（官方 `R.string.default_sync_folder_name`，aapt 字符串池 #6802）。
- `rust/core/src/ffi.rs`：`NetdiskClient.spaces()` / `selectSpace()`。
- `app/src/main/kotlin/.../usecase/ProviderUseCases.kt`：`SpaceView` 与 `spaces()` / `selectSpace()`；`ProviderGateway` 同步扩两个方法。
- `app/src/main/kotlin/.../ui/theme/NetdiskTheme.kt`：Material 3 自定义 `lightColorScheme`。

#### 修改

- `NetdiskHubApp.kt` 重写为 `Scaffold` + `TopAppBar` + 空间下拉切换；条目行加图标容器与分隔线；空目录 / 错误 / 加载更多 / 提示条各有明确形态。
- `AppUiState` 新增 `spaces` 与 `currentSpaceId`；`AppController` 新增 `selectSpace()`、`performSpaces()`、`performSelectSpace()`（切换成功才改状态，失败保持原空间）。
- `MainActivity` 改用 `NetdiskTheme`。

#### 测试

- Rust 新增 12 条（权限判定、缺字段语义、默认空间跳过不可读、宽松类型解析、未知权限丢弃、空间列表与切换、切换失败不污染会话、单空间账号）。合计量 198 单元 + 22 回环。
- Kotlin JVM 新增 5 条（登录后加载空间不阻塞目录、空间加载失败不阻塞目录、切换空间回根目录重读、切换当前空间无动作、切换失败保持原空间）。
- 门禁：`scripts/verify-rust-tests.py` MIN_PASSED 208 → 220；`scripts/verify-jvm-tests.py` MIN_TESTS 98 → 103 并补 5 条必需用例名。

#### 说明

- CI 实测（commit e6fa69d）：`build` run 48206351906 success（仪器测试 41 条、APK artifact id 16239156960 / 13327303 B）、`test` run 48206351837 success（Kotlin JVM 103 条）、`rust` run 48206351855 success（221 条 = 199 单元 + 22 回环）、`quality-gate` run 48206422312 success（android 与 rust 两个 job，CRAP 0 超标）。
- 过程中修了两处自身缺陷：`NetdiskHubApp.kt` 两行 import 被拼在一起导致语法错误（commit 64ddfb2）；`Json::as_text` 覆盖不足使 CRAP 7.9 超标（commit e6fa69d 补全分支用例）。
- `permission` 键缺失时按「未声明过滤条件」处理（`is_readable()` = true），不静默判成无权限；官方 `Permission.fromId` 遇未知 id 抛异常属服务端行为差异，仍标待确认。
### T-206：官方 Android 客户端环境复刻与跨网盘风控适配（2026-12-09）

**结论：把客户端运行环境从「Rust 里硬编码的占位值」改为「Android 平台层读真实值 → UniFFI → Provider Adapter 按官方协议生成」，并复刻官方的人机验证交互。坚果云生产 UA 由 `NutstoreApp-Android-android-netdiskhub-0.0.0` 改为官方公式 + 真实 Build + 官方 4.26.5；Accept-Language 由无条件 `zh_CN` 改为官方 Locale 二分；machine_name 由固定字符串改为官方 `Base64(大端 16 字节 UUID)`；`needRealCaptcha` 由直接报错改为内嵌官方同一份腾讯验证码 H5 并把 ticket / randstr 交回原生登录。本批没有发出任何真实坚果云请求，服务端是否接受仍未验证。`build` / `test` / `rust` / `quality-gate` 四个 workflow 已在 CI 实跑全绿。**

#### 新增

- `rust/core/src/client_env.rs`：`ClientEnv`（UniFFI Record，9 字段）+ `validate()` + `accept_language()`。必填字段空缺或 SDK 版本为 0 直接 `InvalidArgument`，不回落占位值。
- `rust/core/src/nutstore_profile.rs`：`OFFICIAL_PACKAGE` / `OFFICIAL_VERSION_NAME = 4.26.5` / `OFFICIAL_VERSION_CODE = 174`；`NutstoreProfile::from_env()` 用真实环境拼官方 UA。
- `rust/core/src/nutstore_identity.rs`：`machine_name_from_uuid()` 复刻 `Base64(大端 16 字节 UUID)`，畸形 UUID 拒绝且不回显原文。
- `rust/core/src/` `model.rs` 新增 `HumanChallenge`（ticket / token）与 `ClientFingerprint`（user_agent / accept_language）。
- `app/src/main/kotlin/com/netdiskhub/app/platform/ClientEnvironment.kt`：从 `android.os.Build` / `Locale` / `TimeZone` 读真实环境，machine_name 存 SharedPreferences（安装级、全账号共用、不每请求重算），`resolveMachineName()` 抽为纯函数以便宿主机单测。
- `app/src/main/kotlin/com/netdiskhub/app/ui/verification/`：`CaptchaResult.kt`、`CaptchaLanguage.kt`、`TencentCaptchaView.kt`、`VerificationPanel.kt`。
- `app/src/main/assets/TencentCaptchaH5.html`：与官方 APK 内同一份页面（1522 B，sha256 `f1ed80a04165f0b675250fc5ef9acdd158bbae7bbd508d827956def9bfb0068d`）。
- `docs/evidence/provider-client-environment-template.md`（314 行）：跨网盘环境审计模板，含坚果云完整实例与百度索引化。
- `AGENTS.md` 第 9.1 条（人机验证 WebView 的边界五条）与第 13 条（新 Provider 环境审计准入，含十条禁止行为）。

#### 修改

- `rust/core/src/nutstore_auth.rs` / `nutstore_backend.rs`：三个字段合并为 `profile: NutstoreProfile`；删除 `DEFAULT_MACHINE_NAME` 与 `DEFAULT_UA_OS_RELEASE` / `DEFAULT_UA_DEVICE_MODEL` / `DEFAULT_UA_APP_VERSION` 及 `default_user_agent()`；删除四个 setter；`NutstoreBackend::new(transport, profile)`。
- `rust/core/src/provider.rs`：新增 `connect_with_challenge()`，默认返回 `Unsupported`。
- `rust/core/src/nutstore_wire.rs`：`CaptchaTicket::from_challenge()`；`push_captcha` 拆成 custom_ticket 组与 ticket/randstr 两段，对齐官方挑战后只带后两项。
- `rust/core/src/ffi.rs`：`NetdiskClient::new(providerId, env)`、`connectWithChallenge`、顶层 `providerInfo(id)`、`machineNameFromUuid`、`clientFingerprint`。
- `app/src/main/kotlin/.../usecase/ProviderUseCases.kt`：构造接收 `ClientEnv?`；`providers()` 改用顶层 `providerInfo()`（枚举不依赖环境）；新增 `openSessionWithChallenge()`。
- `app/src/main/kotlin/.../usecase/ProviderGateway.kt` / `UseCaseProviderGateway.kt`：新增 `openSessionWithChallenge`。
- `app/src/main/kotlin/.../ui/AppController.kt`：新增 `pendingChallenge` 与验证三段回调；验证取消不重试登录，密码只留在私有字段。
- `app/src/main/kotlin/.../ui/AppUiState.kt`：新增 `verificationVisible` / `verificationSubmitting` / `verificationError`。
- `app/src/main/kotlin/.../ui/AppViewModel.kt` / `NetdiskHubApp.kt` / `LoginValidation.kt`：注入环境、挂载验证面板、文案改为「请在验证窗口中完成」。
- `.github/workflows/quality-gate.yml` Gate 4：新增两条 `--exclude`（`VerificationPanelKt`、`TencentCaptchaView`），理由写在注释里 —— 宿主机无执行路径、覆盖率恒 0。
- `scripts/verify-jvm-tests.py`（`MIN_TESTS` 87 → 92，用例名清单补 13 条并修正 2 条过期名）、`scripts/verify-android-test-results.py`（`EXPECTED_MIN` 33 → 41，新增 T206 八条）、`scripts/verify-rust-tests.py`（`MIN_PASSED` 180 → 202）。
- 文档：`docs/evidence/index-template.md`（新增 §1.2 环境审计索引）、`index-坚果云.md`（新增 §3.4 环境三件套复核）、`index-百度.md`（新增 §4.5 环境参数索引）、`docs/ARCHITECTURE.md`（§3 真实目录树 + §4.1 两层环境）、`docs/PROVIDERS.md`（§6.13 环境审计状态）、`docs/API_FACTS.md`（百度 UA 待确认项部分关闭 + 坚果云四条环境事实）、`docs/TASKS.md`（T-206 任务卡）。

#### 修复

- 生产路径上的三段 UA 占位值与固定机器标识全部删除。
- `client_env.rs` 的 `REQUIRED` 用 `type FieldReader` 消掉 `clippy::type_complexity`；`nutstore_identity.rs` 用 `is_multiple_of` 消掉 `clippy::manual_is_multiple_of`。

#### 测试

- Rust：新增环境校验 6 条、画像 6 条、标识 5 条、挑战续接 2 条、指纹 3 条等；CI 实测 208 条（186 单元 + 22 回环）全绿。
- Kotlin JVM：新增 `CaptchaTest`（语言 5 条 + 结果解析 3 条）、`ClientEnvironmentTest`（6 条）、`AppControllerTest` 验证链路 4 条，CI 实测 98 条全绿。
- Android 仪器：新增 `ClientEnvironmentTest` 8 条（`t206_` 前缀），CI 实测 41 条全绿。

#### CI 实测（2026-12-09）

| workflow | run | 结论 | 关键数据 |
|---|---|---|---|
| build | 48159188396 | success | BUILD SUCCESSFUL；仪器 41 条全绿；APK artifact id 16217185348，13270436 B，digest sha256:8ca1bb14b1906775bf18382a8cd7835531c3953a4f21e39eb88598f9b242cf9c |
| test | 48159188286 | success | Kotlin JVM 98 条全绿 |
| quality-gate | 48160855465 | success（两个 job） | lint exit=0；kotlin totals: tests=98 failures=0 errors=0 skipped=0；crap: methods=305 over_threshold=0 threshold=6.00；rust totals: suites=4 passed=208 failed=0 |

CI 期间修掉三处门禁问题：AndroidClientEnvironment.snapshotOf（宿主机零覆盖，CRAP 72.00）抽成纯函数 platformSnapshot()；parseCaptchaResult / numberAfter 拆成 successFrom / failureFrom / skipSign / digitsEnd 并补缺键用例；Rust 侧 provider_info（零覆盖，CRAP 30.0）抽 unknown_provider() 与 backend_of() 并补 7 条测试、uuid_bytes 拆成 fill_nibbles / absorb / put_nibble；另修掉 AppControllerTest.repeatedClicksWhileLoggingInAreIgnored 的用例自身竞态（改用 CountDownLatch 卡住后台线程）。
#### 说明

- 本批**没有**在本地编译 Android，所有构建与仪器测试以 CI 为准。
- 网络环境（TLS 版本、密码套件、ALPN、HTTP/2、连接复用）在官方客户端上**无法静态比较**，模板里如实写「无法静态比较」，未断言 TLS 指纹必然导致验证码。
- 真实服务端验证尚未进行：是否仍返回 `needRealCaptcha`、验证码能否完成、ticket/randstr 是否被接受、登录是否成功，均待真机 + 用户账号验证。
- T-203 上传任务保持独立状态，未混入本批。
### T-202：坚果云 Android 端到端功能切片（登录 / 目录浏览 / 下载）（2026-12-03）

**结论：把 Android 端从「只有静态首页」推进到「用户可以在手机上实际操作坚果云」。交付完整链路：打开 App → 输入账号密码 → 主动登录 → 查看根目录 → 进入子目录 → 选择文件 → 下载到手机。`build` run `47004358803` 33 条仪器测试全绿，`quality-gate` run `47006206287` 两个 job 全绿。本批没有登录真实账号，没有发出任何真实坚果云请求。**

#### 新增

- `app/src/main/kotlin/com/netdiskhub/app/ui/AppController.kt`（313 行）：登录 / 列目录 / 翻页 / 进入 / 返回上级 / 刷新 / 下载 / 退出 / 关闭的完整状态机。所有网关调用经唯一的 `submit` 入口在 worker 上执行；`submitted` / `finished` 两个 `AtomicLong` 让等待按任务计数收敛（一次登录会串起「登录 → 读目录」两段）。
- `app/src/main/kotlin/com/netdiskhub/app/ui/AppViewModel.kt`（70 行）：`State<AppUiState>` 暴露状态，`onCleared` 释放 controller 与线程池，`Factory` 建单线程 executor 与缓存目录。
- `app/src/main/kotlin/com/netdiskhub/app/ui/NetdiskHubApp.kt`（244 行）：登录页（账号 / 密码 / 登录按钮 / 登录中 / 错误提示）与目录页（文件与文件夹区分、大小、进入、返回上级、刷新、加载更多、空目录与失败状态）。
- `app/src/main/kotlin/com/netdiskhub/app/ui/`：`AppUiState.kt`、`LoginValidation.kt`、`DirectoryTrail.kt`、`ByteSize.kt`、`EntryDisplay.kt`、`SaveTarget.kt`、`AndroidSaveTarget.kt`、`ProviderCatalog.kt`。纯逻辑与界面分开，前者可被宿主机单测覆盖。
- `app/src/main/kotlin/com/netdiskhub/app/usecase/ProviderGateway.kt` 与 `UseCaseProviderGateway.kt`：让 ViewModel 不直接依赖 cdylib，只暴露 `providers` / `openSession` / `closeSession` / `listFiles` / `download` 五个操作（未开放的操作不进入界面可达面）。
- `app/src/test/kotlin/com/netdiskhub/app/ui/`：`AppControllerTest.kt`（20）、`LoginValidationTest.kt`（4）、`MessageForTest.kt`（4）、`DirectoryTrailTest.kt`（4）、`ByteSizeTest.kt`（3）、`EntryLabelTest.kt`（5）、`FakeGateway.kt`。
- `app/src/androidTest/kotlin/com/netdiskhub/app/AppControllerIntegrationTest.kt`（8 条）：界面状态机 + 真实 UseCase + 真实 UniFFI + Rust `mock-alpha` 的整链验证。

#### 修改

- `app/src/main/kotlin/com/netdiskhub/app/MainActivity.kt`：由 23 行静态 `Text("Netdisk Hub")` 改为 56 行真实界面宿主 —— 持 ViewModel、注册 `ACTION_CREATE_DOCUMENT`、把选中的 Uri 交回 ViewModel。ViewModel 用 `ViewModelProvider(this, factory)[...]` 获取，不引入 `activity-ktx`。
- `scripts/verify-jvm-tests.py`：`MIN_TESTS` 63 → **72**；`REQUIRED_CASES` 追加 5 条 `EntryLabelTest` 用例名。
- `scripts/verify-android-test-results.py`：`EXPECTED_MIN` 25 → **33**；新增 `T202` 八条用例名并纳入 `missing` 判定。
- `.github/workflows/quality-gate.yml`：Gate 4 追加 `--exclude com.netdiskhub.app.ui.NetdiskHubAppKt`。理由写进注释：`@Composable` 函数在宿主机没有调用者、覆盖率恒 0，Compose 编译器展开本身抬圈复杂度；取值 / 分支 / 格式化逻辑已全部移到 `LoginValidation` / `DirectoryTrail` / `ByteSize` / `EntryDisplay` / `AppUiState` / `AppController`，那些文件仍在门禁内。

#### 修复

- 仪器用例的分页假设错误：`loginListsTheRootDirectoryAndKeepsTheSession` 与 `downloadCopiesTheRemoteFileIntoTheSaveTarget` 在 run `47002671941` 失败 —— Mock Alpha 根目录 4 项、默认页长 2，`readme.md` 在第二页。新增 `loadAllPages()` 辅助，翻到底再断言（commit `7a2cbfa`）。

#### 测试与产物

- JVM 单测 72 条（`scripts/verify-jvm-tests.py` 的 `MIN_TESTS` 同步为 72）。
- 仪器测试 `tests=33 failures=0 errors=0 skipped=0`，日志原文「OK: 33 条用例全部通过，T-003 十项、T-103 十二项与 T-202 八项均在真实设备上执行」。
- APK artifact `app-debug-apk` id `15672595291`、`13213798 B`、digest `sha256:956166499a975bba16f2c798a3d3289bbf66fbd9458a9f00b3159a5d3d4ed4c4`。

#### 说明

- 凭据只在内存中传递，登录尝试结束（成功或失败）后密码输入状态立即清空；不写 SharedPreferences、不写文件、不打日志；`SessionHandle.toString()` 只输出句柄 id 与 providerId。
- 不使用 OAuth / WebView / Cookie 提取 / 手动 token 导入；收到 `HUMAN_VERIFICATION_REQUIRED` 如实提示并终止。
- 测试全部走虚构账号 `alpha@example.test`，CI 不发送任何真实坚果云请求。
- 仍未验证：真实账号登录、验证码 / 二次验证、服务端是否接受本项目构造的请求。
### T-201b 阶段二：ureq 生产 HTTP 传输层接入（2026-11-30）

**结论：ADR-006 获用户批准，`ureq =3.5.2` 生产传输层已接入 `HttpTransport` 的 `execute` / `send_file` / `download_to`，仅 HTTPS、证书校验恒定开启、不跟随重定向、不使用环境代理、六段超时全配置、元数据体 8 MiB / 错误体 8 KiB 上限。回环 HTTPS 测试（rustls + rcgen 现场签发 CA）覆盖任务书第十项十点。Rust 测试 172 条、仪器测试 25 条、CRAP 333 个函数 0 超标，四个 workflow 在 commit `c9dc9a8` 全绿。本批没有发出任何真实坚果云请求。**

#### 新增

- `rust/core/src/ureq_transport.rs`：`UreqTransport`（`new` / `with_settings` / `with_trusted_roots` / `agent` / `settings`）、`TransportSettings`（resolve / connect / send_request / send_body / recv_response / recv_body / global / max_metadata_body）、`MAX_METADATA_BODY = 8 MiB`、`CHUNK = 64 KiB`，以及错误分类链 `map_ureq_error` → `classify_ureq` → `classify_connection` / `classify_tls` / `classify_redirect` / `classify_response` / `classify_io_error`。文件末尾另有 22 条内联单测。
- `rust/core/tests/ureq_transport_loopback.rs`：22 条回环 HTTPS 集成测试（明文拒绝、证书校验成功与失败、重定向不跟随、超时、HTTP 错误映射、元数据体超限、下载超额与截断与写失败、大文件流式上传、下载不整块入内存、错误不泄漏敏感值）。

#### 修改

- `rust/core/Cargo.toml`：`[dependencies]` 增 `ureq = { version = "=3.5.2", default-features = false, features = ["rustls", "gzip"] }`；新增 `[dev-dependencies]`（`rustls 0.23` + `rcgen 0.14.10`，不进 Android 产物）；`[lib] crate-type` 由 `["cdylib"]` 改为 `["lib", "cdylib"]`（集成测试需要可链接的 lib）。
- `rust/Cargo.lock`：新增 59 个包（ureq / rustls 0.23.46 / ring 0.17.14 / webpki-roots 1.0.12 / ureq-proto 0.7.1 / flate2 / httparse / http 1.5.0 / rcgen 0.14.10 等）。
- `rust/core/src/http.rs`：`HttpTransport::download_to` 增第三参 `max_bytes: u64`；`RecordingTransport` 与 `FailingTransport` 同步实现；测试新增只实现 `execute` 的 `BareTransport`。
- `rust/core/src/local_file.rs`：`DownloadStream` 去掉 `resumed_from`；`stream_download` 改为接收 `expected_bytes: Option<u64>`，新增 `PartFile`（临时文件 `.NAME.PID.SEQ.part`，`commit` 才 `rename` 覆盖目标）与 `transfer` / `failed` / `verify_length` 三个辅助函数；删除 `read_payload`。
- `rust/core/src/nutstore_backend.rs`：`upload` 走 `payload_size` + `file_body` + `send_file`；`download` 走 `stream_download(..., Some(meta.size))`，失败按 `files::map_file_error` 映射。
- `rust/core/src/lib.rs`：新增 `pub mod ureq_transport;`。
- `rust/core/src/ffi.rs`：`nutstore_transport()` 由 `UnavailableTransport` 改为真实 `UreqTransport`；测试 `nutstore_login_reports_network_instead_of_failing_silently` 改为不发请求的构造断言。
- `docs/ADR/ADR-006-rust-http-client.md`：状态改「已批准（提案 2026-11-29，用户批准 2026-11-30）」，新增第 8 节（依赖锁定表 / 实际生效配置表 / 错误映射口径 / 回环测试对照 / 仍未验证项），原提案记录保留。
- `scripts/verify-rust-tests.py`：`MIN_PASSED` 124 → 150 → **172**。

#### 修复

- `rust/core/src/local_file.rs` 的测试用 `target(name)` 改为每个用例独占子目录（`ndh-case-<pid>-<name>`），修掉「并发测试读到别人的 `.part` 文件」导致的抖动失败。
- `app/src/androidTest/.../UniffiRuntimeTest.kt` 与 `ProviderUseCasesTest.kt`：删掉会触发真实坚果云登录的两条断言，只保留 info / providers / authMethods / `ScanCode` 拒绝断言 —— **接入真实传输层后，旧的「登录报 Network」断言会真的向 `app.jianguoyun.com` 发请求**（CI run `46366868246` 实际发生过，服务端回 `IllegalArgument：custom_ticket is blank`）。
- `llvm-cov export` 多二进制不合并、只取首个匹配的计数：本机覆盖率脚本改为按 lcov 逐行累加（`reverse/_tmp/merge-lcov.py`），修掉「集成测试覆盖的分支被记成 0%」导致的 CRAP 虚高。
- `local_file::stream_download` 圈复杂度 7 → 6（把 `part.abandon` 并入 `transfer` 的 `map_err`），因为 `CRAP = comp^2*(1-cov)^3 + comp` 在覆盖率 100% 时恒等于 comp。

#### 测试与产物

- Rust：`cargo test --workspace --locked` = lib 150 + 集成 22 = **172 passed**；`cargo clippy -D warnings` 与 `cargo fmt --check` 通过。
- CRAP（本机合并 lcov）：**333 个函数 0 超标**，最高 11 项均 6.00 / CC 6 / 覆盖 100%。
- APK artifact：`13161896 B`（接入前 `11109335 B`，**+约 2.0 MB / +18.5%**）；`libnetdiskhub_core.so` arm64 `2493840 B`、x86_64 `2776400 B`，均 STORED 且 16 KB 对齐。
- CI：`rust` `46394472620` / `test` `46394472787` / `build` `46394472706` / `quality-gate` `46395271579` 全 success。

#### 说明

- 生产传输层的信任策略是 **webpki-roots 内置 Mozilla 根证书**，不依赖 Android 系统或用户 CA，也不提供任何跳过校验的开关。
- 本批**没有**发出任何真实坚果云请求；`overwrite=true` 与 `resume_from>0` 仍返回 `Unsupported`；服务端是否接受本项目构造的请求仍未验证。
- `ring` 含 C 与汇编，Android 侧能否交叉编译只能由 CI 的 NDK r30 实测证明，本机 `cargo test` 通过不构成 Android 结论。

### T-201b 阶段三 / 四：流式传输接口 + 坚果云 Provider 注册（2026-11-29）

**结论：HTTP 传输层已从「整文件读进内存」改为流式接口（上传从本地文件流读取、下载直接写目标文件），坚果云已注册进 `provider_ids()` 与 `NetdiskClient::new`。但生产 HTTP 传输层仍未实现 —— ADR-006 待批准，`nutstore_transport()` 返回 `UnavailableTransport`，登录明确报 `Network`。本批没有发出任何真实请求。**

#### 新增

- `rust/core/src/http.rs`：`RequestBody` 枚举（`Bytes` / `File`）、`HttpTransport::send_file` 与 `download_to`（默认实现返回 `Unsupported`）、`StreamResponse { status, bytes, error_body }`、`MAX_ERROR_BODY = 8 * 1024`、`truncate_error_body`、`UnavailableTransport`（三方法恒返回 `Network`，不 DNS、不发 TCP、不读文件）。
- `rust/core/src/local_file.rs`：`DownloadStream`、`StreamFailure`、`stream_download`（响应流直接写目标文件，失败交回 status + 错误体给 Adapter 映射）、`file_body`、`payload_size`。`read_payload`（整文件读入内存的入口）已删除。

#### 修改

- `rust/core/src/nutstore_backend.rs`：上传走 `payload_size` + `file_body` + `send_file`；下载走 `stream_download`；**`options.overwrite == true` 在任何请求之前直接返回 `Unsupported`**（`pup=1` 语义未确认）；新增 `DEFAULT_UA_OS_RELEASE` / `DEFAULT_UA_DEVICE_MODEL` / `DEFAULT_UA_APP_VERSION` / `default_user_agent()` / `with_user_agent()`，文档注释明确这些是占位默认值而非已验证值。
- `rust/core/src/nutstore_files.rs`、`nutstore_wire.rs`：`upload_request` 的 payload 参数改为 `RequestBody`。
- `rust/core/src/ffi.rs`：`provider_ids()` 增加 `nutstore`；`NetdiskClient::new` 增加匹配分支；新增私有 `nutstore_transport()` 与 `nutstore_backend()`；新增 3 条测试（构造不触网 / 登录报 Network 且不带凭据 / 非密码认证报 Unsupported）。
- `app/src/main/AndroidManifest.xml`：新增 `android.permission.INTERNET`，注释写明请求只由用户显式操作触发。
- `app/src/androidTest/.../UniffiRuntimeTest.kt`：`t03` 断言改为三个 id；新增 `t11_nutstoreClientIsRegisteredWithoutNetwork`。
- `app/src/androidTest/.../ProviderUseCasesTest.kt`：`providersAreListedGenerically` 改为三个 id / 三个 displayName / `authMethods`；新增 `nutstoreIsEnumerableWithoutTouchingTheNetwork` 与 `nutstoreRejectsScanLoginAsUnsupported`。
- `scripts/verify-android-test-results.py`：`EXPECTED_MIN` 22 → 25，新增 `T201B` 用例名清单。
- `scripts/verify-rust-tests.py`：`MIN_PASSED` 104 → 124。

#### 测试与 CI

| 项 | 结果 |
|---|---|
| Rust 单元测试 | **124 passed**（原 104） |
| clippy | `cargo clippy --workspace --locked --all-targets -- -D warnings` 0 告警 |
| rustfmt | `cargo fmt --all -- --check` 干净 |
| Android 仪器测试 | **25 条**全绿（原 22） |
| build / rust / test | run `46226392399` / `46226392446` / `46226392415`，全 success |
| quality-gate（手动 dispatch） | run `46226924559` success；`lint exit=0`、`kotlin totals: tests=32 failures=0 errors=0 skipped=0`、`crap: methods=84 over_threshold=0 threshold=6.00`、`rust totals: suites=2 passed=124 failed=0` |
| 双 ABI 原生库 | 沿用既有断言，未退化 |

#### 提交

- `66a39a9` refactor(core): HTTP 传输层改为流式接口，上传下载不再整文件缓冲（6 文件 +592/−62）
- `5813ecf` feat(core): 注册坚果云 Provider（传输层未接入时明确报 Network）（8 文件 +260/−9）

#### 说明

1. **生产传输层仍未实现**：ADR-006 尚未获批准，本轮未新增任何 HTTP 客户端依赖。`UnavailableTransport` 的三方法全部直接返回 `Network`，测试 `unavailable_transport_never_performs_a_request` 断言 sink 保持为空。
2. **流式只在离线层面验证**：`send_file` / `download_to` 的行为由 `RecordingTransport` 与单元测试覆盖，没有经过任何真实网络流。
3. **覆盖上传仍关闭**：`pup=1` 语义未确认，`overwrite == true` 在发出任何请求前返回 `Unsupported`，并有测试 `overwrite_upload_is_rejected_before_any_request` 断言只发出登录与用户信息两次请求。
4. **未发真实请求**：本批没有登录真实账号、没有发验证码、没有上传下载删除，CI 也没有连接真实网盘。
5. **Kotlin UseCase 未改动**：`ProviderUseCases.kt` 未新增任何坚果云专有判断。

### MVP 正式锁定 + 百度登录路径口径校正 + ADR-006（2026-11-29）

**结论：T-005R 的 Go 判定获用户批准，MVP 正式锁定坚果云（第一家）+ 百度网盘（第二家）。同时把百度「原生登录可行」这一判定按 A/B/C 三条路径分开记录——A 账号密码尚不具备完整独立实现条件、B 短信仍需攻关、C 扫码为优先实现路径。本批为纯文档，没有任何代码、依赖或网络请求。**

#### 新增

- `docs/ADR/ADR-006-rust-http-client.md`（124 行）：Rust 侧生产 HTTP 传输层选型的 ADR **提案，待批准**。比较 ureq 3.5.2 / reqwest 0.13.5 / hyper 手工拼装 / JNI 调 `HttpURLConnection` 四个方案，推荐 ureq 并给出全部配置取值与后果。

#### 修改

- `docs/SCOPE.md` v0.1 → **v0.2**（87 → 122 行）：新增 §4.1「MVP 网盘锁定」与 §4.2「百度网盘登录路径的证据口径」；写明 `docs/evidence/mvp-go-no-go.md`（T-005 的 No-Go）与 `docs/evidence/mvp-go-no-go-r.md`（T-005R 的重评）都原样保留。
- `docs/PROVIDERS.md` v0.7 → **v0.8**（417 → 448 行）：头部状态、最后更新、MVP 决策说明三处改写；新增 **§6.12 MVP 正式锁定**（含 §6.12.1 百度 A/B/C 证据口径校正、§6.12.2 对 §2/§3 的影响说明）。**§2 能力矩阵与 §3 登录矩阵的判定档位未改**。
- `docs/TASKS.md`（1931 → 1993 行）：索引表 T-005R 状态改「用户已批准；MVP 锁定坚果云 + 百度网盘」、新增 T-201b 行；阶段 0 清单 T-005R 行改写；阶段 2 清单新增 T-201b；**新增 T-201b 任务卡**（插在 `## 阶段 0` 之前）。

#### 百度路径口径（本次校正的核心）

| 路径 | 校正后 | 依据 |
|---|---|---|
| A 账号密码 | **尚不具备完整独立实现条件** | `i(cuid)` 进入 `di`，精确复刻未完成 |
| B 短信 | **仍需攻关，不纳入当前可用路径** | `pass-machine.html` 人机挑战通过条件静态不可复刻 |
| C 扫码 | **百度优先实现路径** | 不发送 `di`，不依赖 `i(cuid)` |

`zid` 兜底值与 `hostDeviceId` 缺席的服务端接受度**仍待动态验证**；**Go 批准不等于百度真实登录已成功**。

#### ADR-006 的技术事实（全部来自 `static.crates.io` 发布包实测，非文档推测）

| 项 | 实测值 | 出处 |
|---|---|---|
| ureq 最新版 | 3.5.2，`edition 2024`，`rust-version = "1.85"` | `ureq-3.5.2/Cargo.toml` |
| 默认特性 | `default = ["rustls", "gzip"]`，`rustls` 展开为 `rustls-no-provider` + `_ring` + `rustls-webpki-roots` | 同上 |
| 流式请求体 | `SendBody::from_reader(&mut dyn Read)` / `from_owned_reader` | `src/send_body.rs:29-40` |
| 流式响应体 | `Body::into_reader() -> BodyReader` | `src/body/mod.rs:261` |
| 响应体上限 | `body.with_config().limit(u64)` | `src/body/mod.rs:422,509` |
| 仅 HTTPS | `ConfigBuilder::https_only(true)` | `src/config.rs:528` |
| 重定向 | `max_redirects(u32)`；`redirect_auth_headers` 默认 `Never` | `src/config.rs:583,346-352` |
| 六类超时 | `timeout_global` / `per_call` / `connect` / `send_request` / `recv_response` / `recv_body` | `src/config.rs:761-924` |
| ring | 0.17.14，`msrv 1.66.0` | crates.io index |
| cargo-ndk 交叉编译支持 | 设置 `CC_<triple>` / `CFLAGS_<triple>` / `AR_<triple>` / `RANLIB_<triple>` | `cargo-ndk-4.1.2/src/cargo.rs:88-113` |

**未验证**：ureq + ring 在 NDK 30 下两个 ABI 能否编译、新增静态库是否影响 16 KB 页对齐、编译时长增加多少。三条都写进了 ADR-006 §6，**必须 CI 实测**。

#### 说明

- **未新增任何依赖**：ADR 未获批前不引入 ureq 或任何 HTTP 客户端。
- **未改任何代码**：本批只有文档。
- **未发任何请求**：没有登录、没有验证码、没有上传下载删除。
- **不重复已完成任务**：T-003 / T-101 / T-102 / T-103 / T-002e / T-004 / T-104 均未改动。

### T-201 坚果云原生登录与文件操作离线实现（2026-11-29）

**结论：坚果云 Adapter 的登录与九项文件操作已按官方客户端协议在 Rust 落地，104 个 Rust 单测全绿、CRAP 259 个函数 0 个超阈值。全程离线——只用假 HTTP 传输回放脱敏固定响应，未联网、未使用真实账号、未记录真实凭据；Adapter 未注册进 `provider_ids()`，服务端行为一律仍是未验证。**

#### 新增

- `rust/core/src/local_file.rs`：从 `mock_common.rs` 抽出的本地文件读写（`write_download` 落盘、`read_payload` 读盘），两个 Mock 与坚果云 Adapter 共用
- `rust/core/src/nutstore_files.rs`：坚果云文件接口 wire 层，含请求构造（列目录 / 单对象 / 下载 / 上传 / 删除 / 重命名 / 新建文件夹 / 用户信息）、响应解析、以及 11 个文件语义错误码到统一错误类型的映射
- `rust/core/src/nutstore_backend.rs`：`ProviderBackend` 的坚果云实现，九项操作（`info` / `connect` / `list` / `download` / `upload` / `remove` / `rename` / `mkdir` / `quota`）与用户信息 / 单对象元数据两个内部跳转
- `docs/TASKS.md` 新增 T-201 任务卡（目标 / 实现边界 / 新增文件 / 两处协议修正 / 已实现操作表 / 明确不做 / 验收 / 尚未验证）
- `docs/PROVIDERS.md` 新增 §6.11（只记实现状态，不改能力矩阵与登录判定口径）

#### 修改

- `rust/core/src/json.rs`：`Json` 增加 `Int(i64)` 变体。坚果云的 `sandboxId` / `magic` / `size` / `mtime` / `version` 都是 Java long，原先统一走 `Number(f64)`，超过 2^53 会丢精度，拼 `sndId` / `sndMagic` 的十六进制时会给出错误的 id。新增 `classify_number` / `is_integer_literal` / `integral` 与两条精度测试（`9007199254740993`、`i64::MAX`）
- `rust/core/src/nutstore_wire.rs`：**Authorization 语义修正**。旧实现产出 `Base64(token)-Base64(uid):userName`，真实客户端是 `Base64(userName)-Base64(machineName):token`（token 明文不参与 Base64）。依据 `connection/i.java:1291-1293` + `zl.java:177-198` + `utils/y.java:124-126`；签名改为 `authorization(user_name, machine_name, token)` 并加两条断言锁死
- `rust/core/src/nutstore_auth.rs`：`NutstoreCredentials` 增加 `machine_name` 字段，`authorization_header()` 改按修正后的语义构造；新增 `DEFAULT_MACHINE_NAME = "netdiskhub-android"`（官方生成算法全仓只见到读取与清空、没有写入点，属待确认，这里用固定可辨识值而不伪装官方客户端）
- `rust/core/src/mock_common.rs` / `mock_alpha.rs` / `mock_beta.rs`：本地文件读写改为复用 `local_file`
- `rust/core/src/lib.rs`：注册 `local_file` / `nutstore_files` / `nutstore_backend` 三个模块
- `scripts/verify-rust-tests.py`：`MIN_PASSED` 67 → **104**
- `docs/API_FACTS.md`：坚果云登录第 3 项 Authorization 字段口径修正；文件接口表「列目录」行由 `getDirV1` 改为 `getMetaData?list=true` 并加修正说明块

#### 两处协议修正（推翻早前记录）

| 项 | 早前记录 | 实测 |
|---|---|---|
| Authorization | `<B64(token)>-<B64(uid)>:<userName>` | **`<B64(userName)>-<B64(machineName)>:<token>`**，token 明文 |
| 列目录端点 | `GET /mcmd/getDirV1` | **`GET /mcmd/getMetaData?list=true`**；`getDirV1` 分支全仓无直接调用点 |

#### 明确不做

- **未注册进 `provider_ids()` / `NetdiskClient::new`**：Rust 侧尚无真实 `HttpTransport` 实现，注册后真机上每次 `connect` 必然失败；且会连带改动 `UniffiRuntimeTest.kt:83` 与 `ProviderUseCasesTest.kt:55` 的 `listOf("mock-alpha","mock-beta")` 断言。注册是独立的一步
- **短信 / 扫码登录**：静态证据里协议未还原完整，明确返回 `Unsupported`，不猜
- **断点续传**：客户端没有 Range 实现（只有错误码 `RangeNotSatisfied`），服务端是否接受待确认，`resume_from > 0` 时明确 `Unsupported`
- **搜索 / 移动 / 复制 / 历史版本**：不在 T-201 范围内
- **未改任何 Kotlin 代码、未新增第三方依赖、未改 Gradle 与 workflow**

#### 测试与门禁（本机 + CI 实测）

- `cargo test --workspace --locked`：**104 passed / 0 failed / 0 ignored**（67 → 104）
- `cargo clippy --workspace --locked --all-targets -- -D warnings`：零告警
- `cargo fmt --all -- --check`：干净
- CRAP（本机 `/tmp/crap4.sh`）：**259 个函数，0 个超阈值 6**（重构过 4 处：`map_file_error` / `FileFault::fallback` / `connect` / `list_paged` 拆成 `to_error` / `fallback` / `password_of` / `sign_in` / `mint_session_id` / `fetch_listing` / `page_is_complete` / `too_many_pages`）
- CRAP（CI `quality-gate` run 46220887331）：netdiskhub-core **258 函数 / 0 超阈值**、uniffi-bindgen 1 函数 / 0 超阈值，报告 `## ✅ No CRAP threshold violations`；最高 7 个函数均为 CRAP 6.0 / CC 6 / 覆盖 100%（`is_accepted`×2 / `map_known_error` / `to_error` / `Parser::parse_value` / `Parser::read_unicode_escape` / `run_conformance`）

#### 说明

- **CI 已实测**（commit `5f5d893`）：`rust` run **46220178394** success（`test result: ok. 104 passed; 0 failed; 0 ignored`）、`test` run **46220178352** success、`build` run **46220178350** success（APK 打包 + 绑定断言 + 双 ABI 原生库 + 16 KB 对齐）。`quality-gate` 不随 push 跑，已用 workflow_dispatch 手动触发 run **46220887331**，两 job 全绿（rust quality job 1m42s 内 104 passed + CRAP 0 超阈值 + clippy 零告警 + fmt 干净；android quality 的 lint / typecheck / 单测 / Kotlin CRAP 全部通过）
- **服务端行为一律未验证**：所有结论都来自静态读码，没有一次真实请求；本记录不构成「坚果云可用」的证据
- **未处理的错误码**：37 个错误码只映射了 11 个到文件语义，其余退回登录那套通用映射
- **上传是否真无分片**：`checkBlockV1` 等五个分片接口在官方客户端里是死代码，但服务端是否接受单请求大文件上传未验证
### T-005R MVP 准入重评（2026-11-29）

**结论：可行集合从 1 个（坚果云）增加到 2 个（坚果云 + 百度网盘），Go 判据「可行集合 ≥ 2」成立，判定 Go。判据一个字没改，分子变化全部来自 T-006 系列把百度从「需攻关」改判为「原生登录可行」。T-005 的历史 No-Go 原样保留，MVP 未锁定，`docs/SCOPE.md` 未改，等用户审核。**

#### 新增

- `docs/evidence/mvp-go-no-go-r.md`（340 行 / 21703 B，12 节）：T-005R 决策记录。含「与 T-005 的关系」（只新增不改写）、判据逐条照抄、逐家准入对照表、可行集合计算、MVP 组合建议（坚果云 + 百度）、三条限制（两家各有条件性风险 / 百度 B 短信路径仍是需攻关 / 本批无新取证）、本批不做的事、对后续任务的输入、可信度声明

#### 修改

- `docs/TASKS.md`（本批实际改动）：索引表新增 T-005R 行；阶段 0 清单新增 T-005R 条目

#### 说明

- **只出决策记录，不改范围文件**：`docs/SCOPE.md` 的 MVP 冻结段、`docs/PROVIDERS.md` 的准入结论改写都留到用户审核后
- **不重新取证**：所有结论都来自仓库内已有文件，没有重新反编译、没有新增静态证据、没有发任何真实请求
- 上一份 `docs/evidence/mvp-go-no-go.md`（T-005，No-Go）原样保留，它是「截至 `4a8464d` 的证据下的正确结论」

### T-002e 第 4 批（test / tool-compat / quality-gate）+ T-004 工具复核 + T-104 质量门禁（2026-11-29）

**结论：CI 基础设施从「能把 APK 打出来」补齐到「单测 + 质量门禁」——新增 `test.yml`、`tool-compat.yml`、`quality-gate.yml` 三个 workflow，T-004 的四件工具（cargo-crap / cargo-mutants / pitest / 自建 JaCoCo-CRAP）全部在 CI 实测可用，T-104 的 lint / typecheck / test / CRAP 六类门禁在 `quality-gate` run 46211235895 两个 job 全绿。同批修掉一个由降复杂度重构引入的真实行为回归（错误文案被改写，仪器测试 t09 实测失败）。**

#### 新增

- `.github/workflows/test.yml`：JUnit 5（Kotlin JVM 单测，32 条）+ cargo test（Rust 67 条），两 job 各自跑 `scripts/verify-jvm-tests.py` 与 `scripts/verify-rust-tests.py` 做断言
- `.github/workflows/tool-compat.yml`：`rust-tooling` 13 step + `kotlin-tooling` 9 step，实测 cargo-crap 0.10.0 / cargo-mutants 27.1.0 / `pl.droidsonroids.pitest` 0.3.0 / JaCoCo 0.8.14
- `.github/workflows/quality-gate.yml`（279 行）：`pull_request` + `workflow_dispatch` 触发，**不随 push 跑**；`android-quality` 走 Gate1 lint → Gate2 typecheck → Gate3 单测 → Gate3b 用例数校验 → Gate4 CRAP；`rust-quality` 走 Gate5 test → Gate5b 用例数校验 → Gate6 cargo llvm-cov + cargo crap --fail-above → Gate7 clippy -D warnings + fmt --check
- `scripts/tool-compat/crap_from_jacoco.py`：从 JaCoCo XML 的 COMPLEXITY / INSTRUCTION 计数器算 CRAP = comp² ×(1−cov)³ + comp；新增 `--include` / `--exclude` 前缀筛选
- `scripts/tool-compat/assert_crap_gate.py`、`scripts/tool-compat/check_pitest_xml.py`：门禁语义与 pitest 报告校验
- `ci-tool-probe/pitest-android/`：最小 Android library 探针工程，用于验证 pitest 0.3.0 与 AGP 9.3.1 / Gradle 9.7.0 / JUnit 5 共存
- `app/src/test/kotlin/com/netdiskhub/app/usecase/ProviderUseCasesHandleRejectionTest.kt`：3 条用例，锁死「九类句柄操作对未知句柄一律 INVALID_SESSION」且「句柄校验发生在本机 Rust 调用之前」

#### 修改

- `app/build.gradle.kts`：`buildTypes` 新增 `debug { enableUnitTestCoverage = true }`（AGP 9 里 `isTestCoverageEnabled` 已废弃改名）
- `app/src/main/kotlin/com/netdiskhub/app/usecase/UseCaseResult.kt`：`mapException` 由 10 分支 `when` 改为「查表 + 取值辅助」（`KIND_BY_VARIANT` / `pathOf` / `retryAfterOf` / `namedDetail` / `valuedDetail` / `detailOf`），`mapThrowable` 拆出 `kindOf` / `prefixOf` / `fallbackMessage`；**文案一字未改**，编译期穷尽性校验由 `ProviderProbe.describe` 的无 `else` 穷尽 `when` 继续承担
- `app/src/main/kotlin/com/netdiskhub/app/usecase/ProviderUseCases.kt`：`requireBackgroundThread` 拆出 `isMainThread()`，避免 `Looper.myLooper()` 被调用两次
- `scripts/verify-jvm-tests.py`：`MIN_TESTS` 提到 30，必查用例追加 3 条（共 16 条）
- `scripts/verify-rust-tests.py`：`MIN_PASSED` 66 → **67**
- `docs/ADR/ADR-001-crap-tool.md`：状态改「已定稿并接入 CI」，新增定稿节（Rust 用 `cargo llvm-cov --lcov` → `cargo crap --fail-above`；**不要省略 `--lcov`**，否则按 0% 覆盖率计分；Kotlin 侧 Maven 无可用工具故自建；`--include com.netdiskhub.app --exclude com.netdiskhub.app.ProviderProbe` 的必须性）
- `docs/ADR/ADR-002-kotlin-mutation.md`：状态改「已复核可共存；阶段 1 不接入产品构建」，记 CI 实测 `mutants=12 detected=11 covered=11`
- `docs/TASKS.md`：索引表 T-002e / T-004 改已完成并新增 T-104 行；T-002e 卡「未完成」整节替换为「第 4 批补齐」（5 workflow × 触发 × 实测 run ID 表）；新增 T-104 任务卡

#### 修复

- **降 CRAP 重构改写了对外错误文案（CI 仪器测试实测回归）**：commit `5b08161` 为拆分函数把 `"路径中不允许出现 . 或 .. 段"` 简写成 `"路径中不允许出现点段"`、把 rename 专用的 `"目标父目录不存在：{}"` 合并进通用的 `"父目录不存在：{}"`，导致 `UniffiRuntimeTest.t09_errorsCrossTheUniffiBoundary` 断言失败（build run 46211227723）。修法是恢复原文案、给 `require_existing_dir` 加 `label` 参数，并新增 Rust 回归测试 `boundary_messages_are_part_of_the_contract()` 用 `assert_eq` 锁死三条对外文案（commit `755668f`）
- `crap_from_jacoco.py` 的 exclude 空列表判定错误：`_matches(dotted, [])` 返回 true，导致 `--exclude` 不传时把所有方法都剔除。改为 `if not _matches(dotted, includes) or (excludes and _matches(dotted, excludes))`

#### CI 实测

- `quality-gate` run **46211235895** success：android job 5m24s（lint 3m2s / compile 18s / test 15s / coverage 12s），`crap: methods=84 over_threshold=0`；rust job 1m48s，`lcov files: 14`，cargo-crap 报告 `## ✅ No CRAP threshold violations`（netdiskhub-core 185 函数 / 0 超阈值）
- `test` run 46212592685、`rust` run 46212592738、`tool-compat` run 46211227777 均 success
- `build` run **46212592826** success（7m35s），22 条仪器测试全绿，artifacts `app-debug-apk` + `android-instrumented-test-reports`

#### 说明

- **本机 CRAP 口径与 CI 不同**：本机编译含 `ProviderProbe` 时是 127 个方法，CI 的 `--exclude` 后是 84 个；两者都 0 超阈值，但**不能直接比较方法数**
- **变异测试仍不进门禁**：`docs/ARCHITECTURE.md` 门禁表写明「100% 变异覆盖不是阶段 1 硬门禁」，本批只做到「工具在 CI 可跑」，接入留到阶段 2
- **本机不能编译 Android**：上述 Kotlin 侧结论中，「本机 32 条单测全绿、CRAP 0 超阈值」是 kotlin-compiler-embeddable 命令行 + JUnit console + JaCoCo 的**工具证据**，任何 APK / Gradle 结论只以 CI 为准
### T-003 / T-103 Android 运行时验证与 Kotlin UseCase 层（2026-11-28）

**结论：UniFFI 构建链的七项验证全部由 CI 实测通过，且 Kotlin UseCase 层与契约测试首次在真实 Android 设备上执行 —— `build` run 46150707856（commit `a2a2992`）27 个 step 全绿，22 条仪器测试（T-003 十项 + T-103 十二项）全部通过，APK 产物已下载核验。T-003 此前只有「构建链通、产物在 APK 里」的静态证据，运行时端到端一直是空白；本批补齐。**

#### 新增

- `app/src/main/kotlin/com/netdiskhub/app/usecase/UseCaseResult.kt`：`Success` / `Failure` 统一结果，`ErrorKind` 十档与 Rust `NetdiskError` 十类一一对应
- `app/src/main/kotlin/com/netdiskhub/app/usecase/ProviderUseCases.kt`：薄 UseCase 层，`providers` / `openSession` / `closeSession` / `listFiles` / `statFile` / `quota` / `upload` / `download` / `remove` / `rename` / `mkdir` / `close`；会话以不透明 `SessionHandle(handleId, providerId)` 暴露；`guarded()` 拒绝主线程调用并把异常统一转成 `UseCaseResult.Failure`
- `app/src/androidTest/kotlin/com/netdiskhub/app/TestSupport.kt`：后台线程执行辅助（`Bg.call`）与临时目录辅助
- `app/src/androidTest/kotlin/com/netdiskhub/app/UniffiRuntimeTest.kt`：T-003 的 10 条运行时用例（`t01`..`t10`）
- `app/src/androidTest/kotlin/com/netdiskhub/app/ProviderUseCasesTest.kt`：T-103 的 12 条契约用例
- `scripts/verify-android-test-results.py`：解析 JUnit XML，断言 failures / errors / skipped 全 0、tests ≥ 22、T-003 十项与 T-103 十二项用例名逐个命中
- `docs/ADR/ADR-005-android-instrumentation-test.md`：仪器测试的依赖选型、模拟器镜像策略与回退方案

#### 修改

- `.github/workflows/build.yml`：新增模拟器安装 / AVD 创建 / 启动与稳定性检查 / `connectedDebugAndroidTest` / XML 校验 / 报告上传共 6 个步骤；系统镜像改为变量 `SYSTEM_IMAGE="system-images;android-36;google_apis;x86_64"`，AVD 步骤改用 `$T003_SYSTEM_IMAGE`
- `app/build.gradle.kts`：`defaultConfig.testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"`，新增 `androidTestImplementation` 的 `androidx.test:runner:1.7.0` / `androidx.test.ext:junit:1.3.0` / `androidx.test:core:1.7.0`（经 ADR-005 与用户批准）
- `app/src/androidTest/.../TestSupport.kt` 与 `ProviderUseCasesTest.kt` 的 `InstrumentationRegistry` 导入从 `android.app.*` 修正为 `androidx.test.platform.app.*`
- `docs/TASKS.md`：索引表 T-003 改已完成并新增 T-103 行；T-003 卡补「完成情况（2026-11-28）」；新增 T-103 任务卡；阶段清单与「未完成」条目同步

#### 修复（均为 CI 实测出的真实问题）

- **`ExecutionException` 没解开**：`Bg.call` 直接用 `Future.get()`，异步体内的 `NetdiskException.*` 被包成 `java.util.concurrent.ExecutionException`，导致 3 条按具体异常类型断言的用例误判失败。修法是在 `Bg.call` 里 `catch (failure: ExecutionException) { throw failure.cause ?: failure }`，并单独处理 `InterruptedException`（恢复中断标志后重抛）。
- **`t01` 的原生库映射断言口径错**：`extractNativeLibs=false`（minSdk ≥ 23 的默认值）时 Android 直接在 `base.apk` 内 mmap 压缩包里的 `.so`，`/proc/self/maps` 的路径列是 APK 路径而不是 `.so` 文件名，原断言必然失败。改为「映射里有 `libnetdiskhub_core.so` 或映射里有 `applicationInfo.sourceDir`」二者其一即通过，并补一条 `com.sun.jna.Native.VERSION.startsWith("5.")` 断言，确保 jnidispatch 真的加载了而不是库名碰巧出现。

#### 测试环境与产物

- 系统镜像：`system-images;android-36;google_apis;x86_64`（API 37 镜像在这批运行中不可用，见下条）
- 启动：`boot completed，第 9 次轮询（约 45 秒）`；`package 服务可用，第 1 次检查`；`60 秒稳定性检查通过`
- 测试：`Starting 22 tests on netdiskhub-t003(AVD) - 16` → `Finished 22 tests`；`connectedDebugAndroidTest exit code = 0`；校验脚本 `tests=22 failures=0 errors=0 skipped=0`
- Rust 单测同时保持全绿：`running 12 tests` → `test result: ok. 12 passed; 0 failed`
- APK artifact `app-debug-apk` 10981630 B，digest `sha256:1283934b3267933c2584a90100320c217adada78283fb6dc9deb1d83571cba83`；解压出的 `app-debug.apk` 30998435 B，`sha256 b8bb7c10e8400ac6ec2bf9822aa3ee2df39c465c4a7ffec7d8d16eb297a28e31`
- 测试报告 artifact `android-instrumented-test-reports` 119250 B，digest `sha256:b0bf5aff0b7ba80079e2ad9bc0781174dcb6c2a2c02b449d84f76bf9d90fa5ac`

#### 说明

- **API 37 模拟器不可用**：`system-images;android-37.0;google_apis;x86_64` 在无 GPU 的 runner 上，`surfaceflinger` 的 `RegionSamplingThread` 会走 gfxstream 的 GLDMA 读宿主 color buffer 路径并 `SIGABRT`（`Assertion failed: !rcEnc->featureInfo()->hasReadColorBufferDma`，栈在 `/vendor/lib64/hw/mapper.ranchu.so` 的 `GoldfishMapper::readFromHost`）。关闭 `-GLDMA,-GLDMA2` 无效。按 ADR-005 预先写好的回退方案把镜像退到 API 36；`compileSdk` / `targetSdk` 保持 37 未降级。**代价是 API 37 特有行为未被运行时覆盖**，已记入 T-003 的「尚未覆盖」。
- 全程未声称「本地已编译通过」：本机无 Gradle、`/opt/android-sdk` 的 aapt 是 x86_64 二进制在 aarch64 proot 里无法执行，所有构建与测试结论都来自 CI 日志和下载后的 artifact。
- 本轮其余既有验收未退化：`Build debug APK` / `Verify UniFFI Kotlin bindings` / `Verify APK native libraries`（严格 6 条清单 + 逐库 ELF/LOAD/RELRO 检查）/ `Verify APK zipalign 16 KB` 全部仍为 success。
- T-004（CRAP / 变异测试工具兼容性复核）与本批无关，状态仍为待启动。
### T-101 / T-102 统一 Provider 接口与两个 MockProvider（2026-11-28）

**结论：Rust 核心从「只有 UniFFI 探针」推进到可运行的统一 Provider 抽象，并有 MockAlpha / MockBeta 两个行为不同的实现跑通同一套契约测试。Kotlin 侧只接触通用类型（路径、条目、分页、配额、传输结果、统一错误），会话是不透明对象、不暴露任何 token。`cargo test --workspace --locked` 12 个测试全绿，CI 新增 Rust 测试步骤，Android 构建与双 ABI 检查未受影响。**

#### 新增

- `rust/core/src/model.rs`：`RemotePath`（规范化：折叠 `/`、拒绝 `.`/`..`/控制字符）、`RemoteFile`、`ListOptions`、`Page`、`Quota`、`TransferOpts`、`TransferReport`、`AuthInput`（Password / SmsCode / ScanCode 三态）、`ProviderInfo`
- `rust/core/src/error.rs`：`NetdiskError` 十类（AuthFailed / HumanVerificationRequired / RateLimited / Network / InvalidArgument / Unsupported / NotFound / AlreadyExists / InvalidSession / Internal），`Display` 为中文文案，不含任何网盘专有名
- `rust/core/src/provider.rs`：`ProviderBackend` trait（`info`/`connect`/`list`/`download`/`upload`/`remove`/`rename`/`mkdir`/`quota`）+ `SessionContext` + `ConformanceFixture` + `run_conformance()` 契约测试
- `rust/core/src/mock_common.rs`：两个 Mock 共用的内存虚拟文件系统（目录树、上传/下载/续传/重命名/删除/配额）
- `rust/core/src/mock_alpha.rs`：`MockAlpha`，三种认证全支持，默认页长 2，根目录 `documents/` `notes.txt` `photo.png` `readme.md`
- `rust/core/src/mock_beta.rs`：`MockBeta`，不支持扫码（返回 `Unsupported`），默认页长 3、`page_size > 100` 返回 `InvalidArgument`，根目录 `a.txt` `b.txt` `shared/`
- `rust/core/src/ffi.rs`：`NetdiskClient`（`#[derive(uniffi::Object)]`）+ `Session`（不透明）+ `providerIds()`；**不导出 trait**
- `app/src/main/kotlin/com/netdiskhub/app/ProviderProbe.kt`：Kotlin 侧对全部通用类型与方法的编译期引用

#### 修改

- `rust/core/src/lib.rs`：新增六个 `pub mod` 声明；**`netdiskhub_probe` 与 `probe_magic` 原样保留**
- `.github/workflows/build.yml`：新增 `Run Rust unit tests`（`cargo test --workspace --locked`）；`Verify UniFFI Kotlin bindings` 增加 7 个通用接口符号断言与「绑定内不得出现 token / cookie / bduss / stoken 字段」断言
- `.github/workflows/rust.yml`：新增 `Run Rust unit tests (host target)`
- `docs/TASKS.md`：索引表新增 T-101 / T-102 两行并标已完成；阶段 1 清单同步；新增两张任务卡（目标 / 交付内容 / 关键设计决定 / 验收 / 完成情况）

#### 说明

- 本轮**不涉及**任何真实网盘请求、登录、签名、设备指纹；全部数据虚构（`example.test` 域名、`1300000000x` 手机号）
- 未新增任何依赖：只用到已有的 `uniffi = "=0.32.2"`
- 契约测试并行执行时曾争用同名临时文件（`Os { code: 2, kind: NotFound }`），已改为按 Provider id 分文件
- **CI 实测**（`build` run [46129615494](https://github.com/lxyhyh/netdisk-hub/actions/runs/46129615494)，commit `e6cbbbb`）：`Run Rust unit tests` → `12 passed; 0 failed`；`Build debug APK` 成功；`Verify UniFFI Kotlin bindings` → 绑定 105856 B，7 个通用符号全命中、无凭据字段、无 `val message`；`Verify Kotlin bindings are compiled into the APK` → `OK: dex 含 com.netdiskhub.core 与 probeMagic`；APK 原生库 6 条严格清单通过（两 ABI 各 `libandroidx.graphics.path.so` / `libjnidispatch.so` / `libnetdiskhub_core.so`）；`zipalign` 16 KB `Verification successful`
- APK 产物核验：`app-debug.apk` 30965609 B，sha256 `dbeeaa46bf8858f899499b71a065acfdd9c73f03c7d88dfa5faa6f9a75359124`，两个 ABI 的 core 库各含 17 个 `uniffi_netdiskhub_core_*` 导出
- 失败修复记录：首跑 `:app:compileDebugKotlin` 报 `Conflicting declarations: val message: String`（`NetdiskError` 字段名与 `Throwable.message` 撞车），已把文本字段统一改名 `detail`，并在 CI 增加 `val message` 反查断言 + Kotlin 侧无 `else` 的穷尽 `when`
- `docs/API_FACTS.md`、`docs/PROVIDERS.md`、百度深度分析、`docs/RISKS.md` **按本轮约束未改动**
### T-006 zid 的 native 依赖与二次查询收口（2026-11-28）

**结论：百度「三条登录路径均不依赖闭源 native」的表述不准确，已全部改写。核心认证算法（RSA 密码加密、`sig` 签名、`di` 的 AES 加密）确实不依赖闭源 native、可静态复刻；但公共参数 `zid` 的真实值依赖 `libfire`（`sofire/jni/Asc.java:5-8` `System.loadLibrary("fire")` → `sofire/ac/F.java:248-284` 的 `re()` 直接转调 `Asc.ar`）与服务端下发数据。七条来源穷举后，纯 Java 可独立产出的只有 **62 位硬编码常量** 与 **空串**，没有第三种。`SapiDeviceInfo.java:242-249` 的二次查询（事件 id 120）只覆盖 `di` 的 `sf_zid`、不回写公共参数 map，且发生在 AES 加密之前；C 扫码 `cookie = null` 完全不触发 `DVIF`。A/B/C 档位未改动，T-005 未重跑，MVP 未锁定。**

#### 新增

- `docs/evidence/baidu-login-deep-dive.md` **§17 zid 的 native 依赖与二次查询闭环**（17.0–17.10：七条来源表 / `re()` 直连 native / SP 解密直证 / passport_core→sofire 因果链 / 四问回答 / 二次查询阶段表 / 五项判断 / A-B-C 参数差异 / 更正登记 / 一句话结论）
- `docs/evidence/login-feasibility.md` **§3.2.10 zid 的 native 依赖与二次查询闭环**（6 小节，作为百度分支当前有效入口）
- `docs/PROVIDERS.md` **§6.10 zid 的 native 依赖收口**（统一表述 / 七条来源表 / 因果链 / 对矩阵与 Go 判据的影响）
- `docs/RISKS.md` **R33**（公共参数 `zid` 依赖闭源 native，本项目只能取兜底值）
- `docs/TASKS.md` **「T-006 zid 的 native 依赖与二次查询收口（2026-11-28）」** 小节

#### 修改

- `docs/evidence/baidu-login-deep-dive.md` §1.2 一句话版、§12.2 第 2 行、§15.9 表首行：加上「核心认证算法不依赖 / 公共参数 `zid` 依赖」的区分
- `docs/evidence/login-feasibility.md` §3.2.7 第 3 层、§7 注意二：同上口径改写
- `docs/API_FACTS.md` 全局说明、百度第 9 项依据强度、汇总注：三处均补 `zid` 的 native 依赖与兜底值限制
- `docs/PROVIDERS.md` §3 百度行、§6.7 注意段：同上；§6.7 与 §6.8 标题下加「已被 §6.9/§6.10 取代」的审计标记（原文不删）
- `docs/RISKS.md` R29：补七条来源与 `re()` 直连 native 的证据；版本 v0.8 → v0.9
- `docs/TASKS.md` T-006「对后续决策的影响」第 ④ 条：改写不同质口径

#### 说明

- 本轮**只做静态读码复核**：不发请求、不登录、不抓包、不改生产代码、不改依赖、不移植任何闭源 so。
- **不改写** `docs/evidence/mvp-go-no-go.md` 的 T-005 历史 No-Go 结论；不锁定 MVP；不启动阶段 2。
- A/B/C 三档未改动：A 可独立实现（带条件性人机验证依赖）/ B 需攻关（等用户决定是否接受内嵌 H5）/ C 可独立实现（`hostDeviceId` 缺席待验证）。


### T-006 最终证据一致性校正（2026-11-28）

**结论：四处口径不自洽已全部闭环——`t_cuid`/`t_appname` 实际是 di 索引 38/39（旧文写反，已更正）；`cuid` 的派生字段 `i()` 确实进入最终登录请求；`sf_zid` 与公共参数 `zid` 的七分支与五种取值已穷举（十六进制兜底常量实为 **62 位**，旧文「56 位」错误）；百度验证码 WebView 与坚果云 R27 **判定口径已统一**（仅承载条件触发的人机挑战、回传只有 `ds`/`tk`），并首次查明 **A 账号密码路径同样存在 50052 人机验证分支**。三路径档位不变：A 可独立实现 / B 需攻关 / C 可独立实现（带动态前提）。T-005 历史 No-Go 未改写，MVP 未锁定，阶段 2 未启动。**

#### 新增

- `docs/evidence/baidu-login-deep-dive.md` **§16 T-006 最终一致性校正**（16.0–16.6，295 行）：16.1「当前有效结论总入口」10 行表、16.2 `t_cuid` 与 `i()`（三种输出表）、16.3 `sf_zid` 与 `zid`（七分支表 + 「环境/分支」输出表）、16.4 人脸 native 五问表、16.5 WebView 统一口径（规则表 / 八步回传链 / 回传边界 / A 路径 50052 / 与 R27 对照 / 网页登录兜底例外 / A-B-C 校正）、16.6 更正登记 10 行表
- `docs/evidence/login-feasibility.md` **§3.2.9 最终一致性校正**（当前有效入口，7 小节：`t_cuid`/`i()`/`sf_zid`/人脸 native/WebView 口径/A 路径 50052/与 §3.2.7、§3.2.8 差异表）
- `docs/PROVIDERS.md` **§6.9 最终一致性校正之后的准入变化**（8 行对照表 + 「与 R27 对齐的禁止形态口径表」 + B 档位是否上调待用户拍板）
- `docs/RISKS.md` **R32**（整页网页登录兜底分支，列出 A/B 两套错误码清单）
- `docs/TASKS.md` **「T-006 最终一致性校正（2026-11-28）」** 小节（任务性质 / 四项闭环结论表 / 另两项校正表 / 结论变化表 / 文档同步清单表 / 8 条未解决 / 边界）

#### 修改

| 文件 | 变化 |
|---|---|
| `docs/evidence/baidu-login-deep-dive.md` | 1257 → **1561 行**，116032 → **148940 B**；§15.4.4 索引 38/39 字段来源整段改写；§15.4.6 行③ `__` 由「恒 `"O"`」改「新建与读回均为 `"V"`」、行⑤补 `i()` 进请求、边界句改「取常量的是 `t_appname`」；§3.3 表行 34 与 §4.5「56 位」→「62 位」并补分支；§15.1.6 末行改「不影响认证与签名，但少发三个可选人脸参数」；§15.7.2 补降级理由校正块；§1.2 补再校正指引；全文日期统一为 2026-11-28（原 2026-11-29 零残留） |
| `docs/evidence/login-feasibility.md` | 888 → **940 行**，68057 → **74165 B**；§3.2.7 第 3 层删「触碰 AGENTS.md 第 9 条」改「静态不可复刻」；§2 总表百度行、§6 风险表新增「A 路径同样带条件性人机验证依赖」行、§7 注意二、§8 第 11/12 项改已关闭；头部状态 v1.1 → **v1.3** |
| `docs/API_FACTS.md` | 518 → **521 行**，42442 → **43753 B**；全局口径细化段、百度第 9 项分路径、第 12 项新增 `i()`/`t_cuid`/`zid` 三项待确认、待确认问题新增字段口径校正行、侦察进度表百度行 |
| `docs/PROVIDERS.md` | 327 → **351 行**，28680 → **31431 B**；§3 百度行两处、§6.7 口径段、§6.8 日期，新增 §6.9 |
| `docs/RISKS.md` | v0.7 → **v0.8**，67 → **68 行**，14084 → **16173 B**；R29 补 `i()` 已进请求与 `sf_zid` 五种取值和 62 位；**R30 整条重写**（与 R27 同口径 + A 路径也有该分支）；新增 R32 |
| `docs/TASKS.md` | 1304 → **1367 行**，74831 → **81645 B**；头部「最后更新」+ 本轮小节 |

#### 关键事实（全部带 `文件:行号`，详见 deep-dive §16）

- **`t_cuid` / `t_appname` 正确映射**：`SapiDeviceInfo.java:53`/`:54` 定义 `getCookiesKeyList()` 的索引 **38 = `t_cuid`、39 = `t_appname`**；`:171` 索引 38 取 `confignation.mTPLCuid`，`:181` 索引 39 取 `confignation.mTPLAppName`。业务侧唯一调用点 `classes15/sources/com/baidu/netdisk/application/C_.java:199` 传 `setPrivacyParamesConfig("wangpan_drive", _____(), false)`——第一个实参进 `mTPLAppName`，第二个进 `mTPLCuid`。
- **`i()` 必然进入最终请求**：`C_.java:143` `String cuid = ew._.j` → `:145` 空则 `CommonParam.getCUID(u)`（`CommonParam.java:10-11` 直接转调 `DeviceId.getCUID`）→ `DeviceId.java:98-100` = `b(context).v()` → `cesium/h.java:168-186` `v()` 在 `__ == "V"` 时拼上 `___ = i(f797_)`，得组合串 `"<cuid>|V<i(cuid)>"` → `ew._.j` 由 `startup/task/l.java:50` 赋值（优化路径 `:62-66` 从 SP 复用的也是同一个 `DeviceId.getCUID`）→ `di` 索引 38 → AES/CBC 加密 → 登录请求体。**不复刻 `i()` 必然字节级不一致。**
- **`cesium/h.java` 伴生字符实为 `"V"`**：`:398` 新建时 `aVar.__ = InterfaceC0042a.___`（`:53` 值为 `"V"`），`:214` JSON 读回默认值同样是 `InterfaceC0042a.___`；`InterfaceC0042a.__ = "O"`（`:52`）只在常量声明处出现、两条构造路径均未使用。旧文「恒 `"O"`」错误。
- **`sf_zid` / `zid` 同源**：`SapiAccountManager.java:300-301` → `SapiSafeFacade.java:25-27`（空则 `"NoZidYet"`）→ `SafeService.java:28-29`（`FH.gzfi` 空则 `"NoZidYet"`）→ `sofire/d/b.java:645-679` 七分支；`httpwrap/Utils.java:17` 公共参数 `zid` 与 `SapiDeviceInfo.java:161` 索引 34 **同一次调用** `isAccountManager.getCurrentZid(context)`，取值一致；`di` 侧仅在被 `diExceptIndex` 排除 34 时变空串。
- **`NoZidYet` 不是所有场景的实际发送值**：`sofire/d/b.java:408-441` `d()` 依次尝试 SP 缓存、文件解密值，全失败才用 `74FFB5E615AA72E0B057EE43E3D5A23A8BA34AAC1672FC9B56A7106C57BA03`（**62 个十六进制字符**，`len()` 实测）；`:443-466` `e()` 同构但不写静态缓存；纯 Java 可用时**根本不进 native 分支**，故不能因存在纯 Java 兜底就断言 `"NoZidYet"` 为实际值，也不能断言等价复刻。
- **人脸 native 只影响三个可选参数**：`SapiAccountManager.java:149` `Class.forName("com.baidu.pass.face.platform.FaceSDKManager")` 失败被 `:153` 的 catch 置 `sapiConfiguration2.supportFaceLogin = false`；该值在 `SapiAccountRepository.java:2885-2887`（`wapLogin`，A 与 B 共用）等五处控制 `liveAbility`/`scanface`/`supFaceLogin` 与 `support_photo` 是否出现。**核心认证（RSA 加密密码、`sig`、`di`、cookie）不依赖该 native**，扫码路径（`QrCodeService`）不引用 `supportFaceLogin`。
- **验证码 WebView 不碰凭据**：`ValidationActivity.java:321` 只 `loadUrl("https://wappass.baidu.com/static/activity/pass-machine.html" + 参数)`，参数只有 `ak`/`type`/`scene`/`tk`/`as`/`ds`；`:179` `evaluateJavascript("javascript:window.machine_sdk.show()")`；JS→原生走 **`onJsPrompt`**（`:28-55`）而非 `addJavascriptInterface`（`com/baidu/validation` 下 grep 0 命中）；回传 `ValidationResult` 字段仅 `errno`/`msg`/`data{ds,tk}`（`ValidationResult.java:4-21`）；`com/baidu/validation` 下 `grep -rn "CookieManager|setCookie|getCookie|bduss|BDUSS|stoken|ptoken"` **0 命中**。→ 与坚果云 R27 同口径，**不得仅因存在 WebView 判百度短信不可行**。
- **A 密码路径也有 50052 挑战分支**：`NewLoginUtil.java:2107-2145` 在 `resultCode == 50052` 时，`ValidationServiceUtil.isAvailable()` 为真则 `startValidation` 并把 `ds`/`tk` 写回参数、`validation_times++` 后 `onAgainRequestPwdLogin` 重试；为假则退化为整页网页登录。除 50052 外另有一批错误码（`400101`/`400023`/`400031`/`400408`/`400035`/`400041`/`500072`/`340002`/`500001`/`500002`/`500020`/`500021`/`400605`/`402008`/`402013`）走整页网页登录，**本项目必须判「不支持并明确失败」**（R32）。
- **方法名不可混用**：`DeviceId.getCUID` = 组合串（含 `i()`）；`DeviceId.getDeviceID` = 纯 `cuid`（`DeviceId.java:102-104` = `.c()`）；`SapiUtils.getClientId` = 带缓存与两道闸门的纯 `cuid`（`SapiUtils.java:268-282`，闸门不过返回 `null`）。三者不同，不得写成同一方法。

#### 未解决（保持开放）

1. 服务端是否接受本项目构造的 `sig` / `di`。
2. `diExceptIndex` 线上实际下发值。
3. `BAIDUID` 是否必须非空。
4. 服务端是否校验 `cuid` 派生字段 `i()`。
5. 服务端是否接受 `zid` 兜底值（62 位常量 / 空串 / `"NoZidYet"`）。
6. 人机验证（A 的 50052、B 的发码与提交）是否在新设备上必然触发——属动态问题，本轮不猜。
7. 服务端是否接受扫码 `hostDeviceId` 缺席。
8. 百度 B 短信档位是否因口径统一由「需攻关」上调——**需用户拍板**，本报告不自行上调。

---

### T-006 补充收口：百度登录剩余静态证据闭环（2026-11-28）
**结论：`libbaiduprotect_sec.so` 已闭环为「仅服务人脸 WBAES、不阻断三条路径」；短信发码链路已取证到接口级但**完整短信登录降级为「需攻关」**；扫码 `hostDeviceId` 结论反转（官方客户端从不赋值、恒 `null`）；`cuid` 官方算法已定位但派生字段 `i()` 当前无法精确复刻。百度整体仍判「原生登录可行」，**成立路径收窄为 A 账号密码 / C 扫码两条**。T-005 历史 No-Go 未改写，MVP 未锁定，阶段 2 未启动。**

#### 新增

- `docs/evidence/baidu-login-deep-dive.md` **§15 T-006 补充收口**（15.0–15.9）：不删除 T-006 原文，新增 11 行 `libbaiduprotect_sec` 结论表、6 列短信发码步骤表、`hostDeviceId` 9 行表、`cuid` 13 跳逐跳表、Rust 复刻五类划分、`di` 表述校正四条、三路径修正后结论、整体四档结论、以及对 §1–§13 的更正登记表

#### 修改

| 文件 | 变化 |
|---|---|
| `docs/evidence/baidu-login-deep-dive.md` | 857 → **1258 行**，74746 → **116032 B**；§1.2 加修正指引、§1.3 加行级修正标注、§5 `libbaiduprotect_sec.so` 行改「已闭环」、§13 第 5/7/8 行标记关闭、§13.1 补发码结论、附录 B 推测条数 2 → 1 |
| `docs/evidence/login-feasibility.md` | 825 → **890 行**，60613 → **68058 B**；§2 总表百度行改「A/C 成立、B 需攻关」、§3.2.3 C 表与「不加 sig」结论纠正、§3.2.3 B 段加旧链纠偏、§3.2.6 复核表新增第 6/7/8 行、§3.2.7 三路径结论改写、**新增 §3.2.8 补充收口摘要**、附录 A 增第 13 项修正与第 15–19 项命令、附录 B 增边界声明 |
| `docs/API_FACTS.md` | 511 → **519 行**，39755 → **42442 B**；全局状态加百度口径细化、百度第 3 项（短信发码/提交端点）、第 9 项（分路径结论）、第 12 项（发码已取证 + 新增扫码动态前提）、待确认问题关闭两项新增两项、T-006 增补②更正为「扫码加 sig」、汇总表百度行 |
| `docs/PROVIDERS.md` | 300 → **328 行**，26378 → **28680 B**；§3 百度行细分路径并写明 B 的阻断点，**新增 §6.8 补充收口后的准入变化**（含与坚果云的口径对比表、是否按「网盘」或「路径」计的说明） |
| `docs/RISKS.md` | v0.6 → **v0.7**，65 → **68 行**；R29 扩充（扫码 `hostDeviceId` 动态前提 + `cuid` 派生字段风险）、**新增 R30**（短信 WebView 人机验证）、**新增 R31**（扫码 `hostDeviceId` 服务端接受度）；服务端风控类风险一律保持未关闭 |
| `docs/TASKS.md` | 1231 → **1305 行**，67423 → **74831 B**；新增「T-006 补充收口（2026-11-28）」小节（四项补充结论 / 结论校正表 / 原 T-006 验收项复核 / 文档同步清单 / 未解决清单 / 边界），头部「最后更新」同步 |

#### 关键事实（全部带 `文件:行号`，详见 deep-dive §15）

- **`libbaiduprotect_sec.so` 仅服务人脸 WBAES**：APK 内只有 `libbaiduprotect_sec.so`（133168 B，sha256 `2e2f74f8…ec68`）与 `libbaiduprotect_sec_jni_facect.so`（137264 B，sha256 `b4ba82eb…3e5b`）；**APK 内不存在任何 `libbaidusec*` 文件**（T-006 所指即这两库）。65 个 `.so` 全表 `readelf -d` 扫描：唯一 `NEEDED` 指向 `jni_facect` 的是 `libbd_pass_face_sdk.so`，**没有任何库 `NEEDED` sec.so**；全库 `strings` 无 `libbaiduprotect_sec.so` 字面量 → 无 dlopen 依赖。`sec.so` 导出 91 个 `_0x` 混淆符号、**0 个 `Java_`、无 `JNI_OnLoad`、无 `RegisterNatives`**（WBAES 128 白盒实现）；`jni_facect.so` 恰 7 个 `Java_com_baidu_protect_crypto_facect_WBAESCipherImplement_*`。唯一 Java 消费方 `WbEncryptUtil.java:53` 的 `Cipher.getInstance("WBAES", null)`，调用方只有 `com/baidu/sofire/face/*`（9 处）。另有 T-006 遗漏的第二条加载入口：`kh0/____.java:21` 常量 `libbaiduprotect_sec.so` → `face/landmark/SDK.java:163-173` `System.load`，但该插件链路在本 APK 内缺 4/5 个依赖 so，走不通。→ 定级「已排除对 A/B/C 的阻断，保留静态未知（无运行动态验证）」，依据是**类引用闭包 + `NEEDED` 依赖图 + 无 dlopen 字面量**三重证据，不是「搜不到调用点」。
- **短信发码链路已到接口级**：`NewLoginSmsLayout.java:158-169` → `LoginSendSmsHelper.java:161-169` → `SapiAccountService.doCapInitAndGetLoginSms:173-193`（`ds`/`tk` 都空时先 `ValidationUtil.capInit`，**失败也继续**）→ `POST {wap}/wp/api/login/sms`（`SapiAccountRepository.java:1632-1634`），参数 20 项已逐条落行号，走 `HttpHashMapWrap`（带 `sig`）与 `ParamsUtil.buildNaCookie`（带 `cuid` 与 `DVIF`）。错误码 `50020`/`50021`/`500002`/`50052` 拉起人机验证、`50092` 频控。
- **短信提交端点修正**：`NewLoginSmsLayout.java:178-207` → `LoginSmsWapLoginHelper.java:97-103` → `smsWapLogin`（`SapiAccountRepository.java:2710-2723`）→ `wapLogin`（`:2873-2901`）→ **`POST {wap}/wp/api/login`**，带 `sms=1` + `smsvc=<验证码>`。T-006 记的 `/v2/sapi/login` 属旧 `dynamicPwdLogin` 链，网盘现用 UI 不走它。
- **完整短信登录仍不成立**：真正的人机墙是 `https://wappass.baidu.com/static/activity/pass-machine.html` 的 WebView（`ValidationActivity.java:319-321` `loadUrl`、`:179` `evaluateJavascript("javascript:window.machine_sdk.show()")`），通过条件由服务端下发 + 页面 JS 风控决定，静态不可复刻；且 AGENTS.md 第 9 条禁止用 WebView 完成登录 → **B 降级为「需攻关」**，与坚果云 R27 同类。
- **`hostDeviceId` 结论反转**：`GetQrCodeImageDTO.java:9` / `QrLoginStstusCheckDTO.java:6` 都只声明字段、无初值，**全仓 `.hostDeviceId =` 赋值 0 命中** → 恒 `null`；`com/baidu/pass/http/a.java:333-353` 只拼 `!isEmpty(key) && !isEmpty(value)` 的项 → **参数根本不出现**；`GetQrCodeImageResult` 也不含该字段。→ 本项目按官方缺省不传即可，原「推测任意稳定随机串可用」作废。
- **扫码其实加 `sig`（更正 T-006）**：三个扫码请求都经 `HttpClientWrap.buildParamDTO` → `doSign`（`HttpClientWrap.java:86-88` 是全仓唯一调用点）；但三处 `get(...)` 的 cookie 参数都传 `null` → **加 sig、不发 `di`、不带 cookie**。
- **`cuid` 官方算法**：`SapiUtils.getClientId:268-282` 两道闸门 → `DeviceId.getDeviceID:102-104` → `DeviceId.c():37-66`（FileLock + `files/libcuid.so` 解密）→ 新建走 `cesium/h.java:377-400`：`Settings.Secure.ANDROID_ID` → 黑名单 `0000000000000000` 时改 `UUID.randomUUID()` → `MD5("com.baidu" + id)` **大写十六进制** → 命中黑名单分支时 `"FUUID" + str.substring(5)`。机型指纹 `f()` = `MD5(Build.MODEL)[3..15]`（12 字符）。持久化在 `dataDir/.cesium/libbh.so`（**数据文件，不是 so**，APK 内无该 so）。`com/baidu/cesium` 全目录 54 个 java，`loadLibrary`/`System.load`/`" native "` **0 命中** → 纯 Java。派生字段 `i()` = `cesium.a.C_` 四算子（含 xxHash32 与反射 PRNG）+ 自定义 Base32（`ABCDEFGHIJKLMNOPQRSTUVWXYZ234567=`），**当前无法精确复刻**（需移植 `cesium.c.a.*` 且本机无 Java 运行时可产测试向量）。
- **`di` 表述校正**：`SapiDeviceInfo.java:67-187` 共 **80 处 `add(`**，其中显式 `add("")` 12 处、其余 68 处为 `(diExceptIndex.contains(N) || !checkDiUpload(...)) ? "" : <值>` → **40 个位置始终构造，被排除时填空字符串而非删除字段**；「16 个恒空位」只表示官方客户端发空值，**不表示服务端允许删除**；服务端对 40 项的校验强度**全部待动态验证**。
- **Cookie 三类必须分开**：`cuid` / `DVIF` 是本项目按官方算法**自行构造的设备信息 Cookie**（`ParamsUtil.java:74`、`:79`）；`BAIDUID` 由服务端 `Set-Cookie` 下发、本项目只读（读不到发空串，`SapiUtils.java:284-300`）；`BDUSS`/`STOKEN`/`PTOKEN` 是登录要换的认证凭据。**本项目不复用浏览器或官方 App 的私有认证 Cookie。**

#### 安全与边界

- 未登录任何真实账号、未发送任何真实登录或短信请求、未抓包；未把 APK 硬编码密钥（`appSignKey` / `di` 的 AES key / 人脸 `pass-key`）的实际值写入文档或日志；未复制或集成任何官方闭源 so（只做 `readelf`/`nm`/`strings` 静态观察）；未新增 Gradle / Cargo 依赖；未改 Android / Kotlin / Rust / UniFFI 架构；`reverse/` 及其产物未进 Git。
- **未重跑 T-005、未锁定 MVP、未启动阶段 2**；`docs/evidence/mvp-go-no-go.md` 的历史记录未改写。

### T-006 百度网盘原生登录攻关证据与准入复核（2026-11-28）

**结论：百度由「需攻关」改判「原生登录可行（静态可行，动态未验证）」；账号密码 / 短信验证码 / 扫码三条路径分别判为「可独立实现」。硬准入数量 1 → 2，但 T-005 的历史 No-Go 结论不改写、MVP 不锁定、阶段 2 不启动。**

#### 新增

- `docs/evidence/baidu-login-deep-dive.md`（**857 行 / 74746 B**，14 节 + 附录 A/B）：T-006 深度取证报告
  - 1 任务边界与结论摘要　2 `tpl`/`appSignKey` 来源　3 `di` 40 字段逐项分类
  - 4 `passport_core` 六 native　5 其他 native 安全组件　6 账号密码路径　7 短信路径　8 扫码路径
  - 9 Rust 可复刻清单　10 native 移植必要性　11 三路径结论　12 百度整体结论
  - 13 未解决问题　14 检索命令与复现方式　附录 A 勘误登记　附录 B 可信度分布

#### 修改

- `docs/evidence/login-feasibility.md` v1.0 → **v1.1**（728 → **825 行**，50552 → 60613 B）：§3.2 百度整节改写（新增 3.2.3 签名机制、3.2.6 原 5 项攻关点复核表、17 跳链尾），§2 总表、§4、§5、§6、§7、§8、附录 A/B 全部同步；**其余八家一字未改**
- `docs/API_FACTS.md` v0.5 → **v0.6**（492 → **511 行**，35759 → 39755 B）：百度节第 3/9/10/12 项重写（含原 4 项攻关点的复核表），总表与全局状态更新；**其他八家未改**
- `docs/PROVIDERS.md` v0.6 → **v0.7**（267 → **300 行**，21008 → 26378 B）：能力矩阵与登录矩阵百度行同步，§4 后果段更新，新增 **§6.7 T-006 之后的准入变化**
- `docs/TASKS.md`（1152 → **1231 行**，59797 → 67423 B）：索引表 T-006 → **已完成**，状态行、卡末新增「完成情况（2026-11-28）」含产物表 / 八项工作结果 / 三处修正 + 一处勘误 / 15 项验收核对 / 遗留问题 / 对后续决策的影响，阶段 0 列表更新
- `docs/RISKS.md` v0.5 → **v0.6**：**R28 拆分**（三家 → 两家，百度移出）；**R5 更新**（补 T-006 的 `di` 定性结论，状态仍「待动态验证」，未关闭）；新增 **R29**（服务端是否接受构造的 `sig`/`di`，静态不可证明）

#### 关键事实（本任务核查所得，全部带 `文件:行号`，详见 deep-dive）

- **`tpl` / `appId` / `appSignKey` 是 APK 硬编码明文常量**，不是运行期注入、不是远程下发：`reverse/baidu/sources/classes15/sources/kd/______.java:11`（appId）/ `:14`（国内 appSignKey）/ `:15`（tpl）/ `:17`（国际 appSignKey），经 `kd/______.java:33-37` → `AccountUtils.E()/K()`（`AccountUtils.java:153-164`）→ `application/___.java:11-19` → `C_.java:196-197` `setProductLineInfo(...)` → `SapiConfiguration.java:854-858`。`DebugSetKey` 覆盖（`kernel/debug/C_.java:82-88`）在 `!NetDiskLog.isDebug()` 时恒返回 null → **release 包无运行期覆盖来源**。**文档不记录常量取值。**
- **签名真正在子类**：基类 `com/baidu/pass/http/HttpHashMap.java:7-8` 的 `doSign(String)` **是空方法**（baksmali 反汇编确认方法体仅 `return-void`）；实现是 `classes4/.../httpwrap/HttpHashMapWrap.java:9-15`，**全仓唯一调用点** `HttpClientWrap.java:86-88`；算法为 `SapiUtils.java:135-160` 的「排序 + `key=URLEncoder.encode(v)&` 拼接 + `sign_key=` + MD5 hex」，**纯 Java**。
- **`di` 40 字段全部定性**：必需 22 / 条件 2 / 可选 16（合计 40，与 `SapiDeviceInfo.java:13-56` 的 `getCookiesKeyList()` 数量一致）。16 个「可选」位全部是官方自己也填空串的占位（`getWifiInfo`/`getIMEI`/`getIccid`/`getLocalIpAddress` 方法体就是 `return ""`）。`mPrivacyParamesRegulation=false`（`C_.java:199` 实参）使 `getGrayControlParams()` 在第二道闸门即返回空数组（`ParamsUtil.java:114-159`）→ **`dt_params` 灰度裁剪实际不生效**；唯一仍动态的是服务端下发的 `diExceptIndex`（`SapiOptions.java:62` 默认空）。加密为 `AES/CBC/NoPadding` + 16 字符硬编码 key + MD5 校验尾（`SapiDeviceInfo.java:189-203`），**全在 Java 侧**。
- **`passport_core` 不构成阻断**：`PassCoreVHelper.java:5-7` 加载，`:9-19` 六个无参 native；全 dex **仅 7 处调用（5 文件）**，**三条主链 0 处**；`nm -D libpassport_core.so` 恰 6 个 `Java_` 导出、**无 `JNI_OnLoad`**、`RegisterNatives` 0 命中 → 静态注册、无隐藏方法；缺失时 `SapiConfiguration.java:553-575` 有 `catch (Throwable)` 兜底，`build()` 仍成功。`getAesKey` 反汇编显示密钥是 `.rodata` 硬编码常量经库内解密，**不是服务端下发**。
- **其他 6 个安全 native 库均不经过登录路径**：`libnetdisk-security.so`（业务 API URL 加签，唯一调用 `ex/n3.java:49`，上游是 okhttp 拦截器 `ex/m1.java:294`）、`libnetdisk-signature-check.so`（APK 签名校验，`CertVerifier.java:38`）、`libnetdisk-security-rand.so`（业务 API `rand`，`ServerApiKt.java:23` 注册的拦截器）、`libsofiresec.so`（运行时动态下载，只服务 `di` 索引 34，有纯 Java 兜底）、`libmsaoaidsec.so`（MSA OAID）、`libjni-kernel/kservice.so`（P2P / 下载加速）。
- **扫码路径是三条件里依赖最少的**：`QrCodeService.java` 全文 `HttpHashMapWrap` 0 命中（**不加 `sig`**）、`getDeviceInfo` 0 命中（**不发 `di`**）、三个请求 cookie 传 null，且 `getQrLoginResult`（`:354-364`）的 `bduss` **允许为空** → **不依赖任何既有登录态**。
- **账号密码路径的 `di` 不在 body**，只经 `ParamsUtil.buildNaCookie` 的 `DVIF` cookie 传递（`ParamsUtil.java:75-79`）；短信路径的 `di` 才在 body（`SapiAccountRepository.java:267-270`）。
- **账号密码响应是纯 XML 解析**（`SapiCoreUtil.java:68-77` 正则取 `<client>…</client>` + `XmlPullParser`），**不是 WebView**；落库是本地 AES 加密 JSON + CookieManager 写 `BDUSS`/`PTOKEN`（`SapiContext.java:978-1016`）。

#### 与 T-005 结论的关系（只陈述，不改写）

- T-005 判 No-Go 的直接依据是「硬准入数量 1 < 门槛 2」。本任务后数量为 **2**，**形式上满足判据**。
- **但**：①T-005 的历史 No-Go 结论不改写；②是否重跑 Go/No-Go 由用户决定；③即使转 Go 也不等于用户已选定 MVP 组合；④两个「可行」不同质——坚果云的人机验证依赖腾讯闭源 Web 服务（R27），百度不依赖任何闭源 native，重跑前应先统一「原生登录可行」的判定口径。**（历史记录，原文保留：该条中「百度不依赖任何闭源 native」的表述已被本文件顶部「T-006 zid 的 native 依赖与二次查询收口」条目更正——百度核心认证算法不依赖 native，但公共参数 `zid` 的真实值依赖 `libfire`。）**
- `docs/evidence/mvp-go-no-go.md:239` 原写「`tpl`/`appSignKey` 由运行时 `setProductLineInfo` 注入…静态不可得」，**已被本任务推翻**；该文件属 T-005 历史产物，**本次不改写**，只在 deep-dive 附录 A 登记勘误。

#### 本次未做的事（边界）

- 未登录任何真实百度账号，未发送任何真实请求，未抓包。
- 未移植、复制或集成任何官方闭源 so；未新增 Gradle / Cargo 依赖；未改 Android / Kotlin / Rust / UniFFI 架构；**未产生 ADR**（不需要）。
- **未取证「获取短信验证码」的接口**（T-006 范围只到「已拿到验证码之后」的登录步骤）。
- 未逆向 `libfire.so` / `libsofiresec.so` 的内部算法（只判关联）。

### T-005 Go/No-Go 决策与后续网盘攻关计划（2026-11-28）

**结论：No-Go。当前不锁定两个 MVP 网盘，不启动阶段 2 单网盘 Provider 实现。**

#### 决策依据

- 硬准入 = 「原生登录可行」。T-002c 判定结果：可行 **1**（坚果云）/ 需攻关 3（百度、夸克、阿里云盘）/ 未知 2（天翼、123 云盘）/ 不可行（资料缺失）3（蓝奏、UC、迅雷）。
- Go 门槛 = 可行数量 ≥ 2。当前 1 < 2 → **No-Go**。
- 「需攻关」在攻关完成并达到「原生登录可行」后才可计入 Go 分子；「未知」不得进入阶段 2；「不可行（资料缺失）」直接从 MVP 移除；不使用 OAuth / WebView / cookie / 手动 token 作为替代。

#### 新增

- `docs/evidence/mvp-go-no-go.md`（340 行 / 21703 B，12 个二级节）：T-005 决策记录
  - 0 用途与读法　1 判定规则（照抄任务卡，不因结果调整）　2 九家准入表
  - 3 可行数量与 Go 门槛　4 No-Go 决策（含不降低门槛四条）
  - 5 坚果云特殊核对（人机验证的四个问题与动态验证边界）
  - 6 三个「需攻关」候选的 8 维比较　7 补救路径 T-006　8 动态验证未完成的边界
  - 9 与阶段 1 的关系（不得提前启动）　10 关联文件与变更记录　附录 A
- `docs/TASKS.md` 新增 **T-006 百度网盘原生登录攻关与第二家准入验证**（状态：待启动，依赖 T-005，本次只建卡不执行）
- `docs/RISKS.md` 新增 **R27**（坚果云人机验证依赖第三方闭源 Web 服务，含降级触发条件）、**R28**（三家需攻关网盘的阻断点集中在闭源 native 安全组件），新建「登录与风控风险」分节

#### 修改

- `docs/TASKS.md`（1018 → 1152 行 / 51294 → 59797 B）：
  - 索引表 T-005 → **已完成（No-Go）**，新增 T-006 行
  - T-005 卡末新增「完成情况（2026-11-28）」：产物表 / 九家准入表 / 不能凑两个的三条 / 坚果云验证码处置 / 攻关优先级表 / 11 项验收核对
  - 底部阶段 0 汇总更新为 T-002a/b/c/d 已完成 + T-005 已完成 No-Go + T-006 待启动，删除仍把 T-002c 标待启动的过期状态
- `docs/PROVIDERS.md` v0.5 → **v0.6**（233 → 267 行）：新增 §6.6「T-005 决策收口（当前有效结论）」，§6.1 标注为历史建议已被实测取代，§3 矩阵注明 No-Go，明确只有坚果云达硬准入、三个需攻关候选不进入 Go 分子、当前无合格双网盘组合，R22 收口
- `docs/RISKS.md` v0.4 → **v0.5**（59 → 64 行）：**R22 关闭**（历史矛盾收口，保留审计记录）；R5 按 T-002c 实测更新并转「待动态验证」；R10 **关闭**（9 家判定完毕，无一家被判「只能 OAuth/WebView/cookie」）；R11 转「部分缓解」（登录层已绕开，文件层仍待动态分析）

#### 关键事实补充（本任务核查所得）

- 坚果云人机验证：`TencentCaptchaView.java:29/:73` 内嵌 WebView 加载 APK 内 `assets/TencentCaptchaH5.html`（1522 B），该页从 `turing.captcha.qcloud.com` 拉验证脚本生成 `ticket`/`randstr`；触发开关是服务端 `isNeedRealCaptcha()`（`v2/ui/login/f.java:29-35`），**属条件触发分支，不是每次登录必经**；凭证仍由本项目原生 `/mcmd/loginV2` 直接交换，不经 WebView 提取 cookie/token → **维持「原生登录可行」**，但 UA 校验、触发阈值、`tfPasscode`、token 有效期**全部未验证**。
- 三个需攻关候选的攻关顺序：**1 百度 → 2 夸克 → 3 阿里云盘**。百度优先级最高是因为账号密码/短信/扫码三条登录链已全部静态定位、RSA 与参数构造在 Java 层，剩余障碍集中在运行时注入的 `tpl`/`appSignKey` 与设备指纹；夸克、阿里的主要阻断是阿里聚安全 native（M9 请求体加密 / `security_sign` / MTOP 签名 / `riskControlInfo`）。**「百度优先」不等于「百度已可行」。**

#### 未做（明确保留）

- 未修改 `docs/API_FACTS.md`：T-005 没有产生新的接口事实。
- 未把 build CI 全绿写成 T-002e 完成；test workflow 与 quality-gate workflow 仍未建立；T-003、T-004 仍未完成。
- 未启动 T-006 的任何攻关工作，未锁定 MVP 组合，未启动阶段 1 Provider 业务开发。

### T-002c 九个网盘原生登录可行性判定（2026-11-28）

#### 新增

- `docs/evidence/login-feasibility.md`（728 行 / 50552 B，11 个二级节）：T-002c 的汇总证据文件
  - 0 边界与读法（静态发现 vs 运行时验证的区分）
  - 1 判定标准（原生登录可行 / 需攻关 / 不可行 / 未知 四类 + 界面存在→协议存在→独立实现可行 三层）
  - 2 总表（9 网盘 × 登录类型 / 可行性 / 主要证据 / 攻关点 / 是否进 MVP 候选）
  - 3 逐网盘（每个含 资料来源 / 调用链 / 认证请求及字段 / token 换取与存储 / 禁止项排除 / 结论 / 未解决问题）
  - 4 与 T-002d 结论的差异说明　5 禁止路径排除记录　6 可信度与剩余风险　7 对 T-005 的输入　8 未解决问题　附录 A 检索命令 / 附录 B 边界声明
- `reverse/t002c/`（不进 Git）：夸克 classes7/classes10、阿里 classes9/classes11 的定向反编译产物（14555 个 .java）
- `reverse/` 下 T-002c 用到的扫描脚本：`login-clues.py`、`login-clues2.py`、`login-strings.py`、`login-pkgs.py`、`locate-login-dex.py`、`list-login-classes.py`、`bridge-scan.py`

#### 修改

- `docs/API_FACTS.md` v0.4 → **v0.5**：九家「登录流程」全部改写为 12 项编号字段
  - 顶部全局状态换成 T-002c 后的四类分布（可行 1 / 需攻关 3 / 未知 2 / 不可行 3）
  - 「登录流程字段」说明升级为 12 项定义表；各网盘条目填满 12 项
  - 百度两处 T-002d 结论作废（扫码接口已定位、换取路径已定位）；「扫码登录是否存在」待确认项关闭
  - 汇总表新增「登录可行性（T-002c）」列，夸克/阿里两行的主体技术栈改「登录在 Java 层」
- `docs/PROVIDERS.md` v0.4 → **v0.5**：登录能力矩阵扩为 4 列（可行性 / 登录类型 / 登录资料状态 / MVP 准入）；
  列定义改为 T-002c 的四档；§4 准入规则补「需攻关未完成前不计入 Go 分子」；
  §5「有静态反编译价值的网盘」补「按协议分层」表（文件协议 vs 登录协议分别在哪个层）；新增 §6.5（T-002c 对切片建议的影响 + 组合 D）
- `docs/TASKS.md`：T-002c 状态改**已完成**，索引表同步，头部最后更新时间更新；
  新增「完成情况（2026-11-28）」小节（产物 / 九网盘结论 / 两条修正 / T-005 输入 / 11 项验收核对 / 未完成动态分析）；
  原文「但需要用户先明确一件事」改为「执行后的实际情形」记录
- `CHANGELOG.md` 本条

#### 说明

- **九家结论**：坚果云 = 原生登录可行（静态可行，动态未验证）；百度、夸克、阿里 = 需攻关；天翼、123 = 未知（需动态分析）；蓝奏、UC、迅雷 = 不可行（资料缺失）
- **两条必须留档的修正**：
  1. 夸克/阿里的**登录协议在 dex 的 Java 层，不在 Dart 侧**。T-002d 把四家统一记为「协议需动态分析」，对文件业务协议成立，对登录协议不成立。两家登录链路都可静态读出，因此判「需攻关」而非「未知」
  2. 天翼/123 仍是「未知」且**不是遗漏**：dex 侧确实 0 条登录线索（3/4 个壳桩类），是技术栈决定的上限
- **对 T-005 的影响**：硬准入「可行」集合当前**只有坚果云 1 个**，Go 判据「可行集合 ≥ 2」**当前不成立**，需先完成至少一个网盘的攻关。T-002c 不选 MVP
- **百度 OAuth 常量定性**：`https://openapi.baidu.com/oauth/2.0/token` 只用于 `openConnection()` 取 `getDate()/1000` 当时间戳（`SapiAccountRepository.java:1111-1121`、`:1102`），**不参与鉴权**，不能据此判百度只能 OAuth
- **百度 Sdata 定性**：只在非 https 的自研网络栈加（3 处），sapi2 登录链路 0 命中；其实现仍由运行期注入（`.n0(Function2` 静态调用方 0 命中），**未还原、但也不属于登录链路**
- **未做**：未登录真实账号、未发任何真实请求、未抓流量、未做 Dart AOT 逆向、未破加固壳、未执行 T-005
- 对齐 `index-template.md` v2.1 的硬规矩：每条线索带 `文件:行号`，可信度只用三档，「未发现」一律写明搜索方式
### T-002d 百度完整反编译 + 四网盘壳确认（2026-11-27）

#### 新增

- `docs/evidence/index-百度.md`（43508 B / 590 行）：百度网盘完整静态索引，按 `index-template.md` v2.1 的 11 节 + 附录 A/B/C
  - §1 APK 元数据 + 主体技术栈判定（**Java/Kotlin 主体 + Flutter 模块共存**）
  - §2 反编译工具与「单次全量失败」证据；§2.1 覆盖率 **100.0000%**（63259/63259，missing 0）
  - §3 双 HTTP 链路（自研 HttpURLConnection + OkHttp3/Retrofit2）、§3.2 域名常量表
  - §4 认证（sapi2 SDK、5 个原生登录 Activity、`sapi_system` 持久化，**不判定可行性**）
  - §5 文件列表（`/api/list`，分页 = **offset**）、§6 上传（`precreate` → `superfile2` 分片 4 MiB 起 → `create?a=commit`，硬限 4 GiB）
  - §7 下载（`locatedownload`，客户端已实现 Range）、§8.2 **接口清单统一表**（五组 40+ 行，全带调用点行号）
  - §9 加固核查（未加壳、**证书绑定未发现**、`network_security_config` 信任用户 CA、303 处 native）+ §9.1 风控 SDK 6 类
- `docs/evidence/index-天翼.md`（10940 B / 205 行）：壳确认模式，爱加密载荷 + 3 个壳桩类，协议覆盖 **0**
- `docs/evidence/index-123云盘.md`（8069 B / 182 行）：壳确认模式，4 个壳桩类，协议覆盖 **0**
- `docs/evidence/index-夸克.md`（11176 B / 193 行）：壳确认模式，**7z 容器 + 1 字节占位 so + 假 dex APK**，协议覆盖 **0**
- `docs/evidence/index-阿里云盘.md`（10304 B / 187 行）：壳确认模式，混合架构 + 阿里聚安全 8 文件，协议覆盖 **0**

#### 修改

- `docs/API_FACTS.md` v0.3 → **v0.4**：重写百度条目（登录流程 11 字段 + 待确认 + 已知线索 + 证据路径）；
  天翼/夸克/123/阿里四条改为壳确认结论（协议字段一律「未知」并说明原因）；汇总表新增「覆盖率」列，
  并把 Flutter 四行的「登录流程已填/文件接口已填」改为「未知（无静态证据）」
- `docs/PROVIDERS.md` v0.3 → **v0.4**：能力矩阵百度行填满静态线索、四个 Flutter 网盘行改「壳确认完成（协议未知）」；
  登录能力矩阵四行改「未知（待 T-002c）」并加注壳确认状态；§5 资料覆盖说明实测结论；新增 §6.4（T-002d 对切片建议的影响）
- `docs/TASKS.md`：T-002d 状态改**已完成**，索引表同步；新增「完成情况（2026-11-27）」小节（产物表 / 反编译过程 /
  四网盘壳确认对比 / 关键结论 / 17 项验收核对 / T-002c 启动条件核对）；T-002c 状态补「启动条件已满足，等待用户确认」
- `docs/evidence/apk-inventory.md`：补「T-002d 实测修正」表——百度改「Java/Kotlin 主体 + Flutter 模块共存」、
  天翼 versionCode 1112 → **638**、minSdk 21 → **24**；§6 反编译状态改为「部分完成」并列出 2 个完整 + 4 个壳确认 + 3 个不反编译
- `CHANGELOG.md` 本条

#### 说明

- 单次全量 jadx 反编译 182 MB dex **在本机失败**（-Xmx5g，进度 46% 时被系统内存压力终止）；
  改为按 dex 分批（`-Xmx3g -Xss2m`）后才完成。失败日志保留在 `reverse/baidu/jadx-full.log`
- 覆盖率口径新增两条要求（已写入 index-百度 §2.1，并建议回填模板）：识别 jadx 改名注释
  `/* JADX INFO: renamed from: */` 与 `p000` 非法包名前缀；不识别会得出 941 个假缺失
- 中途 25 个类报 `DONT_GENERATE`，需加 `--no-inline-anonymous --no-inline-kotlin-lambda` 才能 `--single-class` 补出
- **未判定任何网盘的登录可行性**（属 T-002c）；未对 Flutter 网盘深挖 `libapp.so`；未做动态分析；
  未新增依赖、未改架构/Gradle/Rust/CI；`reverse/` 未进 Git

---


### T-001 建立项目控制面（2026-11-26）

#### 新增

- `docs/PROJECT_CHARTER.md` 项目章程，含登录方式硬目标与判定表
- `docs/SCOPE.md` 范围冻结、登录非目标、兜底策略、分阶段质量门禁表
- `docs/ARCHITECTURE.md` Android 分层、UniFFI 深接口草图、登录模块归属、工程基线核查
- `docs/PROVIDERS.md` 9 网盘能力矩阵、登录能力矩阵、准入规则、纵向切片建议
- `docs/API_FACTS.md` 接口事实库骨架，每网盘含登录流程字段与待确认问题
- `docs/SECURITY.md` Keystore token 存储、日志脱敏规则、凭据纪律
- `docs/TASKS.md` 阶段 0–5 任务拆分，T-001 任务卡
- `docs/RISKS.md` 风险登记 R1–R13
- `docs/design/UI_DIRECTION.md` UI 方向（Compose + Material 3，P1–P5 页面）
- `docs/evidence/apk-inventory.md` APK 清单与结构特征
- `CHANGELOG.md` 本文件

#### 修改

- `AGENTS.md` 新增硬约束第 9 条：登录必须是 APP 内原生登录

#### 未完成 / 阻塞

- 反编译未开始（等待确认），因此无 `docs/evidence/index-<网盘名>.md`
- `docs/API_FACTS.md` 无任何已验证接口记录
- 工程基线两个依赖坐标待确认：`itos-cc 0.14.3`、`pl.droidsonroids.pitest 0.2.25` 均不存在
- NDK r29 未核实

---

### T-002a APK 清单合并（2026-11-26）

#### 新增

- `docs/ADR/ADR-001-crap-tool.md` 提案：CRAP 工具由 `itos-cc 0.14.3`（不存在）改为 `cargo-crap 0.10.0`
- `docs/ADR/ADR-002-kotlin-mutation.md` 提案：Kotlin 变异插件由 `pl.droidsonroids.pitest 0.2.25`（不存在）改为 `0.3.0`
- `docs/ADR/ADR-003-compilesdk-ndk.md` 提案：compileSdk 写死 36、targetSdk 36；NDK r29 标"待确认"

#### 修改

- `docs/evidence/apk-inventory.md` v0.2：合并附件区 12 个文件完整清单（8 个与网盘相关 + 4 个无关），
  补 minSdk/targetSdk、sha256 全量、百度 `.apks` 分包明细、加固特征表、反编译价值排序
- `docs/ARCHITECTURE.md` v0.2：compileSdk/targetSdk 写死 36；CRAP 与变异工具改为 ADR 提案值；
  待确认项改为表格并标注是否阻塞阶段 1
- `docs/PROVIDERS.md` v0.2：新增"资料缺失"状态；蓝奏云 / UC 网盘 / 迅雷云盘 定性为
  **不可行（资料缺失）**；补充"Flutter 主体"含义说明；纵向切片建议加"待复核"标注
- `docs/API_FACTS.md` v0.2：三个资料缺失网盘的「登录流程」字段全部改为"资料缺失"，
  登录可行性结论写 **不可行（资料缺失）** 并附证据说明
- `docs/SCOPE.md`：兜底策略新增"资料缺失的兜底策略"三条（不硬凑 / 不降级 / 可重开）
- `docs/TASKS.md`：T-002 拆分为 T-002a（已完成）与 T-002b（待启动），补两张任务卡
- `docs/RISKS.md`：R12 关闭；新增 R14（NDK 未核实）、R15（5/6 候选网盘是 Flutter 主体）

#### 结论

- 9 个网盘中：**6 个有可用资料**（百度、天翼、夸克、坚果云、123、阿里），
  **3 个资料缺失**（蓝奏、UC、迅雷）
- 6 个可用资料里 **4 个是 Flutter 主体**（天翼、123、夸克、阿里），静态反编译价值低
- 静态反编译真正有价值的只有 **坚果云 + 百度网盘**

#### 未完成

- T-002b 未启动（等用户确认靶子）
- ADR-001/002/003 均为提案，未批准

---

### T-002b 反编译 1 个 APK 跑通索引格式（2026-11-26）

#### 新增

- `docs/evidence/index-坚果云.md`（25612 B / 342 行）：10 个必填区块 + 「格式评估」小节，
  每条线索带 `文件:行号` 与可信度标注
- `docs/evidence/tooling.md`：jadx v1.5.7 来源 URL、74766896 B、本地自算 SHA256
  `1755e4242ade71a077438723689f404079592ec7764a3a0572f98fef94ebcbf3`、OpenJDK 21.0.13.1
- 反编译产物 `reverse/nutstore/sources/`（8006 个 .java，约 67 MB；已在 `.gitignore`，不进 Git）

#### 修改

- `docs/TASKS.md`：T-002b 状态 进行中 → **已完成**，补「完成情况」小节
  （产物表 / 工具 / 覆盖率 / 关键技术发现 / 8 项验收核对 / 格式评估摘要）
- `docs/PROVIDERS.md` v0.3：
  - 能力矩阵坚果云一行由全「未知」改为**静态线索**（认证、列目录、下载、上传、删除重命名、分页、限速、验证码、加固特征）
  - 登录能力矩阵加注：登录可行性判定属 T-002c，本表暂不填
  - 第 6 节「纵向切片建议」重写为 6.1 原建议（保留原文）+ 6.2 复核结论 + 6.3 候选组合表
- `docs/API_FACTS.md` v0.3：
  - 全局说明改为"仅坚果云有静态线索"，明确「已验证」指代码写法而非服务端响应
  - 坚果云「登录流程」11 个字段由「未知」改为静态线索并标可信度
  - 新增「文件操作接口」表（11 个接口，路径 / 方法 / 参数 / 定位）
  - 「待确认问题」重写为 6 条具体问题；「证据路径」补全
  - 新增「汇总：侦察进度」表（9 个网盘的静态反编译状态 / 主体技术栈 / 已填项）

#### 结论

- **jadx 反编译覆盖率不是 100%**：nutstore.android 包 2019 个非匿名类，jadx 只产出 1912 个，
  缺 107 个（5.3%），其中包括下载核心类 `RemoteFileDownloader`（已用 `--single-class` 补出）。
  失败原因未保留 → 待确认。
- **坚果云无加固、无证书绑定、无设备指纹采集**。字符串用每类自带 XOR 解密器混淆
  （155 个解密器、4804 处调用），已建 keyMap 全量解密。
- **T-002b 实测推翻了 PROVIDERS 第 6 节原建议的一条事实依据**：原文写"天翼已确认非 Flutter 主体"，
  与 `apk-inventory.md` §3/§3.1 的记载矛盾 —— 天翼实为 **Flutter 主体**。已在 6.2 节更正。

#### 格式评估结论（`index-坚果云.md` §11）

- **必增 4 项**：①主体技术栈判定 ②反编译覆盖率（总数/产出/缺失）③加固与风控 SDK 清单
  ④接口清单统一成一行式表格
- **建议降级 2 项**：域名清单只留 API 相关域；HTTP 链路细节注明"仅 Java 主体适用"
- **不建议改**：行号定位、可信度三档、"未发现须写搜索方式"
- 对 Flutter 网盘的预期：§3–§8 会全部落到"dex 内未发现"，届时应先探一轮再决定是否继续投入

#### 未完成

- ADR-001/002/003 均为提案，未批准
- T-002c（登录流程侦察）未启动
- 「格式评估」的 6 处改动**尚未落到模板**（等用户确认）

## 2026-11-26

- 锁定工具链基线：AGP 9.3.1 / Gradle 9.7.0 / Kotlin 2.4.21 / JDK 17 / Build Tools 36.0.0 / NDK r30 / Rust 1.100.0 / cargo-ndk 4.1.2 / UniFFI 0.32.2
- compileSdk / targetSdk 锁定 37
- 移除 Gobley，改用 cargo-ndk + 自定义 Gradle Exec 任务
- 新增 T-003 UniFFI 集成验证、T-004 CRAP/变异工具兼容性复核
- ADR-003 重写，ADR-001/002 追加兼容性复核项

### 任务编号冲突修正（2026-11-26）

- `docs/TASKS.md` 顶部新增**编号索引表**（7 个任务 + 编号规则）
- 旧 T-003「各网盘登录流程侦察与可行性判定」→ **T-002c**
- 旧 T-004「Go/No-Go 决策与 MVP 网盘锁定」→ **T-005**
- 全局扫描 `docs/` + 根目录 md，确认**无重复编号**

### 新增 T-002c / T-005 任务卡（2026-11-26）

- 新增 **T-002c 各网盘登录流程侦察与可行性判定**任务卡（依赖 T-002b，产出 API_FACTS/PROVIDERS 填满 + `docs/evidence/login-feasibility.md` 汇总表）
- 新增 **T-005 Go/No-Go 决策与 MVP 网盘锁定**任务卡，决策标准已定死（执行待 T-002c 完成）


### 索引模板 v1.0 建立 + T-002d 任务卡（2026-11-26）

#### 新增

- `docs/evidence/index-template.md` **索引模板 v1.0**（11 节）。把 T-002b 格式评估的 6 处改动
  固化成正式模板，后续所有 `index-<网盘名>.md` 照此产出：
  - 必增 4 项：主体技术栈判定 / 反编译覆盖率 / 加固风控 SDK 清单 / 接口清单统一表（5 列）
  - 降级 2 项：域名清单只留 API 相关域（其余入附录）；HTTP 链路细节注明"仅 Java 主体适用"
  - 不变项 3 条：行号定位 / 可信度三档 / "未发现"必须写搜索方式
- `docs/TASKS.md` 新增 **T-002d 反编译百度 + Flutter 网盘壳确认**任务卡（第 281 行起）。
  百度完整反编译产出 `index-百度.md`；天翼/123/夸克/阿里只做壳确认，明确标"协议需动态抓包"。
- `docs/TASKS.md` 编号索引表新增 T-002d 一行（状态：待启动）。

#### 修改

- `docs/TASKS.md` **T-002c 依赖改为 T-002d**（原依赖 T-002b）。原因：T-002c 要在 9 个网盘上
  判登录可行性，只有坚果云一个样本会产生大量"未知"，先补百度（Java 主体）与 4 个 Flutter
  网盘壳确认，凑够样本再启动。
- `docs/evidence/index-坚果云.md` §11 末尾加一行来源说明：本索引已作为 index-template.md v1.0 的来源。

#### 说明

- 已产出的 `index-坚果云.md` **不回填新模板**（它本身就是模板的来源），但已标注来源关系。
- 决策依据（用户拍板）：Git 先提交固化里程碑；模板先落地再批量反编译，避免重复踩坑；
  T-002c 暂缓，让 T-002d 抢在它前面。

### 坚果云覆盖率口径复核 + 索引模板合并为 v2.1（2026-11-26）

#### 覆盖率口径复核（先解释，再改数）

- `docs/evidence/index-坚果云.md` §2.1 重写为**口径 v2**，新增 **§2.1.1 口径说明**（回答四个问题）：
  ①原口径是什么 ②「内联」具体指什么 ③重算依据什么工具/命令 ④107 条是否确实全部以其他形式存在（列 7 个样例）
- **新口径结果**：dex `class_defs` 内 `nutstore.android` 包共 **2753** 个类定义（含 720 个含 `$` 的类），
  覆盖 **2752 个 = 100.0%**，唯一未定位类 `WorkspaceRepository$Companion` 零业务逻辑 → **无信息损失**
- 分解：1966 主产物 + 78 二次补出 + 591 内联注释 + 97 成员类声明 + 20 synthetic 空类 + 1 未定位 = 2753
- **107 条旧清单逐条定性**：76 条已 `--single-class` 补出、19 条是 `ACC_SYNTHETIC` 且方法数 0 的空类、
  12 条 dex `class_defs` 里根本不存在 → **含业务逻辑的真实缺失 = 0**
- 旧分母 2019 也复现不出（不含 `$` 的类实为 2033），旧统计脚本未保留 → **旧数字整体作废**
- 新增可复现脚本 `reverse/nutstore/coverage-check.py`（8710 B，纯 python 解析 dex `class_defs`，不依赖 jadx/baksmali）
  与证据 `reverse/nutstore/sources-recovered/`（97 个 .java，946 KB，含 `RemoteFileDownloader` 18546 B、
  `WorkspaceRepository` 19113 B、`utils/xa` 17455 B）；两者均在 `reverse/` 下，不进 Git
- `docs/RISKS.md` **R21 关闭**：标题改为「jadx 反编译覆盖率统计口径易误判」，证据栏写明复核结果，
  状态标「已核实为统计口径问题，非真实缺失」；缓解措施保留三条（按 `class_defs` 算 / `--log-level debug` / 补出后查文件大小）
- 同步修正其余文档的旧数字：`docs/API_FACTS.md`（待确认条目关闭）、`docs/TASKS.md` T-002b 完成情况、
  `docs/evidence/apk-inventory.md` §4；`docs/evidence/index-坚果云.md` §10 汇总表与 §11.2 的旧结论一并改口径

#### 索引模板合并为 v2.1

- `docs/evidence/index-template.md` 升级为 **v2.1**：以 v2.0 详细版（319 行）字段为主体，
  合并 v1.0 精简版（88 行）的 4 增 / 2 降 / 3 不变标注。文件头写明「由 v2.0 详细版 + v1.0 精简版合并而成」
  与「本模板为 T-002d 及后续所有网盘的唯一索引模板」
- 新增 §0 改动清单：**4 项【新增】**（主体技术栈判定 / 反编译覆盖率 / 加固风控 SDK 清单 / 接口清单统一表）、
  **2 项【降级】**（域名只留 API 相关域 / HTTP 链路细节单独一节注明「仅 Java 主体适用」）、
  **3 项【不变】**（行号定位 / 可信度三档 / 「未发现」必须写搜索方式）；并在正文对应位置逐个标注 `【新增①】`…`【不变⑨】`
- 新增附录 C 三条不变项速查（含反例）；§2.1 补「统计口径（照坚果云 §2.1.1 抄）」与 `--log-level debug` 命令模板
- **删除 `docs/evidence/INDEX_TEMPLATE.md`**（v2.0 已被合并进去），`docs/evidence/` 下现只剩一份模板
- `docs/TASKS.md` T-002d 的 3 处模板引用改为 **v2.1**；约束里的「覆盖率低于 95% 按 R21 处理」
  改为「必须按 §2.1 口径 v2 算，不许只写百分比」
- `docs/evidence/index-坚果云.md` §11 末尾来源说明改为：本索引是 v1.0 的来源，v2.1 由 v1.0 + v2.0 合并

#### 说明

- 覆盖率口径复核**先写口径说明再改数字**，不是直接把 5.3% 改成 100%；R21 的关闭有 76/19/12 三条可回查依据。
- 模板合并后行数从 319 → 360，字节 11012 → 15238；v1.0 的「React Native / 混合」措辞未采纳（本项目 9 个样本只出现 Java/Kotlin、Flutter、NestedWeb 三类）。

### CI-first + 公开仓库配置（2026-11-26）

#### 新增

- `README.md`：项目定位（个人自用 / 非官方客户端 / 不分发 APK）、技术栈、状态、构建说明（本地不可编译，走 GitHub Actions）、许可
- `LICENSE`：MIT
- `.github/workflows/` **尚未创建**（属 T-002e 范围），README 指向该目录为后续产物
- `docs/TASKS.md` 新增 **T-002e GitHub Actions CI 基础设施搭建**任务卡（阶段1前置，优先级高于 T-003 / T-004）：
  7 类 workflow（Kotlin 编译 / Rust 交叉编译 / UniFFI 绑定生成 / APK 打包 / 单元测试 / CRAP 门禁 / 变异测试）、
  三分档触发策略（push 跑 build+test、PR/手动跑 quality-gate、docs 改动不触发）、6 条执行步骤、5 条约束、
  3 项输出、6 项验收、5 条打回条件
- `docs/ARCHITECTURE.md` 新增 **§9 CI-first 开发约束**：本地只做代码编写 / 静态分析 / Git / 文档；
  编译构建测试打包全在 CI；CI 基础设施要求（runner 需装 JDK 17、Android SDK compileSdk 37 / Build Tools 36.0.0、
  NDK r30、Rust 1.100.0、cargo-ndk 4.1.2）；CI 验证结果是唯一编译验证依据
- `AGENTS.md` 新增 **第 10、11、12 条**：10 = 编译构建测试打包必须走 CI，不得声称"本地已编译通过"，每批改动即 push 等 CI；
  11 = 涉及验证编译/测试/构建的验收项一律以 CI 结果为准，CI 未跑通不得标"已完成"；
  12 = 公开仓库凭据纪律（不写真实 token/cookie/账号/手机号/密钥值，只写来源定位；commit message 不得写"破解/绕过/封堵"）
- `docs/SECURITY.md` 新增 **§6 公开仓库 CI 安全**：5 条硬约束 + T-002e 搭建时逐条核对的 5 项 workflow 审查清单
- `docs/RISKS.md` 新增 **R23–R26**：本地不可编译 CI 是唯一通道 / runner 环境与本地不一致 /
  公开仓库加速接口封堵 / CI 日志与 artifact 泄露凭据

#### 修改

- `docs/TASKS.md` 编号索引表新增 T-002e 一行，排在 T-003 之前；编号规则补一条「阶段 1 前置任务中 T-002e 优先级最高，T-003 / T-004 均依赖它」
- `docs/TASKS.md` **T-003** 目标栏追加"本任务所有验证在 GitHub Actions 完成，本地不编译"；约束栏从 1 条扩为 5 条（含"依赖 T-002e"）；
  验收栏整段替换为"1-7 项全部在 CI 完成，每项有 CI 日志或 artifact 作为证据 / CI 全绿视为通过 / 不得以本地已验证替代"
- `docs/TASKS.md` **T-004** 同构改写：目标栏追加 CI 说明，约束栏扩为 4 条（含"依赖 T-002e"），验收栏整段替换为 CI 证据要求 + 替代方案同样需 CI 验证
- `docs/TASKS.md` 阶段列表与 T-005 的"进入阶段1"表述同步：先完成 T-002e，再并行 T-003 / T-004

#### 说明

- 仓库为**公开仓库**，从创建时即为 Public，不走 Private → Public 切换，因此不受私有仓库 Actions 2000 分钟限制。
- `reverse/` 继续不进 Git（`.gitignore:2`）；`docs/evidence/` 进 Git 并公开，故索引文件中涉及密钥只写来源定位。
- CI 日志、artifact、索引文件一律按公开内容对待，凭据纪律见 `docs/SECURITY.md` §6。
- 本条目仅落本地文档；**GitHub 仓库创建与首次 push 由用户在本机执行**（需要 GitHub 账号与 remote 凭据），agent 不代跑。
---

## 2026-11-27

### T-002e 第 3 轮：UniFFI 绑定 + Kotlin 集成（2026-11-27）

#### 新增

- `rust/core/uniffi.toml`：`[bindings.kotlin]` + `package_name = "com.netdiskhub.core"`；不写 `cdylib_name`（库模式从 .so 文件名自动推导）
- `rust/uniffi-bindgen/`：workspace 内的绑定生成器 crate（`name = "uniffi-bindgen"` / `edition = "2024"` / `publish = false` / 依赖 `uniffi = { version = "=0.32.2", features = ["cli"] }`），入口 8 行 `fn main() { uniffi::uniffi_bindgen_main(); }`。版本由 `rust/Cargo.lock` 锁定，不装全局命令、不污染 PATH
- `rust/Cargo.lock`：18999 B / 82 个 package / lockfile version 4，含 `netdiskhub-core 0.0.0`、`uniffi-bindgen 0.0.0`、`uniffi 0.32.2`。所有 Cargo 构建改为 `--locked`
- `app/src/main/kotlin/com/netdiskhub/app/NativeProbe.kt`：编译期证明「Kotlin 能调用 Rust 导出函数」（`probeMagic()`），运行时验证留给 T-003
- `scripts/verify-apk-native-libs.py`：纯 python3 无第三方依赖的 APK 原生库校验器。断言 ①`lib/` 条目严格等于 6 条清单（多一条即失败）②每个库 ELFCLASS64 且 `e_machine` 与 ABI 匹配 ③每个 `PT_LOAD` 的 `p_align >= 0x4000` ④`libnetdiskhub_core.so` 动态符号含 3 个必需符号 ⑤ZIP 内均 `ZIP_STORED` 且数据偏移 16 KB 对齐
- `docs/ADR/ADR-004-jna-runtime.md`：引入 JNA 的决策记录，状态**已批准**，明确写「不使用 `tools:overrideLibrary`」

#### 修改

- `rust/Cargo.toml`：`[workspace] resolver = "3"` 的 `members` 从 `["core"]` 扩为 `["core","uniffi-bindgen"]`
- `rust/core/Cargo.toml`：新增 `uniffi = "=0.32.2"` 依赖
- `rust/core/src/lib.rs`：保留 `netdiskhub_probe`（第 2 轮 rust.yml 的符号断言依赖它，删了会让第 2 轮回归变红），新增 `#[uniffi::export] pub fn probe_magic() -> u32` 与 `uniffi::setup_scaffolding!()`。用 proc-macro 路线，不引入 UDL / `build.rs` / `build-dependencies`
- `gradle/libs.versions.toml`：`[versions]` 追加 `jna = "5.19.1"`；`[libraries]` **刻意不声明** jna——版本目录不支持 `@aar` 后缀，声明成普通 module 会解析出不含 `libjnidispatch.so` 的 jar，运行期 `Native.register` 必失败
- `app/build.gradle.kts`：新增 `ndkVersion = "30.0.16248370"`、`defaultConfig.ndk { abiFilters += listOf("arm64-v8a","x86_64") }`、两个抽象任务类型 `CargoNdkBuildTask` 与 `GenerateUniffiBindingsTask`；`androidComponents.onVariants` 里用 `jniLibs.addGeneratedSourceDirectory` 与 `kotlin.addGeneratedSourceDirectory` 接入生成产物；`dependencies` 追加 `net.java.dev.jna:jna:5.19.1@aar`
- `.github/workflows/build.yml`：`runs-on` 由 `ubuntu-latest` 改为 `ubuntu-24.04`；新增 concurrency；SDK 步骤加装 NDK r30 并断言 `Pkg.Revision`、三变量同指一个完整目录；新增装 Rust 1.100.0 + 双 Android target、装 cargo-ndk 4.1.2 `--locked`、校验工具链版本；`assembleDebug` 后新增三步校验（Kotlin 绑定文件内容 / 绑定已编进 dex / APK 原生库）
- `.github/workflows/rust.yml`：交叉编译命令补 `--locked`
- `docs/ARCHITECTURE.md`：新增 **§7.1 支持的 ABI（明确声明）**，写死只支持 `arm64-v8a` 与 `x86_64`、不支持哪 5 个、声明在哪个文件、由哪个脚本校验，并说明 JNA 其余 5 个 ABI 被裁掉
- `docs/TASKS.md`：T-002e 状态改为「进行中（第 1、2、3 轮完成；test / quality-gate workflow 未做）」；新增「第 3 轮完成情况」整节
- `docs/evidence/ci-setup.md`：新增 **§11 第 3 轮运行记录**（11 个子节，含两次失败原文、13 步逐条时间表、工具链实测、绑定生成、dex、APK 原生库 6 条清单、JNA 与 Manifest 合并 4 项验证、Artifact、警告、已验证/未验证）

#### 结论（实测，非推测）

- CI 第 3 次运行 [run 45950571670](https://github.com/lxyhyh/netdisk-hub/actions/runs/45950571670) **13 步全 success**，耗时 3 分 04 秒
- UniFFI 绑定点产出 `app/build/generated/kotlin/generateUniffiBindingsDebug/com/netdiskhub/core/netdiskhub_core.kt`，**40751 B**，含 `package com.netdiskhub.core` 与 ``fun `probeMagic` ``
- 绑定真实编进 dex：`classes3.dex` 与 `classes4.dex` 命中 `Lcom/netdiskhub/core/` 与 `probeMagic`（门面 `Netdiskhub_coreKt`）
- APK 内 `lib/` **恰好 6 条**：两 ABI × {`libandroidx.graphics.path.so`, `libjnidispatch.so`, `libnetdiskhub_core.so`}；全部 ELFCLASS64、`PT_LOAD p_align` 全 `0x4000`、全部 `ZIP_STORED` 且数据偏移 16 KB 对齐
- JNA 5.19.1@aar 可解析、可打包；**Manifest 合并无错、全程未用 `tools:*`**，合并后 `targetSdkVersion=37`（宿主值覆盖 JNA 的 25）

#### 未完成 / 待确认

- **运行时端到端未验证**：`probeMagic()` 的返回值（应为 65538）从未在设备或模拟器执行；`UniffiLib` 能否运行时 `Native.register` 成功未知。属 T-003 范围
- UniFFI contract checksum 期望值 `62777`（绑定第 815 行）只有跑起来才能验证匹配
- `test` workflow 与 `quality-gate` workflow 仍未建立
- `release` 构建（R8/minify、strip 配置）未验证，本轮只跑 `debug`

#### 说明

- 本轮 CI **失败两次才绿**，两次失败原因已原文记入 `docs/evidence/ci-setup.md` §11.2 / §11.3：
  ①Kotlin DSL 里写 `java.io.File(...)` 会被解析成扩展属性（`Unresolved reference: 'io'`）——必须顶部显式 `import java.io.File`；
  ②手动 `set outputDir` 又用字符串塞 `sourceSets.jniLibs.directories`，AGP 看不到依赖，报 `mergeDebugJniLibFolders` 隐式依赖错误——AGP 9 只能走变体 API 的 `addGeneratedSourceDirectory`
- 第 3 轮只做「构建链接通 + APK 静态产物验证」，**不执行任何 Rust 代码**；`T-003` 保持待启动，未标记完成

---

## 2026-11-27（续）

### T-002e 第 3 轮验收加固：GNU_RELRO 官方断言 + zipalign（2026-11-27）

#### 修改

- `scripts/verify-apk-native-libs.py`：新增 `Elf.check_relro()`，按官方 16 KB 页面文档的三个并列条件判定（A 无 `GNU_RELRO` / B 结束地址 `% 0x4000 == 0` / C RELRO 之后同一 LOAD 段内无可写数据）。C 分两档实现：C1 用官方等式 `LOAD.VirtAddr + LOAD.MemSiz == RELRO.VirtAddr + RELRO.MemSiz`；C2 把 RELRO 覆盖范围按 16 KB 取整成页区间，要求区间内 RELRO 之外无可写字节。RELRO 起始地址不落在任何 `PT_LOAD` 内时**直接判失败**，不静默通过。删除原 `relro_note()`（只打印不判定）
- `scripts/verify-apk-native-libs.py`：新增 `--selftest`，用合成 ELF 回归官方 Example 1–4 与一条「RELRO 不在任何 `PT_LOAD` 内」负例；CI 中在检查真 APK 之前执行
- `.github/workflows/build.yml`：`Verify APK native libraries` 步骤加一行 `--selftest`；新增独立步骤 `Verify APK zipalign 16 KB page alignment`，执行 `$ANDROID_HOME/build-tools/36.0.0/zipalign -v -c -P 16 4 "$APK"`，退出码非 0 或缺 `Verification successful` 都令 workflow 失败。原有 python ZIP 偏移检查**保留**
- `docs/evidence/ci-setup.md`：新增 §11.13（为什么要改 / 脚本实现 / 六库 RELRO 实测判定表 / 官方 zipalign 验收 / 第 4 次运行结果 / 本次未改动部分 / 六库完整判定输出）；§11.8 的 RELRO 段改写为「已被 §11.13 取代」并承认旧理由错误；§11.1 补第 4 次提交与运行
- `docs/TASKS.md`：T-002e 第 3 轮完成情况补提交 4、第 4 次运行、六库 RELRO 判定表与 zipalign 验收；状态仍为「进行中」
- `docs/ARCHITECTURE.md`：新增 **§7.1 支持的 ABI（明确声明）**——只支持 `arm64-v8a` 与 `x86_64`，不支持 `armeabi`/`armeabi-v7a`/`mips`/`mips64`/`x86`；声明位置 `app/build.gradle.kts` 的 `abiFilters`；依据 ADR-004；校验脚本 `scripts/verify-apk-native-libs.py`

#### 结论（实测）

- 第 4 次运行 [run 45952694106](https://github.com/lxyhyh/netdisk-hub/actions/runs/45952694106) **14 个业务步骤全 success**，3 分 00 秒
- `--selftest` 输出「selftest 通过：5 个官方示例判定一致」
- 6 个 `.so` 的 RELRO **全部合规、无一需要修复**：`libjnidispatch.so` 两 ABI 靠条件 B；两个 `libnetdiskhub_core.so` 靠条件 C1；两个 `libandroidx.graphics.path.so` 靠条件 C2（按官方规则算出的结论，不是豁免）
- zipalign 输出 `Verification successful`，6 个 `.so` 全部 `(OK)`
- APK Artifact `15177950350`，zip 10770227 B，digest `sha256:a6f6b9e3…2ec1614a`；下载后 30500633 B，SHA256 `725dca77…8077e03ab`
- 最终断言：`PASS: 6 个原生库通过 清单 / ELF / PT_LOAD 16 KB 对齐 / GNU_RELRO 官方条件 / ZIP 页对齐 / 符号 检查`

#### 未完成（不变）

- `probeMagic()` 运行时返回 65538 仍**未验证**（属 T-003）；contract checksum `62777` 是否匹配未知
- `test` workflow 与 `quality-gate` workflow 仍未建立
- `release` 构建（R8/minify、strip）未验证

#### 说明

- 改动前 `PT_GNU_RELRO` 只打印不判定，理由是「Google 自己的 `androidx.graphics.path.so` 也不对齐」；该理由不成立——官方规则是**三个并列条件满足其一即合规**，不对齐只说明要继续走条件 C，不是免检。本次按规则补齐断言
- 按验收要求「不重新设计构建链、不修改已通过的其他部分」，Rust / cargo-ndk / NDK / Gradle / AGP / Kotlin / JNA 版本与 `app/build.gradle.kts` 全部未动
