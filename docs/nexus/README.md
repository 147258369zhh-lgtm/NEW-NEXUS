# Nexo 大改计划包

本目录承接 `ARCHITECTURE_OVERHAUL_MASTER_PLAN_2026-11-10.md`，把大改拆成可以直接执行和验收的文档。

## 2026-11-23 最新交接

- [步骤续跑、索引与 Skill 进化交付](103_WORKFLOW_CHECKPOINTS_AND_SKILL_ROLLOUT_2026-11-23.md)：本次桌面 APK、回归证据、续跑和发布边界。
- [Runtime 第三批：目标停稳保存与续跑对账](102_RUNTIME_GOAL_DRAIN_AND_CONTINUATION_2026-11-23.md)：会话停稳、入队保护、续跑前核对，以及待补的检查点与索引。
- [Runtime 第二批：恢复、目标编辑与预算](101_RUNTIME_RECOVERY_GOAL_BUDGET_2026-11-23.md)：追问恢复防重、目标版本和预算边界。
- [计划、目标与 Skill 进化底座](100_WORKFLOW_AND_SKILL_FOUNDATION_2026-11-23.md)：工作流模式边界和 Skill 候选改进。

## 2026-11-22 交接

- [运行统计模块化试点](97_RUN_METRICS_MODULARIZATION_2026-11-22.md)：独立统计核心、接口、兼容边界与后续拆分顺序。

- [代码质量与性能整改回执](96_CODE_QUALITY_AND_PERFORMANCE_REMEDIATION_2026-11-22.md)：`.14` 已原地装机，逐项记录整改、证据和仍未验收的项目。
- [整改前源代码审计](95_CODE_QUALITY_AND_PERFORMANCE_AUDIT_2026-11-22.md)：Lint、会话、工程边界与性能瓶颈判断。

## 2026-11-21 交接

- [会话、语音和服务连接](77_COMPOSER_VOICE_AND_CONNECTIONS_2026-11-21.md)：底栏、共用语音、账号只填一次、图片策略和真机验收状态。
- [真机帧统计与第一批凭据复用](76_PHONE_PERF_AND_SHARED_CREDENTIALS_2026-11-21.md)：上一安装版的手机初查基线。
- [Vertex AI 与每任务静默运行](75_VERTEX_AND_QUIET_AUTOMATION_2026-11-21.md)：Gemini 增加 Vertex 通道，自动任务进度逐任务可静默。
- [Eta 更新、生图与旧名清理](74_ETA_IMAGE_AND_COMPATIBILITY_2026-11-21.md)：六路生图、旧名兼容以及上游对照基线。

## 2026-11-18 交接

- [原生公式、会话分层与质量基线](73_NATIVE_MATH_AND_ARCHITECTURE_BASELINE_2026-11-18.md)：RaTeX、会话持久化边界、本地模型取消恢复及验证证据。
- [Eta 近期更新适配与源码相似度](72_ETA_UPDATES_AND_SOURCE_COMPARISON_2026-11-18.md)：前一批功能适配、比较口径和相似度数据。
- [本地模型与记忆核查](66_LOCAL_MODEL_MEMORY_AUDIT_2026-11-18.md)：0.7.16 已覆盖安装；真实 MiniCPM 推理、首字速度限制、记忆积压与统计修复、72 项定向测试证据。
- [记事本第一版提案（已批准）](67_记事本改造方案_待审阅_2026-11-18.md)：保留当时品牌笔记调研与审阅原稿，最新需求看 70。
- [第一版记事本实施与安装](68_NOTEBOOK_IMPLEMENTATION_2026-11-18.md)：历史 0.7.17 实施与验证记录。
- [Nexo 产品与源码命名统一](69_NEXO_SOURCE_RENAME_2026-11-18.md)：0.7.18 产物、兼容边界、322 项定向通过与全量测试尚有失败；未操作手机。
- [语音优先的第二版记事本方案](70_NOTEBOOK_VOICE_FIRST_DESIGN_2026-11-18.md)：保留审阅稿与验收目标。
- [第二版记事本实施与交付](71_NOTEBOOK_VOICE_FIRST_DELIVERY_2026-11-18.md)：0.7.19 已打包并放桌面，36 项定向测试通过；真机由用户自行测试。
- [首页静置 GPU 闪退修复](65_STARTUP_GPU_CRASH_FIX_2026-11-17.md)：驱动退出根因、CPU 回退与前一轮界面执行阶段优化。

## v6 正式执行入口

> [Nexus v6 正式执行计划（2026-11-12）](31_V6_EXECUTION_PLAN_2026-11-12.md)：唯一执行清单，包含 D01-D14 依赖与验收、当前状态、发布顺序和下一步。

> [NEXA UI Foundation v1.2（2026-11-14）](35_UI_FOUNDATION_SYSTEM_2026-11-14.md)：组件级视觉与交互基础评审稿，把 146 条输入调用收敛为 10 个角色、23 个搜索入口、401 个按钮调用收敛为 10 个动作角色，并规定 Material Symbols Rounded SVG、裸图标、ColorOS 17 派生材质与最终“经典 / 液晶玻璃”双皮肤；附可交互 HTML、PDF 和 JSON 令牌。本轮只做设计基础，没有修改应用代码。

## 当前基线

> 当前执行计划：[基于 ETA 复用与正式包交付 R1–R8](30_ETA_REUSE_DELIVERY_PLAN_2026-11-11.md)。由用户承担真机和长期验收，助手完成实际接线、最小必要验证和正式签名桌面交付；旧阶段文档保留历史证据。

> 最新子批次：[总模型请求额度与费用回执](29_MODEL_REQUEST_BUDGET_2026-11-11.md)；前一批为[软预算确认与当前 Goal 限额](28_SOFT_BUDGET_AND_LIVE_GOAL_LIMITS_2026-11-11.md)。正式恢复权尚未切换。

> N1 最新实装与完整测试证据：[23_CANONICAL_EXECUTION_STORE_2026-11-10.md](23_CANONICAL_EXECUTION_STORE_2026-11-10.md)。它仍是局部 L2 证据，不代表恢复接管或真机验收通过。

> 最新实施入口：[Runtime 原始审计与复核](20_RUNTIME_AUDIT_2026-11-10.md) → [N0–N9 实装计划](21_REAL_INTEGRATION_PLAN_2026-11-10.md) → [当前证据与剩余工作](22_IMPLEMENTATION_PROGRESS_2026-11-10.md)。旧阶段说明保留为历史记录，实际生产接线与验收状态以最新证据为准。

- 源码来源：Eta 4.11.8，提交 `8f005e3`。
- 当前产品：Nexo（旧方案文件保留当时用名）。
- Nexo 与旧 Eta 使用不同安装身份，可以并存。
- 不进行常规上游同步。
- 阶段 0 已建立新的源码身份和无依赖契约模块；没有执行 Git 提交或推送。

## 文档顺序

1. [00_PROGRAM_CHARTER.md](00_PROGRAM_CHARTER.md)：产品目标、不可破坏约束和决策记录。
2. [01_BASELINE_INVENTORY.md](01_BASELINE_INVENTORY.md)：当前源码、服务、数据库和依赖风险。
3. [02_CORE_CONTRACTS.md](02_CORE_CONTRACTS.md)：必须先冻结的数据模型和接口。
4. [03_SEQUENCED_ROADMAP.md](03_SEQUENCED_ROADMAP.md)：按依赖排序的阶段、门禁和交付物。
5. [04_PHASE0_WORK_BREAKDOWN.md](04_PHASE0_WORK_BREAKDOWN.md)：阶段 0 的可执行任务、依赖与验收。
6. [05_BASELINE_DEPENDENCY_MATRIX.md](05_BASELINE_DEPENDENCY_MATRIX.md)：现有包依赖实测与解耦顺序。
7. [06_PHASE1_SHADOW_EVENT_LEDGER.md](06_PHASE1_SHADOW_EVENT_LEDGER.md)：阶段 1 影子事件账本实施设计。
8. [07_ENTRYPOINT_AND_RUN_SOURCE_MAP.md](07_ENTRYPOINT_AND_RUN_SOURCE_MAP.md)：普通会话、会议、子 Agent、A2A、定时任务的统一 RunSource 映射。
9. [08_DATABASE_OWNERSHIP.md](08_DATABASE_OWNERSHIP.md)：数据库、跨库关系与迁移写入边界。
10. [09_PROCESS_AND_SERVICE_BOUNDARIES.md](09_PROCESS_AND_SERVICE_BOUNDARIES.md)：Android 进程、前台服务和后台恢复规则。
11. [10_PHASE0_ACCEPTANCE.md](10_PHASE0_ACCEPTANCE.md)：阶段 0 证据、完成项与遗留项。
12. [schemas/nexus-migration-v1.schema.json](schemas/nexus-migration-v1.schema.json)：旧 Eta 到 Nexus 的迁移清单 schema。
13. `07_BASELINE_IMPORTS.csv`：3315 条逐文件 import 审计。
14. [11_PHASE2_APPLICATION_BOUNDARIES.md](11_PHASE2_APPLICATION_BOUNDARIES.md)：Application API、启动隔离与阶段 2 当前边界。
15. [12_PHASE3_CAPABILITY_AND_SETTINGS.md](12_PHASE3_CAPABILITY_AND_SETTINGS.md)：能力目录、工具授权和 Settings Control Plane 启动批次。
16. [13_PHASE4_GOAL_PLAN_NOTEPAD.md](13_PHASE4_GOAL_PLAN_NOTEPAD.md)：Goal、Plan 与会话记事本状态和工具。
17. [14_PHASE5_HOST_AND_ARTIFACTS.md](14_PHASE5_HOST_AND_ARTIFACTS.md)：HostTransport、DSH Slot、A2A/MCP/Linux 与 Artifact Ledger。
18. [15_PHASE6_PRESENTATION_AND_UI.md](15_PHASE6_PRESENTATION_AND_UI.md)：ContentPart 与 Classic/Omni Presentation Profile。
19. [16_PHASE1_SHADOW_LEDGER_IMPLEMENTED.md](16_PHASE1_SHADOW_LEDGER_IMPLEMENTED.md)：非阻塞影子执行账本。
20. [17_PHASE7_8_VOICE_MIGRATION_RELEASE.md](17_PHASE7_8_VOICE_MIGRATION_RELEASE.md)：语音状态机、资源优先级和迁移校验。
21. [18_GAP_CLOSURE_2026-11-10.md](18_GAP_CLOSURE_2026-11-10.md)：本轮计划差距收口、构建证据与外部门禁。
22. [19_LOCAL_GAP_CONTINUATION_2026-11-10.md](19_LOCAL_GAP_CONTINUATION_2026-11-10.md)：迁移向导、字体、设置回滚、结构化渲染、DSH 清单预检和模块债务继续收口。
23. [../NEXUS_PROJECT_HANDOFF.md](../NEXUS_PROJECT_HANDOFF.md)：ETA → Nexus 完整开发档案、全局注意事项、当前进度和后续入口。

## 当前进度

- 阶段 0A 身份与并存安装规则：已完成并通过身份检查。
- 阶段 0B 核心契约与依赖门禁：已完成并通过编译及 Release 构建。
- 阶段 0 工程检查、入口、数据所有权、进程边界和迁移 schema：已完成。
- 阶段 1 影子账本设计：已完成。
- 阶段 1 Runtime 接入：已完成非阻塞影子接入、retention 和 Timeline Reader；尚未切换到恢复主事实源。
- 阶段 2 启动批次：Application API、Runtime/UI 启动隔离、data/fork UI 反向依赖清零已完成。
- 阶段 3 第二批：主 Agent Loop 的本地与附加工具均已接入按需目录，ToolGrant 与 capability activation 校验生效；Settings 控制面适配完成。
- 阶段 4：Goal/Plan/Notepad 状态机、模式恢复、折叠卡、顶部抽屉、自动 revision 和 Agent 工具已接入；会议室原有受控拓扑保留。
- 阶段 5 首批：统一 HostTransport、DSH Slot 合同、Artifact Ledger 完成，Artifact Store 已迁出 UI。
- 阶段 6：Classic/Omni Presentation Profile 已通过 CompositionLocal 提供全 UI 树，ContentPart adapter 已覆盖主要内容类型。
- 阶段 1 首批：统一 Session 事件出口已接入影子 JSONL 账本，失败隔离且不保存正文。
- 阶段 7/8：VoiceStateMachine、资源优先级和 Migration Validator 已实现，canonical 语音状态已接现有协调器。
- Git 操作：未执行。

## 执行原则

- 阶段 0 不重构执行行为。
- 先建立事实源和依赖规则，再拆模块。
- 先做迁移与回滚，再切换数据库或 UI。
- 新包 Nexus 不复用旧 Eta 的安装目录或私有数据路径。
- 每个阶段单独验收，不等到全部完成后才发现架构偏差。
