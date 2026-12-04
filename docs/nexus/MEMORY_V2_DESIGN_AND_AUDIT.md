# Nexo Memory 2.0：源码审计、开源取舍与架构设计基线

- **作者**：Antigravity
- **日期**：2026-12-02
- **实施范围**：基于 Nexo 当前仓库（`:agent-memory` + `LearningDatabase` v6 + `app/.../agent/memory` + `ui/screens/memory`）的渐进式升级与黑曜石关系图谱交互

---

## 一、现有记忆系统源码审计（现状与 5 个核心瓶颈）

### 1.1 已有可复用底座
- **契约与混合检索框架**：`:agent-memory`（零 Android/Room/UI 依赖）已落地 `MemoryLayer` / `AgentMemoryScope` / `MemoryHybridRetriever`（含 `MemorySemanticScorer` 插槽）与 `TaskMemorySelector`（按 `contextWindow / 24` 控制预算，并将超预算条目标题压缩为 `headingIndex`）。
- **结构化 SQLite 存储**：`LearningDatabase`（`nexo_learning.db` v6）承载 `memory_entries`、`memory_jobs`、`memory_search_tokens` 与 `fork/learning` 规则、演化表（`skill_experiences` / `skill_recipes`）。
- **写入校验与版本覆盖链**：`MemoryReviewRepository` 已支持 `fingerprint` 去重、同 `topic` 新版写入时将旧版置为 `superseded` 并记录 `supersedes`、`confidence` 防低置信度覆盖，以及 `MemoryPromptUsage` 确认下发回执（`nexo_memory_prompt_usage.db`）。

### 1.2 真实代码中的 5 个主要瓶颈
1. **自动记忆提取在非本地模型场景下停摆**：`MemoryMaintenanceWorker.kt` 强行要求 `takeIf { it.isEmbeddedLocalTextModel() }`，未配置本机嵌入式模型时永远等待；同时 `MemoryAutomationCapture.capture` 仅直接消费显式命令和固定“确认结论”短语，普通高价值对话缺乏低噪声批量入队。
2. **语义检索插槽未接通**：`MemoryHybridRetriever` 的 `MemorySemanticScorer` 未绑定真实实现，检索默认降级为 2-gram 字面关键词排序，同义问法易漏检。
3. **跨项目知识完全孤岛化**：`TaskMemorySelector` 与 `MemoryReviewRepository.forPrompt` 按 `scope in allowedScopes` 硬切，缺乏轻量实体关系索引，无法做到 `Nexus → 本地模型 → AMD 推理 → Strata` 式的 1 跳跨项目联想。
4. **层级与领域混为一维 `layer`**：`MemoryLayer` 将 `CORE / LONG_TERM / WORKING`（生命层级）与 `PROJECT / TASK`（归属领域）混在同一枚举内，`StructuredMemoryTools` 需做强行映射。
5. **缺访问衰减/晋升与 Mem0 式新旧决策**：仅有固定天数 `expiresAt`，缺少 `accessCount / lastAccessedAt` 驱动的热度排序、自动晋升与淘汰，且缺少“先召回 Top-K 旧记忆，再单次决策 `ADD / UPDATE / INVALIDATE / NOOP`”的防重复冲突机制。

---

## 二、开源项目技术取舍结论

| 项目 | 核心机制 | 取舍决策 | 落地方式 |
|---|---|---|---|
| **Letta / MemGPT** | Core 驻留 + 目录按需分页加载 | **核心采用** | 保留 `L0_CORE` 预算常驻 + `headingIndex` + `memory_search` 按需回溯 `L4` |
| **Mem0** | 先召回相似旧记忆，单次 LLM 决策 `ADD/UPDATE/INVALIDATE/NOOP` | **核心采用** | 升级 `MemoryAutomaticExtractor`，减少重复条数与静默冲突 |
| **Graphiti / Zep** | 双时间轴 (`validFrom/validTo`) 与实体关系图 | **轻量化采用** | 不引入 Neo4j；SQLite 新增 `memory_entities` / `memory_edges` 做 1 跳扩展 + 黑曜石图谱 |
| **Hindsight** | 重要性 × 频次 × 新鲜度评分与经验提炼 Skill | **核心采用** | 纯本地 0-token 生命周期打分公式 + `MemorySkillBridge` 推荐创建 Skill |
| **Cognee / MemOS** | 重型 Python 服务端图谱/OS 编排 | **不引入依赖** | 借鉴流水线解耦思想，保持 Android 原生 SQLite 零服务端进程 |
| **Agent Memory Lab / Awesome Agentic Memory** | 多维基准评测体系 | **参考评测标准** | 转化为 `MemoryV2BenchmarkTest` 10 项真实 SQLite 自动化测试 |

---

## 三、Nexus Memory 2.0 双维度架构与职责边界

### 3.1 维度 A（层级）× 维度 B（领域）
- **层级 `MemoryTier`**：`L0_CORE`（核心约束/身份，高优常驻）→ `L1_LONG_TERM`（稳定习惯与结构知识）→ `L2_SPECIALIZED`（项目/专项约定）→ `L3_EVENT`（带时间戳的关键事件/决策）→ **`L4` 原始档案不复制副本**，通过 `sourceRef` 指向对话/执行账本按需回溯。
- **领域 `MemoryDomain`**：`USER`、`PROJECT`、`KNOWLEDGE`、`EXPERIENCE`、`EVENT`、`TASK`。
- **与旧字段兼容**：保留原有 `layer` 字符串与读写契约，`MemoryEntry` 新增字段均有默认值与动态解析，老数据零损失平滑映射。

### 3.2 三模块职责切分
- **Event Ledger**：记录工具调用与客观运行事件；
- **Checkpoint**：记录多步任务中断现场与精确恢复点；
- **Memory 2.0**：记录值得跨轮次/跨任务复用的认知、决策、实体关联与有效时间窗；
- **Skill**：仅承接经过多次验证、用户确认发布的可执行流程（`MemorySkillBridge` 负责把高频经验推荐为 Skill 草案，绝不自动绕过人工确认）。

---

## 四、SQLite 演进（`nexo_learning.db` v6 → v7）与黑曜石关系图谱

- **`memory_entries` 无损扩展列**：`tier`、`domain`、`importance`、`stability`、`accessCount`、`lastAccessedAt`、`validFrom`、`validTo`、`sourceRef`（全部 `ALTER TABLE ADD COLUMN` 默认值兼容，不改写旧行原有语义）。
- **新增 3 张独立表**：
  - `memory_entities`（规范化实体名、展示名、类型、作用域、更新时间）；
  - `memory_edges`（源实体、目标实体、关系标签、权重、外键级联绑定 `entryId`）；
  - `memory_embeddings`（Int8 标量量化向量 `ByteArray` 与模型标识，外键级联绑定 `entryId`）。
- **Memory Router 上下文组装**：`TaskMemoryContextLoader` 统一调用 `MemoryRouter.route`，融合词法 + 可选 `SqliteEmbeddingSemanticScorer` + 生命周期热度 + 1 跳跨项目实体桥接（明确降权 `0.72x` 并标注来源项目，防止无关污染）。
- **黑曜石式关系图谱 UI**：UI 层仅通过 `application/memory/MemoryGraphReads` 门面读数据（严守不直连 DAO 门禁），提供力导向布局、缩放/平移/节点拖拽、聚焦聚光灯与 1/2 跳局部图谱模式、搜索定位及底栏邻接跳转。

---

## 五、10 项自动化验收基准

由 `MemoryV2CoreTest`、`LearningMigrationTest` 与 `MemoryV2BenchmarkTest` 真实运行验证：
1. 长期记忆召回（多轮干扰后准确定位）
2. 项目严格隔离（不串台无关项目记忆）
3. 记忆冲突更新与 `validTo` / `superseded` 历史保留
4. 重复写入去重与 `NOOP` 判定
5. 跨项目 1 跳实体桥接联想（`Nexus → 本地模型 → AMD 推理 → Strata`）
6. 历史版本链与 `L4` `sourceRef` 按需回溯
7. Checkpoint 与 Memory 协同无职责重叠
8. 高频经验自动晋升与 `Skill` 推荐桥接
9. Token 预算受控率（对比全量拼接）
10. 断网纯本地写入、检索、图谱构建与生命周期整理
