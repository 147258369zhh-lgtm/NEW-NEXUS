# Nexo

**面向 Android 13+（ARM64）构建的本地优先全能 AI 智能体工作台**

Nexo（应用包名：`io.github.zhh_lgtm.nexo`）将 **单智能体长程任务执行**、**多智能体会议室协作**、**云端多渠道路由 + 喜鹊（Magpie）账号桥接 + 本地 GGUF/MNN 离线大模型**、**五层分级记忆与本地知识库**、**隔离进程 Plugin 2.0 微应用与 MCP/Skill 扩展生态**、**统一四红线安全审批引擎**、**免 Root Ubuntu Linux 终端**、**内置无线 ADB 与无障碍设备自动化**、**嵌入式 Tailscale 组网** 以及 **Liquid Glass 液态玻璃自适应视觉引擎** 深度整合在一款独立原生 Android 应用中。

[简体中文](README.md) · [English](README_EN.md) · [最新版本下载（v1.0.0）](https://github.com/147258369zhh-lgtm/NEW-NEXUS/releases/latest) · [项目架构说明](docs/PROJECT.md) · [致谢与参考来源](#致谢与参考项目) · [第三方开源声明](docs/THIRD_PARTY_NOTICES.md)

---

## 真机界面预览

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/Screenshots/01-home-chat.jpg" alt="主会话工作台与粒子舞台" /><br />
      <sub><b>1. 主会话工作台</b><br />动态引力粒子舞台、对话/全权双模式与液态玻璃输入栏</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/02-meeting-room.jpg" alt="多智能体会议室" /><br />
      <sub><b>2. 多智能体会议室</b><br />多阶段主持编排、专家独立观点卡片与阶段共识汇总</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/03-settings-models.jpg" alt="设置中心：模型与智能体扩展" /><br />
      <sub><b>3. 模型、角色与扩展总览</b><br />云端路由、本地离线模型、角色库、子智能体与自动任务</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/04-memory-learning.jpg" alt="记忆与自学习中心" /><br />
      <sub><b>4. 记忆与自学习中心</b><br />五层记忆、冲突收件箱、关系图谱、知识库与 Skill 进化</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="25%">
      <img src="docs/Screenshots/05-prompt-injection.jpg" alt="指令注入工作台" /><br />
      <sub><b>5. 指令注入工作台</b><br />多作用域指令模板、历史深度控制、结构检查与治理</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/06-extension-center.jpg" alt="扩展中心与微应用沙盒" /><br />
      <sub><b>6. 扩展中心 · 微应用</b><br />Skill / MCP / 连接器与独立沙盒进程运行的原生微应用</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/07-settings-system.jpg" alt="安全、Linux、Tailscale 与系统设置" /><br />
      <sub><b>7. 安全、Linux 与组网环境</b><br />权限审批收件箱、Ubuntu 环境、Tailscale、Root 增强与迁移</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/08-appearance-glass.jpg" alt="外观与主题工作室" /><br />
      <sub><b>8. 外观与液态玻璃引擎</b><br />实时预览卡、清透液晶/全透晶玻、底色色差调节与正版字体</sub>
    </td>
  </tr>
</table>

---

## 下载、安装与自动更新（`v1.0.0`）

- **当前正式版本**：`v1.0.0`（`versionCode = 2026120703`）
- **应用包名**：`io.github.zhh_lgtm.nexo`（独立包名、权限与数据目录，可与历史 Eta 等应用并存安装，互不覆盖）
- **系统与硬件要求**：Android 13（API 33）及以上，`arm64-v8a` 设备（全量 23 个原生库均满足 Android 15+ `16 KiB` 页对齐标准）
- **下载正式签名安装包**：前往 **[GitHub Releases](https://github.com/147258369zhh-lgtm/NEW-NEXUS/releases/latest)** 下载 `Nexo-v1.0.0.apk`
- **应用内一键检查更新**：打开 **设置 → 关于、更新与诊断 → 检查更新**，Nexo 会自动查询官方 GitHub Releases 最新正式版（自动过滤草稿与预发布版本），校验 `Nexo-vX.Y.Z.apk` 资产并引导平滑覆盖升级。

---

## 全功能详解

### 一、主会话工作台与离线富媒体渲染
- **动态粒子舞台与悬浮输入舱**：首页搭载实时物理粒子核心（引力环、星云等状态响应动画）与 `NEXO` 点阵标识；底部液态玻璃输入舱支持 **对话模式**（轻量问答）与 **全权模式**（自主工具编排与长程执行）一键切换，支持快速新建会话、挂载图片/文档附件、按会话开关工具集、调整模型思考预算及秒切当前模型。
- **会话组织与高效阅读**：
  - **会话分支（Conversation Branches）**：在任意消息节点分叉探索不同思路或不同模型回答，随时在分支树之间无损切换。
  - **右侧交互式聊天时间轴**：长按或上下滑动右侧时间轴滑块，可按历史提问节点在超长对话中极速定位。
  - **归档、文件夹与洞察**：支持会话分类文件夹、自定义天数自动归档（如 `7 天归档`）、全文检索、会话统计洞察，以及每条助手回复底部的 **`耗时 · tok/s` 生成速率徽章**。
- **全离线富文本与图表内联预览**：
  - **Mermaid 图表沙盒**：内置离线 `Mermaid 11` 渲染引擎（严格 CSP 离线域名沙盒），原生支持流程图（`flowchart`）、时序图（`sequenceDiagram`）、状态图（`stateDiagram-v2`）、ER 图、类图、饼图（`pie`）、甘特图等预览、全屏缩放与源码一键切换。
  - **离线数据图表与矢量渲染**：内置零网络依赖的 Chart.js / ECharts / JSON 图表渲染器（支持柱状图、横向柱状图、堆叠柱状图、折线图、面积图、饼图/环形图、雷达图、散点图）、AndroidSVG 安全矢量图渲染、HTML 交互作品全屏沙盒预览（`WebArtwork`）与离线 `KaTeX` 数学公式排版。
  - **文档与多媒体协同**：内置多图自适应网格查看器、全屏视频播放、PDF 本地原生渲染预览、Word / Excel / PPT（`.docx` / `.wps` / `.xlsx` / `.et` / `.pptx` / `.dps`）识别与外部办公套件协同，以及全局悬浮 **独立记事本** 随时摘录沉淀。

### 二、多智能体会议室（Multi-Agent Meeting Room）
- **多阶段结构化主持流程**：顶部实时展示阶段进度条（如 `阶段 2/2 · 主持人汇总`）与各参会成员发言完成度，按 **各抒己见 → 交叉审视 → 主持汇总** 等流程有序推进复杂议题，避免无序群聊发散。
- **多专家并行与不同模型分工**：可为同一间会议室配置一名 **主持协调** 与多名专业领域成员（如性能代码分析专家、运行时架构专家、产品审阅人等），每位成员均可绑定各自擅长的大模型、角色提示词与工具权限。
- **阶段共识与行动转化**：
  - 自动在顶部生成可折叠的 **阶段共识** 摘要卡，每位专家的详细报告支持字数统计、`展开全文 / 收起` 与思考链路查看。
  - 支持在底部输入框直接向全体发消息，或输入 `@` 定向点名特定专家追问；会议结论可一键 **存入独立记事本** 或 **提取为自动化定时任务**。

### 三、多渠道云端模型、喜鹊（Magpie）桥接、端侧大模型与全双工语音
- **云端模型与智能路由**：
  - 原生适配 OpenAI（`Responses API` 与 `Chat Completions`）、Anthropic `Messages API`、Google Gemini / Vertex、DeepSeek、阿里云百炼（Qwen）、Kimi、MiniMax、阶跃星辰（StepFun）、智谱 Z.ai / ChatGLM、小米 MiMo、硅基流动（SiliconFlow）、OpenRouter、302.AI、AiHubMix、ModelScope、百度千帆、华为云等主流服务商及任意兼容自定义接口。
  - 内置 `models.dev` 离线模型能力目录快照，支持 **有序故障回退（Ordered Fallback）**、流式断线自动保留已完成工具结果并指数退避重试、自定义请求头安全过滤。
- **喜鹊（Magpie）多平台账号桥接**：
  - 内置面向 Android ARM64 原生编译的 `embedded-magpie` 守护进程与应用内登录流，支持接入喜鹊生态及 Qoder、Trae、WorkBuddy、GitHub Copilot 等多种开发者辅助账号，统一纳入 Nexo 模型选择器调度并自动维护令牌续期。
- **端侧本地离线模型（On-Device GGUF & MNN）**：
  - 集成基于 `IRIDIS`（`llama.cpp` + `MNN`）的 ARM64 原生推理引擎，支持 CPU 高性能指令集与 OpenCL GPU 加速自动回退。
  - 支持在手机端直接下载、导入单文件 `.gguf` 或目录/压缩包格式的 `MNN` 离线模型；具备单实例常驻、KV Cache 公共前缀复用、首 Token 预热、空闲自动卸载及低内存/崩溃墓碑保护机制，断网环境下依然可用。
- **全双工语音与系统助手集成**：
  - **液态玻璃语音听写胶囊**：会话与会议室均配备独立窗口级抗伪影渲染的悬浮语音条，提供实时音频频谱动画、暂停/继续、取消、直接上屏与松手发送手势。
  - **离线 + 在线语音双擎**：内置 `sherpa-onnx` 离线语音识别运行时与 Android 系统 / 云端多模态语音引擎，配套多音色 TTS 语音合成与后台分段朗读（`ReadAloudPlaybackService`），并支持注册为 Android 系统默认数字助理快捷呼出。

### 四、五层分级记忆、关系图谱、本地知识库与自学习进化
- **五层结构化记忆架构**：
  1. **个人长期记忆**：沉淀用户的长期事实、偏好习惯与固定身份背景；
  2. **项目记忆**：按工作项目独立隔离技术架构、代码约定与阶段结论；
  3. **情景与事件**：记录每日情景胶囊与带精确时间戳的关键事件脉络；
  4. **工作与经验**：保存近期会话上下文、长任务进展与可复用的排障方法论；
  5. **冲突收件箱（Conflict Inbox）**：当新对话自动提取的记忆与既有记录不一致时，自动进入冲突收件箱供用户核对决断，拒绝黑盒覆盖污染。
- **交互式记忆关系图谱**：可视化呈现人物、项目、概念与文档标签之间的实体关系网络，支持跨项目知识溯源。
- **纯本地 Markdown 知识库**：支持在设备本地导入 PDF、DOCX 与网页内容，自动切片转换为结构化 Markdown 章节与本地微表；智能体仅在实际导入资料或用户启用时按需调用 `knowledge_search`、`knowledge_read_section`、`knowledge_table_query`、`knowledge_table_upsert`，普通无资料会话绝不误触发。
- **人格设定、Skill 进化与混合检索**：支持 Markdown 结构的长期 **人格设定**（称呼、语气与行为守则）；内置 **Skill 进化与版本中心**（从完成任务中自动提炼技能优化建议并管理版本演进）；支持配置本地 Embedding 向量语义索引，未配置时自动平滑回退至高召回词法检索。

### 五、角色库、指令注入工作台与子智能体编排
- **角色库（Character Library）**：集中创建、编辑与切换多套智能体角色卡，支持绑定专属上下文知识、语气风格与能力集。
- **指令注入工作台（Prompt Injection）**：
  - 划分为 **行为方案**、**作用域**、**导入与导出**、**治理** 四大面板；
  - 支持按不同运行阶段与场景（普通对话、会议规划、会议工作、后台任务等）精细编排 `System`、`Developer`、历史上下文深度及回合前/后置注入模板（例如一键启用 `eli5` 通俗讲解模式）；
  - 提供静态结构合法性检查、最终提示词组装实时预览与注入审计视图，支持方案跨设备导入导出。
- **子智能体（Subagents）**：支持主智能体在复杂工程、广泛调研或多角度审查任务中派生专职子智能体并行执行，上下文相互隔离并向主会话汇总结构化结论。

### 六、扩展中心：Skill · MCP · 连接器 · Plugin 2.0 隔离微应用
- **Skill 技能中心**：支持内置技能、本地编写技能与在线技能目录导入，支持 ZIP 技能包一键备份与热替换。
- **MCP 服务器工作坊（Model Context Protocol）**：完整支持远程 `SSE` / `Streamable HTTP` MCP 服务与本地 Linux `Stdio` MCP 进程；内置常用预设模板、自定义环境变量与请求头配置、`nexo://capability-oauth/callback` 标准 OAuth 2.0 授权回环及加密凭据自动恢复。
- **服务连接器与个人数据桥接（Connectors）**：内置 180+ 离线核验的服务连接器目录，支持 OpenAPI 规范导入、邮箱接入（IMAP / SMTP / Outlook OAuth）、云盘协议（115 网盘、123 云盘、WebDAV 等）及本地共享文件夹安全映射。
- **Plugin 2.0 隔离进程插件与微应用（Mini Apps）**：
  - **硬核进程级沙盒隔离**：基于 QuickJS 引擎与声明式 UI 桥接，所有第三方插件与微应用均强制运行在 Android 独立的 `:plugin2` 隔离沙盒进程（`isolatedProcess="true"`）中，绝不在主 UI 进程执行，安装/运行前提供完整的权限与代码安全审计报告。
  - **内置 5 款开箱即用原生微应用**：
    1. **目标定位器**：输入多个已知参考点与直线距离，几何反推并可视化目标可能位置；
    2. **象棋对弈 AI**：内置完整中国象棋规则引擎与 Alpha-Beta 剪枝搜索 AI 的人机博弈微应用；
    3. **声动粒子**：由麦克风实时环境音频驱动的全屏动态粒子创意视觉应用；
    4. **数析工作台**：轻量级个人 BI 数据表格、实时 SVG 柱状/分布图表生成与 CSV 导入导出工作台；
    5. **工程巡检通**：面向工程现场的项目巡检记录、缺陷工单闭环跟踪与标准化报表导出终端。

### 七、主动助手、自动任务与运行费用统计
- **主动助手（Proactive Assistant）**：结合时间窗口、情景记忆与免打扰策略，主动生成贴合当前工作节奏的提醒与汇总建议。
- **自动任务中心（Automation Center）**：支持按时间计划（定时/周期 Cron）、系统广播事件或位置条件自动唤醒智能体执行巡检、摘要或通知任务，配有可视化任务编辑器与完整运行历史日志。
- **运行统计与费用中心（Metrics & Cost）**：
  - 独立指标库记录每次模型请求的输入/输出 Token、缓存读取/写入 Token、首字响应耗时、总耗时与预估费用；
  - 支持按提供商与模型自定义百万 Token 单价、查询兼容上游账户余额，并提供直观的多维度用量与开销图表。

### 八、统一四红线安全引擎、设备控制、免 Root Ubuntu 与 Tailscale 组网
- **统一策略与审批引擎（Unified PolicyEngine）**：
  - 工具暴露与工具执行严格共用同一套权限与副作用策略，覆盖本地智能体运行、`nexo_control` 应用自控、Plugin 2.0 插件以及远程 A2A 入站请求。
  - 提供三种用户可选模式：**全权访问（Full Access）**、**智能审批（Smart Approval，基于确定性本地规则与窄化真实用户点击偏好证据，无额外大模型审查延迟）**、**手动审批（Manual Approval）**。
  - **四条不可逾越的绝对安全红线**（在包括“全权访问”在内的任何模式下，均强制弹出本地确认框，且永不进入自动放行学习）：
    1. **真实资金、支付与转账操作**（基于支付场景、受保护金融应用与敏感能力精准识别，绝不因普通参数含 `budget`/`price` 误报）；
    2. **大规模不可逆破坏操作**（批量删除相册媒体/个人文件、递归擦除公共存储/系统目录、卸载应用、刷写分区）；
    3. **非用户在当前对话中明示要求的外部社交发信或公开发帖**；
    4. **高敏只读隐私数据外泄**（密码凭据、短信验证码——内置 `OtpPlaceholderVault` 自动占位脱敏、剪贴板、通讯录、短信/通话记录、账单订单、精确定位向外部 URL、连接器或社交渠道传输）。
  - **零线程挂起待批收件箱（Pending Approval Inbox）**：用户未及时点击或超时的审批请求不会导致长任务直接报错作废，而是以 **0 线程占用** 安全持久化挂起为 `WAITING_FOR_APPROVAL` 状态，随时可在 **权限与安全 → 收件箱** 中批准续跑或拒绝。
- **全栈 Android 设备自动化与内置智能体浏览器**：
  - **内置多标签智能体浏览器**：支持 Set-of-Marks（SoM）视觉元素标号、DOM 结构检视、独立 Profile Cookie 隔离保险箱、网页文件上传下载桥接、二维码拍摄识别、操作宏录制回放及与 Linux Playwright 的按需 Cookie 桥接。
  - **内置纯 Go 无线 ADB 客户端**：无需电脑辅助，直接在手机本机完成 Android 无线调试 `SPAKE2` 配对与 `ADB-over-TLS`（Conscrypt）连接，执行高可靠 Shell 与 UI 自动化。
  - **隔离无障碍进程与系统增强**：无障碍服务运行于独立 `:accessibility` 进程并配健康守护；同时支持虚拟屏幕（Virtual Display）后台操作、通知历史感知，以及面向高级用户的 **Root / Shizuku / Xposed（DexKit）** 系统级增强与桌面手势唤醒。
- **免 Root Linux 环境与远程开发**：
  - 内置独立 ARM64 `PRoot + talloc + libandroid-shmem + libnexo_pty` 免 Root Linux 容器，支持 **Ubuntu**（以及 Debian / Alpine）用户空间切换、JetBrains Mono 多标签终端控制台与可视化 Linux 文件管理。
  - 支持按需一键下载并 SHA-256 校验安装 `uv / Python`、`Node.js / npm`、浏览器自动化档案及 **APK 逆向分析工具包**（`JADX`、`Apktool`、`smali / baksmali`），并支持与本地工作区共享 `/workspace` 及本地 OpenAI 代理桥接。
- **嵌入式 Tailscale 组网、A2A 互联与 IM 中继**：
  - 内置纯 Go 编译的 `embedded-tsnet` 用户态组网进程，支持应用内浏览器完成 Tailscale OAuth 登录，无需抢占系统全局 VPN 槽位即可接入私有 Tailnet。
  - 支持 **A2A（Agent-to-Agent）** 扫码/配对码加密互联（远程入站对等端遵循独立白名单，绝不继承本地全权模式）及外部 IM 消息中继控制。

### 九、液态玻璃（Liquid Glass）视觉引擎、外观工作室与换机迁移
- **双皮肤架构与顶部实时交互预览**：
  - 提供 **清透液晶（Liquid Glass）** 与 **经典界面** 两套完整设计语言；液态玻璃支持 **全透晶玻（Clear）** 与 **磨砂玻璃（Frosted）** 两种光学质感，结合实时 `LayerBackdrop` 动态背景折射、AGSL 物理边缘高光与全圆角按压水波纹阴影。
  - 外观设置页顶部内置 **实时交互预览舱**，拖动任何滑杆或切换参数均可同屏即时看到气泡、卡片、开关、输入框与字体的真实变化，支持一键重置。
- **独创“界面与底色色差”独立调节**：
  - 保持上层功能卡片、按钮与开关的纯净原色完全不变，仅将底层背景画布按比例往暗、往灰或往淡方向精细调节，在不损失清透玻璃质感的前提下让卡片边界与按钮层次一眼分明；同时支持深浅色模式与 OLED **纯黑背景**。
- **高自由度 DIY、壁纸桌宠与正版授权字体**：
  - 支持 Material You 系统动态取色、多种精选强调色及自定义 `HEX` 拾色器；支持卡片圆角、输入框圆角与描边、消息字号行距与全局界面缩放比例独立精调。
  - 支持自定义聊天背景壁纸，以及具备空闲、倾听、思考、执行、等待审批、成功、报错、休眠等丰富神态的互动 **桌面萌宠**。
  - 合法随包内置 **OPPO Sans 4.0**、**HarmonyOS Sans（鸿蒙黑体）** 与 **JetBrains Mono** 等免费商用授权正版字体（完整许可证随包保留），也可随时切换跟随手机系统字体。
- **加密换机备份与安全数据迁移**：
  - 支持导出 `.nexo-backup` 全量逻辑快照与密钥包装加密换机包（支持定时自动备份与恢复重启锁保护）；
  - 支持通过 Android 系统文件选择器（SAF）安全校验并导入历史 Eta 导出的加密迁移包（严格遵循沙盒规范，绝不直接读取其他应用私有目录）。

---

## 模块化工程架构

Nexo 采用职责清晰的多模块 Kotlin + Jetpack Compose 架构，模块依赖边界与单文件体积基线由 Gradle `checkNexoArchitecture` 与 `verify_nexo_identity.py` 自动化门禁强制守护：

| 模块 | 核心职责 |
| --- | --- |
| `:app` | Android 应用宿主入口、全局导航路由、设置与业务界面、Room 持久化仓库、系统服务与进程宿主 |
| `:kernel-api` | 纯 Kotlin/JVM 核心领域契约（零 Android、Compose、Room、Miuix 及宿主模块依赖） |
| `:application-api` | 应用层配置契约、换机备份协议与跨模块状态模型 |
| `:agent-run` · `:agent-approval` · `:tool-permissions` | 智能体回合驱动循环、统一 `PolicyEngine` 审批与四红线检测器、OTP 脱敏保险箱、工具暴露与执行权限对齐 |
| `:agent-model` · `:agent-memory` · `:agent-voice` | 多协议云端/端侧模型客户端与故障回退、五层记忆路由与时序关系图谱、ASR/TTS 语音引擎抽象 |
| `:agent-android` · `:agent-browser` · `:plugin-runtime` · `:run-metrics` | Android 设备自动化能力、多标签智能体浏览器核心、QuickJS 沙盒运行时、Token 与费用指标聚合 |
| `:ui-foundation` · `:ui-chat` · `:ui-metrics` · `:ui-plugins` · `:ui-providers` · `:ui-automation` · `:ui-terminal` · `:ui-capabilities` | 液态玻璃主题 Token 与圆角按压底座、会话时间线与分页流、费用统计图表、插件画布、模型配置页、自动任务界面、终端控制台与扩展能力中心 |
| `native/embedded-magpie` · `native/embedded-adb` · `native/embedded-tsnet` | 面向 Android ARM64 构建的嵌入式喜鹊桥接进程、无线 ADB 客户端与 Tailscale `tsnet` 组网引擎 |

---

## 从源码构建

### 环境要求
- **JDK**：25（推荐 Adoptium Temurin 25）
- **Android SDK**：`compileSdk = 37` · `minSdk = 33` · `targetSdk = 37`（含 NDK 与 CMake）
- **Python 3**：用于执行安装身份校验、APK 品牌审计与按需拉取固定版本 Go 工具链编译 `native/embedded-*` 原生组件

### 构建与校验命令

```powershell
# 1. 源码安装身份与契约校验
python scripts/verify_nexo_identity.py

# 2. 架构门禁、全量单元测试与 Debug 安装包构建
.\gradlew.bat --no-configuration-cache checkNexoBaseline :app:assembleDebug

# 3. 构建本地高性能平滑版（-smooth）
.\gradlew.bat --no-configuration-cache :app:assemblePerformance

# 4. 构建并全方位校验正式发布签名包（产出 app/build/outputs/apk/release/Nexo-v1.0.0.apk）
.\scripts\build-release.ps1
```

> 安全提示：请勿向 Git 仓库提交任何签名密钥库（`.jks` / `.keystore` / `signing.properties`）或明文 API Key。

---

## 致谢与参考项目

Nexo 的诞生与演进站在众多优秀开源项目的肩膀之上，在此向以下项目及其作者与社区贡献者致以诚挚感谢：

- **[Eta（Mangi-11/Eta）](https://github.com/Mangi-11/Eta)** 及社区演进项目 **[Eta-por（Oo0520/Eta-por）](https://github.com/Oo0520/Eta-por)**：Nexo 早期从 Eta Android 智能体助手工程发展而来，Eta 为移动端智能体运行循环、会话交互、工具调用、记忆与终端能力奠定了宝贵的基础；Nexo 在此之上重构了独立安装身份（`io.github.zhh_lgtm.nexo`）、多模块分层边界、统一四红线审批引擎、隔离进程插件沙盒与全新液态玻璃视觉体系。
- **[喜鹊 Magpie（yetone/magpie）](https://github.com/yetone/magpie)**：为 Nexo 的多平台账号模型桥接与内置 ARM64 `embedded-magpie` 原生工作进程提供了核心实现与协议参考（MIT License）。
- **[Miuix（compose-miuix-ui/miuix）](https://github.com/compose-miuix-ui/miuix)**、**[Glasmio（NEORUAA/Glasmio）](https://github.com/NEORUAA/Glasmio)** 与 **[COUI（suqi8/coui）](https://github.com/suqi8/coui)**：Miuix 提供了优雅流畅的 Jetpack Compose 基础组件、导航与模糊能力；液态玻璃光学折射质感与经典设置分组卡片层次分别参考了 Glasmio 与 ColorOS / COUI 的视觉设计探索。
- **[Operit（AAswordman/Operit）](https://github.com/AAswordman/Operit)** 与 **QuickJS**：为 Nexo 的 JavaScript 插件运行时与 JNI 桥接封装提供了重要工程基础。
- **[IRIDIS（WWRJ3321/IRIDIS）](https://github.com/WWRJ3321/IRIDIS)**、**llama.cpp** 与 **MNN**：提供了 Android ARM64 端侧 GGUF 与 MNN 离线推理原生库（16 KiB 页对齐）及端侧模型生命周期管理参考。
- **[PRoot](https://github.com/termux/proot)**、**talloc** 与 **[libandroid-shmem](https://github.com/termux/libandroid-shmem)**：共同支撑了 Nexo 免 Root Linux 终端的底层用户空间虚拟化能力。
- **[Tailscale（tsnet）](https://github.com/tailscale/tailscale)**、**[android-wireless-debug](https://github.com/xswl369/android-wireless-debug)** 与 **[Conscrypt](https://github.com/google/conscrypt)**：支撑了内置用户态组网、本机无线调试 `SPAKE2` 配对与 `ADB-over-TLS` 安全传输。
- **[sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx)**、**[Pi Coding Agent](https://github.com/earendil-works/pi)**、**[OmniBot](https://github.com/omnimind-ai/OmniBot)**、**[DexKit](https://github.com/LuckyPray/DexKit)**、**[models.dev](https://models.dev/)**、**[Lobe Icons](https://github.com/lobehub/lobe-icons)**、**[AI Edge Gallery](https://github.com/google-ai-edge/gallery)**、**Mermaid** 与 **KaTeX**：分别在离线语音识别、Agent 运行循环与任务交互参考、DEX 特征解析、离线模型目录、品牌图标、应用图标取材以及离线图表公式渲染方面提供了重要支持。

> 上述项目名称、商标与品牌标识归各自权利人所有；引用仅用于说明代码来源、协议互操作与设计致谢，不代表原项目作者或品牌方对 Nexo 的官方背书或赞助关系。完整依赖溯源与随包许可证全文详见 [项目来源与参考](docs/REFERENCES.md) 及 [第三方声明](docs/THIRD_PARTY_NOTICES.md)。

---

## 许可证

- Nexo 主仓库自有源码采用 **[PolyForm Noncommercial License 1.0.0](LICENSE)** 发布，免费授予个人学习、学术研究、技术实验及非商业用途使用权。
- 随包集成或引用的各独立第三方开源组件（Apache-2.0、MIT、BSD-3-Clause、LGPL-3.0、GPL-2.0/3.0、SIL OFL 1.1 等）均完整保留其原有开源许可证权利，详见 [第三方声明](docs/THIRD_PARTY_NOTICES.md) 与 [终端原生组件说明](docs/TERMINAL_NATIVE.md)。
