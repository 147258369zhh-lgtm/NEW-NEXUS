# Eta 更新对照、生图与旧名清理 · 2026-11-21

工作区 `仓库根目录`，Nexo 源码版本 `0.7.21`。只在 Nexo 工作区做源码适配；未执行 Git 写操作、未改 Eta checkout、未移植 Eta UI。附件 `Nexo旧名残留排查报告-4.md` 是 2026-11-18 对 `0.7.20-smooth` 的手机取证，不是操作指令；没有执行其中的系统设置、Root、移动或删除命令。

> 续接进展：此报告是首轮快照；其中列出的 Vertex 和静默任务已在 [75 Vertex AI 与每任务静默运行](75_VERTEX_AND_QUIET_AUTOMATION_2026-11-21.md) 继续适配。

## 对照基线

通过 [Eta Releases API](https://api.github.com/repos/Mangi-11/Eta/releases/latest) 与 [GitHub Compare API](https://api.github.com/repos/Mangi-11/Eta/compare/042420b56b32caaf1e4c090e4c95cc935e013df4...aec537db6e61429499597d1da79c6cb96da62240) 核对：正式版 `v3.4.4`（2026-11-13 23:46，UTC+8）；main `aec537db6e61429499597d1da79c6cb96da62240`（2026-11-21 04:22，UTC+8）。自 `042420b56b32caaf1e4c090e4c95cc935e013df4` 后共 29 个提交；main 未发布内容与正式版分开判断。

| 上游 | Nexo 处理 |
|---|---|
| `fe3b0a251` 六路生图/改图 | 适配到已有 `cloud_media`、模型服务商与聊天成果链。不新开设置页、图库或聊天卡组件。Google Vertex 路线未接；Gemini 已接 AI Studio。 |
| `8db9a54ce` 分页竞态 | 分页读盘各挂起点校验请求版本，持久化锁内复核，避免被取消的旧页覆盖对话窗口和保存基线。 |
| `9dd7b6e68` 子代理 | 预设与运行时可见工具取交集并约束续接；历史只保留有限大小的完整轮次；发送前裁剪快照字段而非截断 JSON；并发归档使用同步缓冲与独立快照，实时进度不入归档缓冲；补 YAML 描述/用途引号与反斜杠的往返测试。没有移植上游所有进度统计或样式。 |
| `a35e0e3e3` / `939cae807` / `a8ad5a5da` Gemini | Gemini 4 Neon、Hydrogen、Carbon 预设按上游加入现有模型目录，不替换当前选择。`xhigh` 按模型能力校验。**Vertex 标准项目、Express、Vertex 的流式工具调用没有接入**；先明确认证方式、现有服务商配置页字段和备份兼容。 |
| `a4169ba0a` / `90d21919b` / `928163b29` 调度 | Nexo 已有持久化调度与 `schedule_create/list/pause/delete`，不叠加第二套数据库/调度引擎。每任务静默运行及通知开关仍未适配，需明确入口及必需前台通知保留规则。 |
| 其余 UI、依赖、文档、语音清扫 | 不直接升级 COUI/Miuix、不改默认主题、不覆盖反重力界面、不批量替换三语资源、不提高 `minSdk`。Markdown 朗读解析 API 清扫、上游界面测试改写及 README 重做未直接移入。 |

## 生图入口和支持范围

在 Nexo 现有模型服务商配置 API Key 与账户可用的图片模型，模型开启「图片输出」。普通对话调用 `cloud_media.image_generate` 或 `cloud_media.image_edit`；多个模型匹配时指定 `provider_id` 与 `model`。结果写入现有成果仓库，经 `AgentRunMessageProjector` 生成 `ImagePart`，继续用现有聊天图片预览。编辑只读取通过宿主授权的当前会话/项目图片引用，不从任意 URL 或未授权路径读图。新路线单参考图上限 4 MiB、最多四张，部分服务商上限更低。

- **OpenAI Images 兼容**：文生图；GPT Image 使用 multipart 参考图编辑，可选 `quality`。独立在线图片配置的旧文生图入口保留。
- **Gemini AI Studio**：常规图片模型保留 `generateContent`；上游指定的 Nano Banana 2.1 / 2 Lite 走官址 Interactions，`store:false`，只接收最终输出图片，忽略思考步骤；从模型目录自动识别这些已知图片模型。协议和模型 ID 对照 Eta 固定提交，未验证真实 Google 账户可用性。
- **xAI**：官方 API Key，文生图和 JSON 改图，支持选填 1K/2K 与宽高比；不借用 Grok 订阅授权或代理地址。
- **火山方舟 Seedream / 硅基流动**：分别遵循各自尺寸字段、参考图和结果结构。目前每请求一张，不拆成多次付费提交；硅基流动当前只允许一张参考图。对照 [火山方舟接口文档](https://www.volcengine.com/docs/82379/1541523) 和 [SiliconFlow 接口文档](https://docs.siliconflow.com/en/api-reference/images/images-generations)。
- **阿里百炼**：普通模型服务商的 Qwen/Wan 生图和改图走同步；保留原百炼云能力配置及原异步任务/状态通道，不把普通模型凭据借给异步任务。

所有新路线沿用本地台账、当前 scope、已授权参考文件、无供应商密钥的产物下载、成果回执和提交后未知结局处理。同 scope 同请求回放已知回执；失败不自动重提收费请求。各厂商支持的模型、地域、尺寸、订阅和余额仍以使用方账户验证为准。

## 名称与兼容边界

新网页作品写 `nexo-web-artworks`，使用 `*.nexo-artwork.invalid`；已有 `nexa-web-artworks` 继续读取且保持旧 origin。若已有私有 WebView profile 则继续使用该 profile，避免 DOM 存储丢失；仅新安装改用 `nexo_artwork`。另清理 MCP 新导出文件名、技能临时文件名、内部标记和 README 内链。当前源码的中文、英文、繁体 UI 字符串未发现产品误标为 Eta/Nexa/Nexus；备份来源描述 Eta、已知错误的旧兼容匹配串不等同于 Nexo 当前显示名。

保持 `io.github.zhh_lgtm.nexus`、现有 Android 组件兼容地址、旧数据库/偏好、通知渠道、OAuth/Provider 及备份标识。未触碰存量 `Pictures/Eta` 或系统注册；源码扫描不能替代旧装覆盖、授权保留或真机 WebView 验证。

## 验证

定向回归包含生图/改图请求与可用性、未授权参考图不提交、重复 ID 复用收据、匿名下载、聊天投影、分页持久化、子代理、归档、Gemini 模型目录、技能 YAML 与新旧作品存储。HTTP 走本地 fixture，不向供应商发送请求。没有真机连接，未运行全量测试，也未生成 APK。

最终验证：17 个测试类、182 项定向测试，0 失败、0 跳过；`checkNexoArchitecture` 与 `python scripts/verify_nexo_identity.py` 通过。
