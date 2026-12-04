# Nexo 整改与验收执行计划

- 计划日期：2026-11-30
- 依据：`Nexo未完成任务清单-2026-11-30.md`、`NEXO_PRODUCTION_AUDIT.md`、当前工作树源码及 `docs/nexus/123–125` 与相关 build 回执的只读对照
- 项目工作树：`F:\NEXO\NEXO_WORK_20261125`
- 当前源码基线：HEAD `c2341613ac3990afecb567bffdbe612a5356cb67`；`app/build.gradle.kts` 为 `versionCode=2026112926`、`versionName=0.7.23`
- 计划用途：将真实代码整改、缺少自动化测试、只需设备/真实服务验收分流，避免把实现、测试和验收混为同一状态。
- 范围：本计划不授权 GitHub 同步、正式发布、数据清理或未批准的 UI 改动。模型检测入口及模型状态标记已由用户明确提出；当前源码已存在对应未提交实现，本计划仅安排核验和验收。

## 1. 现状与计划原则

当前工作树有大量未提交和未跟踪内容，不能把工作树、`.runtime.28` APK 和较早生产审计快照当作同一源码制品。审计报告所写的 `F:\相比\NEW-NEXUS` 目录当前没有源码；实际检查目录为 `F:\NEXO\NEXO_WORK_20261125`。开始执行前必须保留现有工作树，不重置、不清理、不覆盖既有改动，并为本计划每个验证记录实际 commit、dirty 状态、APK 哈希、包名、版本码和签名指纹。

每项状态采用以下口径：

- **开发整改**：当前代码仍有风险、缺少所需产品能力，或已有记录证明路径失败。必须修改并进行代码/测试验证。
- **自动化补测**：已有实现，但关键边界缺少可重复测试。先补测试；测试失败后才转为开发整改。
- **设备/真实服务验收**：代码和替身/模拟器证据已有，剩余证据只能由 OPPO、真实账号、真实服务或跨网环境提供。不得以模拟器或替身冒充通过。
- **已完成阶段证据**：存在实现或一次阶段回执，但整项仍须达到本计划的通过门槛后才可关闭。

所有运行结果应分为“通过 / 失败 / 未验证 / 不适用”，注明环境、候选版本、步骤和证据路径。未知结果不算成功；取消和超时需记录实际终态。

## 2. 先行基线与发布阻断

### 2.1 建立可追溯候选基线

**动作**

1. 只读保存当前 Git 状态、HEAD、变更清单和未跟踪清单；不执行 reset、clean、stash、checkout 或覆盖式复制。
2. 读取 `.runtime.28` 构建日志和模拟器安装回执，核对该 APK 的 versionCode、versionName、applicationId、签名、ABI、SHA-256，以及它对应的源码改动范围。
3. 将生产审计问题逐条标为“当前源码存在 / 当前源码已修改但未验证 / 当前源码未找到 / 需制品或运行时验证”。当前工作树里存在风险迹象不自动等于某个 APK 中必然存在；版本码相同也不等于制品内容相同。

**通过门槛**：每个候选 APK 都能对应一份具体源码状态和哈希；已有未提交工作不被覆盖；任何无法建立映射的旧报告明确标记为历史证据。

### 2.2 P0 安全整改

| ID | 当前问题与证据 | 整改方向 | 通过门槛 |
|---|---|---|---|
| SEC-01 Runtime IPC | Manifest 中 `AgentRuntimeService` 为 exported；外部来源此前按 package name 识别，未校验签名。证据：`app/src/main/AndroidManifest.xml:335–337`、`AgentRuntimeService.kt` 的 `onBind`/消息来源判定。 | Breeno/小爱依赖跨应用 Messenger，不能直接关闭 export 或要求它们持有 Nexo 签名权限。保留导出服务，但每条消息依据框架提供的 UID、该 UID 唯一所属包、包名 allowlist 和 `PackageManager.hasSigningCertificate(..., CERT_INPUT_SHA256)` 校验；继续保留 handoff source、operation 和 run ownership 检查。 | 错误 UID、普通/同名非 OEM 签名包、共享 UID、伪造 handoff 和未授权操作全部拒绝；签名轮换仍按 Android signing lineage 验证；OPPO Breeno 与目标小米小爱入口真机联验通过；拒绝事件无敏感信息泄露。 |

**SEC-01 执行记录（2026-11-30）**：已在当前工作树增加 `AgentRuntimeCallerPolicy`，并将运行时调用方判定改为 UID→唯一包名→已固定 SHA-256 signer 的顺序；使用 PackageManager 的签名校验 API，未知包、未知签名、UID 不明确时 fail closed。外部入口只能启动相同来源的 CHAT 任务，并只能读取/取消/确认/接续同来源任务；Nexo 内部调用保留原权限。未添加 Nexo 自有 signature permission，避免破坏既有 OEM 调用链。当前候选指纹为 Breeno `4b9095b0b71b655a83d52d80ab9f6ab75ae92d981ff18d41377bcba324d486ee`、小爱 `c9009d01ebf9f5d0302bc71b2fe9aa9a47a432bba17308a3111b75d7b2149025`。APKMirror 页面在不同版本的公开签名信息中重复报告这些指纹（Breeno 12.3.7beta/11.9.1；小爱 8.3.30.4420、7.8.5.0419/7.5.13.0016）；这属于第三方签名元数据，不是 OEM 证明，也不能代替目标机实测。自动化测试 `AgentRuntimeCallerPolicyTest`、`RuntimeVoiceSupplementTest`、`AgentRuntimeWireTest` 已通过（Gradle Debug unit test）。新增只读采集脚本 `scripts/verify-runtime-entry-callers.ps1`，可采集已连接设备上目标包的 UID/共享 UID 包/系统安装标记/安装 APK 证书并与候选 pin 比对；已通过 PowerShell 解析检查，当前运行因没有授权设备而按设计退出，未修改设备。**SEC-01 尚未关闭**：需在每个要保留的 OEM 入口设备上确认 UID 包映射、安装包签名证书及真实 handoff；共享 UID 入口按当前策略拒绝，若真机显示合法包使用共享 UID，先复核安全边界再决定，不自动放宽。代码整改与本地回归通过后，真机验收单列为发布阻断，继续推进 SEC-02 的独立整改；本项整体验收尚未关闭。
| SEC-02 登录 WebView | 插件登录 WebView 接受一般 HTTP(S) 导航并读取页面 Cookie；空字段路径可能回传该 host 的全部 Cookie。证据：`ui/pages/plugin2/Plugin2LoginWebViewActivity.kt:79–136`。 | 登录会话使用域名 allowlist、HTTPS-only 和受限 redirect；Cookie 只允许按明确 domain/path/name 交接，清楚区分 session cookie 与一般网页数据；默认不导出整站 Cookie。 | HTTP、未授权域、开放重定向和未授权 Cookie 均被拒；合法登录/回调可完成；日志、持久化和结果包不包含未授权 Cookie。 |
| SEC-03 插件页面 bridge | Plugin2 页面注入 JavaScript bridge，当前 WebViewClient 未充分限制导航来源、origin 和 frame。证据：`agent/plugin2/Plugin2PageHost.kt:295–323` 及 bridge 方法实现。 | 不可信网页不暴露通用高权限 bridge；必要时使用 origin allowlist、顶层 frame 校验、最小方法集、严格 schema、任务权限复核和重放防护。页面导航越过信任域时移除 bridge。 | 恶意 iframe、第三方 redirect、伪造/重放消息无法触发工具、登录或设备操作；授权页面既有能力仍可用。 |
| SEC-04 全局 cleartext | `network_security_config.xml` base-config 仍为 `cleartextTrafficPermitted=true`。证据：`app/src/main/res/xml/network_security_config.xml:3`。 | 默认关闭明文；逐项迁移远端至 HTTPS。回环模型服务只允许明确 host/port 和专用客户端例外，不能因此放开 LAN/公网目标。 | 测试服务器证明远端 HTTP 请求失败；需要的 loopback 服务继续可用；DNS/重定向不能把回环豁免扩展到外网。 |

**SEC-01 本地回归补记**：临时文件清理已改为仅由进程内令牌解析，畸形描述符拒绝路径不使用外部路径；`checkNexoArchitecture` 和 99 项定向单测通过。设备采集脚本比对签名时排除 APK Source Stamp。运营商/OEM 真实交接验收状态不变。

**SEC-02 执行记录（2026-11-30）**：登录 Activity 按 Manifest 读取独立 WebView 资料目录和私有进程配置。插件登录必须经过当前已批准、可运行的安装版本，使用 `plugin.json` 明确声明的 HTTPS origin、回调路径和 Cookie 范围。Cookie 从固定 URL 对应的 Cookie 视图按请求与声明的交集交付，空名单不读取；宿主核对回执会话、页面和安装版本。未改登录页按钮、布局或文案。`checkNexoArchitecture` 和 `Plugin2LoginPolicyTest`（14）、`Plugin2CoreTest`（5）、`AppProcessPolicyTest`（4）全部通过。此前没有 `login` 声明的第三方插件需要补声明。**设备/服务商验收仍开放**：确认真实 HTTPS 跳转、回调、Cookie 清理与取消后立即重开、旋转/进程重建，以及登录过程不向未批准来源交付凭据；WebView 导航和请求回调不是完整网络过滤器，不能凭 JVM 测试宣告跨域网络隔离。普通插件页面的来源和 frame 约束由 SEC-03 处理。

**SEC-03 执行记录（2026-11-30）**：插件页面改用 AndroidX WebKit 的来源限定消息接口；宿主每次检查来源、顶层 frame、当前插件目录、消息格式和当前安装版本及批准状态。请求序号按文档递增，回执通过发起请求的 frame 返回，页面切换后丢弃旧回执。远端导航和插件外资源不进入插件 WebView，内容安全策略限制 frame 与外部脚本；保留现有 Nexo 随包 SDK、`aicode` 别名及同插件子页。直接调用私有 `.call` 接口或内嵌旧 SDK 的插件需迁移；不支持新消息接口的 WebView 不回退到旧接口。`checkNexoArchitecture`、27 项定向单测和 SDK Node VM 消息收发验证通过。**设备验收仍开放**：需在目标 Android WebView 上实测插件页及子页、导航中的旧回执、未经许可的 frame、老插件兼容性和合法调用。插件审批继承策略独立由 SEC-07 处理。

**SEC-04 执行记录（2026-11-30）**：Android 网络安全配置默认拒绝明文，仅列出三个精确回环 host。模型客户端默认 HTTPS；本机模型目录、推理、下载和内嵌喜鹊改用绑定目标 host/port 的回环客户端，强制数字回环解析、禁用代理与重定向。既有局域网 HTTP 模型服务和下载需要迁到 HTTPS。`checkNexoArchitecture` 和 108 项定向单测通过，其中本机测试服务器验证指定端口可用、非授权端口不发请求、回环重定向不跟进。**设备验收仍开放**：验证 Android 实际网络策略、真实本机服务与喜鹊回归。Android 网络安全配置不能替代 raw Socket、外部进程的独立传输策略；A2A 配对和加密单列 SEC-06。

这些工作涉及安全边界和后台逻辑。若为完成它们需要新增或改变用户可见的授权页面、提示、弹窗或交互，先另行说明位置、内容和影响并取得用户同意；不因此阻塞纯后台修复与自动化测试。

### 2.3 P1 高风险整改与风险处理

| ID | 当前问题与证据 | 整改方向 | 通过门槛 |
|---|---|---|---|
| SEC-05 Provider API key | `ProviderEntities.kt:37` 仍有 Room 普通 `api_key` 字段；已有 MCP/部分 OAuth 凭据的 Keystore 机制不能代表 Provider key 已迁移。 | 设计兼容迁移：将 secret 移入 Keystore-backed 加密存储，Room 保存 secret reference；明确多账号、备份、恢复、Keystore key invalidation 和旧版升级策略。迁移中不丢失现有凭据。 | schema、普通备份、日志均无可读 API key；旧数据库逐版迁移保留配置；进程中断和 Keystore 不可用时状态安全且可诊断；API 调用仍可使用已迁移密钥。 |
| SEC-06 A2A 明文 LAN | A2A LAN/Tailscale endpoint 可生成 HTTP URL。证据：`fork/a2a/A2AInboundConfig.kt`、`A2ATransport.kt`。 | 为设备/peer 建立配对身份和认证加密传输；明确区分 Tailscale 隧道内流量与直接 LAN 连接，不把“有 VPN 地址”视为应用层已认证。 | 未配对/撤销 peer 无法连接；移动网络/隧道断开时不降级发送敏感明文；合法 peer 的任务和重连通过。 |
| SEC-07 插件特权批准 | `Plugin2Store` 导入/安装路径存在 `approvePrivileged=true` 默认链路。 | 安装与高权限执行授权分开；按插件声明能力做最小范围审批；升级时比较权限增量并重新授权。用户可见授权交互若变化，先获 UI 同意。 | 未批准的高权限调用全部被执行门拒绝；普通插件仍可安装；权限扩张需要新授权；卸载/撤销立即失效。 |
| SEC-08 Accessibility 数据边界 | Accessibility Service 能读取较广的窗口事件/内容；这是用户系统设置启用的核心能力，不等同公开组件漏洞，但需最小化数据访问。 | 以活跃任务和明确授权为生命周期边界；任务外不采集，取消后停止读取并清理暂存内容；日志和遥测脱敏。 | 任务外事件不进入持久化；取消、强停和权限撤销可停止采集；屏幕内容不进入普通诊断日志。任何权限说明 UI 变更需先获同意。 |
| SEC-09 原生推理隔离 | GGUF 新增 `:gguf` 服务；LiteRT/MNN 等仍有同进程 JNI 崩溃路径。独立进程不是 `isolatedProcess` 沙箱。 | 依据引擎崩溃风险逐步移出主进程；以稳定 run ID/Binder 协议传递请求、取消、结果和 crash state；不要无条件重放未知完成状态。 | 分引擎注入 native crash；主进程保持可用；不重复计费/提交；任务状态为成功、失败、取消或未知且可恢复。 |
| SEC-10 数据库迁移完整性 | 当前 migration chain 和测试覆盖已比审计快照改善，但不证明所有历史真实数据形态。API key 明文为独立问题。 | 使用历史 schema fixture 和 Room migration test helper，覆盖每个支持升级版本、列/索引/FK/default/数据保留；维护 schema export。 | 从支持的最老版本到当前版本迁移逐项通过；真实数据字段保持；不存在 destructive fallback 静默删库。 |
| SEC-11 发布门禁 | `app/build.gradle.kts` 仍有 `checkReleaseBuilds=false`；release workflow 运行 lintDebug 而没有完整 lintRelease；plugin-runtime 当前没有专属测试。 | 开启/配置 release lint；CI 执行 release lint、目标单测、插件运行时测试、必要 instrumentation、架构和制品校验。签名 secret 留在 CI secrets 属正常做法。 | clean CI job 绿色；失败和 skip 有明确原因；发布制品经过证书、applicationId、versionCode、ABI、16KB ELF/ZIP 和 SHA-256 检查。 |
| SEC-12 Native 供应链 | 部分 IRIDIS/MNN 预编译库来源与可复现性证据不足；Magpie 已有 pinned source/hash 路径，应分别评估。 | 为每个 native artifact 固定上游版本/源码、构建环境、许可证、下载哈希和输出哈希；不可复现项列明确风险与豁免。 | 由 CI 从固定来源重建或校验哈希；APK 内库与构建清单一致；16KB page-size 检查针对实际 APK 内所有 `.so`。 |

**SEC-05 执行记录（2026-11-30）**：Room v33 移除明文 `api_key` 列，使用 Android Keystore 管理的密钥，对每条 Provider API Key 做绑定 Provider ID 的 AES-GCM 加密。密文与配置同一事务提交；升级中加密失败会回滚，旧库保留以便重试。普通备份不导出 API Key；加密逻辑备份和完整迁移支持在目标设备重新加密。Runtime 远程快照去除连接凭据，已认证的 OEM 入口在 Nexo 进程用已安装配置解析模型。`checkNexoArchitecture` 通过；定向回归 118 项中 116 通过、2 项因 Windows 符号链接权限跳过。覆盖旧数据库升级、迁移失败回滚、按 Provider 隔离密文、备份和模拟跨设备恢复、OEM 请求配置解析。**设备验收仍开放**：Android Keystore 原地升级、真实 API 调用、跨设备恢复、签名入口及旧 LSPosed 快照清理。不得把历史旧备份或此前设备残留视为已擦除。

**SEC-06 执行记录（2026-11-30）**：LAN 和 Tailscale 模式的入站 HTTP 引擎只监听 `127.0.0.1`。外部访问需要部署可信 HTTPS 前端，并显式配置其 HTTPS 地址；不再从 LAN/Tailscale IP 或 HTTP Host 生成可配对地址。远端出站使用 HTTPS，校验已批准的协议、主机、端口和解析地址范围，关闭代理与跳转，配对码拒绝明文地址。入站令牌鉴权与身份归属使用同一次读取；令牌轮换后旧连接不能建立新请求，已有任务流在下一次读取前终止。`checkNexoArchitecture` 和 92 项 A2A 定向单测全部通过。**仍未关闭**：当前设置只提供共享令牌及整体轮换；独立设备身份、逐设备签发和撤销需要明确的配对交互，未获界面改动同意。可信 HTTPS 入口、真机跨网切换和重连待验。独立整改可以继续，SEC-06 不计为验收完成。

**SEC-07 执行记录（2026-11-30）**：移除目录、ZIP、GitHub、热重载、回滚和 Agent 安装入口的自动批准参数。批准变为设备本地 no-backup 文件，按插件 ID、安装路径和完整 `plugin.json` 内容寻址；旧 registry 中 `approved=true` 与完整迁移备份不能恢复授权。带 runtime、登录、Provider、UI/config 页面或 hook 的插件，在原安装批准有效且升级权限集合未扩大的情况下才能继承授权；权限增加、来源更换、回滚扩权都回到待批准。待批准插件不进入工具/UI/style/provider operational 列表，运行时 QuickJS/Linux/宿主 bridge、旧页面回调及 Agent 工具都校验当前批准和同一安装副本；Provider 调用额外核对当前插件 Provider 声明。升级删掉的 Provider 会清理，撤销和卸载会删除安装批准。`checkNexoArchitecture` 与 67 项 Plugin2、页面策略、Agent 集成和完整备份定向测试通过。**批准交互仍未实现**：现有 Plugin2 Center 没有 capability review/approval UI；按用户全局 AGENTS.md，不自行新增授权弹窗或卡片按钮。复杂插件因此保持待批准而不能执行。需要用户授权改变现有安装成功/待批准状态展示与批准入口后才能实现该 UI；真机测试快速撤销、 resident worker、跨进程和第三方安装仍开放。

**SEC-08 执行记录（2026-11-30）**：确认 Accessibility Service 仍按 Android 服务权限收到系统窗口/文本变化/滚动事件；空闲事件只更新短期内存代数和等待信号，屏幕树及截图仍须同 UID 显式 Binder 请求，节点快照 LRU 最多 12 项且断连清空，滚动细节仅在短暂匹配观察期间采集；等待持久化事件只有阶段和次数。修复 Binder 截图 PNG 跨进程缓存：单次读取后删文件，失败解码也删；拒绝越界/符号链接风格路径；写入/进程启动时清除过期文件，并限制 5 分钟、单文件 24 MiB、总量 48 MiB 和最多 4 项。`checkNexoArchitecture` 和 48 项定向单测全部通过。**设备验收仍开放**：确认系统事件监听待机行为、ColorOS 无障碍强停和用户撤权后 IPC 停止，以及截图进程重启清理。报告结论不应描述为空闲时没有接收系统事件。

## 3. 只需补自动化测试的事项

下列事项先补测试，不预设其实现一定有缺陷；测试失败后再新增对应开发问题。

| ID | 现有实现/阶段成果 | 要补的自动化测试 | 通过标准 |
|---|---|---|---|
| TEST-01 模型批量探测 | 已有 `ProviderConnectionProbe.test`、`ProviderConnectionHealthStore.modelRecords`、候选筛选函数和 UI 批量循环；单测已覆盖本地/停用/非文本模型排除。 | 注入探测器假实现；覆盖顺序、进度、单项失败继续后续、取消当前/后续项、provider/model 被编辑或删除、wire model ID 变化、OAuth account generation 变化、过期健康记录、异常脱敏。 | 只对启动时符合条件且调用前仍符合条件的云端文本模型发请求；取消后不再发新请求；旧配置结果不覆盖新状态；状态/计数准确；异常不回显密钥和原始错误 URL。 |
| TEST-02 Provider health 与会话投影 | 同一 `modelRecords` flow 已接入 `AgentAppState` 和会话模型选择状态。 | ProviderModelsTab 与聊天选择器对同一成功/失败状态的呈现一致；provider/model ID 改动时不串状态；过期结果退回未知；当前被选模型状态变化时无闪烁或错误选中。 | 列表和会话选择器在状态写入后同步；仅匹配当前 provider ID + internal model ID + wire model ID 的新鲜记录。 |
| TEST-03 插件运行时 | QuickJS/WAMR 有隔离实现，plugin-runtime 无专属测试。 | 沙箱边界、CPU/内存/时间限制、恶意脚本、宿主调用授权、并发取消、服务死亡、输入/输出 schema 和版本兼容。 | 超限或非法插件不能越权/拖垮主进程；合法插件结果与调用回执一致。 |
| TEST-04 Runtime IPC 安全 | 有 UID 来源识别及 exported service。 | 未授权 UID、同名伪包、签名不匹配、错误 action、畸形/超大 Bundle、重复请求、权限撤销后调用。 | 所有非授权变体拒绝且无副作用；合法集成方回归通过。 |
| TEST-05 WebView 信任边界 | 有登录 WebView 与 Plugin2 bridge。 | 跨域 redirect、恶意 iframe、scheme downgrade、cookie domain/path/name、返回页面、桥接消息重放。 | 未授权来源不能读取凭据或触发宿主操作。 |
| TEST-06 附件持久交付 | 已有归档、重放保护和 SAF 权限处理。 | 在临时写入、flush、close、移动/发布、登记每个边界进程退出；模拟不支持原子重命名的 SAF Provider。 | 无半成品标成功；已发布未登记可对账；不重复交付、不覆盖用户后续编辑/删除。 |
| TEST-07 Room migration | 当前存在迁移链与部分 v6→v32、31→32 测试。 | 补所有支持版本 fixture、索引/FK/default/nullability/数据和中断升级；迁移后读写关键凭据引用。 | 每个来源 schema 到目标 schema 的结构和数据断言通过。 |
| TEST-08 release CI | 当前 instrumentation probes 已存在，但覆盖范围有限；release lint 缺失。 | 补 release lint job、必要 instrumentation job、原生 artifact verifier 和 test summary。 | CI 按目标分支/发布条件执行且日志可追溯；本地/CI结果不互相冒充。 |

## 4. 只需设备或真实环境验收的事项

除非出现失败，本节不新增“功能开发”任务；验证发现问题时再转单修复。

### 4.1 OPPO PHY110 候选包验收

前置：SEC-01 到 SEC-04 的 P0 修复进入候选；候选包源码状态、签名、versionCode、APK SHA-256 固定；先保存设备已有安装版本/数据状态。未获得用户额外授权前，不执行卸载、清数据、降级或覆盖 Eta。

| 验收组 | 场景 | 需记录 | 通过条件 |
|---|---|---|---|
| DEV-01 性能基线（清单 01/B） | 冷/热启动、短问、长输出、附件、本机视频；GGUF/LiteRT CPU/GPU/NPU/MTP 支持路径。 | 同模型/量化/输入/输出长度；实际 backend；load、首 token、prefill、decode、总耗时、内存；至少多次并报告中位数/P95。 | 无与同条件基线相比的质量回退；性能声明只覆盖实际测过的设备、模型与 backend；用户手选配置不被覆盖。 |
| DEV-02 GGUF/进程故障（清单 03） | 离开页面、服务进程退出、主进程系统回收、无障碍断连、用户整包强停。 | 进程状态、任务状态、重连时间、首 token/持续速度、已交付结果、重复请求数。 | 服务崩溃不无故拖垮主进程；系统回收按稳定 run ID 恢复；整包强停不被绕过；没有重复交付。 |
| DEV-03 自动任务深睡（清单 06/Eta C） | 定时任务、重启、Doze/厂商深睡、组合触发、迟到回执、真实服务已受理但 App 无回执。 | 外部执行次数、run/task ID、排队/授权/执行/回执阶段、锁屏/Doze条件。 | 成功/失败/未知终态正确；只有服务明确未受理或支持幂等重试时才能重发；不重复回执、不长期挂运行中。 |
| DEV-04 Linux/成品（清单 08） | PRoot Alpine/Debian 安装与 guest shell、Node、FFmpeg；大视频、OCR、公式表格、APK 分析和 SAF 成品目录回写。 | ABI、挂载、启动阶段、stderr、退出码/信号/时长、输入输出长度和 SHA-256、SAF grant。 | 环境探针成功才标 Ready；真实任务可完成并回写用户选定目录；失败可定位且不留下伪成功/半成品。 |
| DEV-05 手机操作（清单 09） | 同一任务分别用无障碍、无线 ADB、双通道和虚拟屏；中途断线、控件变化、自绘页。 | 成功率、误点/重复、P50/P95 状态等待、总耗时、模型往返、截图数量与字节、目标 display ID。 | 虚拟屏失联绝不把操作发至主屏；通道选择依据可用性；失败后不重复危险动作。 |
| DEV-06 浏览器（清单 10） | OPPO WebView 多标签、多层弹窗、跨来源消息、返回、下载/上传、媒体、进程恢复与真实 OAuth。 | Android/WebView 版本、URL来源、父子页面回执、下载文件 hash、OAuth账号和撤销结果。 | 仅合法 origin 可回传；返回到正确页面；上传下载内容完整；真实登录可续接任务。 |
| DEV-07 Skill/Memory（清单 11） | 后台触发学习；用户纠正、同 ID 修订、新会话复用、失败回退、个人/项目记忆隔离。 | 模型加载状态、证据输入、Skill 版本/权限差异、读回正文 hash、旧/新样例结果。 | 不把任务完成等同于可复用；新会话确实读到完整版本；未验证内容不发布；退化后回退且项目间不串。 |
| DEV-08 Connector/Plugin（清单 07/10/12，交付 A） | 每个真实服务分账号验授权、调用、续期、撤销；WorkBuddy ACP回复/成品；插件 Android/Linux/远端宿主。 | 服务和账号、权限scope、远端 task ID、流式 cursor、artifact长度/hash、实际 host/runtime/version。 | 真实结果可读回；断连可恢复/撤销；外部动作幂等；成品可打开；远端执行标为远端。 |
| DEV-09 Tailscale/NAS（清单 13） | 手机从 Wi-Fi 与移动网络连接家中电脑/NAS，隧道断开、peer撤销、只读/写入范围。 | 路由、VPN状态、认证身份、文件路径、长度/hash、撤销后的访问结果。 | 当前 VPN 保持；跨网调用有认证加密；断网/撤销失败关闭；只访问用户选定范围。 |

### 4.2 模型可用性检测真服务验收

这是新增用户功能的验收，不与 OPPO “模型性能基准”混为一项。

- 入口位于模型服务商列表；使用显式用户点击触发，不后台自动批量探测。
- 每个远端已启用文本对话模型串行发送最小短请求；请求禁用工具、网页、设备操作和自定义 body；设置单模型超时，逐模型写入状态；允许取消后续检测。
- 本地/局域网 Provider、本地来源模型、停用模型、专用媒体模型跳过。UI 文案需明确“文本调用”且“可能计费”。
- 模型列表与会话选模共享同一健康状态流；绿色点仅代表最近一次文本探测返回非空文本，红色感叹号代表最近一次探测失败；超过新鲜期或模型 wire ID 改变时不沿用旧状态。
- 用受控 API stub 覆盖 200非空、空响应、401、403、404、429、超时、断网、取消和 OAuth 账号切换；然后只对用户配置且允许的真实 Provider 做小规模 API smoke test，确认请求次数与账单/调用日志一一对应。
- 该探测不能证明工具调用、长上下文、图片/音频/视频、生图质量、配额长期可用或性能达标；媒体模型需单独设计低成本且无意外副作用的测试流程。

## 5. 清单 01–13 与 A–D 工作分解

本表是总跟踪表；前两节定义的安全修复和测试项优先于普通验收。

| 项 | 当前判断 | 工作归属 | 关闭条件 |
|---|---|---|---|
| 01 真机基线与运行统计 | 指标和 run/request 关联代码/测试已有；缺当前候选在 OPPO 的完整基线。 | DEV-01；必要时 TEST 补阶段关联。 | 冷/热、短问、附件、本机视频均有可解释阶段耗时、首个有效动作和人工介入记录。 |
| 02 防重复执行 | 替身重启/迟到回执恢复与稳定 ID 已有；真实外部幂等语义缺。 | DEV-03、真实测试邮箱；先 TEST 故障窗口。 | 服务端只执行一次且得到同一结果；不支持幂等/查账时结果可保持 UNKNOWN 并人工对账，不自动重提。 |
| 03 Android 进程恢复 | GGUF 独立进程和本地 crash/reconnect 回归已有；OPPO故障/性能缺。 | DEV-02；LiteRT/MNN进程隔离归 SEC-09开发。 | 主进程与模型服务故障语义满足 DEV-02，强停尊重系统行为。 |
| 04 长消息/分工 | 优化、原文回退和 subagent 基础代码已有；真实模型保真和收益未证。 | 自动样例测试 + 真实模型小样本验收。 | 短消息不额外整理；数字/约束/附件引用不丢；失败回原文；对比分工质量/耗时/用量。 |
| 05 工具环境选择/刷新 | BM25、别名和能力快照实现已有；环境变化后的选择一致性未完整验证。 | TEST 状态失效/刷新；DEV-05/DEV-08联验。 | 连接、授权、Linux实例、ADB状态变化后，候选与实际执行目标一致并再次校验权限。 |
| 06 中断、附件与撤销 | 重放防覆盖已测；首次半写、移动后未登记等窗口仍需测试/可能需修复。 | TEST-06后 DEV-03/DEV-04。 | 故障注入无半成品/重复交付；撤销只回滚任务造成且未被用户再编辑的修改。 |
| 07 智能审批/账号 | 本地审批和 Keystore OAuth session 有代码/测试；真实双账号与风险用例缺。 | DEV-08真实账号；SEC-07批准链；相关自动测试。 | 两账号切换/续期/撤销正确；外部内容不能提升授权或改变“仅本机”边界。 |
| 08 Linux/成品目录 | 安装/归档实现有；Alpine guest 模拟器启动曾超时，OPPO工作流缺。 | 故障定位开发项 + DEV-04。 | rootless安装至实际样例/选定目录回写完整；依赖可用性准确。 |
| 09 ADB/无障碍/虚拟屏 | 多通道实现和定向测试存在；同机数据对照缺。 | DEV-05。 | 成功率/误点/延迟/断线和截图量数据完整；display隔离成立。 |
| 10 浏览器/185连接器 | `.28` 模拟器本地弹窗回归有；185项是离线目录核验，不是185服务接通。 | TEST-05 + DEV-06/DEV-08逐服务验收。 | 每个宣称可用的连接器有入口、真实授权、实际调用/回执、续期/撤销证据；未验项不标已接通。 |
| 11 Skill/分层记忆 | 有生成/修订/回退实现与样例；有 `reusable:false` 和 `model is not loaded` 反证。 | 改进状态语义/加载前置是开发项；DEV-07验真模型。 | 成功证据、可复用判定、发布版本和新会话实际读取分开；失败不冒报成功。 |
| 12 插件工坊 | QuickJS/安装回退有；plugin-runtime缺专属测试，真实第三方多宿主未验。 | SEC-07、TEST-03、DEV-08。 | 依赖检查、安装、调用、取消、升级、回退覆盖；运行 host 真实标记。 |
| 13 Tailscale/NAS | 读取现有Tailscale地址/A2A路径有；应用内节点和SFTP/WebDAV全链路未证且有HTTP。 | SEC-06整改；DEV-09跨网评估与验收。 | TLS/认证、VPN共存、移动网络、撤销和文件范围/hash全部通过。 |
| A WorkBuddy | 授权/中转/任务状态替身有；ACP流式回复和成品读取缺，真实公网注册缺。 | 开发ACP/artifact + DEV-08真实账号。 | Nexo注册/回调就绪后，真实账号完整发起、续流、打开成品、续期和撤销。 |
| B 本地模型速度 | 有引擎级样本及MTP策略；产品聊天端到端同机对比缺。 | DEV-01/DEV-02，放在候选性能阶段。 | 固定模型与样例，多次报告backend、首token/prefill/decode/温度和失败回退；不把解析优化称推理提速。 |
| C Eta任务/统计/能力配置 | 模拟器恢复回执/阶段指标实现有；OPPO深睡和真实服务触发缺。 | DEV-03；能力健康与静态声明分离属于 TEST/实现核查。 | OPPO重启/Doze/组合触发下终态和次数正确；每个能力有真实可用证据。 |
| D 性能/桌面APK | `.28`有模拟器原地升级/对齐回执；release lint、供应链和OPPO总验收缺。 | SEC-11/12开发门禁 + DEV最终回归。 | P0/P1关闭或风险签署，CI门禁过，制品身份与数据升级可追溯；未验收清单随包报告。 |

## 6. 推荐实施批次、依赖与决策门

### 批次 0：冻结证据，不动现有工作

完成 §2.1。产出：基线登记表、候选 APK/源码映射、风险项快照。未完成此批，不进行会覆盖当前大量 dirty changes 的操作。

### 批次 1：P0 安全阻断与自动化回归

按 SEC-01 至 SEC-04 处理；并为每个修复同时补 TEST-04/05 的负向和正向案例。每批只改一个信任边界，先跑最小定向测试，再做源码/Manifest/WebView 静态复查。**决策门 A：**任何 P0 未关闭，不开始正式候选发布判断。

### 批次 2：P1 凭据、插件批准、传输和原生隔离

按 SEC-05 至 SEC-10 排序：凭据迁移和插件审批先于真实账号/插件联验；A2A传输先于跨网；数据库 migration 测试先于 API key schema 改动；原生隔离先于本地模型真机故障基准。**决策门 B：**数据迁移、授权链、传输风险有明确修复与测试记录后，才扩大真实服务测试。

### 批次 3：缺测试项和现有模型检测功能验证

完成 TEST-01 至 TEST-08。模型批量探测按顺序逐模型，不并发冲击服务商；进度/取消/配置变化/OAuth账号变化/过期状态全部通过。检查会话选模与 Provider 列表显示同一记录；本地模型不发请求。此批只做替身测试，真实 API 只安排少量 smoke test 并先确认可能费用。

### 批次 4：代码可完成的功能闭环

处理 A WorkBuddy ACP/artifact；Alpine guest 超时；Skill复用状态语义；能力实时刷新；A2A/connector健康与配置一致性；WorkBuddy与插件环境标记。每个功能先有本地可重复测试，再申请/安排外部凭据或设备验收。

### 批次 5：OPPO 实机窗口

同一设备同一候选版本依次完成 DEV-01 到 DEV-08；优先执行可回滚、只读的基线，再执行会调用真实服务或生成计费内容的用例。已连接 Nexo 候选包升级时先核对 applicationId、签名和版本码；不得卸载、清数据、降级或覆盖 Eta。**决策门 C：**设备验收未完成的清单项目保留“未验证”，不以通过模拟器替代。

### 批次 6：真实账号、跨网和正式候选发布门禁

逐项完成 WorkBuddy、邮箱/会议/网盘 OAuth、Tailscale/NAS；随后跑 SEC-11/12 的 CI release lint、全量测试、仪器测试、签名、ABI、16KB、artifact hash 和原地升级。**决策门 D：**只有安全阻断关闭、关键任务无重复执行/丢件、候选制品可追溯后，才能作发布决定。GitHub同步不属于本计划授权范围，需单独明确授权。

## 7. 每项工作统一回执模板

```text
ID / 标题：
类别：开发整改 / 自动化补测 / 设备验收 / 真实服务验收
测试基线：HEAD、dirty 状态、applicationId、versionName/versionCode、签名指纹、APK SHA-256
环境：设备型号/Android/WebView/网络/账号类型/服务配置
触发步骤与输入：
预期结果：
实际结果：通过 / 失败 / 未验证 / 不适用
执行次数与数据：
失败日志/回执路径：
是否产生远端副作用或费用：
影响范围与回滚方式：
后续动作与责任批次：
```

## 8. 总体完成条件

- P0 有修复、负向测试和合法路径回归；P1 已修复或有具体、可追溯的剩余风险决策。
- 只缺自动化测试的事项全部有明确断言和 CI 执行结果；失败项重新分类为开发整改。
- 真机、真实账号、外部服务和跨网项目有实际设备/账号记录；未执行的保留未验证。
- 模型可用性状态只表示最近一次短文本调用结果，不被误解为模型全能力、长期稳定性或性能证明。
- 最终 APK 与源码状态、签名、版本码、ABI、16KB检查、SHA-256和升级结果一一对应。
- 无用户批准不得新增或修改与本计划无关的界面；GitHub同步、正式发布和不可逆设备操作均不由本计划默认授权。

## 9. 主要核查依据

- 用户提供的 `Nexo未完成任务清单-2026-11-30.md`：13项及A–D边界、`.runtime.28`候选和真机/真实服务缺口。
- 用户提供的 `NEXO_PRODUCTION_AUDIT.md`：P0/P1/P2安全、发布和供应链发现；其审计源码目录当前缺失，需以当前源码与候选制品复核。
- `docs/nexus/123_OPEN_ITEMS_DELIVERY_20261127.15.md`、`124_ANDROID_AGENT_LOOP_AUDIT_2026-11-29.md`、`125_NEXO_OPTIMIZATION_BACKLOG_2026-11-29.md` 及对应 build logs。
- 当前工作树代码：Runtime/Plugin2/Provider credentials/A2A/Room/release workflow/health probe/Android tests。所有静态核查结论都需由相应自动化测试或设备/服务回执关闭。


**SEC-09 执行记录（2026-11-30，分阶段）**：完成 MNN 第一阶段原生进程隔离。MNN JNI 调用从主进程 `MnnRuntimeManager` 移入同 UID 私有 `:mnn` bound service；请求/文本流通过 Binder 回调和 `SharedMemory` 传递，取消使用独立 `oneway` Binder 入口。主进程以会话 + 单次 Provider request ID 建立 no-backup journal，只保存模型 ID、请求摘要和状态、不保存提示词；同 ID 重放/参数冲突拒绝，进程重启时 RUNNING 转 UNKNOWN；Binder 死亡时标记 UNKNOWN，错误不可自动重试。Native crash guard 的加载和生成尝试记录宿主 PID/进程名。`checkNexoArchitecture` 与 `:app:testDebugUnitTest --tests "io.github.mangi.nexo.agent.model.MnnIpcContractTest" --tests "io.github.mangi.nexo.AppProcessPolicyTest"` 通过；`git diff --check` 通过。**SEC-09 不关闭**：LiteRT-LM 和本地 embedding JNI 仍在主进程；当前没有绑定 `:mnn` 的 Android instrumentation/服务死亡端到端自动化；本轮没有在线设备（`adb devices -l` 为空），未验证真实 MNN native abort 后主进程存活、取消到 native 的响应、流式恢复和设备温控/内存行为。后续继续隔离 LiteRT 与 embedding，补服务端到端故障测试，并保留真机分引擎 crash 验收。

**SEC-09 进展记录（2026-11-30，第二阶段）**：Embedding 的 `ModelInfo.from` 与 `EmbeddingEngine` 初始化/计算/释放现已移至同 UID 私有 `:embedding` Binder 服务；主进程保留资源互斥、后端选择、运行快照、向量维度/有限值校验和 crash guard，并按宿主 PID/进程名记录 native load/compute 尝试。IPC 请求包含模型哈希、路径、后端及输入的摘要；主进程 no-backup journal 持久化状态，重启时 RUNNING 转 UNKNOWN，宿主死亡时 UNKNOWN 且不重放。宿主按摘要和 request ID 二次拒绝重复/不匹配请求。修正 MNN instrumentation probe：绑定服务后杀死宿主 PID，等待 Binder death，验证主进程存活并可重新绑定新宿主。`checkNexoArchitecture`、AndroidTest Kotlin 编译和 19 项定向 JVM 测试（embedding IPC 4、embedding runtime 3、MNN IPC 6、进程策略 6）通过；本轮改动的 `git diff --check` 通过。**仍未关闭 SEC-09**：探针尚未在设备执行，因 `adb devices -l` 无在线设备；未验证真实 LiteRT embedding native abort、MNN native abort、运行中的 Binder death UI/任务恢复和设备后端行为。LiteRT 聊天 `LiteRtLmRuntimeManager` 及其 conversation/生成/JNI 路径仍在主进程，需继续整体迁移（含图像引用、流式、取消、状态与 crash attribution），再补完整服务端到端验证和真机故障验收。独立进程是同 UID crash containment，不作为权限沙箱声明。

**SEC-09 进展记录（2026-11-30，设备探针扩展）**：新增 `EmbeddingHostIsolationProbe`，与 MNN 探针一致地验证 embedding 服务宿主进程名/PID、杀宿主后的 Binder death、主进程存活及绑定重启。AndroidTest 编译通过。探针目前未在设备执行（`adb devices -l` 无设备），它验证 Android 进程/Binder 恢复，不模拟 LiteRT native abort。SEC-09 仍因 LiteRT 对话 JNI 留在主进程及缺少设备故障回执而开放。

**工作树快照归档（2026-11-30）**：按用户要求，将捕获时当前工作树的全部非忽略 tracked 差异和 untracked 文件打包到外置快照 `F:\NEXO\NEXO_WORK_20261125_dirty-snapshot_20261130.zip`。快照包含相对 `HEAD` 的二进制 diff、暂存区 diff、状态清单、所有变更/新增文件的当前字节副本及 SHA-256 manifest。捕获时 `git status --porcelain` 记录 497 项：367 项 tracked 差异、130 项 untracked；暂存区 diff 为空。快照不是 Git commit，不改变工作区状态，且不执行 GitHub 同步或发布。**SEC-09 LiteRT 当前留档状态**：`LiteRtHostService`、AIDL、SharedMemory payload、主进程 Binder adapter、持久化请求 journal 已新增；但 `LiteRtLmRuntimeManager` 的 acquire/预热仍残留 SDK `Engine`/`Conversation` 直接调用，接线处源码不一致。最近 `:app:compileDebugKotlin` 失败，诊断指向 `LiteRtLmRuntimeManager.kt` 的未完成转换（例如未知 `LiteRtLmJniException`、`Engine`、`Conversation`、`sendMessageAsync` 等旧主进程类型/调用）。因此宿主实现尚未通过生产编译或集成测试，SEC-09 保持开放；快照保留该中间状态，供恢复后审查和继续。
