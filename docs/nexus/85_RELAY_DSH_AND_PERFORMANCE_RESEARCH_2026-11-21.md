# Nexo 调研：中转站账单、DSH 插件、会话卡顿

日期：2026-11-21。本次只读查源码，未改产品代码、UI 或配置，未安装插件，未请求用户中转站或调用付费模型。新增的只有这份调研记录。以下区分「上游源码可证实」「Nexo 已有路径」与「后续待验收」。

## 1. CC Switch 能看到什么，Nexo 缺什么

参考 [CC Switch v4.0.37（2026-11-20 发布）](https://github.com/farion1231/cc-switch/releases/tag/v4.0.37)。它把三种不同的数据放在一起，不是所有站都能通过一个推理 Key 获取完整商业数据。

| 数据 | CC Switch 怎么获得 | Nexo 后续该怎么做 |
|---|---|---|
| 能调用哪些模型 | 请求供应商的模型发现端点；兼容接口需处理基础地址、版本前缀与覆盖路径 | `RemoteModelFetcher` / `RemoteModelReconciliation` 已有能力。保留原始模型 ID、能力、别名与站点特色字段；未知能力不自动判为支持 |
| 公共参考单价 | 内置价格、手工配置、从 `models.dev` 导入或同步，并可配置供应商倍率/用请求或响应模型匹配。请求统计由代理记录或导入会话日志，再按价格估算 | `AgentTokenPriceStore` / `AgentTokenPricing` 已能按提供商与模型算输入、输出、缓存命中与写入；`AgentOfficialPriceRefresh` 的刷新源是厂商官方价格。新增参考来源，但不要把厂商价格当中转站真实扣款 |
| 站内余额、账单或套餐 | 官方/OAuth、已知站型模板或用户启用的自定义查询；模板按站型读取上下文所允许的余额，不会自动得到所有中转站的实际单价 | 给每个已配置提供商加独立的只读能力适配。配置密钥仍只有提供商一个入口；同一种凭据复用，不重复填 |
| 延迟、失败率、吞吐 | 依靠真实请求、测试及日志，不是模型目录里有答案 | `AgentRequestMetrics` 已按 HTTP 尝试记录首包/首段文字、总用时、用量、状态、重试和价格快照，也能计算输出吞吐。按站点、账号/分组、请求模型、响应模型和协议版本汇总，标注样本数，区分 `429`、超时、流中断和用户停止 |

源码：[CC Switch 余额模板](https://github.com/farion1231/cc-switch/blob/v4.0.37/docs/user-manual/zh/2-providers/2.5-usage-query.md)、[用量与定价](https://github.com/farion1231/cc-switch/blob/v4.0.37/docs/user-manual/zh/4-proxy/4.4-usage.md)、[模型拉取](https://github.com/farion1231/cc-switch/blob/v4.0.37/src-tauri/src/services/model_fetch.rs)、[定价服务](https://github.com/farion1231/cc-switch/blob/v4.0.37/src-tauri/src/services/model_pricing.rs)、[供应商价格设置结构](https://github.com/farion1231/cc-switch/blob/v4.0.37/src-tauri/src/provider.rs)。

### 优先接的两种站型

1. **Sub2API 先做**。参考 `v0.2.24`：`GET /v1/usage` 用现有推理 Key。站点能返回当前 Key 的限制、用量、按模型统计；没有 Key 级限额时可能返回钱包/订阅。区分「账号余额」「Key 剩余」「窗口剩余」；不要把没有总限额当零余额。另有 `GET /v1/sub2api/billing`，带 Key 可以查分组倍率、个用户覆盖、当前高峰倍率及时间，简化模式或不满足条件时不可用。**这个接口提供有效倍率，不提供每个模型的基础单价**；倍率有了、基础价或计量规则没有，还是不能算准确单价。对旧版或改版不存在的接口要降级。来源：[路由](https://github.com/Wei-Shaw/sub2api/blob/v0.2.24/backend/internal/server/routes/gateway.go)、[用量实现](https://github.com/Wei-Shaw/sub2api/blob/v0.2.24/backend/internal/handler/gateway_handler.go)、[Key 计费倍率](https://github.com/Wei-Shaw/sub2api/blob/v0.2.24/backend/internal/handler/gateway_key_billing.go)。
2. **New API 第二个做**。参考 `v1.0.0-rc.51`：`GET /api/pricing` 可给按量/按次模式、模型倍率、输出与缓存倍率、可用分组；受站点定价页配置和用户权限影响。先和当前 Key 能见的模型取交集，再确定分组、计量单位、倍率与来源；不能拿匿名价代表该账户。公开价接口没有必要发送 Key。`GET /api/usage/token/` 在此版接受只读校验的推理 Key，查的是这把 Key 的额度，不是账号钱包。CC Switch 查账号余额的 New API 模板用的是 `/api/user/self`，需要**站点账号 Access Token + 用户 ID**，不是聊天的 Key。可以不配置账号令牌就使用模型和 Key 级能力；不要硬套模板里的 `quota / 500000 = 美元`，要核对站点版本、额度口径、兑换/显示单位；只有额度就保留额度单位。来源：[New API 路由](https://github.com/QuantumNous/new-api/blob/v1.0.0-rc.51/router/api-router.go)、[定价返回](https://github.com/QuantumNous/new-api/blob/v1.0.0-rc.51/controller/pricing.go)、[状态与额度单位](https://github.com/QuantumNous/new-api/blob/v1.0.0-rc.51/controller/misc.go)。
3. **其他兼容站**：先保留标准发现、手工价、真实请求指标；确认常用站的协议再做适配。不要照搬可执行 JS，把「自定义」限制为用户显式启用的只读请求和固定 JSON 字段映射。默认限同源 HTTPS，禁重定向携带凭据和向公共目录发送密钥，不读浏览器 Cookie，不要求管理员令牌，不访问充值/改价接口。401/403 表示未授权或权限不足，404/HTML 意味着未确认或不支持；都不等于没钱或不支持推理。

### 账单设计和验收

- 数据分别保留：**站内实扣**（只有站方账单能与请求可靠关联时）、**站内价估算**、**官方参考估算**、**手工估算**、**未知**。不能拿整个钱包的前后差当作某一次请求的扣费：其他设备和 API Key 可能共用钱包，请求也可能延后入账。无法匹配就保持两条记录。
- 价格携带提供商/账号或 Key 作用域、分组、模型别名、请求/响应模型、币种/额度单位、计价方式、时间戳及来源。按量时输入、输出、缓存读写分别处理；生图、视频、语音可为按次/张/秒/字符，不强塞进 token 表。保留请求时的价格快照，不用今天价改写历史，不用未知/参考低价绕过预算。
- 先用样本和测试站验证同一个模型在两个分组、余额与 Key 限额不同、无限额、人民币/美元/站内额度、无授权、静态报表与账单差异、倍率切换与 `404` 降级。评估队列限并发，页面访问或手动刷新优先，后台不持续轮询；测速默认用已有请求，主动探测要告知可能扣费。
- 最终能达到「同一个提供商的推理 Key 填一次并共享」；如果站点把账号身份与推理 Key 分开，只为确实需要账号级数据的人在同一处可选添加查询令牌，不以管理员凭据换便利。

## 2. DSH / DSH Go 到底怎么兼容

- **DeepSeek Harness（DSH）** 是引擎及其 Web/Desktop/其他 profile 的插件平台；npm `@deepseek-ai/dsh` 的 `latest` 检查返回 `0.2.2-rc.5`（预发布版本，不应当作稳定兼容基线）。**DSH Go** 是独立开源移动项目，[v1.3.0 于 2026-11-20 发布](https://github.com/ccch1mneyyy/dsh-Go/releases/tag/v1.3.0)，通过内置 Linux 跑一套引擎或连接已有主机。该版本构建脚本默认固定 `DSH 0.2.2-rc.1`，桥接包 `dsh-go-bridge 0.4.0`；不是手机直接运行任意桌面安装包，也不是 DeepSeek 聊天 API 的功能。来源：[官方引擎](https://github.com/deepseek-ai/deepseek-harness)、[npm dist-tag](https://registry.npmjs.org/@deepseek-ai%2fdsh/latest)、[移动端构建脚本](https://github.com/ccch1mneyyy/dsh-Go/blob/v1.3.0/runtime/build-runtime.sh)。
- **DSH 插件不只一种**。`dsh.bundle` 是主机运行逻辑；`dsh.client` Web UI 可能依赖 DSH 专用 Cordis 客户端、路由和会话；`dshGo` 则是移动端声明式界面清单，主机要有桥接。七类贡献（输入快捷、消息动作、状态条、面板、工具入口、会话动作、轮次备注）和文件/音频/语音/微通道/浮层能力要按清单、协商与实际调用验收。普通工具卡可随 DSH 会话记录走，不代表 Nexo 自己的会话能自动运行这个工具。
- **Nexo 不是零起步**。前次 `63_DSH_MOBILE_COMPATIBILITY_RESEARCH_2026-11-17.md` 是旧参考，本次对照 v1.3.0 看过当前实现：`DshHostClient` / `DshStreamClient` 已有 `/dsh-go/v1` 目录、视图、用户调用、资源与流；`DshProtocol`、`DshViewDocument` 已有七个原生插槽解析、两版视图以及扩展能力；`DshHostsScreen`、`DshConversationEntry` 与用户手势/权限有现成入口。给 Nexo 模型暴露的 `DshRunTools` 只有读目录/读面板数据，**不会替用户点按钮、不等于把 DSH 插件变成 Nexo 工具**。未见其中提供 DSH 插件安装、桌面 Web bundle 在 Compose 内直接加载或本地引擎一键托管的完整路径。没有真实主机和本机插件测试，本结论是源码核对而非兼容通过。
- 上游 [桥接协议](https://github.com/ccch1mneyyy/dsh-Go/blob/v1.3.0/docs/design/native-plugins-protocol.md)、[主机矩阵](https://github.com/ccch1mneyyy/dsh-Go/blob/v1.3.0/docs/plugins/hosts.md) 还明确区分：DSH Go 手机本机有桥接；其 stock SSH 模式不等于自动拥有原生桥接；它自己的远程中转模式不放行 `/dsh-go/*`。Nexo 首测应该是有明确受信认证、能直接到达桥接协议的主机，确认 HTTP、WS、重连分别可用；API 模型中转站与这里的 DSH 主机中转是两件事。

### 具体插件分档（市场固定版本与 npm manifest 静态核对）

| 目标 | 静态判断 / 建议 |
|---|---|
| 官方 quick、usage、toolbox 示例 | 优先。分别验输入与消息动作、只读用量/动态数据、工具入口/会话动作/轮次备注。先做一个纯只读面板，再加真实点击；能否挂在 Nexo 每一个获批的入口要逐个看 |
| 官方 files、readaloud 示例 | 第二批。验安卓文件选择、上传限制、取消、资源过期、音频播放/语音能力与前后台切换。Nexo 客户端有限制（单文件 8 MiB、合计 16 MiB），不能直接承诺任意文件可用 |
| `@ccch1mneyyy/dsh-media@0.2.1` | 公开清单有 `dshGo.v=1`、`minApp=1.0.2`，但 `contributes` 为空。不是能直接接入的 Nexo 原生生图面板。先看其主机工具结果和 Nexo 现有生图链如何安全映射；不伪报 Nexo 为 DSH Go 以绕过最低版本 |
| `@liustack/modlens@3.27.2` 图片理解、`@liustack/modsearch@5.10.11` 联网搜索 | npm 清单有 Web 客户端，没有 `dshGo`。可评估其主机能力能否经过插件提供的正规接口或专门适配器转接；不能把 Web 半侧直接当原生插槽。Nexo 已有相似能力时优先比较缺失功能，而不是同时跑两套 |
| `dsh-context@0.78.2` 上下文面板、`@xmanrui/dsh-im@5.8.0` 消息接入 | 依赖 DSH Web 客户端注入；没有 `dshGo`。上下文面板不应把 DSH 会话 ID 直接当 Nexo 会话；消息接入另有第三方账号、外部收发与凭据，优先留在授权主机，首批不接 |

来源：[市场固定条目](https://github.com/ccch1mneyyy/dsh-Go/tree/v1.3.0/market/plugins)、[示例](https://github.com/ccch1mneyyy/dsh-Go/tree/v1.3.0/examples/plugins)、[Web 面板设计](https://github.com/ccch1mneyyy/dsh-Go/blob/v1.3.0/docs/plugins/web-panels.md)。DSH Go 根许可 AGPL-3.0，检查的桥接包及示例各自声明 MIT；已核对的市场包有 MIT 和 Apache-2.0。复制、修改、打包分发前仍需分别审核实际文件、依赖和许可，不用根许可证替代子包核查。按明确的接入门槛与验收来做，不承诺整个市场一键兼容。

**推荐落地顺序**：① 不扩 UI、不装本地 Node，先通过现有主机入口，用固定版本真实主机跑通 quick＋usage；记录目录、view、WS、重连、版本和拒绝范围。② 再验 files/readaloud，并为用户点名的 1–2 个市场插件核对 server/Web/原生三条路径；所有文件、剪贴板、音频和网络能力都明确所发往的主机，不因插件安装自动获权。③ 只有确定必须离线独立运行时才评估隔离的本地引擎：不能在 UI 进程跑第三方包，不能复用 Nexo 私有目录或给整个手机文件树；单独评估体积、冷启、内存、发热、进程释放、授权和签名更新。不常驻、不抢主界面启动资源。DSH Go 的 [冷启动研究](https://github.com/ccch1mneyyy/dsh-Go/blob/v1.3.0/docs/design/runtime-cold-start.md) 也记录了 Node 插件加载在 proot 下的开销；其数字是特定模拟器的旧测量，不套用到 Nexo。

## 3. .9 仍卡：下一轮从哪查、先降低哪一点效果

**已经知道**：用户在 .9 仍感觉严重卡顿；本次 ADB 列表为空，无法采新包帧时间。上一轮 191 帧/116 超时只属于 .8 的混合累计样本，不能套到 .9；旧包 UI 线程和绘制提交都有慢帧。上一轮复用材质 modifier 只减少效果重建，没有停止每次画面变化时对背后的采样；不应把这一步当成解决了滚动卡顿。

**本次查到的可验证点**：`AgentAppShell` 用 `captureForTopBar` 录顶栏所用的背板，`AgentChatBody` 又用 `layerBackdrop` 录底栏所需的消息背板；这个结构可能会让同一片长会话的绘制在滑动期间走多层记录/合成。正式认定前需要用同一场景分别绕开顶栏采样、底栏采样做 A/B，再去看帧主线程、RenderThread、GPU 和后台负载。`AgentRunStore` 已有 **80 ms** 文本增量合批，不要重复加一层延迟；重点检查合批之后历史列表扫描、活动尾消息 Markdown/布局、嵌套滚动跟底是否仍放大更新。空会话也卡就优先追首屏与材质；仅长回复卡再追 Markdown/流式。

| 优先级 | 试验或改法 | 保留／验收 |
|---|---|---|
| P0 真机对照 | 同一 PHY110、同一构建类型、设置、刷新率和热状态，各重复冷启动、长会话滑动、弹窗、离线模拟长回复/多个工具事件。先记录 FrameTimeline、主线程/RenderThread 和调度，再做单项 A/B。测首屏可交互、P50/P95/P99、超时比例、持续 CPU/温度；不发真实付费请求、不用历史会话跑工具 | 单次 `gfxinfo` 或 Debug 与非 Debug 的差值不能当修复效果。必要时另外量同源码的接近生产构建，只作为独立分组；不直接替换手机安装身份 |
| P1 最小视觉让步 | 先在会话顶栏/底栏试「保留玻璃底色、圆角、高光和边缘，快速滑动时不做实时折射，必要时只对顶栏改静态雾面」。如 A/B 证明重采样是主要热点，再缩小采样面积或改用滚动期间稳定的背景；使用稳定的动态切换条件，避免每帧切开关 | 不改字号、布局、图标、文字清晰度、图片/视频分辨率或整套主题；避免停手时闪一下。无测量收益就撤回降效 |
| P1 无损后台 | 将稳定历史区和当前流式尾块隔开，尽量只增量更新新增文本；对 Markdown 已完成块复用解析/布局，完整正文、工具顺序和结束事件不能丢。检查首屏前是否有重复磁盘读取、服务/索引/本地模型抢 CPU，按需加载且避免后台接入持续轮询 | 恢复、工具提示、停止与文本复制都不延后；空闲、滑动、生成三种负载分开观察 |
| P2 构建与图片 | 同源码另测 R8/接近生产的变体及启动热点，若证明主要是构建/JIT 则另定开发包策略；历史缩略图按显示尺寸解码缓存，进入预览才按原图需要加载，不降低预览品质 | 同签升级、权限、ABI 及性能数据分别核验。只在测量证实收益时采用 |

测量方法参考 [Android 官方帧渲染诊断](https://developer.android.com/topic/performance/vitals/render) 与 [Perfetto FrameTimeline 数据源](https://perfetto.dev/docs/data-sources/frametimeline)。方案阶段尚无任何性能提升百分比或降温数字。边界：本次不更改界面或行为；真正要动时优先按上表做小面积双方案对照，再经已有 UI 授权范围收敛。
