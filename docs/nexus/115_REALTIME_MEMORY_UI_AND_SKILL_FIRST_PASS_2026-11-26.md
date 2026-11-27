# Nexo 实时分层记忆与自学 Skill · 第一版

## 接手位置

- `F:\NEXO\NEXO_WORK_20261125` 是本轮唯一工作目录。不是 Git 工作树；没有改原备份，没有推送。产品名 Nexo，包名 `io.github.zhh_lgtm.nexo`。
- 本轮只改「记忆与自学习」及其自学 Skill 界面，不改能力中心、角色或全局主题。

## 已接通

- `agent/memory/StructuredMemoryTools.kt` → `MemoryReviewRepository.writeActive`：当前对话的 `memory_write` 直接写 SQLite 有效条目，不走候审。按作用域区分个人、项目、工作、知识与经验（含绘画）；更新保留旧版、不双写 `MEMORY.md`。显式记忆捷径和自然语气下的模型工具调用均保留，工具仍受 Runtime 权限与会话范围约束。
- `ui/screens/memory/MemoryReviewScreen.kt`：分层速览、独立详情、编辑、完整笔记；Markdown 单独导入/导出，导入中同主题冲突跳过。齿轮只有记忆活动（写入、调用、归档日历）和自动记忆与学习设置。人格与 Skill 都是独立入口；没有「小满」人格项。
- `agent/skill/SkillEvolution.kt` + `ui/screens/skills/MemorySkillEvolutionScreen.kt`：任务后复盘；先匹配实际读过的同范围 Skill，再匹配同类候选，否则新建；验证、自动发布、版本和试用回退；保留用户锁定与文件修订保护。

## 尚未对齐

- Hermes 对照基线 `873e50b59c7abb34ea9b91ee55c56edd44fe4898` 的 `agent/background_review.py` 和 `tools/skill_manager_tool.py`。目前是 Nexo 的受控文本复盘与证据验证，尚未 1:1 复刻 Hermes 的维护工具协议、既有 Skill 范围和配套文件编辑。不要把合规保护误删为所谓的 1:1。
- 记忆活动不是完整任务事件账本；未重构为完整 L0–L3 检索，也没有另改备份/恢复入口。

## 验证

- `realtime-dev-test.log`：专项测试、`:agent-memory:test`、`:checkNexoArchitecture` 与 `:app:assembleDebug` 成功。模拟模型测试验证首轮工具写入、后续对话读取与作用域隔离；经典、清透与窄屏大字离屏检查在 `app/build/reports/memory-learning-ui`。未调用真机配置的模型或写入用户真实记忆。
- 2026-11-26 已原位安装到 OPPO PHY110：`0.7.23-debug+20261126.01`（`2026112601`）。先核对包名、新旧签名和版本，再 `adb install -r`，装后确认版本；无清数据、无降级。
