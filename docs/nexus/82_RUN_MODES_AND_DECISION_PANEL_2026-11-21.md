# Nexo · 运行模式与任务选择面板交付 · 2026-11-21

## 交付口径

- 普通会话：不强制清单，也不因普通回复自动接力。关键决策等待用户回答后，才让模型依据答案重新发出动作。
- 计划会话：只读调研 → 此次运行的会话清单 → 依赖满足的当前步骤 → 执行与验收 → 标记完成。明确要求先审阅时，草案不解锁写入。继续清单保留已完成项；未结算项先核对再做。
- 持久目标：同一运行、同一预算内继续，不以一段进度回复结束。已有目标不自动启动；等待决定、无可确认进展、预算用尽或手动停止时保留状态。完成要求进入验收、引用当前目标版本的真实工具回执；回执机制不能自行理解任意验收条件的业务语义。
- 选择面板：与审批独立。收到问题的同批其他调用均记录为未执行，避免后续动作基于未确认的选择。答复后模型重新选择下一步；「稍后回答」收起面板，不提交选项、不批准动作。活跃请求默认等待 5 分钟，超时不自动选择。恢复的请求只有在原上下文可靠且没有未结算副作用时才能继续，否则仅核对和说明。
- 界面限已授权的模式菜单、会话进度卡、会话/会议室选择面板及复开入口。不引入「项目」。

## 接手入口

- 执行与证据：`agent/workflow/WorkflowRunPolicy.kt`、`GoalPlanNotepadStore.kt`、`WorkflowToolExecutor.kt`、`agent/capability/NexoExecutionGate.kt`。
- 自动接力与选择顺序：`agent/model/AgentLoop.kt`、`UserDecisionBarrier.kt`；选择状态与中断恢复：`agent/runtime/RunUserInput.kt`、`RecoveredRunInputStore.kt`。
- 前端：`ui/components/NexoWorkflowStatusCard.kt`、`StructuredUserInputCard.kt`、`ui/screens/control/RunUserInputHost.kt`。入口在 `app/src/main/kotlin/io/github/mangi/nexo/` 下。

## 验证与边界

- 构建：`0.7.21-debug+20261121.7` / `2026112107`，包名 `io.github.zhh_lgtm.nexus`，ARM64，APK SHA-256 `CF1BA955532C840B52C43727632FE214116AB68E7860E9063DCA58709C3C1668`。
- 本轮离线运行 10 个定向测试类（69 个用例，零失败或跳过），包括当前清单门禁、审阅、回执、持续推进/无进展停止、选择之后才执行、取消与超时、预算和恢复协调。报告位于 `app/build/reports/tests/testDebugUnitTest/index.html`。
- ADB 核对前后包名、开发签名和版本码后原地覆盖安装，手机报告 `2026112107`，主 Activity 冷启动成功。不卸载、不清除数据。未向真实模型提交请求，未在真机跑完整计划、目标验收或选择面板交互。
- 下一步真机可用无外部副作用的会话测试：计划模式先执行两项会话内成果并核对勾选；再用「只给方案，先别执行」核对草案；最后让模型在两个排版方案间弹出选择，测试稍后、复开、填写与确认。持久目标和预算/恢复需要另做真机闭环；不承诺强停或重启后自动唤醒，也未实现跨手动新运行累计原目标的预算消耗。
