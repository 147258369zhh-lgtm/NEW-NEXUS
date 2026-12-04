# NEXO 模块拆分评估与后续规划（Antigravity）

- **制定方**：Antigravity
- **日期**：2026-12-01
- **基线依据**：基于 Codex 第 128 批拆分成果及 Antigravity 本轮门禁整改后的仓库实测统计（`settings.gradle.kts` 共 21 个 Gradle 模块；代码量统计范围为各模块 `src/main` 下 `.kt` 源码文件）

---

## 一、核心结论

当前仓库已完成架构边界搭建，但代码结构呈现 **“UI 模块偏碎、核心业务后端仍在 `:app` 内集中”** 的特点：

- **已拆出的 20 个子模块**：合计 **203 个文件 / 25,085 行**（占全仓 `src/main` Kotlin 代码约 **7.2%**）
- **仍留在 `:app` 内的代码**：**1,481 个文件 / 323,656 行**（占全仓 `src/main` Kotlin 代码约 **92.8%**）

后续推进应坚持 **“少建空壳、先拆重度耦合大文件、再补实核心无 UI 后端域”** 的原则：
- **停止新增碎片化 `ui-*` Gradle 模块**；
- **重点治理 `:app` 内高变更频率的大文件与纯粹后端域**（如 `tool`、`terminal`、`mcp`、`skill` 以及半迁状态的 `agent-model` / `agent-voice` / `agent-android`）。

---

## 二、Antigravity 本轮已落地与验证项（2026-12-01）

在继续制定后续规划前，Antigravity 已在当前工作区直接完成并验证了以下 3 项低成本、高收益整改：

1. **清零 `app/ui` 直连数据库/DAO 并锁定门禁**
   - 将 `AgentMetricSourceLinks.kt`、`PromptInjectionUiStore.kt`、`NexoArtifactBrowser.kt`、`ProjectsScreen.kt`、`AgentTaskCenterScreen.kt` 5 处直连 `NexoDatabase` / `MeetingDatabase` / `AgentTaskDatabase` / DAO 的逻辑下沉到 `app/application` 门面（`RunMetricsActions`、`PromptScopeReads`、`AutomationTaskReads`、`AutomationTaskActions`）。
   - `build.gradle.kts` 中的 `CheckNexoArchitecture` 已扩展扫描整个 `app/ui` 目录树；扫描确认直连命中数为 `0`。
2. **消除 `:agent-android` 与 `:tool-permissions` 的跨模块 split package**
   - 将 `NexoAndroidPermissionRegistry.kt` 及其测试迁至 `package io.github.mangi.nexo.agent.permission`，并在 `CheckNexoArchitecture` 中禁止 `:agent-android` 再次出现 `package io.github.zhh_lgtm.nexo.toolpermissions`。
   - 排除 `build/` 目录后，全仓跨模块同名包当前余 `12` 个（`io.github.zhh_lgtm.nexo.toolpermissions` 现已仅存于 `:tool-permissions`；`:app` 与 `:agent-android` 之间仍共用 `io.github.mangi.nexo.agent.permission`）。
3. **从 `AgentLocalTools.kt` 拆出技能工具处理器**
   - 新增 `app/src/main/kotlin/io/github/mangi/nexo/agent/tool/AgentSkillToolsHandler.kt`（`608` 行），承接全部 7 个 `skills_*` 工具实现，保持 `AgentLocalTools` 构造签名及返回协议不变，`AgentLocalTools.kt` 从 `2,526` 行降至 `1,988` 行（`-538` 行）。
4. **合并验证结果**
   - 单次运行 `checkNexoArchitecture :agent-android:testDebugUnitTest :app:compileDebugKotlin :app:testDebugUnitTest`（`-Pkotlin.compiler.execution.strategy=in-process`），退出码 `0`：
     - `:checkNexoArchitecture`：通过
     - `:agent-android:testDebugUnitTest`：`19` 个套件 / `59` 个用例，`0` 失败、`0` 错误、`0` 跳过
     - `:app:compileDebugKotlin`：通过
     - `:app:testDebugUnitTest`（过滤范围：`agent.tool.*`、`ui.screens.prompt.*`、`agent.skill.*`、`ui.screens.metrics.*`）：`56` 个套件 / `298` 个用例（`287` 通过、`11` 个既有 `agent.skill` 用例跳过、`0` 失败、`0` 错误）；其余包路径下的 `:app` 单测未在本轮过滤跑批中执行。

---

## 三、全仓模块盘点

### 3.1 已拆出的 20 个子模块清单

| 分类 | 模块名 | 文件数 | 行数 | 当前状态评估 |
|---|---|---:|---:|---|
| 契约与插件底座 (3) | `:kernel-api` | 11 | 680 | 边界清晰，无 Android/UI 依赖 |
| | `:application-api` | 18 | 1,613 | 应用层契约稳定，可继续作为 UI 与实现隔离层 |
| | `:plugin-runtime` | 7 | 3,085 | 插件独立运行时，边界明确 |
| 核心能力域 (9) | `:agent-browser` | 5 | 2,184 | `app/.../agent/browser` 已清空（0 文件），迁移最完整 |
| | `:agent-model` | 44 | 5,294 | 已拆核心协议/客户端，但 `app/.../agent/model` 仍留 19,020 行 |
| | `:agent-android` | 24 | 1,391 | 已拆部分接口与权限注册，主体仍在 `:app` |
| | `:agent-run` | 16 | 1,263 | 已拆运行骨架，`app/.../agent/runtime` 仍留 16,285 行 |
| | `:run-metrics` | 14 | 935 | 运行指标模型已独立 |
| | `:agent-memory` | 11 | 903 | 记忆模型已独立，`app/.../agent/memory` 仍留 2,136 行 |
| | `:agent-voice` | 4 | 509 | 仅拆出极小部分，`app/.../agent/voice` 仍留 9,409 行 |
| | `:agent-approval` | 5 | 201 | 审批策略核心独立，`:app` 留 502 行宿主适配 |
| | `:tool-permissions` | 3 | 166 | 权限定义与校验策略已独立 |
| UI 模块 (8) | `:ui-chat` | 15 | 1,857 | 已承担部分聊天核心组件 |
| | `:ui-terminal` | 4 | 1,054 | 仅拆出部分，`app/.../ui/screens/terminal` 仍留 4,667 行 |
| | `:ui-foundation` | 6 | 833 | 基础共享 UI 组件 |
| | `:ui-automation` | 3 | 636 | 仅拆出部分，`app/.../ui/screens/tasks` 仍留 4,267 行 |
| | `:ui-providers` | 4 | 630 | 提供商设置界面 |
| | `:ui-capabilities` | 3 | 577 | 偏空壳，`app/.../ui/screens/capability` 仍留 8,798 行 |
| | `:ui-plugins` | 4 | 460 | 偏空壳，`app/.../ui/screens/plugin2` 仍留 1,668 行 |
| | `:ui-metrics` | 2 | 57 | 空壳级模块，`app/.../ui/screens/metrics` 仍留 2,912 行 |

### 3.2 仍留在 `:app` 内的主要代码分布

| 顶级目录    | 文件数 |      行数 | 主要构成                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |
| ------- | --: | ------: | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `agent` | 727 | 135,212 | `model`(19,020)、`runtime`(16,285)、`terminal`(11,858)、`voice`(9,409)、`skill`(9,026)、`tool`(6,994)、`capability`(6,395)、`accessibility`(5,825)、`mcp`(4,786)、`packages`(4,730)、`device`(4,098)、`control`(4,059)、`plugin2`(3,790)、`workflow`(3,597)、`virtualdisplay`(2,852)、`cloud`(2,813)、`prompt`(2,492)、`connector`(2,444)、`subagent`(2,242)、`dsh`(2,219)、`memory`(2,136)、`web`(1,623)、`phone`(1,251)、`context`(1,173)、`roleplay`(1,043)、`auth`(874)、`overlay`(789)、`media`(670)、`approval`(502)、`social`(120)、`learning`(57)、`permission`(40)、`browser`(0) |
| `ui`    | 434 | 129,079 | `ui/screens/*` 共 25 个页面域（`capability` 8,798、`terminal` 4,667、`tasks` 4,267、`memory` 3,354、`prompt` 3,251、`localmodel` 3,104、`skills` 3,055、`mcp` 2,978、`metrics` 2,912、`meeting` 2,823、`subagent` 1,923、`control` 1,914、`plugin2` 1,668、`tools` 1,613、`characters` 1,506、`a2a` 1,139、`browser` 1,053 等）+ `ui/app` 与组件                                                                                                                                                                                                                                     |
| `data`  | 136 |  24,283 | `repository`(17,730)、`db`(2,459)、`model`(1,695)、`provider`(1,450)、`datastore`(749)、`update`(89)、`csv`(72)                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| `fork`  | 106 |  20,835 | `tasks`(6,064)、`meeting`(5,190)、`a2a`(4,994)、`learning`(1,578)、`conversations`(1,269)、`projects`(842)、`files`(774)、`diagnostics`(124)                                                                                                                                                                                                                                                                                                                                                                                                                     |
| 宿主层     |  72 |  13,504 | `hook`(9,872)、`application`(1,932)、`core`(1,193)、`config`(256)、`systemizer`(251)                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |

---

## 四、需要拆与不需要拆的边界决策

### 4.1 哪些需要继续拆（按优先级执行）

| 优先级 | 目标 | 做法 | 原因 |
|---|---|---|---|
| **P1（最高优先级）** | **`AgentLocalTools.kt` 与 `:app` 内超大单文件** | **不新增 Gradle 模块**，只在 `:app` 同包下按职责拆 Handler：<br>1. 从 `AgentLocalTools.kt`（1,988 行）继续拆出设备/手势观察执行器与终端分发包装，目标压至 700–900 行；<br>2. 瘦身 `AgentAppState` 与超过 1,500 行的页面文件（拆出纯状态与呈现逻辑）。 | token 成本最低、零 Gradle 配置开销，直接改善模型读取、修改与维护效率。 |
| **P2-A（可选新模块）** | **`agent/terminal`、`agent/mcp`、`agent/skill`** | 仅当需要独立快跑 JVM 单测或高频并发迭代时，择机抽成独立库模块；优先抽 **`agent/terminal`**（Linux PRoot/chroot 双模与终端）与 **`agent/mcp`** / **`agent/skill`**。 | 逻辑纯粹、不依赖 UI；其中 Linux 工具链仍在高频推进，独立成模块后构建/测试隔离收益明显。 |
| **P2-B（补实旧模块）** | **`:agent-model`、`:agent-voice`、`:agent-android` 与 split package 清理** | 优先把这 3 个“半迁移”模块的核心无 UI 实现继续迁入对应模块，顺便消除剩余 `12` 个跨模块同名包（如 `:agent-android`、`:agent-model` 与 `:app` 的包名重叠）。 | 防止模块边界半吊子化，减少后续跨模块循环或隐式包可见性问题。 |
| **P3（收口验收）** | **基线测试与真机验收** | 所有代码调整完成后统一跑一次全量 `:app:testDebugUnitTest` + `checkNexoBaseline`，并在 ARM64 真机继续 Linux 双模与工具链实测验收。 | 避免每改一个小文件都全量编译浪费时间与算力。 |

### 4.2 哪些明确不需要拆（建议保持现状）

1. **不要继续新增 `ui-*` 子模块，也不要硬拆 `ui/screens/*` 的 25 个页面目录**
   - 现有 `:ui-metrics`（57 行）、`:ui-plugins`（460 行）、`:ui-capabilities`（577 行）已证明：UI 页面高度依赖全局主题、导航和宿主状态，强行独立 Gradle 模块只会堆出大量接口胶水层，显著拖慢 Gradle 配置与编译速度。
   - `home`、`backup`、`artwork`、`enhance`、`permissions`、`characters`、`projects`、`prompt`、`meeting`、`a2a` 等均应留在 `:app` 内按目录组织即可，依赖隔离已通过 `app/application` 门面 + `CheckNexoArchitecture` 守住。
2. **不要拆 `data`（Room 数据库 / Repository / DataStore）和 `application` 门面**
   - 这是宿主应用的数据装配与持久化总入口，跨模块拆 Room 会把 `@Database` 实体、Migration 和 DAO 版本控制复杂化，收益极低。
3. **不要拆 `hook`、`systemizer`、`config`、`core`**
   - 强绑定宿主机型、进程初始化与全局配置，职责清晰且变化相对收敛，留在 `:app` 最合适。
4. **不要拆 `fork/*` 的中小型业务（`diagnostics`、`files`、`projects`、`conversations`、`learning`）以及 `agent/{auth,roleplay,social,learning,context,dsh,web}`**
   - 体量小或与主运行时强绑定，拆出独立模块属于过度设计，维护成本高于收益。

---

## 五、执行纪律（面向后续迭代）

1. 任何新增页面或状态读取，必须继续遵守 **`UI -> application 门面 -> 底层实现`**，禁止在 `app/ui` 中直连数据库或 DAO。
2. 新增工具尽量按职责独立为小型 Handler，不再往 `AgentLocalTools.kt` 堆砌业务逻辑。
3. 未经用户同意，不调整 UI 视觉布局、不做 Git 状态变更提交。
