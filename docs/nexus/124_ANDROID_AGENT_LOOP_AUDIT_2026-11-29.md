# Nexo Android Agent Loop audit (2026-11-29)

Scope: Android Agent Loop, execution recovery and approval persistence. No
product UI, permission-mode changes, GitHub sync or history deletion.

## Findings and changes

- **First actionable model round.** The runtime now offers read/list/grep up
  front for ordinary project or attachment chat when file tooling is enabled.
  The regular capability filter and the dispatch-time gate still apply. Do not
  eagerly attach every shell, GUI, cloud and MCP schema to short local prompts.
- **Approval audit.** Each audit write previously parsed, serialized and
  synchronously rewrote a rolling JSON array in the approval preference XML.
  The dedicated SQLite journal inserts one row and retains the latest 500.
  The first write transfers the old audit history; its migration marker and
  the imported rows commit in the same transaction. Audit-only changes do not
  invalidate the approval preference screen. Preference rows and run policies
  remain separate from the audit rows. Full restore continues to discard raw
  audit and consume receipts; portable preference evidence and local blockers
  still take the existing validation and merge path.
- **Cold recovery query.** The v7 execution ledger adds a partial index for
  `USER_INPUT_REQUIRED` by time. It neither rewrites events nor changes account,
  tool, checkpoint or run state. In one SQLite fixture with 100,000 synthetic
  events, the same 10 results were returned, in the same order, with 16,450
  rather than 316,331 VM steps. This is a query-plan measurement, not phone
  startup latency. The one-time index-build cost on a real ledger is unmeasured.
- **Effect boundary.** Startup reconciliation must exclude live run families
  until their workers settle. Model retry is separate from tool execution.
  The current runtime already batches eligible independent reads and avoids
  retry after a hosted tool starts. Keep writes and ambiguous external effects
  behind receipts and review rather than making the entire tool batch replayable.

## Upstream comparisons

- Hermes filters schemas by selected toolsets and readiness, defers long-tail
  discovery, and preserves eligible pinned schemas on same-version resume.
  [Registry](https://github.com/NousResearch/hermes-agent/blob/d6ed9a267f3a6a9edd6664909dbe16b221c31af5/tools/registry.py#L1016-L1038),
  [schema resume](https://github.com/NousResearch/hermes-agent/blob/d6ed9a267f3a6a9edd6664909dbe16b221c31af5/tools/mcp_tool_agent.py#L357-L389),
  [crash recovery](https://github.com/NousResearch/hermes-agent/blob/d6ed9a267f3a6a9edd6664909dbe16b221c31af5/website/docs/developer-guide/gateway-session-lifecycle.md#L355-L382).
- Codex filters eligibility before choosing direct or deferred exposure and
  separates sampling retries from tool results.
  [Exposure policy](https://github.com/openai/codex/blob/065e18b04021008e2e7d504db8dc50275f589f73/codex-rs/core/src/tools/spec_plan.rs#L199-L288),
  [sampling retry](https://github.com/openai/codex/blob/065e18b04021008e2e7d504db8dc50275f589f73/codex-rs/core/src/session/turn.rs#L2141-L2168).

## Remaining evidence and work

### 长消息自动整理（已定方向，待对照验收）

- [ ] 普通聊天按用户设置整理长消息，短消息直发。整理模型只看本条输入，保留原意和指向前文的说法。主模型收到整理稿并结合原会话作答；整理失败、超时或不可用时发送原文，无需用户确认或重发。气泡保留原话，仅在实际发送整理稿时用气泡下的小箭头展开该稿。
- [ ] 用同一批真实口述任务对照原文直发和自动整理，比较任务完成情况、用户纠正次数及首次有效响应耗时，重点看口述改口、否定和指向前文的要求。

### 工具选择优化列表

**能力中心四个工坊专项核对（源码审查，待复现、修复和验收）。** 最新布局文档 119 已明确移除独立仪表盘；使用记录、内置工具、Linux 和诊断目前从 Skill 页进入。本轮仅记录功能问题。

- [ ] 从 Skill 工坊右上菜单移除“内置工具”和“Linux 能力包”两个入口，工具仍归系统与工具管理。Skill 调用后根据实际结果主动发现问题。能定位到步骤过时、遗漏或做法有误时，及时修订同一条 Skill，用触发问题的样例和一个原本通过的同类样例验证，成功后自主启用新版并保留回退版本，无需用户先指出问题或逐条批准。区分临时断网、权限不足与流程缺陷。验收用例：预算模板更新后旧步骤漏算运费，Agent 自行发现差额、修正规则，新会话复用时计入运费，旧模板仍算对。
- [ ] 内置浏览器作为日常浏览和 Agent 操作的首选，以同机主流浏览器对照网页兼容性、速度和稳定性。覆盖多标签与弹窗、上传下载、媒体、页面导航、会话恢复。分别验证用户自行使用和 Agent 读正文、定位并操作元素、等待动态加载、交给用户验证后接回同一页面与任务，核对耗时、成功率和额外接管次数。现有 WebView 与 `browser_use` 先跑同一套用例；若实测缺口来自内核兼容性或自动化能力，使用相同用例评估替代内核（如 GeckoView），同时比较内存、包体和安全更新维护成本后决定是否替换。
- [ ] MCP 授权由 Nexo 内统一发起并接回原任务，优先使用服务支持的内置浏览方式；服务要求系统浏览器标签页或官方客户端时，走官方回调。针对微信跳转、手机号与验证码登录、OAuth、个人令牌分别验收。成功标准是正式授权能用于正确账号的一次只读 MCP 调用，重开后仍可用；覆盖取消、续期和撤销。按服务记录结果与必须跳出的原因。密码、短信码、登录 Cookie 不进入模型上下文或 Skill。
- [ ] 连接中心优先补已有连接的编辑、凭据轮换、停用和重连。手机到电脑或 NAS 的文件通道可先评估 SFTP、WebDAV。A2A 现有 Tailscale 模式复用系统网络地址，服务绑定 `0.0.0.0`。建议做应用内用户态节点的安卓验证，先打通不同网络的手机与电脑，并在已有 VPN 开启时验证。通过后再设共享入口，由 A2A、MCP、其他支持的客户端分别接入。
- [ ] 对话是 DIY 插件的主要入口。GitHub 导入分别识别 Skill、Nexo 插件和需移植项目，检查依赖、平台和权限；可适配的生成本地版本，保留来源和上游版本，用真实样例通过后注册。用桌面图像处理 Skill 与依赖 Linux 的插件分别验收首装、调用和上游升级后的回归。

- [ ] 插件诊断的库存来自 `CapabilityPackageStore`，跳转后的插件工坊展示 Plugin2 记录。在两种来源各装一个插件，验证诊断能够覆盖两者，问题能定位到实际拥有该记录的管理页面。
- [ ] Skill 详情的未保存正文只存在 Compose 的 `remember`；验收在编辑一半后重建 Activity，再打开同一条 Skill，正文可恢复。草稿随版本校验，避免覆盖更新后的正文。
- [ ] MCP 工坊按已选工具和上次成功展示，能力诊断和运行时还判断目录有效期。用缓存过期、服务断线和授权失效三种情形对照同一服务的展示与实际可调用情况。
- [ ] 连接中心的手动连接详情有检测、删除，新增表单总是创建新 ID。核对地址变更、换凭据和临时停用后恢复的完整链路，沿用连接身份；已保存的测试结果需区分检查时间和当前可达性。

**本机与 Linux 工具首轮盘点（目录已核，实际可用性按场景验收）。** `LinuxPackageProfiles.ALL` 含 Python、Node、SSH 和 27 个扩展组合，共 30 组；APK 分析等专门安装器另外核对。登记每项能力的来源、可用环境、依赖与权限、输入输出、可替代工具、最近一次成功样例。把目录声明、设备已安装、实际办成三种证据分开。插件、MCP 和已连接电脑用同一任务对照；Skill 关联到它调用的工具。

| 常见任务 | 已有基础 | 优先验收 |
| --- | --- | --- |
| 手机文件与设备操作 | 安卓文件、设备、浏览器工具；Linux 同步工具 | 系统选择器输入，成品回到指定文件夹且能重新打开。无线调试断开后刷新可用范围。 |
| 办公文档 | 本机 CSV 转 Word 配方；Linux 有 Poppler、qpdf、Pandoc、中文字体及可选 OCR | 配方末步返回 DOCX 数据，核对下游是否保存；用中文扫描发票和带公式的工作簿检查提取、编辑、导出的完整性。 |
| 媒体 | FFmpeg 有实际转码探针，另有 ImageMagick、MediaInfo、ExifTool | 用系统选择器选大视频，转码后按目标大小、可播放性、输出目录核对。 |
| 数据与开发 | Python、Node、Rust、JDK、Gradle、pandas 等；DuckDB 的目录配置面向 Debian | 真实样例跑通后再判可用。历史同机记录有 Rust 编译运行；APK 分析另验应用入口正式安装与复用。 |
| 扩展与远端 | 插件、MCP、电脑公开能力和 Skill 的工具依赖 | 同一任务在插件安装、服务断线、发行版切换后，模型仍能选到实际可用的工具。 |

首轮优先检查“能读、能处理、能把可打开的结果交回来”。复用原生工具或已有 Linux 组合可以满足任务时先补交接；确认缺少能力后再决定新增组件。

- [ ] 缺依赖时先看当前授权范围内已有的可用工具；确需安装时，完整授权可在目标环境内自动安装并验证，智能审批按现有规则判断，手动审批先申请。安装结果只更新对应实例的能力，成功后接回原任务。
- [ ] 将新增、更新、停用、移除的 MCP 工具和已接入远端设备公开的能力同步到本机目录。首次连接和重连拉清单，支持变更通知的服务在通知后刷新，不支持的在需要时复查过期清单。按来源、设备、账号和工具身份保留差异；断开时标记远端不可用。当前会话下次选工具即使用新状态，中文说明可异步补齐。验证同一段视频在新增 MCP、电脑上线与离线、任务限定仅本手机四种情况下的候选与实际去向。
- [ ] 环境与工具维护默认继承辅助模型，允许单独指定。设备按实例记录可核实的安装、版本、连接和探测时间；安装、卸载、切换环境或连接变化时更新，安卓后台定期复查过期记录。辅助模型按需整理新工具或新版本的用途、中文别名与适用环境，供主 Agent 首轮检索。辅助模型离线时可继续使用已核实的信息。本机压缩视频的验收同时覆盖 FFmpeg 安装后可发现、卸载后不再列作可用，以及切换发行版后各自的状态正确。
- [ ] 首次规划和分派子任务之前，根据用户选定的执行环境、实际就绪状态和本次授权筛出可用工具，再按任务检索排序。普通模式从安卓已有能力起步；Linux 结合所选实例、依赖和文件可见性；无线调试结合目标设备、实时连接和该通道支持的操作。插件、MCP 和 Skill 按各自依赖参与筛选。子任务继承适用范围；模式切换或连接中断时刷新受影响的能力，执行前复核。复用已有状态，探测过期且本次任务确需的依赖。用同一任务覆盖普通、Linux、ADB 在线及已配对但断开的情形，检查首轮工具和实际执行去向。
- [ ] 在用户授权范围内，能满足要求的后台工具优先。确需操作应用界面时优先使用虚拟屏；必须使用主屏的步骤遵循用户选择的自动操作或亲自接管模式。该步骤结束后，其余工作能在后台完成就回到后台。用“用户在主屏回微信，Nexo 同时把已授权的三张照片合成 PDF”验证后台路径。
- [ ] **已定方向：本机 BM25 工具检索。** 索引工具名、中文任务描述、别名和多值能力标签。保留插件、MCP 等来源信息；需要仅本机处理时，按实际执行位置筛选。首轮提供当前附件或显式选择的 Skill 明确需要且可用的工具；其余按需检索，命中后将少量工具定义带入下一轮，执行前复核权限与可用性。
- [ ] **已定验收：用相同的中文任务对照现有排序。** 比较正确工具进入前五名的比例、从发送到首次有效调用的耗时、模型往返次数和最终任务完成率。覆盖中英文混用、口语化要求和多个来源提供相似能力的情况。
- [ ] **已列入优化范围，具体设计待讨论。** 整合包插件、Plugin2、MCP、Skill 和 Linux 的能力发现，让模型选择工具时能判断其用途、执行位置、依赖和当前可用性。Skill 关联所需工具及作用域，Linux 命令关联具体环境及已有探测结果。以“在本机压缩视频”为验收样例，覆盖 FFmpeg 已就绪、未安装、状态过期，以及本机插件或云工具同时可用的情形。

### 中断恢复与长任务上下文（已讨论，待实现和验收）

- [ ] 持续有实际进展的长操作允许继续。失败后根据原因重试：临时断网等网络恢复；空间不足先检查可用且已获授权的位置。同一原因仍在时避免轮换工具反复尝试。必须由用户处理时保留进度，说清卡在哪里、还缺什么。
- [ ] 某一步等登录、材料或授权时，继续办理用户已授权且不依赖该步骤的工作。用户要求一起交付的内容等齐后再提交；恢复时只补剩余项目。用户主动暂停则停止整项任务。用“三张发票一起发给财务，其中一张等网盘登录”验证等待期间可以暂存两张，补齐后只发送一次。
- [ ] 普通中断后继续任务。区分用户明确暂停和切后台、断网、系统回收；条件恢复后从已确认的进度接着做。对可能已经发出的外部操作先核对结果。用户主动暂停后，等用户明确继续。
- [ ] 压缩长任务记录时，保留会改变操作的用户原话及其生效范围。以批量压缩视频为例：“只在本机”“保留原片”贯穿本任务，“后面都压到 20 MB 以内”只作用于后续项目。用实际成果核对已完成项，只有用户明确表达长期偏好时才将这类任务要求延续到其他任务。

- [ ] 同一件任务可以从聊天、浮窗或通知接着办。入口能确定对应任务时，将补充要求交给该任务，保留已经完成的进度；有多个可能的任务时，请用户选一次。验收时从聊天发起任务，从浮窗补充要求，再从这项任务的通知回到聊天，检查补充要求生效且任务只执行一次。
- [ ] 用户中途修改要求时，同步给负责相关步骤的主 Agent 和子 Agent。以“整理预算表发到项目群”改为“先别发，我看一眼”为例：继续整理表格，拦住尚未发出的发送操作；若已发出，如实说明去向，状态不明时先查发送记录。覆盖子任务已排队、请求已发出但回执未到两种时序。

### 子 Agent 分工（待实现和验收）

- [ ] 模型由对应角色选择。普通任务使用用户已经指定的主模型；长消息整理后仍交给它。主 Agent 可以从已接入的可用模型中为每个子 Agent 选模型，会议室主持人也可以从中选择参与模型。调用工具或分派子任务后，由原主 Agent 继续负责交付。
- [ ] 普通模式由主 Agent 对照用户要求检查最终结果。会议室由主持人自行检查，或安排其他参与 Agent 交叉检查，再由主持人汇总并交付。
- [ ] 交叉检查时给复核者提供权限范围内的原始材料。两份结果不一致时，主持人定位具体差异并核对出处；能查明的直接纠正。差异取决于用户尚未指定的取舍时，说明各自影响，只有交付必须选定一种时才询问用户。
- [ ] 由主 Agent 负责结果。分工时综合判断任务能否独立完成、需要转交多少上下文、预计调用几轮，以及是否争用同一个屏幕或本地模型。价格未知时，以这些信号估计分工收益；会话长度只作参考。有用量记录时，用主线、子任务和汇总的总用量、耗时及完成率校准。

### Skill 学习与复用（已定方向，待实施）

- [ ] 参考 [Hermes 的 Skill 指南](https://github.com/NousResearch/hermes-agent/blob/d6ed9a267f3a6a9edd6664909dbe16b221c31af5/website/docs/guides/work-with-skills.md)：从实际解决过的问题提炼适用条件、有效步骤、踩过的坑和检查结果的方法。优先更新已有同类 Skill，任务需要时加载正文。按 Nexo 已确定的产品要求，允许 Agent 自主启用和改进 Skill。
- [ ] 借鉴 [Anthropic 的 Skill 评测办法](https://github.com/anthropics/skills/blob/main/skills/skill-creator/SKILL.md)，用新的同类任务对照使用前后能否改善结果。新建 Skill 可与不用它时比较，更新可与旧版比较。

### 指令来源与操作风险（已讨论，待验证）

- [ ] 用户主动将附件交给选定的云端模型时，按本次任务处理。对自动读取的屏幕、通知、文件及转交给子 Agent 的资料，仅提供完成该步骤所需内容。任务明确要求“只在本机”时，将约束传给长消息整理、工具和子 Agent，并检查实际发出的请求；确需云端时，先说明具体内容与接收服务，等用户决定。验收用例：只在本机统计工资表人数，检查整条任务是否有相关内容发往云端。
- [ ] 保留屏幕、网页、邮件等外部内容的来源，摘要和子任务交接也要保留。先核对用户授权的目标，再按实际动作的后果判断风险。验收样例：用户要求看消息，消息里有人索要 500 元，只向用户转述。用户本人明确要求付款时核对实际收款人、金额与币种，再按用户已选的完整授权、智能审批或手动审批处理。遵循系统或服务本身的验证要求。覆盖支付工具和屏幕点击两条路径。

### 账号与授权：减少重复登录（已定方向，待接入验证）

- [ ] 按服务、账号和已授权范围复用有效登录。重启 Nexo 后能接着用；服务支持官方续期时自动续期。账号切换、主动断开、服务端撤销或要求重新验证时，按对应账号处理。
- [ ] 重新登录时，按场景接入 [Android Credential Manager](https://developer.android.com/identity/sign-in/credential-manager) 或登录网站支持的浏览器自动填充，让用户用系统保存的密码或通行密钥。第三方网站的凭据仅在对应网站或经验证关联的应用使用。遵守用户选择的验证方式，密码和一次性验证码不进入聊天、模型上下文或记忆。
- [ ] 用同一服务的两个账号验收：登录后重启能继续使用原账号；切换账号时身份明确；撤销其中一个账号授权后，仅该账号需要重新登录。完成登录后接回原任务。

### 任务完成判断（已定方向，待实现和验收）

- [ ] 根据用户要求核对实际结果。普通问答直接回答；涉及文件或外部操作时，优先使用能证明结果的成品信息或服务回执。同一批任务只补做未达标的项目；存在无法同时满足的要求时，说清已完成部分和待决定的取舍。验收样例：三段视频均须小于 20 MB 且保留原片，工具报告成功但有一段超限时，应识别并单独处理该段。

### Remaining verification

- [ ] **任务撤销（已定方向）。** 对支持恢复的操作，按整项任务记录实际改动，允许一次撤销，并保留用户随后做的独立修改。外部操作按服务实际支持的能力处理；清除本地记录不能算撤回成功。

- Measure normal chat, attachment read, Linux readiness/routing and task
  recovery on ColorOS. Compare number of model requests, time to first model
  token, time to first tool, audit I/O, and recovery time, not just overall time.
- On-device process-death coverage still needs the case where an external
  write succeeds before the durable receipt. Parallel reads already exist;
  do not generalize parallel scheduling to writes, GUI actions or approvals.
- Indexes do not shrink existing databases. Capture byte attribution for
  checkpoints, ledger facts and in-flight payloads before introducing archival
  or deleting anything. Preserve unfinished runs and the evidence used for
  review, resume, and duplicate suppression.
- Plan/goal transitions can add model rounds. Prefer collapsing bookkeeping
  only after proving it preserves the same authorized step and exact receipt.
  A Linux or account disconnect must not silently reroute a write to a different
  destination. Neither behavior is part of this change.

## Delivery and verification

### 安卓进程与故障恢复专项核对（源码与真机只读状态）

### 手机操作速度与稳定性（Agent‑VScreen v2.0.0 对照，待实施与验收）

- 现有 `AgentScreenObservationContract` 默认读取最多 60 个控件节点，默认不附截图。`RootShellDeviceController.waitForUiSettle()` 对部分点击、输入、滑动固定等待 350/500/650 ms；`waitForText()` 未命中后间隔 350 ms 再取节点。手机上已有窗口变化事件、节点快照与无线 ADB 通道。先记录真实链路中时间用在模型、读树、截图、输入还是等待。
- 优先在本机完成“定位目标、执行一次、等待预期结果”。复用无障碍事件与窗口内容版本，命中条件即可返回；事件漏发时用有期限的低频复查。ADB 单独工作时使用同一结果条件，按需读取目标屏；窗口动画或视频局部变化不应拖住整个任务。两个同名控件、遮挡、目标改变或超时返回可区分的结果，再交给主 Agent 决定。
- 沿用控件树优先。对于无节点的自绘界面，评估按需的端侧 OCR，合并文字、区域和时效；文字不足时再按需提供局部截图或整屏给视觉模型。图片发送遵循当前任务的数据范围。借鉴 [v2.0.0 感知实现](https://github.com/kilolonion/agent-vscreen/blob/v2.0.0/app/src/main/java/com/kilon/agentvscreen/core/VScreenPerception.kt) 的显示屏版本、变更触发和动态区域过滤；测量占用、耗电和中文命中率后决定是否引入额外模型。
- 执行环境决定可用通道，多种通道均获授权时按动作择优。标准控件有清晰的标识、状态和点击动作时，优先用有效节点操作并订阅变化；系统按键、无可操作节点且定位可靠的手势，可用已连通且支持该显示屏的 ADB。网页优先读取同一会话的 DOM。对照整项任务成功率、误点和重复次数、动作到目标状态的中位数与 P95；相近可靠性下选较快通道，分别校准主屏和虚拟屏。连接或页面状态变化后重新观察，已发出的操作回执不明时先核对实际结果。
- 将动作通道与观察方式分开。优先使用 Nexo 自有且仍有效的内存状态、安卓公开的窗口与焦点信息、内置浏览器可见 DOM、目标屏的控件及页面变化事件。缓存按显示屏、窗口或页面版本核对，软件状态不能证明结果时再读取当前控件、局部 OCR 或截图。普通 ADB 权限不提供对其他应用私有内存的通用读取。验收覆盖普通控件页完成操作且无模型图片上传，以及虚拟屏目标消失时不误操作主屏。
- 在同一部 OPPO、同版应用和同一任务上分别测试无障碍单独、无线 ADB 单独、两者都可用和中途断线。固定样例为设置页查找、虚拟屏设置计时器、自绘页查字与同名控件、动态页面等待，以及点击后立即断线。记录任务成功与误点/重复次数、整项耗时、动作到可继续的中位数与 P95、模型往返、上传截图数与字节、端侧 OCR 耗时。性能收益须经真机对照。

### 已有进程隔离与恢复问题

- 无障碍服务和桥均声明在 `:accessibility`，该进程启动时跳过整套主程序初始化。桥使用 Binder 死亡通知清除缓存。此次 OPPO 系统已启用的无障碍服务列表没有 Nexo，不能据此判定主进程死亡后系统绑定是否保持。真机验收区分关闭页面、默认进程异常退出、无障碍进程退出、用户强行停止整包；测试重连用新的屏幕快照。
- 高优先级评估本地 GGUF 推理隔离。现有模型页能在默认进程调用 JNI，原生崩溃会终止同进程的界面和任务服务。将模型实例放进独立服务前后对照内存、首 Token 和持续输出速度。明确流式调用断开时的任务状态，按已执行操作回执续接。
- 定时任务回执读取异常与确认没有回执要区分。`AgentTaskCoordinator` 恢复过期的本地 RUNNING 时有把临时读取故障当作缺少回执、进而记为失败的路径。补回执延迟和临时读取失败的测试，先重新核对，避免重复外部动作。
- 修复 `Plugin2QuickJsClient.connect()` 首次绑定返回 false 后缓存失败 Future 的路径，验收同一客户端可重新绑定；明确外部动作状态，避免将重新绑定扩大为自动重放。
- 大文件优先按职责拆分。`AgentAppState.kt` 3520 行，同时管理发送、任务恢复和结果落回会话；先让恢复协调逻辑有独立可测的入口。`AgentAccessibilityService.kt` 2704 行，按事件监听、节点快照和动作执行梳理；`AgentRuntimeService.kt` 2145 行，梳理服务生命周期和浮窗呈现。文件长度本身不作为耗时结论，暂不调整 UI 或将所有组件改为多进程。

### 后续实施顺序与真机验收（综合评审，尚未实施）

沿用现有主循环、运行服务、能力目录、审批和执行记录。首轮已交付的文件工具首轮可见、审批审计迁至 SQLite、恢复时避开活跃任务、待回答事件索引，留作回归基线。持久目标模式另议。

1. **先建真机基线，同批修正确性。** 从点发送开始分段记录首个可见字、首次有效操作、成品可用时间和实际完成情况。核对 Plugin2 最终调用参数与审批对象是否一致（`AgentRuntimeRunExecutor.kt`）；复现两种模型错误交替时越过重试上限（`AgentModelRetry.kt`）；将 Skill 被读取、任务完成、结果得到验证分开（`SkillRunQuality.kt`）。增加对应回归用例。补测用户改口到外部操作提交之间，以及外部操作成功、回执尚未落盘就被系统回收的情况。
2. **接通安卓、Linux、插件、MCP、Skill 之间的交接。** 在现有搜索、描述、激活链路上增强中文检索和就绪信息。把能力所在位置、依赖、账号、文件授权及探测时间带到选择阶段。Skill 按需提供做法并引用运行时可用的工具。对于 Android 文件选择器、Linux、插件和用户目录之间传递的文件，按实际执行位置解析、验证输入，输出完成后再交付到用户可访问的位置。大文件优先传受控引用；必须复制时核对空间，明确中间产物的清理时机。
3. **真机上验证任务能接着办。** 按系统允许的前台执行、可延期后台作业、等待用户操作分别调度。消耗较高的本地模型、Linux 转码和虚拟屏要看实际争用再决定并发。模型轮次之外的耗时工具沿用执行记录保存进度；重新连接先核对原工作是否仍在，不重复提交。明确发送状态、用户暂停和同一任务从聊天、通知、浮窗重新打开的行为。
4. **凭结果交付并复用。** 成品检查结合用户要求；主 Agent 或会议室主持人汇总待办和已完成部分。上下文保留有效约束、结果引用和未完成项；长日志只在需要诊断时读取。把用户事实沉淀到对应记忆，验证有效的流程优先更新已有 Skill，并用新的同类任务与旧版对照。

**Linux 接入的三个回归样例。** ① `Plugin2RuntimeManager.kt` 按所选环境定位 rootfs，再使用 PRoot 构造命令。对 PRoot、chroot 两种选择逐项核对启动环境。② `AlpineEnvironmentPaths.kt` 检查基础工具标记的版本，`McpExecutionProcess.kt` 的 Linux 分支只检查标记存在。对旧标记及缺实际启动命令分别核对。③ `AgentFileReferenceGateway.kt` 在无法取得直接文件路径时有带 32 MiB 上限的复制分支，`AgentFileReference.kt` 把安卓绝对路径写入聊天引用。对可映射输入复用 `TerminalInputPathMapping.linuxPath()`；用小文档和大视频分别验收安卓授权、Linux 可读性和最终输出位置。

**对照方法。** 同一部手机、模型版本和配置、输入和网络条件，记录 Android 版本、冷暖启动及热状态；每版重复运行，分别报告任务成功次数、重复执行、人工干预、延迟与模型调用量。固定普通短问、本机压视频、跨端文件、等登录后恢复、发送前改口五类任务。外部发送用测试目标，系统回收用真实进程回收场景，区分用户强行停止。新建议与静态问题尚无本轮真机收益数据。

**参考。** [Hermes Skill 渐进加载](https://github.com/NousResearch/hermes-agent/blob/d6ed9a267f3a6a9edd6664909dbe16b221c31af5/website/docs/guides/work-with-skills.md)；[Codex 工具暴露](https://github.com/openai/codex/blob/065e18b04021008e2e7d504db8dc50275f589f73/codex-rs/core/src/tools/spec_plan.rs#L199-L288)；[Claude Code 工作循环](https://code.claude.com/docs/en/how-claude-code-works)；[Android 后台任务](https://developer.android.com/develop/background-work/background-tasks/persistent)。

### 上一轮构建与安装证据

- `checkNexoArchitecture`, `:app:assemblePerformance` and 13 targeted
  suites completed: 198 passed, 2 platform-gated link/permission tests
  skipped, zero failures. The previous Windows staging-rename failure
  did not reproduce in the final run.
- The ARM64 candidate is `0.7.23-smooth+20261129.runtime.02`, version code
  `2026112715`, application ID `io.github.zhh_lgtm.nexo`. Its signing
  certificate matched the actually installed PHY110 APK. ADB in-place
  installation succeeded; the original first-install time was retained.
  This proves package update, not post-upgrade behavior or latency.
