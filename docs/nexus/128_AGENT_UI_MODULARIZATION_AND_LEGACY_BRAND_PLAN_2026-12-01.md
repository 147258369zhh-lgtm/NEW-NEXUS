# Nexo Agent/UI 模块化与旧品牌兼容清理计划

- 日期：2026-12-01
- 基线：`F:\NEXO\NEXO_WORK_20261125`，当前工作区含未提交修改，执行时须保留。
- 目标：将 Agent 与 UI 从 `:app` 中逐步拆成边界明确、可独立测试的 Gradle 模块；移除软件内对旧产品 ETA、NEXUS、NEXA 的品牌展示与仅为旧软件格式保留的兼容路径。
- 非目标：不重命名 Nexo；不更改 `applicationId=io.github.zhh_lgtm.nexo` 或 Android namespace；不重做 UI 外观；不改第三方运行时/库的上游品牌、许可证、学术/自然语言词义；不清理历史只读目录、历史交付文件或 Git 历史。

- 当前进度以文末「当前拆分与交付状态（2026-12-01）」为准；以下为启动时的基线和分批历史记录。

## 启动时的代码基线与问题

当前 `app/src/main/kotlin/io/github/mangi/nexo` 约 33.6 万行：Agent 子树约 14.75 万行、777 文件；UI 子树约 12.9 万行、424 文件。Agent 内部最大分区为 model 约 2.39 万行、runtime 1.65 万、terminal 1.19 万、voice 1.18 万、skill 0.90 万、tool 0.70 万。UI 最大分区为 screens 约 5.66 万行、components 3.39 万、app 1.43 万。超大入口包括 `AgentAppState.kt`、`AgentRuntimeService.kt`、`AgentLocalTools.kt`、`NexoAppControlRegistry.kt`、`AgentAppRoot.kt`。

现有模块已有 `:kernel-api`、`:application-api`、`:agent-run`、`:agent-memory`、`:agent-voice`、`:agent-approval`、`:tool-permissions`、`:plugin-runtime`、`:run-metrics`。`:app` 同时是 Android application、几乎全部 Agent 实现及 UI，模块声明与运行时职责不相称。初步依赖扫描发现 UI→Agent 约 681 条文件 import 关系，Agent→UI 约 36 条；现状存在 UI/实现反向耦合，因此不能直接把整个目录移动到两个模块。

生产源码已检出的旧身份/兼容点包括 Eta 备份格式、旧 MCP/Skill schema、`eta-a2a://`、NEXA invocation scheme、NEXUS workflow scheme、旧工具调用标签、`nexus_callback`、旧 package 版本文件及 Eta 命名的邮件/云盘/MCP 实现。它们有些是纯旧格式解码器，有些名称标记了仍在用的功能，必须逐项判定，不能仅凭字符串自动删目录。

## 执行原则与门禁

1. 每个阶段先留状态、基线编译/测试/产物信息；只改本阶段归属文件，不 reset/clean/stash，不覆盖工作树其它改动。
2. 先定依赖方向，再抽 Gradle 模块。禁止 Agent 实现反向依赖 UI；模块 API 只暴露稳定契约，Android/Compose/Room 实现留在正确 owner。
3. 模块迁移期间不改变产品流程、界面文案/布局/交互和数据行为。用户明确要求清理旧品牌标识，允许对应名称和旧格式入口改变；其它界面设计不得顺带变化。
4. 旧格式停止支持时，在代码和发行说明中列出受影响的导入/引用/包格式。当前用户数据保留与“删除旧 ETA 导入路径”分开：不得因去兼容而删数据库、清文件或做不可逆数据迁移。
5. 不为字符串扫描隐藏/混淆旧词；不通过重新命名第三方库、许可证或 Nexo 本身掩盖结果。使用用户批准的 case-insensitive 词边界扫描与明确 allowlist。
6. 每批跑模块局部测试、架构依赖门禁；最终跑 `checkNexoArchitecture`、全量或分批全量 `checkNexoBaseline`、release lint、Debug/Performance 构建和 APK 扫描。旧读路径删除后有对应回归证明拒绝；Nexo 新格式 round-trip 必须通过。

## 阶段 0：保护基线与建立清单

- 生成只读基线清单：HEAD、dirty/untracked 文件、模块图、每个 Agent/UI package 的引用者、资源所有者、manifest/Service/Activity/Provider 注册、测试归属、构建变体 APK 身份。
- 建立两张工作表：`Agent/UI 类型与文件迁移表`；`ETA/NEXUS/NEXA 字符串、键、scheme、schema、文件名及运行/存储影响表`。每项标记“产品可见文本 / 当前功能名称 / 旧格式解析 / 当前 persisted ID / 第三方或历史内容 / 误命中”。
- 对旧身份扫描采用完整单词与已知技术前缀两条规则；排除 KaTeX 等供应商压缩代码里的 `eta` 子串，排除 legacy 只读资料和历史文档。验证最终 APK 的 dex、resources、assets 与 manifest，不只扫描 Kotlin。
- 输出并审查边界图、旧格式行为矩阵；不改代码。

## 阶段 1：先建 Agent 分层，不搬 UI

### 1A 模型与协议层

- 评估新增 `:agent-model` Android library：优先迁移 provider HTTP/协议解析、请求/响应类型、retry/fallback、Reasoning 和可由模块持有的单测。
- 找出并抽离对 `AgentModelClient`、Runtime、AgentLoop、Prefs、Compose/UI 的反向调用。共享稳定 DTO 放 `:application-api`，纯算法留模块内；`ProviderClientFactory`/配置装配由 app/runtime 注入。
- 留一段适配 facade 保持既有 public/internal 调用点逐批迁移，不在一次提交里 rename 所有包。

### 1B Agent run/runtime 层

- 把主运行时按职责分成 Run API/协议、Orchestration、Android Service/IPC owner；区分 `:agent-run` 现有 runtime contracts 与 app 内具体 Agent Runtime 实现，不制造同名重复库。
- `AgentRuntimeService`、`AgentRuntimeRunExecutor`、`AgentLoop`、`AgentModelClient` 应分别指定唯一 owner。界面通过 application service/state facade 使用任务和事件，不直接触碰 service 私有状态。
- 恢复、审批、成本预算和事件结果必须继续沿同一 Run ID/请求 ID 流动。模块迁移期间保持 Wire schema 向前兼容。

### 1C 能力/工具层

- 盘点 `AgentLocalTools`、`NexoAppControlRegistry`、MCP/Plugin/Skill/terminal/browser/device tools 的共同依赖和副作用策略。
- 先抽 tool contract/effect/permission contract，再按执行宿主拆实现模块；不得形成一个新的 `:agent-all` 巨型模块或让插件实现依赖 app UI。
- 用户批准的权限、取消、待确认、幂等/未知结果语义不变。模块 API 不得扩权。

每个 Agent 子批次后更新模块 DAG 与迁移表，执行新增模块单测、原 app 回归及架构门禁；每批保持应用可组装。Agent 分层全部稳定后再进入 UI 模块迁移。

## 阶段 2：UI 按功能拆分

1. **Foundation：** 将共享 Compose theme、tokens、通用视觉组件规划至 `:ui-core`。先解决 component 对 app 状态/Agent 的引用，抽纯展示契约。
2. **低耦合 feature 先行：** 依扫描结果选择本地模型与服务商、统计、设置子页等，形成独立 Android library feature。Screen 接收 UI state 与 action interface，Repository/Agent 实现不再通过全局对象跨边界调用。
3. **中等耦合 feature：** 插件/能力中心、MCP、自动化/任务和本地终端。Android Activity/Service/Manifest 所有权清晰，导航注册由 app composition root 管理。
4. **最后迁聊天会话：** `AgentAppRoot`、`AgentAppState`、Conversation panes 和 chat composer 与模型、任务和语音高度耦合；先把 state holder 拆成 reducer/state interface，再迁 Compose feature。仅保留 UI 行为一致的重构；不顺带改布局、文案、材质、图标或交互。
5. `:app` 最终保留 application/manifest、进程和 service wiring、根导航、DI/composition root、全局 build config；feature 模块不得相互引用实现包。

## 阶段 3：旧品牌与兼容删除

### 3A 品牌/命名清理

- 去掉 APK 可见的 Eta/Nexus/Nexa 产品标题、帮助/反馈旧项目链接、页面/组件开发者命名、诊断标签和旧产品包名别名；将仍需工作的 Eta 命名邮件/云盘/MCP 实现重命名为中性服务/能力名称，保留功能和授权边界。
- 资源扫描检查默认、zh-Hans、zh-Hant、工具提示、通知、Widget、Xposed module description、首启信息和错误消息。`Nexo` 官方 ID/namespace/repository 需保持当前项目真实身份。
- 第三方 KaTeX 代码、第三方原生库、上游许可证、引用的外部产品及“eta”希腊/技术词义不属于旧软件品牌，不修改上游源码。

### 3B 移除纯旧格式运行兼容

- 分类别清理：备份 `eta-backup`/`eta-full-backup`；MCP/Skill `eta-*-v1` schema；A2A `eta-a2a://`；Nexa invocation IDs；Nexus workflow URI/package version record；旧 `_eta_` body fields、`<eta_tool_call>`；`nexus_callback`/`nexa_*` callbacks；Eta Linux diagnostic prefixes；旧语音 manifest 名。
- 当前规范统一到 Nexo v1 格式与中性 callback/API。所有 writer 只发新格式，reader 不再接受旧格式；拒绝要明确、无副作用。
- 作为明确 breaking change：旧 Eta 备份和旧格式外部引用不能再导入/解析。仅当它不是“兼容”的旧格式而是用户仍要用的当前能力时保留功能并去掉旧品牌命名。不得自动清除既有 Nexo 数据、数据库、安装配置或文件。
- `EtaConnectorCatalog` 引用公开第三方 Eta AI catalog 的许可/来源需审核；不能因为名字匹配就删除整个 connector 功能或伪称新来源。先确认它确属需要停止支持的 ETA 兼容内容，再决定从包体移除。

### 3C 仓库与发行清洁度

- 检查 `.github`、脚本、Gradle、manifest、assets、R8/consumer rules、proguard、CI env/secrets 名及生成的 APK 字符串。历史目录 `legacy/`、旧交付/计划文档可留作 repo 只读档案，但不得复制进 APK；如果用户要求整个仓库也零旧名字，单独列历史归档重命名范围并确保 Git 历史/外部链接风险透明。

## 阶段 4：测试、构建与切换门

- **依赖门禁：** 模块 DAG 无环；app 作为 composition root；UI→Agent 仅经 contract；Agent→UI 实现引用数归零；新模块不直接访问其它模块的 internal 实现。Gradle 检查比对允许依赖表。
- **行为门禁：** 迁移前后主要 Compose state reducer、模型请求、工具权限、取消/重试、任务恢复、数据库迁移与插件调用结果一致；每个生产模块有至少 owner 测试。
- **身份门禁：** case-insensitive branding scan、旧协议拒绝测试、Nexo 新格式 round-trip、资源/资产/APK 检查；allowlist 只给第三方/license/历史 repo 范围，需逐项说明。
- **包门禁：** `checkNexoArchitecture`、`checkNexoBaseline`、Release lint、Debug/Performance package、`aapt2` applicationId/version/ABI、签名证书、ZIP/ELF 16 KiB、APK 旧名扫描与 SHA256。
- 版本/build metadata 逐级单调，保留同 `applicationId` 和签名策略；不做 GitHub push、正式发布或手机安装，除非后续另有授权。

## 顺序与停止条件

1. 基线/依赖图/旧身份 matrix。
2. Agent API contract 与模型层独立模块。
3. Agent runtime/run 模块化。
4. Agent tools/capabilities 模块化。
5. UI core 与低耦合 feature 模块化。
6. Chat/Conversation UI feature 模块化。
7. 旧品牌及格式兼容清理：先删可见名称，再删格式 reader；每类在破坏性删除前单独核对使用者和格式清单。
8. 全量测试与构建、最终 package scan、更新迁移文档。

任一批次若引入循环依赖、测试覆盖下降、APK identity 改动或需改变界面交互，停止该批，先重定边界/请求明确批准；继续不依赖该决定的工作。计划不等于跳过真实数据风险：旧格式被拒绝，必须提供明确诊断，不静默恢复为空或覆盖用户配置。

## 执行记录（2026-12-01）

### 已完成批次 A：建立 Android 权限适配模块

- 新增 `:agent-android` Android library 并接入 `:app`，保留现有 `applicationId`、namespace、manifest 与签名配置。
- 将 `NexoAndroidPermissionRegistry` 从 app 实现迁入模块，权限枚举、名称和校验逻辑保持不变；app 仍通过原 Kotlin 包路径引用。
- 新增模块 Robolectric 测试，覆盖权限清单唯一性、缺失权限和授权状态读取。
- 验证：`checkNexoArchitecture`、`:agent-android:testDebugUnitTest`、`:app:compileDebugKotlin` 通过。日志：`build/128-batch1-validation.log`。

### 已完成批次 B：收紧旧外部配置协议

- MCP 便携连接配置仅接受 `nexo-mcp-connections/v1`；ETA schema 返回明确“不支持的配置文件格式”错误。
- Skill catalog 仅接受 `nexo-skill-catalog/v1`；ETA schema 返回 `INVALID_CATALOG_SCHEMA`，不创建或覆盖目录内容。
- A2A 配对码仅接受 `nexo-a2a://`；ETA 配对码明确拒绝，HTTP/HTTPS 行为保持不变。
- 回归测试覆盖 Nexo 格式解析/导出及旧格式拒绝。
- 验证：批次 A 检查同一轮运行了 MCP 与 A2A 定向测试，架构检查及 app 编译通过；另补跑 `SkillCatalogParserTest` 通过。日志：`build/128-batch1-validation.log`、`build/128-skill-schema-validation.log`。

### 已完成批次 C：扩展 Android 权限模块

- 将 `CalendarPermissions` 与 `LocalNetworkPermission` 迁入 `:agent-android`，保留原包名、函数、状态枚举值、权限请求数组及调用语义；UI/Agent 调用点无行为改动。
- 新增测试覆盖日历只读/读写的授权组合，以及 API 36 不需要、API 37 拒绝/授权三种本地网络状态。
- 验证：`checkNexoArchitecture`、`:agent-android:testDebugUnitTest`、`:app:compileDebugKotlin` 通过。日志：`build/128-batch2-validation.log`。

### 尚未完成

- Agent 主模型、运行时、工具能力及 UI feature 的模块拆分仍需按依赖图逐批推进；本阶段尚未达到 Agent/UI 反向依赖收敛门禁。
- ETA/NEXUS/NEXA 运行时代码名称、旧备份 schema、workflow URI、旧 callback/package marker 等需要分项处理；当前凭据别名、连接 ID、安全路径、第三方来源和历史档案仍须保留或安全迁移。
- 全量 `checkNexoBaseline`、Release lint、Debug/Performance 构建、包身份/签名/ABI/16 KiB/APK 旧名扫描尚未执行。
- 不进行手机测试、安装、正式发布或 GitHub 同步。


### 已完成批次 D：首个 UI 表现组件模块

- 新增 `:ui-metrics`，只依赖 `:run-metrics` 的展示 DTO 与 Miuix Compose；将单调用点 `AgentTraceRow` 原样迁入，保留包名、尺寸、间距、颜色、字体、点击角色、文案和事件顺序。
- 仅把组件可见性改为跨模块所需的 public；将原内联摘要拼接提取为纯函数并用单测锁定原有字段顺序与空值处理。
- 新增 presentation 架构门禁：UI 模块只能依赖声明的契约模块，不允许 import app/Nexo 实现层；`checkNexoBaseline` 纳入该模块单测。
- 验证：首次 `checkNexoArchitecture`、`:ui-metrics:testDebugUnitTest`、`:app:compileDebugKotlin` 通过。完整收紧后的门禁正在复核，日志 `build/128-module-gates-validation.log`。

### 已完成批次 E：拒绝 ETA/NEXUS 迁移来源身份

- 移除迁移 manifest 来源白名单中的旧 Eta/Nexus application ID。导入现在返回既有 `UNKNOWN_SOURCE_APPLICATION` 诊断，不落盘、不覆盖当前 Nexo 数据。
- 保留 Nexo 自身的历史备份 schema 校验、同安装身份与签名策略、旧目录恢复保护；只拒绝明确的旧产品来源。
- 添加 Eta/Nexus 来源拒绝断言；凭据加密测试改用当前 Nexo 身份验证加密约束。
- 验证：`:application-api:testDebugUnitTest --tests io.github.zhh_lgtm.nexo.application.api.VoiceResourceMigrationTest` 通过。日志：`build/128-legacy-source-validation.log`。
- A2A 旧 scheme 改动复核中曾发现超范围的 HTTPS 限制，已恢复原 HTTP/HTTPS 行为；定向 `A2APairingCodeTest` 通过。日志：`build/128-a2a-preserved-behavior-validation.log`。
### 已完成批次 F：连接器实现去旧品牌命名

- 将活动源码中的 Eta 前缀连接器实现符号和文件改为中性 Nexo 功能名（邮件、MCP 连接目录/stdio 配方/工作坊目录、云盘页面）。将打包资产文件名从 `eta-connectors-v1.json`、`eta-stdio-v1.json` 改为 `nexo-*`，并更新所有运行时引用与离线证据测试。
- 只改代码标识、文件路径与资源路径；产品 UI 的布局、文案、行为均未修改。
- 保留已存凭据别名 `eta-mail.*`、`eta-drive.*` 和可能已存的 MCP server IDs `eta-mcp-*`，避免丢失既有 Nexo 用户连接。保留第三方 Eta AI catalog 来源说明及其许可审查线索。
- 验证：`checkNexoArchitecture`、连接目录/stdio/工作坊/离线证据/Outlook 授权测试及 app Kotlin 编译通过。日志：`build/128-connector-brand-rename-validation.log`。

### 需用户提供的外部配置

- 设置页仍有旧仓库反馈链接 `NEW-NEXUS/issues`。计划要求不伪造新的 Nexo 仓库地址；在拿到正式仓库 URL 前保留该现有跳转，后续可更新到用户指定的 Nexo URL。

### 已完成批次 G：移除本地模型旧工具协议和旧 Linux 输入协议

- 本地模型工具调用不再把 `<eta_tool_call>` 当作可执行调用。检测到旧标记会返回 `LOCAL_TOOL_PROTOCOL_UNSUPPORTED_LEGACY_FORMAT`，明确告知本轮未执行工具；Nexo `<nexo_tool_call>` 与通用模型模板标记保持原行为。
- Linux 包安装进度/失败诊断不再读取 `NEXA_STAGE/ERROR/VERSION`。旧输出会明确报告“旧版安装输出协议不受支持”，不会把它当作运行成功版本；NEXO 输出不变。
- 移除旧迁移包中 `/eta_app_control/` 的分类分支。该类旧软件来源已被来源校验明确拒绝；Nexo 自身备份协议和数据路径保持不变。
- 验证：`checkNexoArchitecture`、本地工具协议、Linux 安装输出/配置探测、MCP/Skill/A2A 旧 schema 拒绝及 app Kotlin 编译均通过。日志：`build/128-protocol-cleanup-validation.log`。
- 因本批修改发生在上一轮 APK/lint 之后，Debug/Performance APK 与 Release lint 需要重新构建复核。

### 已完成批次 H：迁入本地网络连接失败适配器

- 将 `LocalNetworkFailureInterceptor`、`LocalNetworkAccessException` 与纯 JVM 回归测试迁入 `:agent-android`；只调整跨模块访问可见性，Agent HTTP 客户端与语音/模型错误分类继续使用同一包名和异常码。
- `:agent-android` 声明 OkHttp API 依赖；模块允许依赖仍只含 Android host 层自身 API，不引用 UI 或 app 实现。
- 验证：`checkNexoArchitecture`、`:agent-android:testDebugUnitTest`（覆盖私网识别、失败映射、授权状态刷新、云端/回环排除、取消/成功路径）、Agent HTTP/模型重试/语音错误映射定向测试及 app Kotlin 编译通过。日志：`build/128-agent-network-adapter-validation.log`。

### 测试基线修整

- 修正 `ApiOAuth2ClientTest` 的错误用例 URI：原“wrong-app”实际等于合法 Nexo callback URI，改成无效 scheme 后回归检查才真正覆盖拒绝路径。
- Robolectric 控制器、模型候选和插件 provider 用例改为注入测试专用 AES cipher；生产仍只使用 Android Keystore。此改动让测试不再依赖 Robolectric 对设备 Keystore 的实现。
- 这些测试修整已在局部目标验证中通过；完整 `checkNexoBaseline` 仍需重跑，之前记录的其它基线失败待复核。

### 已完成批次 I：插件持久化 callback/version metadata 安全迁移

- `CapabilityPackageStore.readIndex()` 现在在加载已保存 package registry 前预检并迁移 `nexus_callback` 到 `nexo_callback`，同时迁移 immutable version record 文件名到 `.nexo-package-version.json`。
- 迁移写入使用 fsync + atomic move；若同一个 registration 同时有新旧键但值冲突，或新旧版本 marker 内容冲突，会抛出明确错误并保留原始文件/索引，不覆盖用户包状态。当前 callback readers 已移除旧 key fallback。
- 保留 JS SDK 对 `nexus_callback` 字段的输入拒绝规则，作为安全 deny-list；它不执行旧 callback 格式。
- 验证：`CapabilityPackageStoreTest`、Package AI provider、UI/package hook 相关回归均通过。日志：`build/128-package-metadata-migration-validation.log`。

### 已完成批次 J：已安装 Skill 与语音模型清单迁移

- Skill 管理列表读取到旧 `nexa-display-name` 时，在用户 Skill 文件中原子改名为 `nexo-display-name`，保留字段值与正文；若新旧字段冲突，记录显式诊断，不改写文件，并以 Nexo 字段为准。删除旧字段的运行时显示名 fallback。
- 发现 `nexus-speech.json` 时，仅在新清单缺失时以原子 rename 迁成 `nexo-speech.json`；若新旧都存在且内容不同，明确报错并保留两个文件。
- 验证：Skill 文件编辑/冲突测试与 SpeechModelPackage 迁移/冲突测试通过。日志：`build/128-skill-metadata-migration-validation.log`、`build/128-speech-manifest-migration-validation.log`。

### 已完成批次 K：插件 HTTP loopback 测试/传输边界

- Package provider HTTP 请求复用 `ModelHttpTransport.forEndpoint`：HTTPS 保持原 TLS-only 行为；明文 HTTP 只允许项目既有的严格本机 loopback 规则，仍绑定已配置 host/port 且不跟随重定向。
- 验证：全部 `PackageAiProviderTest` 通过，消除了本机测试因强制 HTTPS 导致的 cleartext failure。日志：`build/128-package-ai-test-validation.log`。

### 最终包扫描补充（2026-12-01）

- Debug APK 中 `res/raw/alipay_reward_qr.jpg` 是仍在用的「赞赏」页面二维码资源，由 `AboutRewardScreen` 的二维码查看/保存入口引用；本轮仅按源码引用判定其为当前产品资产，未读取或解析二维码内容，也未改页面或资源。
- APK 静态词扫描的已知非品牌命中：KaTeX 的数学 `eta/\eta`；压缩 TFLite 语言识别模型和字体/布局资源的随机二进制片段；Public Suffix List 中第三方 `.nexus` 顶级域；依赖包中的上游标识。这些不作为 Nexo 旧品牌命中。
- 仍保留在 DEX 的字符串均为显式兼容迁移/诊断/拒绝分支，或用户持久化键（MCP server IDs/credential aliases）；这代表迁移代码仍可安全识别已存数据，不代表构建中保留旧产品 UI/兼容成功路径。SDK 中 `nexus_callback` 字段名仅用于禁止包注册器输入伪造 callback 字段。

## 最终构建与扫描记录（2026-12-01）

### Release lint / 构建

- `:app:lintRelease`：通过；HTML/SARIF 报告位于 `app/build/reports/lint-results-release.html` 和 `.sarif`。执行日志：`build/128-release-lint-final.log`。
- `:app:assembleDebug` 与 `:app:assemblePerformance`：均通过。执行日志：`build/128-final-apk-builds.log`。
- Debug：`app/build/outputs/apk/debug/Nexo-v0.7.23-debug.apk`，SHA-256 `0f276582fe9dd38f9caa91c3d9295606e92cddec8c756e9e1cd1566912f53f38`。
- Performance：`app/build/outputs/apk/performance/Nexo-v0.7.23-smooth.apk`，SHA-256 `e6385f849fed6feb070edee37bf94969c7b75ea242dfc346eb928450e96a6589`。

### 包身份/签名/ABI/16 KiB

- 两个包都报告 `applicationId=io.github.zhh_lgtm.nexo`、`versionCode=2026120101`、`minSdk=33`；ABI 仅 `arm64-v8a`，各含 21 个 native `.so`。
- `apksigner verify` 通过，v2=true；当前构建环境未提供 Release keystore，因此 Debug 与 Performance 均由 Debug 证书签名（SHA-256 `f28db5318e785a928d93cec570519767fb0662309749fc2afab08e37763e8ac4`），v3=false。没有生成/宣称正式发布包。
- `zipalign -c -P 16 -v 4` 对两个 APK 均通过；21 个 ELF 的所有 `PT_LOAD` 对齐均 >= 16 KiB。报告：`build/128-package-verification.txt`、`build/128-elf-abi-verification.txt`。

### DEX/资源旧名扫描

- Debug 与 Performance DEX 扫描均未发现旧产品显示名称/Activity label。扫描日志：`build/128-final-apk-dex-scan.log`、`build/128-apk-resource-scan.log`。
- 保留的匹配项有明确数据/安全用途：旧 workflow URI（执行账本和输入 outbox 原位迁移）、`nexus_callback` 和 `.nexus-package-version.json`（已安装包 metadata 原位迁移及冲突拒绝）、`nexa-display-name`（用户 Skill 文件原子改名）、`nexus-speech.json`（本地语音目录清单迁移）、`eta.prompt-injection`（仅本地已存设置一次迁移）、旧模型/Linux 输入协议（仅显式拒绝诊断）、`eta-mail.*`/`eta-drive.*`/`eta-mcp-*`（用户凭据键和 MCP 数据库 ID）。这些匹配不再是成功的旧兼容读取路径，少数是迁移器必须识别的输入签名。
- 其余 ETA 匹配为数学 `η/\eta`、第三方语言/字体/模型或上游域名词条；打包支付宝赞赏二维码由现有「赞赏」入口引用，本轮保留，未读取二维码内容。

### 全量基线

- `checkNexoArchitecture`、各新模块测试、定向 Agent/格式/迁移测试以及 app Kotlin 编译通过。
- 最后一次完整 `checkNexoBaseline`：5,421 项，66 失败、160 跳过，运行日志 `build/128-checkNexoBaseline-final3.log`。失败集中在既有 memory/subagent/rootless/speech、运行与数据库迁移断言、provider catalog/window、UI presentation、Notebook 测试；其中多个数据库/SQLite 用例报告 Robolectric `UnsatisfiedLinkError`。不把基线失败冒报为成功，也未修改视觉或交互去迎合测试。
- 全量基线测试尚未通过，因此 128 目标仍为进行中；Agent/UI 主要实现尚未完整从 `:app` 拆出，后续按计划继续分批。

### 待确认的仓库链接

- 设置页反馈入口和 README 中的 GitHub 链接仍指向 `147258369zhh-lgtm/NEW-NEXUS`。当前 Git remote 同样是该旧仓库；没有可验证的新 Nexo 仓库 URL，因此不伪造目标地址、不改动该导航。

- 本轮未连接或测试手机、未安装 APK、未发布、未同步 GitHub，也未提交 Git commit。


### 最终源码快照重建复核（2026-12-01）

- 在最终源码格式检查后再次运行 `checkNexoArchitecture`、`:app:compileDebugKotlin`、`:app:assembleDebug`、`:app:assemblePerformance`，全部通过。日志：`build/128-final-source-builds.log`。
- 最终 APK SHA-256：Debug `0f276582fe9dd38f9caa91c3d9295606e92cddec8c756e9e1cd1566912f53f38`；Performance `e6385f849fed6feb070edee37bf94969c7b75ea242dfc346eb928450e96a6589`。两个包仍是 `io.github.zhh_lgtm.nexo`、versionCode `2026120101`、arm64-v8a、v2 签名、ZIP 16 KiB 与所有 21 个 ELF LOAD 16 KiB 通过。
- DEX 扫描确认唯一当前产品链接旧仓库的用户入口是 `https://github.com/147258369zhh-lgtm/NEW-NEXUS/issues`，它仍来自设置页反馈操作；README 也含 Releases/Issues 旧仓库链接。没有 Nexo 官方仓库 URL 可验证，不能替换成猜测的目标。清掉该名称同时保持反馈入口语义，需要用户给出准确的 Nexo 仓库 URL。
- 最新全量基线仍为 5,421 项、66 失败、160 跳过；结构门禁、最终 source compile、Release lint、Debug/Performance 构建均通过。目标保持进行中，待修剩余模块迁移/基线缺口并解决官方反馈 URL。


### 已完成批次 I：迁移指标展示纯格式化逻辑

- 将请求耗时格式化与输出速度计算从 `AgentRequestRow.kt` 抽到 `:ui-metrics`，页面仍使用原函数结果和显示逻辑；该模块继续只依赖 `:run-metrics` 与 Compose，不引用 `:app`。
- 新增单测覆盖空值、毫秒/秒边界、计费输出优先、流式时间窗、缺失数据和零时长；没有修改界面布局、文案、颜色或交互。
- 验证：`:ui-metrics:testDebugUnitTest`、`checkNexoArchitecture`、`:app:compileDebugKotlin` 全部通过。验证日志：`build/128-ui-metrics-formatting-validation.log`。
- 本批仅抽取代码，APK 与 Release lint 尚未重建；应在下一批具备稳定源码后统一复核。


### 已完成批次 L：迁入 Android CPU 拓扑适配

- 将 `AndroidCpuTopology` 从 `:app` 的 Agent model 包迁入现有 `:agent-android`，按职责归入 Android device adapter；MNN runtime、本地模型性能仓库与本地模型页面仅更新模块 API 导入。
- 保持 `/proc/cpuinfo`、sysfs 读取、性能核排序、KleidiAI 能力判断和线程数回退策略不变；把纯选核规则提取为模块内可测函数，新增 4 个测试覆盖小/均质拓扑、性能核排序、4 线程回退及线程数上限。未改变界面布局、文案或交互。
- 验证：`:agent-android:testDebugUnitTest`、`checkNexoArchitecture`、`:app:compileDebugKotlin` 均通过。记录：`build/128-cpu-topology-module-validation.log`。
- 本批尚未重建 APK 或 Release lint；待后续稳定源码快照统一重建与扫描。

### 全量基线失败复现顺序

- 只读分组复核 `build/128-checkNexoBaseline-final3.log`：约 34 项集中在 SQLite/Room 调用时的 Robolectric `UnsatisfiedLinkError`，约 32 项分布于 memory、subagent、rootless、speech、provider catalog/window、偏好/备份设置及 UI presentation 等测试域。日志未含可定根因的完整 SQLite native loader 链。
- 后续先以单个 Notebook/Room 测试收集完整异常链和实际 native 加载证据，再判断测试运行时配置或产品代码；对其余失败按失败类独立复现，不以修改 UI 外观/交互来满足断言。


### SQLite 基线失败隔离复测（2026-12-01）

- 先以错误包名运行 Notebook 定向任务，Gradle 未发现匹配测试；没有执行测试用例。随后按 `io.github.mangi.nexo.agent.workflow.NotebookRepositoryTest` 正确运行，该类通过；再运行 `WorkflowToolExecutorTest` 与 `NexoDatabaseMigrationTest`，两类均通过。记录：`build/128-notebook-sqlite-reproduction.log`、`build/128-sqlite-adjacent-isolated-validation.log`。
- 这表明已归档全量运行中 SQLite/Room 失败未能在隔离复测中重现，不能据其单独推断产品数据库缺陷或稳定 Robolectric 配置故障。其余 32 项非 SQLite 失败仍未逐项复现；全量 `checkNexoBaseline` 仍为未通过状态，后续需在所有已计划代码切片稳定后重跑并按失败类处理。

### 已完成批次 M：迁入设备执行与滚动策略

- 将 10 组纯策略/协议代码及对应 10 个测试迁入 `:agent-android`：Root 命令授权封套、手势 fallback 判定、shell 动作结果分类、焦点窗口/显示尺寸解析、截图结果判定、滚动轴/手势/证据/运动推断。
- 保留原 `io.github.mangi.nexo.agent.device` 包路径、常量、分类值、协议文本和执行语义，只将跨模块调用必需的类型公开；Root 执行器和无障碍服务仍调用原契约。未改可见界面。
- 验证：模块测试实跑 47 项，0 失败/错误；`checkNexoArchitecture` 与 `:app:compileDebugKotlin` 通过。首次组合构建与另一并行 Gradle 任务同时写 app KSP 缓存，出现 `lookups.tab` FileAlreadyExistsException；确认对方任务结束后独立重跑 app 编译及架构门禁通过，模块测试使用 `--rerun-tasks` 全量执行通过。日志：`build/128-agent-device-policy-tests-rerun.log`、`build/128-device-policy-app-compile.log`。
- 本批未重建 APK/Release lint；稳定源码快照后统一执行完整构建与包扫描。

### 已完成批次 N：迁入有界文件复制策略

- 将 `BoundedFileCopy` 及其边界测试迁入 `:agent-android`。文件导入和图片路径继续使用同一流式复制实现，保留中断检查、最大字节限制与超限异常语义；无界限之外的文件读写没有变化。
- 验证：`:agent-android:testDebugUnitTest --rerun-tasks` 通过；`checkNexoArchitecture` 与 `:app:compileDebugKotlin` 通过。日志：`build/128-bounded-file-copy-module-validation.log`、`build/128-bounded-file-copy-app-validation.log`。
- 该模块现在集中承载 Android 权限/网络适配、设备策略和安全文件边界；更大的设备执行器仍留在 app，等其对 Runtime/数据层依赖经稳定 API 收敛后再拆。


### 已完成批次 O：建立 Provider 错误归一化模块

- 新建 `:agent-model`，将 `AgentModelFailure` 与有界 `ProviderParameterDiagnostics` 从 `:app` 迁入，维持原 Kotlin 包名和分类/诊断行为；模块显式依赖 `:agent-android` 网络异常契约及 `:run-metrics` 本地运行指标，不依赖 UI 或 App 实现。
- 同步将 provider 超时值作为 `AgentModelFailure.MODEL_READ_TIMEOUT_MS` 契约常量；在 `AgentHttpClient` 保留同名转发常量，避免已有测试与后续调用方绑定迁移实现。其余 Provider、AgentLoop、Runtime 调用者继续留在 App，按现有 API 消费新模块。
- 新增模块测试覆盖 HTTP 暂时/额度错误分类、Retry-After HTTP 日期边界及服务端敏感信息不回显；原 provider HTTP 集成测试保留在 App，参数诊断测试迁入模块。
- 验证：`:agent-model:testDebugUnitTest`、`:agent-android:testDebugUnitTest`、`:ui-metrics:testDebugUnitTest`、`checkNexoArchitecture`、`:app:compileDebugKotlin`、`:app:compileDebugUnitTestKotlin` 通过。最终记录：`build/128-agent-model-contract-final-validation.log`；App 主代码编译和架构门禁的内存稳态复核：`build/128-app-compile-memory-adjusted.log`。
- 复核中发现 timeout 常量原 App 测试仍使用 `AgentHttpClient.MODEL_READ_TIMEOUT_MS`，已恢复为转发别名并再次通过 App 测试源码编译。期间一次组合编译因 Gradle daemon/Kotlin 编译器内存争用失败，后以 8 GiB Gradle 上限及串行 worker 完成主源码编译；没有改项目全局 Gradle 内存配置。

### 已完成批次 P：将运行产物引用提升为稳定契约

- 将 `RunArtifactReference` 数据 DTO 从 Agent Runtime 私有实现移入无 Android 依赖的 `:kernel-api`，让数据仓库、Agent 模型/工具、会议事件和 UI 投影共享同一稳定类型；JSON 数组的编码/校验仍留在 `AgentArtifactReferenceCodec` 运行时适配器。
- 保持 JSON 字段名、最多 8 条、ID 校验、名称/MIME 截断与去重规则不变；调用方只调整类型/import 与序列化器入口，不改变用户界面或事件呈现行为。
- 修正 Agent model 模块迁移后单测引用过期超时常量位置的问题：测试现在验证 `AgentModelFailure.MODEL_READ_TIMEOUT_MS`。
- 验证：`:app:compileDebugKotlin`、`:kernel-api:testDebugUnitTest`、`checkNexoArchitecture` 通过；`RuntimeDirectMediaActionsTest`（15）、`AgentRunMessageProjectorTest`（23）、`MeetingDirectMediaTest`（1）、`MeetingConversationTimelineTest`（17）共 56 项全部通过。完整日志：`build/128-artifact-contract-migration-validation.log`。
- 验证期间曾有共享工作树中的并行 Gradle 编译竞争输出文件，且首次 Gradle heap 配置参数拼写不正确；结束并行进程后使用单 worker、大堆单次构建重新验证，最终通过。


### 已完成批次 Q：迁移 Provider URL 组装规则

- 将纯 URL 规范化及 OpenAI、Anthropic、Gemini endpoint path 组装器 `ProviderUrls` 与原有 1 个用例（7 个断言）迁入 `:agent-model`。Provider HTTP 调用点沿用相同包、API 和生成 URL。
- 与批次 O、P 合并后复核：`:agent-model:testDebugUnitTest`、`:kernel-api:testDebugUnitTest`、`checkNexoArchitecture`、`:app:compileDebugKotlin` 通过，日志 `build/128-post-baseline-module-validation.log`。随后全量基线阶段中再次使用当前模块产物，未报告 agent-model 或 kernel-api 测试失败。

### 已完成批次 R：迁入前台动画门控 UI foundation

- 新建 `:ui-foundation`，迁入 `rememberIsForegroundAnimationActive()`；组件继续使用原包名和相同的 Lifecycle `RESUMED`、系统 `ANIMATOR_DURATION_SCALE` 判断，App 三处调用点无需修改布局、文案、动画时机或交互。
- 抽出纯布尔组合规则并添加 4 种状态组合的 JVM 单测；架构门禁登记该 presentation module，仅允许 Android/Compose/Lifecycle/Miuix UI 基础依赖，仍禁止对 App 实现的反向引用。
- 验证：`:ui-foundation:testDebugUnitTest`、`checkNexoArchitecture`、`:app:compileDebugKotlin`、`:app:compileDebugUnitTestKotlin` 通过。日志：`build/128-ui-foundation-animation-gate-validation.log`。

### 全量基线复核及低风险修整（2026-12-01）

- `checkNexoBaseline` 在加入批次 O/P、ProviderUrls 与运行中的共享源码整理时完成：5,385 项，40 失败、160 跳过；SQLite/Room 的 `UnsatisfiedLinkError` 簇没有出现。日志 `build/128-checkNexoBaseline-current.log`，逐项清单 `build/128-checkNexoBaseline-current-failures.tsv`。该结果是变更进行中的时间点，不代表当前源码全量门禁，需后续稳定后重跑。
- 修复并隔离通过：4 项 Provider 上下文窗口测试更新到当前 `contextWindow` 上游元数据与可空 override 契约；官方模型目录测试只对聊天可路由模型检查窗口/工具能力，允许专用图像/媒体模型保留不同能力；备份旧格式入口现在在解压层明确提示格式/条目不受支持且现有数据未更改；迁移计划测试使用当前 `nexo_*.db` 名称及当前任务库版本。记录：`build/128-provider-baseline-contract-tests.log`、`build/128-official-catalog-baseline-test.log`、`build/128-backup-migration-diagnostic-validation.log`。生产备份失败仍发生在暂存与恢复之前。
- 修复记忆数据行为：用户明确确认与已存在同主题同内容的候选时，原子晋升原候选 ID；同主题更正保留已有层级和保留期限；同内容的新独立人工更正以新版本记录来源和证据，并保持 supersedes 历史。`MemoryAutomationTest` 与 `PersistentSubjectMemoryTest` 通过，日志 `build/128-memory-correction-regression.log`、`build/128-data-continuity-regressions.log`。
- 恢复已发布语音归档身份哈希：`nexo_voice` 的当前调用继续使用此前持久化身份命名空间计算 ID，避免升级后打开成另一条空归档；该旧命名仅为已存会话 ID 稳定盐，不作为产品名称或成功旧格式解析分支。`AgentConversationIdentityTest` 连同记忆历史测试通过，记录 `build/128-data-continuity-regressions.log`。这是为 Nexo 已存数据连续性保留的唯一 source-identity 例外，最终旧名扫描必须明确列出并核查用途。
- 同步测试夹具/契约：记忆搜索 fixture 现为 Nexo 文本；资源限制默认测试纳入现有 3 个 runtime-owned false keys；Agent 指标数据库迁移期望版本更新至 6；可选上下文窗口的空值测试按可选语义接受空字符串；官方目录测试不再要求专用媒体模型具有聊天窗口与工具调用。对应目标分别在 `build/128-memory-prefs-metrics-baseline-tests.log`、`build/128-provider-baseline-contract-tests.log`、`build/128-official-catalog-baseline-test.log` 通过。
- Subagent 测试将 `file_sha256` 按其非个人资料文件读取语义从“个人资料”分类断言中排除，并以 queue-observed latch 稳定验证超额子任务排队事件；全类 13 项通过，日志 `build/128-subagent-baseline-isolated.log`。运行上下文预算测试显式初始化 background resource gate 后全类通过，日志 `build/128-run-context-resource-validation.log`。
- Rootless 设备测试现分别验证动作调用因无障碍不可用拒绝，以及屏幕等待在测试线程上可能因 `MAIN_THREAD_WAIT` 前置条件拒绝；两者都不执行 Shell 或发布观察状态。`RootlessDeviceToolsTest` 通过，日志 `build/128-rootless-device-boundary-validation.log`。
- 语音测试等待异步识别 session 确实创建后再进行生命周期断言，解决此前访问空 session 列表的 NPE。最新完整 `SpeechLifecycleTest` 隔离运行仍有一项 Robolectric `FileSystemAlreadyExistsException`（栈位于 NativeRuntimeLoader 的字体 ZipFS 加载），其他案例通过；这是测试 JVM native loader 证据，不据此改产品语音逻辑，最终全量门禁须再观察。日志 `build/128-speech-lifecycle-baseline-validation.log`。

### 当前未清失败与后续验证

- 当前仍未重新运行完整 `checkNexoBaseline`；上次 40 项失败中多项已按上列改正/修复，但所有失败不能推算为已解决。多项 Compose 页面测试要求核对现有界面基准；用户明确要求外观/布局/交互不变，未获单独批准前不调整视觉去迎合它们。
- 模块 O、P、Q、R 与记忆/品牌身份改动已发生在旧 APK、Release lint、签名/ABI/16 KiB/DEX 扫描之后；最终交付前必须重新运行 Release lint、Debug/Performance 开发包构建、身份/证书校验、ABI 与 ZIP/ELF 16 KiB 校验和 APK 旧名扫描。仍不安装、不发布、不 GitHub 同步。

### 批次 S 至 U：协议读取、并行调度与插件页面

- S 模型协议。五个 HTTP 协议入口均使用 `:agent-model` 的 SSE reader，在每次读行和交付非空事件前检查调用方取消状态。Vertex 在 EOF 丢弃残帧，其他入口沿用各自原行为。Vertex 完整响应解码器、Provider 事件、计费及用量 DTO 和 Gemini 同轮回放字段在模块内。Vertex 的 HTTP 认证和连接创建仍由 App 负责。
- T 运行调度。`:agent-run` 承担并行工具批次执行、按请求原序交付已结算结果、父运行和进程两级子任务准入。先尝试获取名额，无法取得时记录排队，修复读取可用数和获取名额分开造成的漏报。覆盖准入回调抛错后的名额和排队计数恢复。工具权限、预算、运行事件装配仍归 App。
- U 插件 UI。`:ui-plugins` 承担主页和设置共用的原生 DSL 页面。App 绑定安装目录、处理器与恢复默认入口。对照迁移前源码，保留 10 种节点与 4 种动作。真实 Compose 测试修改输入、点击发送、核对宿主收到的参数与返回状态，再点击恢复默认。新模块已纳入依赖门禁与全量基线。
- 验证。`build/128-provider-run-plugins-validation-2.log` 显示架构门禁及 App 主/测试源码编译通过。逐类归档于 `build/reports/128-provider-run-plugins-2/`，模型 13、运行 11、插件 UI 3、App 126 个用例，均无失败、错误或跳过。首次组合运行在插件页面测试依赖接入期间失败，以第二次完整运行及 XML 为准。
- 数据连续性。已发布 Nexo 使用过当前语音来源盐。单独恢复较早身份盐会使部分会话分裂。现在在语音归档入口按已存会话选择 ID，两条历史同时存在时保留双方，已消费的归档回执按两种 ID 检查。记忆更正与用户显式调整层级、期限分别处理。上述 App 回归涵盖归档加载和命名记忆更正。

### 批次 V：日历执行与基线复核

- `:agent-android` 接管日历列表、读取、搜索、单条与批量创建、修改和删除。App 继续选择按用户权限授权的访问通道并跟踪已发起的写入。根 `checkNexoBaseline` 现显式包含该模块测试。
- `build/reports/128-calendar-speech-execution-vertex/` 归档 Android 模块 50 项通过、App 端原生操作 11 项通过、执行详情 3 项通过、Vertex 设置 2 项通过。执行详情验证实时本地证明在重放中不授予 Skill 成功证明，Vertex 验证非敏感设置 round-trip 及密钥与实体分离。
- 语音生命周期恢复 Android 33/36/37 三版本覆盖，每次启动等待本次新建会话。该次验证 39 项中 38 项通过，余下 1 项在 Robolectric 的 `beforeTest` 经字体 ZIP 文件系统加载时失败。见 `build/128-calendar-speech-execution-vertex.log`。完整基线、Release lint、开发包与包体检查均待稳定快照复核。

### 批次 W：聊天阅读位置、模型协议与旧格式

- `:ui-chat` 接管聊天列表滚动锚点、预取、重试、插入旧消息后的定位恢复、流式跟底和用户拖动。真实聊天页沿用原有 App 会话数据和加载回调。模块已通过架构门禁和 20 个用例，含真实 LazyColumn 翻页与像素偏移断言。记录见 `build/128-chat-reading-position.log`。
- `:agent-model` 接管 Gemini Interactions 帧解析、用量与同轮签名状态，以及 Vertex 请求构造、地址校验、HTTP 执行和输出预算。App 适配现有配置、客户端选择和取消绑定。旧插件主机/Wasm 方法与旧 Linux 探测标志现在会在分发前显式拒绝。连接器目录脚本按实际文件名和属性核对 185 个连接器，发布说明与 CI 当前签名变量一致。
- 全量基线 `build/128-full-after-protocol-ui.log` 已归档 14 个模块的结果到 `build/reports/128-full-after-protocol-ui/`。其中 App 记录 5,177 项、7 失败、161 跳过；一个进程在指标线程事务中原生崩溃，故本次全量未跑完。语音生命周期 39/39 通过。正在处理指标线程退出、相同来源记忆去重、目录测试包的改名追踪和已变化的页面测试基准。
- 用户决定保留设置页和 README 指向现有反馈仓库的链接。正式替代网址待定，APK 扫描应单列此已知产品链接。用户明确批准仅将 `skills_prepare_runtime` 的通用扳手改为现有 Skill 拼图图标，已纳入工具目录回归。
- 开发包新增 `scripts/verify-development-apks.ps1` 和 `scripts/scan_apk_brand_candidates.py`，均以 APK SHA-256 关联报告。历史两包仅用于验证脚本。新源码尚需完成全量验收、Release lint、重建开发包和新包扫描。

## 前一批拆分与交付记录（2026-12-01，107 项定向测试后）

**Agent 的核心运行链路已拆出，UI 的主要使用路径已开始由独立模块承接。128 计划仍在进行。** 当前工程含 19 个 Gradle 模块，其中 6 个是 UI 库。以下以实际调用方与执行记录为准。

| 范围 | 已迁移并接入生产入口 | 仍待收口 |
| --- | --- | --- |
| Agent 模型 | `:agent-model` 持有 OpenAI Chat Completions、Responses、Anthropic Messages、Gemini Interactions 和 Vertex 的请求编码及响应解析，以及请求级重试、退避和中转空回复判断。App 装配提供商配置、授权连接、预算和取消。 | 本地推理宿主与 `AgentModelClient` 的跨功能装配仍在 App；分清需留在宿主的部分和可独立的功能。 |
| Agent 运行与工具 | `:agent-run` 持有运行准入、顶层回合驱动、上下文恢复、工具批次与并发、终态结算。`:agent-browser` 接管浏览器会话及脚本边界，`:agent-android` 接管部分设备适配、日历和已安装应用查询，`:application-api` 持有软件控制能力目录。Android 服务、IPC、权限审批、真实副作用和存储仍由原宿主执行。 | `AgentLocalTools`、`NexoAppControlRegistry` 仍含多类执行与设置逻辑；按工具和设置的所有者逐段分离。 |
| UI | `:ui-foundation` 持有主题和设计令牌；`:ui-chat` 接管聊天列表编排、排队、翻页和阅读位置；`:ui-plugins` 接管原生 DSL 和插件设置内容；`:ui-providers` 接管远程模型导入和服务商列表行；`:ui-metrics` 接管指标展示；`:ui-automation` 接管自动任务首页的运行设置及任务卡片。语音和运行悬浮窗的绘制由 App 注入 UI 工厂，系统窗口及会话仍由原服务管理。虚拟屏预览由运行层提供 Android Bitmap，UI 负责转换和绘制。 | `AgentAppState` 尚为聊天的组合状态入口，`AgentAppRoot` 仍含导航和页面装配。终端、能力中心及 MCP 页面、本地模型和自动化编辑器尚未完全独立。终端目前只完成边界核对，下一切口为 PTY 网格、键条和输入法接入。 |
| 依赖 | `checkNexoArchitecture` 已检查 App 的所有 Agent、应用、数据和 fork 源码，以及已纳入门禁的 Agent 模块。当前 App Agent 生产 Kotlin 源码中，对两个 Nexo UI 命名空间的直接引用为 0。 | App 内 UI 仍导入一部分 Agent 具体类型；按用途换成状态和操作契约，不能据此宣布 UI 已完全解耦。 |

- **品牌和旧格式：** 旧来源备份、旧协议形式的 MCP/Skill、A2A、提示词、引用、工作流、插件及语音等外部输入在对应入口拒绝或不再解析为可执行调用。混合大小写的旧引用也不再退化为裸引用。插件双版本记录先核对等价和冲突，必要时原子写回当前记录，再移除旧 marker。已安装语音模型沿用原目录和清单名以保持哈希；外部再次导入旧清单会被拒绝。这取代批次 J 中早先的原地改名做法。
- **既有数据和连接：** 新 MCP 预设使用 Nexo ID；既有连接保留原 ID、授权、密钥与工具名。邮箱和网盘新授权写 Nexo 别名，成功替换或撤销时清理对应旧槽。旧词仅在来源、负向识别、已存 Nexo 数据和明确例外中保留。设置及中英文 README 的现有反馈地址按用户决定保留，正式替代链接列为待办。连接器目录的原始分发许可仍待核实，保留可追溯来源。`applicationId`、namespace、数据库结构及签名策略未因本轮拆分改变；界面没有顺带改样式，`skills_prepare_runtime` 按单独批准复用 Skill 拼图。
- **已归档的验证：** `build/reports/128-current-baseline/` 为先前完成的全量基线，共 5,568 项，0 失败、160 跳过。中间各批已归档架构门禁和定向验证。最新 `build/reports/128-new-slices-verification/` 在整合回合驱动、模型重试、连接器别名、聊天列表和自动化卡片后通过架构门禁与 107 项定向测试，0 失败、0 跳过。先前新增重试用例的 3 个失败来自普通 JUnit 未提供 Android JSON 实现；切换到模块已有的 Robolectric 后，上述本轮验证含该测试且已通过。
- **包体交付：** 严格品牌扫描已接入本地开发包、Release 验证和 CI 配置，报告绑定 APK SHA-256，失败保留 JSON。本地验证证据在 `build/reports/128-brand-delivery-integration/`：早期 RC1 Debug 在当时核对后的精确规则下 0 项未批准，旧 Performance 样本仍被拦截。两者不是当前源码的一对验收包。收尾时冻结同一源码快照，一次完成全量基线、Release lint、Debug/Performance 构建及身份、签名、ABI、ZIP/ELF 16 KiB、旧名和 SHA-256 核验。当前进度汇报未重复这些全量或出包流程，没有手机测试、安装、发布或 GitHub 同步。

## 当前拆分与交付状态（2026-12-01，14:00 整合验证后）

现有 **21 个 Gradle 模块，其中 8 个为 UI 库**。以下均已接入实际调用方。Agent 主链路已经拆出，128 目标仍未全部完成。

| 范围 | 已落地 | 剩余工作 |
| --- | --- | --- |
| 模型与运行 | `:agent-model` 接管五种模型协议、按顺序切换备用模型的条件、工具目录发布和逐轮刷新。`:agent-run` 接管运行准入、主回合、请求排队与关闭、设置变更审计结算。 | `AgentLoop` 仍处理模型回复、工具结果及附件，`AgentModelClient` 仍组装历史与提示。Android 服务、IPC 和实际授权继续属于 App。 |
| 工具与设置 | `:agent-android` 接管四个定时任务工具的参数、结果和调度刷新顺序。 | `AgentLocalTools` 和 `NexoAppControlRegistry` 中其他执行与设置仍需按职责分开。真实存储及 WorkManager 调度保留在宿主。 |
| 聊天与终端 | `:ui-chat` 接管会话选择、翻页、取消旧请求、搜索结果合并和上下文预算弹窗。`:ui-terminal` 接管 PTY 网格、滚动、光标、键条和输入法。 | `AgentAppState` 仍约 3,492 行，含运行恢复、消息发送、附件与保存协调。根导航仍负责部分页面操作。终端会话与 Shell 继续属于宿主。 |
| 其他页面 | `:ui-capabilities` 接管 MCP 已安装连接列表和 Skill 市场；`:ui-providers` 接管本地模型推荐目录；`:ui-automation` 接管任务编辑器基础页。 | MCP 详情、本地模型运行管理及自动化触发条件、步骤仍含 App 业务逻辑。App 内 UI 仍直接引用部分 Agent 实现。 |

**品牌与旧格式：** 旧提示词 schema 的大小写或首尾空白变体、旧本地模型工具标签的大小写变体，均在通用解析前明确拒绝。保留既有 Nexo 数据与凭据，应用 ID、namespace 和签名策略沿用。反馈链接按用户决定保留并列待办，第三方连接器目录保留来源，尚无分发授权证明。

**已验证：** 聊天加载、终端、设置审计这一批通过架构门禁及 121 项定向测试（`build/reports/128-chat-terminal-control-verification/`）。之后的整合验证于 14:00 结束，架构门禁通过，8 个模块、25 个套件共 **254 项通过，0 失败、0 错误、0 跳过**，其中 225 项是 App 回归；日志、逐套件 XML 和汇总保存在 `build/reports/128-modularization-checkpoint/`。两批覆盖不同，不相加作全量结果。

**交付：** 较早的 5,568 项全量基线（160 跳过）不能代替当前快照。按最新规则重新分类，RC1 Debug 仍有 4 个旧预设 ID 未批准，历史 Performance 也未通过。实现收口后在同一份源码上运行最终全量基线、Release lint、Debug/Performance 构建，并逐包核验身份、签名、ARM64、ZIP/ELF 16 KiB、旧名及 SHA-256。当前没有与这份源码对应的新验收包，未进行手机测试、安装、发布或 GitHub 同步。

### 发送、恢复、回复校验和任务编辑器（后续整合）

- `:ui-chat` 的 `ChatSubmission` 负责区分提交、编辑、排队与拒绝；`ChatSubmissionDelivery` 按会话、运行及队列项跟踪补发。回执不确定时保留消息，防止同一运行自动重发。App 继续持有文件授权、真实 IPC、消息写入和运行启动。
- `ChatRunRecovery` 按完成结果、活跃运行及检查点决定重新连接或标记中断。状态未知时保留待恢复项；聊天持久化成功后才确认回执、移除检查点。与发送改动按代码段合入同一个 `AgentAppState`，已验证两个入口都在生效。
- `:agent-model` 接管流式事件、完整回复和解码后工具调用三个阶段的回复校验。明确拒绝保留原失败行为，不重试或执行工具。App 继续持有用量记录、取消检查和媒体保存。
- 自动任务编辑器的配置检查、定义、排期、触发器、记忆来源、Skill 与工具分组均通过应用服务读取；页面保留原控件、提示和会话状态。新架构检查防止这一页面重新引用指定数据库、模型及运行实现。修正两处 Robolectric 测试初始化使用的库名，未修改生产数据库。
- 验证：`checkNexoArchitecture` 及 9 个套件共 **91 项通过，0 失败、0 错误、0 跳过**。证据：`build/reports/128-submission-recovery-validation/gradle.log`、`junit-summary.json`、`junit/`。这不是最终全量或包体验收。仍需拆聊天运行启动、附件及保存协调，以及剩余任务、模型和 MCP 页面操作；最终出包门禁继续保留。

### 聊天启动、附件与快照写入（2026-12-01）

- `:ui-chat` 的 `ChatRunStartupPolicy` 接管运行观察、后台执行资格、等待消息保存和调用前的取消检查；真实 Runtime 调用及系统权限保留在 App。`ChatAttachmentIntake` 接管异步附件结果的会话归属和批量去重；图片、文件选择与系统分享均已接入。`ChatSnapshotQueue` 接管有序写入和备份恢复期间的暂停与切换，实际差异比较及存储仍由 App 完成。
- 修正 7 个聊天持久化测试的数据库初始化名称，使其清理真实的 Nexo 测试库。未修改生产库身份、界面或手机。
- 首次构建遇到启动接口改写期间的编译错误，未作为通过证据。最终整合构建的架构门禁及 `:app:compilePerformanceKotlin` 通过；本批 92 项测试，0 失败、0 错误、0 跳过。早期 Smooth 编译错误在当前源码未复现。报告：`build/reports/128-chat-startup-attachments-save/integrated-gradle.log`、`junit-summary.json` 和 `junit/`。本轮未重新运行全量或生成验收包。
