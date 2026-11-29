# ADR-001：CRAP 度量工具选型

- 状态：**已定稿并接入 CI**（Rust：cargo-crap 0.10.0；Kotlin：自建 `scripts/tool-compat/crap_from_jacoco.py`）
- 日期：2026-11-26
- 关联任务：T-001
- 决策者：用户（待批）

## 背景

T-001 任务卡指定的 CRAP 工具是 `itos-cc 0.14.3`。

**事实核查结果（2026-11-26）：该包在所有公开仓库均不存在。**

| 仓库 | 查询 | 结果 |
|---|---|---|
| crates.io | `itos-cc` | 404 |
| npm | `itos-cc` | 404 |
| PyPI | `itos-cc` | 404 |
| Maven Central | `itos-cc` | 404 |
| crates.io 搜索 | `itos` | 仅返回 ito-common / ito-templates / ito-config / ito-domain / ito-core / ito-logging / ito-web / ito-backend / ito-cli / ito-canvas，无 itos-cc |

结论：`itos-cc` 无法作为依赖使用。用户已确认**作废**。

## 候选方案

| 方案 | 版本 | 语言 | 状态 | 说明 |
|---|---|---|---|---|
| **cargo-crap** | 0.10.0 | Rust | 存在 | "Change Risk Anti-Patterns (CRAP) metric for Rust projects"，直接对应 Rust 代码 |
| crap4rs | 0.6.2 | Rust | 存在 | 同类，社区较小 |
| jci-coverage | 0.0.21 | 多语言 | 存在 | 偏 CI 覆盖率聚合，非专做 CRAP |
| 自研脚本 | — | — | — | 违反"不新增自研工具链"的克制原则 |

## 决策（提案）

**采用 `cargo-crap 0.10.0` 作为 Rust 侧 CRAP 度量工具。**

理由：

1. 原名即 CRAP，语义完全对应任务卡要求
2. 直接面向 Rust 项目，与 `cargo test` / `cargo nextest` 链路一致
3. 版本 0.10.0 为当前发布版，可用
4. 不引入非 Rust 技术栈

## 影响

- 阶段 1 CI 硬门禁：CRAP ≤ 6
- 阶段 3 收紧至 ≤ 4
- **门禁阈值不变**，只换工具，不改变验收口径

## 待确认

1. `cargo-crap` 是否支持从 `cargo nextest` 的覆盖率产物读取覆盖数据（需在实际接入时验证）
2. Kotlin 侧 CRAP 是否有对应工具？当前无（见 ADR-002 讨论范围）
3. 若 `cargo-crap` 不能覆盖 Kotlin，Kotlin 侧 CRAP 门禁如何执行 —— 需补 ADR

## 不采用的备选及原因

- `crap4rs`：功能重叠但社区与维护活跃度低于 cargo-crap
- `jci-coverage`：定位是覆盖率聚合，不是 CRAP 度量，语义不符

## 补充（2026-11-26 工具链基线锁定后）

- **cargo-crap 0.10.0 用于 Rust 侧 CRAP 计算**
- **Kotlin / Android 侧 CRAP 工具尚未定稿**，候选：
  - Gradle 插件 CRAP report and quality gate（需查准确 group ID 和最新版本）
  - 自写 Gradle task 解析 JaCoCo XML + 复杂度
- Kotlin 侧选型**必须在 T-004 中完成**，**不得默认复用 cargo-crap**
- 两侧 CRAP 工具都需**复核与 Gradle 9.7.0 / AGP 9.3.1 的兼容性**

## 定稿（2026-11-29，T-004 实测后）

- 状态：**已定稿并已接入 CI**（Rust 侧 cargo-crap 0.10.0；Kotlin 侧自建 JaCoCo → CRAP 脚本）

### Rust 侧：cargo-crap 0.10.0（已验证）

CI 实测（run 46174170962，tool-compat 工作流）：`cargo crap --version` 输出 `cargo-crap 0.10.0`，
可正常读取 `cargo llvm-cov --lcov` 产出的 LCOV 文件并计算 CRAP。

- 接线方式：`cargo llvm-cov --locked --workspace --lcov --output-path lcov.info`
  再 `cargo crap --workspace --lcov lcov.info --threshold 6 --fail-above`
- `--fail-above` 即门禁本身：有函数超阈值就非零退出，不需要在 CI 里再解析输出做二次判定
- **不要省略 `--lcov`**：省略时每个函数都按 0% 覆盖率计分，得到的不是真实 CRAP
  （这一点已在 T-004 探针里实测确认）
- 覆盖率必须来自同一批可执行文件，否则 llvm-cov 会因构建 hash 不匹配算出 0 行；
  `cargo-llvm-cov` 内部保证这一点，手写「先跑测试再取可执行文件」的分步流程容易踩坑

### Kotlin 侧：Maven 生态没有可用 CRAP 工具 → 自建脚本（已验证）

T-004 检索结论：**Maven Central / Gradle Plugin Portal 没有能直接给出 Kotlin CRAP 的工具**
（`cargo-crap` 只吃 Rust AST；`crap4rs` 同；`jci-coverage` 是覆盖率聚合不是 CRAP）。
因此 Kotlin 侧采用自建脚本 `scripts/tool-compat/crap_from_jacoco.py`：

- 输入：JaCoCo XML 报告里的 `COMPLEXITY`（圈复杂度）与 `INSTRUCTION`（指令覆盖）计数器
- 公式：`CRAP = comp^2 * (1 - cov)^3 + comp`，与 Rust 侧口径一致
- 门禁：`--threshold 6`，有方法超标即 exit 1，可 `--json` 输出报告、`--top N` 只打印最差若干行
- **必须按前缀筛选，只统计手写代码**：
  `--include com.netdiskhub.app --exclude com.netdiskhub.app.ProviderProbe`
  - `com.netdiskhub.core.*` 是 UniFFI 生成的 Kotlin 绑定（464 个方法里 17 个超 6，
    最差 `uniffiCheckApiChecksums` CRAP=210.00），是工具产物，不该被手写代码的门禁约束
  - `ProviderProbe` 是纯编译期探针对象，宿主机没有可执行路径 → 覆盖率恒 0 → CRAP 恒被
    当成「零覆盖」虚高（`describe` 110.00 / `exercise` 72.00 / `describeAuth` 12.00）
  - 不排除这两类的后果是门禁永远红，且红的原因与手写代码质量无关
- **筛选后仍有方法时才会判定**：`crap_from_jacoco.py` 在筛选后无方法剩余时 exit 2，
  防止 include 前缀写错导致门禁空跑通过

### 已关闭的待确认项

1. ~~`cargo-crap` 是否支持从 nextest 覆盖率产物读取~~ → 已定：不走 nextest，走 cargo-llvm-cov 的 LCOV。
2. ~~Kotlin 侧 CRAP 是否有对应工具~~ → 已定：无，自建 JaCoCo 脚本。
3. ~~Kotlin 侧 CRAP 门禁如何执行~~ → 已定：`crap_from_jacoco.py`，接在 quality-gate.yml 的 Gate 4。

### 现行接入位置

| 门禁 | 位置 | 任务 |
|---|---|---|
| Rust CRAP ≤ 6 | `.github/workflows/quality-gate.yml` Gate 6 | `cargo crap --fail-above` |
| Kotlin CRAP ≤ 6 | `.github/workflows/quality-gate.yml` Gate 4 | `crap_from_jacoco.py` |

两侧都在 **PR 与手动触发**的 quality-gate 里跑，不在每次 push 的 build.yml 里跑。
