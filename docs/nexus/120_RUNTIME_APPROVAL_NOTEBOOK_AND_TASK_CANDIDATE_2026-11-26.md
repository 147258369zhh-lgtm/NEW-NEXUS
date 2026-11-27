# Nexo Runtime、审批与非生图专项：审计摘录与候选交接（2026-11-26）

## 基线和证据范围

- `git ls-remote` 核对公开 main：`85bed31b5502ef4b278e7ba950fb241629e56305`。通过 `F:\ANT\NEW-NEXUS` 中该确切对象进行只读源文件抽查；编译/测试基线是 `F:\NEXO\NEXO_WORK_20261125`（独立完整工作树，无 `.git`），不是公开 main 镜像。公开版本中的 `GoalPlanNotepadStore.kt`、`NexoExecutionGate.kt` 与本地对应文件在本次抽查时 Git 对象哈希一致。未改备份、旧 Eta、公开仓库或生图/改图/图库。
- 本文是主链路抽查及本批交接，并非所有入口、权限规则和 Android 生命周期的全量完成报告。代码、自动化、真实设备和真实账号分别记账。

## 核心调用链

| 阶段 | 本地代码所有者与边界 |
| --- | --- |
| 入口、入队和准入 | `AgentAppState` 发起会话请求；`AgentRuntimeClient` 发送 `MSG_START_RUN`；`AgentRuntimeService.submitStartRun → dispatchRuntimeIngress/ingestRunRequest → startRun/admitRun → executePreparedRun/executeRun`。入口来源、运行占槽、终态等由代码处理。 |
| 模式与权限 | `NexoRunMapper.mode` 区分 CHAT/PLAN/GOAL/TASK，以及会议与 A2A。`AgentRuntimePolicy.constrain` 取本机权限和请求配置交集；`AgentRuntimeRunExecutor.execute` 构造 `RunPolicySnapshot`、所有者工作流和预算；`AgentRunController` 保持取消、暂停和审批生命周期。 |
| 计划与模型 | `WorkflowRunPolicy.beginModelRound/allows` 强制阶段/效果限定；`GoalPlanNotepadStore.checklistManage` 校验依赖、版本、归属和完成证据。模型经 `AgentModelClient` / `AgentLoop.run` 选择步骤、调工具、继续对话。`workflowModeInstruction` 仍负责引导模型报步骤状态；不是调度器。 |
| 工具权限和审批 | `AgentRuntimeRunExecutor.authorizeToolCall → NexoExecutionGate.authorize → ApprovalRules / NexoAppControlConfirmation.awaitApproval → RunApprovalSession.review → ApprovalReviewRouter / IndependentApprovalReviewer → NexoAppControlConfirmationHost`。门控校验登记、参数、Run 允许范围、工作流和账号/宿主条件。`AgentLoop.executeWithInvocation` 进入路由；`executeRoutedToolCall` 调工作流或具体本机/外部宿主。Connector、应用控制、插件钩子及预算还有内部审批，不能只凭主链认为全入口已覆盖。 |
| 继续、暂停与恢复 | `UserDecisionBarrier.isolate` 处理需要用户补充的调用，不等同于授权；`WorkflowRunPolicy.observe/evidenceRef/completionReferences` 接收工具证据，`incompleteOutcome` 防假完成。`WorkflowContinuationCheck.verify`、`WorkflowStepRecovery.adopt` 与 `NexoExecutionStore.requireGoalEditSettled` 约束特定恢复。外部效果未确认时不能盲重放。 |
| 记录和关闭 | `AgentRuntimeRunExecutor.acceptEvent` 接受运行事件；`AgentRunCheckpointRecorder.accept/seal` 保存续接数据；`NexoExecutionRecorder.record/approvalChanged/saveCheckpoint/finish` 把工具、审批及终态投到 Ledger。现有测试验证部分异常和关联，不证明所有宿主在任意崩溃点都一致。 |

## 已确认的发现和本批修改

| 优先级 | 证据/问题 | 本批 |
| --- | --- | --- |
| P0 | `ApprovalLearningStore.recordLocalUserDecision` 老逻辑增加批准次数却保留活动拒绝计数；`ApprovalReviewRouter.review` 先读拒绝标记。 | 同范围新人工批准清当前拒绝阻塞，重置为一条新证据，不恢复拒绝前的正证据、不波及其他范围；拒绝审计历史保留，不授予长期放行。同范围撤销、历史保留有定向用例。 |
| P0 | `NexoAppControlConfirmation.awaitApproval` 老逻辑接受独立模型的 `allow`，即便没有明确授权凭据。`IndependentApprovalReviewer.review` 把多种错误混成一条原因。 | 对已经被策略送进审批的动作，模型单独 `allow` 不能放行；既有事先明确、绑定调用的授权路径不动。超时、连接失败、响应无效、未完成、拒绝/不确定分开；人工弹窗用固定原因，不透传模型生成的敏感文案。保守行为可能让无明确授权的高风险请求增加人工确认；不是“智能审批已经提效”。 |
| P0 | `RunPolicySnapshot.toJson` 过去只保存建 Run 时的模式；进程内观测到的收紧未单独保存。 | 新增 `effective_mode`，恢复时套用最严约束；保留 `mode` 的原始语义和全局修订号门控。有序列化/恢复用例。还不是审批 UI 全局设置与有效模式的完整对齐。 |
| P1 | `AgentTaskCoordinator` 终态回执已落盘，数据库终态事务若暂时失败，只能等租约过期。在此窗口任务可停留 `RUNNING`。 | 同一有效租约下按匹配回执再提交一次终态，不重新执行任务；仍失败、不匹配或租约已失效时保留原恢复机制。`AgentTaskDatabaseTest` 覆盖成功与失败回执、两次事务失败退回原恢复。 |
| 产品 | 记忆预览和编辑分离，时间线以卡片堆叠。 | `MemoryNotebookPage.kt` 单正文框、原位切换；`MemoryLayerPresentation.kt` 按真实日期和时间绘制左轨节点、导入导出归 `…`；`MemoryReviewScreen.kt` 锁定编辑范围。未改变分层存储，未启用旧 MEMORY.md。 |
| 产品 | `EtaMailConnection.finishOutlookAuthorization` 原先轮询取得 grant 就保存，未先证实所填地址对应可用邮箱。 | 取得 grant 后先用严格 XOAUTH2 打开指定 INBOX 的只读连接；验证与取消检查通过才保存。替换账号失败不覆盖已存连接。Mock HTTP + 替身 IMAP 验证用例不代表 Microsoft 实账号通过。 |

## 暂未完成或未验证

1. **P0**：全工具逐项效果清单和统一门控证明、可撤销的任务/资源/限时授权、有效范围覆盖和低风险自动放行对照。现有 `ActionScope.key` 仍以精确参数摘要为主；不把旧学习记录当新授权。不新增无限制授权。
2. **PLAN**：结构化、带依赖和持久状态，步骤启动/收尾仍依赖模型调用；`checklistManage` 限同一时刻一个运行步骤，不是完整独立调度器或并行 DAG。**GOAL 暂归 B**：有持久化、状态及前台推进/受门控显式续接；现有定时任务 worker 不能证明所有 Goal 独立后台推进。进程杀死、休眠、重启、网络恢复、可靠外部副作用结算尚需端到端证据。TASK 是调度、插件、子代理等 Run 类型，不能把它等同 GOAL。
3. **审批 P1/P2**：队列仍是全局串行确认、有限排队；尚未实现分任务管理、多选授权 UI、授权中心、完整计划编辑/目标进度/审计 UI。
4. **连接器**：保留 185 目录及图标，没有 185 项真实业务验证。没有实现把任意网站内置浏览器登录态换成 API 凭据；不提取 Cookie、验证码，不复用 Eta 客户端身份。腾讯会议无手填 Token 的正式登录回传仍缺获准客户端流程及实账号证据；Outlook 仍用系统浏览器设备码及有效 Client ID；115/123、QQ/163 尚无统一免填方案。参考 `117_ETA_CONNECTORS_AND_DETAIL_POLISH_2026-11-26.md` / `119_NON_IMAGE_PLAN_AND_DELIVERY_2026-11-26.md`，不把历史记录当本次实测。
5. **其他**：Skill 预算例真实跨会话学习/复用/纠正、在线发现和剩余 UI、Linux / 浏览器能力与 OPPO 运行、浮窗/虚拟屏/插件/标题/资源设置完整验收未结项。未把任何 Frida 或 APK 分析兼容性视为新的突破，也未做攻击或绕过操作。

## 构建、测试和 APK

- 最新候选 `.12`：`C:\Users\29136\Desktop\Nexo-v0.7.23-debug+20261126.12.apk`，构建原件 `F:\NEXO\NEXO_WORK_20261125\app\build\outputs\apk\debug\Nexo-v0.7.23-debug+20261126.12.apk`。包名 `io.github.zhh_lgtm.nexo`，versionCode `2026112612`，ARM64。桌面/原件 SHA-256 `5F576DEBCE99AC317077196C6C0F3E63E46BE716D9E80172550B92D9DA5DB6B8`。签名及 16 KiB 对齐已通过；保留上一候选，不覆盖。
- `checkNexoArchitecture`、`:app:assembleDebug` 通过；127 项定向测试（app 123 + approval 4），0 失败、0 跳过。跑过审批等待和 Ledger ID 对应、独立审核模拟允许仍须本地批准、权限快照收紧后恢复、终态补记不重放、GoalPlan、Checkpoint、OAuth、Outlook、115/123 协议、SkillEvolution 定向回归。构建日志 `F:\NEXO\NEXO_WORK_20261125\pass-12-verify.log`；XML 在对应模块的 `build/test-results/testDebugUnitTest`。记忆 UI 此轮仅集成编译，未以真机截图或手动操作验收。
- 定向 Ledger 证据：`NexoApprovalLifecycleTest.visibleApprovalSharesItsIdWithDurableWaitAndLiveSnapshot` 检查 `APPROVAL_REQUIRED → WAITING_AUTH → APPROVAL_RESOLVED` 同一 item ID；`failedWaitRecordPreventsTheConfirmationUIFromOpening` 注入 SQLite 失败验证不会打开确认界面。这是 Robolectric / 测试夹具证据，不是真机记录。
- 本轮无在线 ADB 设备；已发现的 ARM64 AVD 是 API 29/30，低于 app `minSdk=33`，现有 API 34 AVD 是 x86_64。未安装、未清数据、未改 Eta。上面 P0/P1/P2 未完成项依旧未结项。

## 改动文件

- `agent-approval/src/main`: `ApprovalReview.kt`、`ApprovalReviewRouter.kt`、`RunPolicySnapshot.kt`；测试 `ApprovalBoundaryTest.kt`。
- `app/src/main`: `ApprovalLearningStore.kt`、`IndependentApprovalReviewer.kt`、`NexoAppControlConfirmation.kt`、`AgentRuntimeRunExecutor.kt`、`AgentTaskCoordinator.kt`、`EtaMailConnection.kt`、`EtaMailSetupScreen.kt`、`MemoryNotebookPage.kt`、`MemoryLayerPresentation.kt`、`MemoryReviewScreen.kt`。
- `app/src/test`: `LocalApprovalEvidenceTest.kt`、`NexoApprovalLifecycleTest.kt`、`AgentTaskDatabaseTest.kt`、`OutlookDeviceAuthorizationTest.kt`；`app/build.gradle.kts` 只推进 APK versionCode。
