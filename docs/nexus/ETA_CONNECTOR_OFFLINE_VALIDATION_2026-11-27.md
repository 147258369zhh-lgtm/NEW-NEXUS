# Eta 连接器目录：185 个 ID 的离线验收（2026-11-27）

范围是当前 Nexo checkout 的 `eta-connectors-v1.json`，不等于对 185 个服务的可用性验收。[逐 ID 证据 TSV](eta-connector-offline-evidence.tsv) 由 JVM 测试生成，按 ID 排序，不依赖页面、设备、账号或网络。`catalog_auth` 是原目录提示；`setup_auth` 是当前 Nexo 的实际草稿认证模式或原生/手动配置所需输入，不等于供应商已经认证成功。`valid_https_syntax` 是本地 URL 语法检查，不判断 DNS、TLS、HTTP 状态或 MCP 服务可用性；`not_applicable` 表示没有目录 MCP URL，不是缺少验收记录。字标和色值校验的是目录数据，非渲染或远程图标。

| 配置路径 | 数量 | 本轮证据 |
|---|---:|---|
| 远程 MCP 草稿 | 79 | 精确的 ID、HTTPS URL、认证模式与必要字段名；禁用且无已发现或已启用工具。78 个凭据型草稿拒绝无凭据的本地授权构造。 |
| PRoot STDIO 方案 | 82 | 匹配原方案；校验 Debian/Alpine 草稿、离线 runner/参数及环境变量名，不读取环境变量值或执行命令。Playwright 仅 Debian，使用准备好的 wrapper；Apifox 用合成项目 ID 测试替换并拒绝空值。 |
| 原生邮箱 | 20 | 对照 `EtaMailDirectory` 的 ID、登录方式、IMAP/SMTP 主机和 SMTP 端口；没有认证、收信或发信。 |
| 原生网盘 | 2 | 分别对应 115 的 App ID + 扫码授权和 123 的 Client ID + Client Secret；只核对目录及原生 adapter 类型，不创建客户端。 |
| 手动预填 / 自定义 | 1 / 1 | `lexiang` 有合法的基础 URL、无目录草稿，仍需企业标识和令牌；`custom` 没有供应商、地址或草稿。配置要求是源代码审阅证据，不测试界面。 |

目录标签计数：`COMMAND` 82、`OAUTH` 49、`EMAIL` 20、`BEARER` 16、`HEADERS` 8、`URL_KEY` 5、`CLOUD_DRIVE` 2、`MANUAL` 1、`PUBLIC` 1、`CUSTOM` 1。实际远程草稿中是 48 个 OAuth、17 个 Bearer、8 个 Headers、5 个 URL Key、1 个 None：`tencent_meeting` 保留目录 OAuth 标签，但当前预设走官方个人 Token 交接，不把它视为 OAuth DCR。`tencent_lbs` 的原摘要称不需要令牌，但结构化配置和草稿实际要求 URL Key `key`，本轮只记录差异、不改目录或界面。80 个目录 URL 语法通过（含 `lexiang`），105 项无目录 URL。既有回归测试另外固定了 185 个原字标与色值的指纹。

## 真实服务候选：仅识别，未探测

- **目录内唯一纳入候选：`aihot`，`https://aihot.news/api/mcp`。** [AIHOT 官方接入文档](https://aihot.news/agent?tab=mcp) 明确说明该远程 MCP 为匿名、只读的新闻查询，复制地址附带的统计标识可省略。Nexo 对这一精确的 ID、无查询参数 URL、`PUBLIC` 目录标签及 `none` 草稿模式均一致。历史交接 [117](117_ETA_CONNECTORS_AND_DETAIL_POLISH_2026-11-26.md) 中的工具发现记录不是本轮的连通证据。
- **`context7` 不纳入当前 Nexo 目录的探测候选。** [Context7 官方 MCP 客户端文档](https://context7.com/docs/resources/all-clients) 在一处远程 `/mcp` 配置示例中未填写请求头，但通用手动接入说明明确要求 Bearer Key；[官方 API 指南](https://context7.com/docs/api-guide) 提到无 Key 的限额，但不足以确认当前 MCP 端点的匿名行为。Nexo 草稿实际使用 `BEARER`，无凭据时会在本地拒绝，不绕开或改写认证模式。
- 其余目录行没有通过候选门槛：当前草稿需要凭据，或是本地、原生、手动、自定义配置。公开主机、URL 可解析、描述中出现“无需令牌”、STDIO 无环境变量，都不能作为匿名探测依据。

若后续另行授权探测，只允许对上述精确的 AIHOT URL 做一次 MCP 初始化、初始化通知和首屏 `tools/list`（至多 3 个 POST，总时限 15 秒，单响应解码后最多 512 KiB），不发 `tools/call`（[MCP 生命周期](https://modelcontextprotocol.io/specification/2025-11-25/basic/lifecycle)、[工具发现与调用的区分](https://modelcontextprotocol.io/specification/2025-11-25/server/tools)）。不附带凭据、Cookie、统计标识、用户内容或文件；不跟随重定向、不自动重试或分页、不执行返回的工具。发送前要求验证并绑定公网 DNS 解析；无安全传输、遇重定向、认证挑战或失败即停止。发现成功也只证明该次工具元数据发现，不证明工具执行、所有操作只读或 Nexo 真机可用。**本轮没有发送或实现这种在线探测。**

## 重跑

从 checkout 根目录运行：

```powershell
python -B .\scripts\verify_eta_connector_catalog.py
```

需要 Python 3.11+、`JAVA_HOME` 指向 JDK 25、`ANDROID_SDK_ROOT` 或 `ANDROID_HOME` 指向已有 Android SDK、已缓存的编译器及依赖、以及现成 app JVM classes（可用 `--main-classes` 指定）。脚本用本地 Kotlin 编译器重编目录相关源码与测试，现成 classes 仅提供传递类型；Android stubs 仅在编译 classpath 上。它不启动 Gradle、不下载依赖、不写 app build 目录。默认只比对仓库中的证据文件；确认目录有意变化后可加 `--write-evidence`，只有测试全部通过才刷新 TSV。

本轮结果：**12 个 JVM 测试通过，185 个不同 ID、9 个分类、80 个 HTTPS URL 语法通过，1 个候选未探测；连接器请求 0、账号连接 0、安装/包执行 0。** 本轮只写目录测试、运行工具和证据文档，未改生产代码、目录资产、界面或构建配置，未运行 Git、Gradle 或 ADB。

### 主线在线补验（同日，独立于上述离线脚本）

在开发电脑对精确的 AIHOT 地址完成一次无账号、无重试的协议握手。固定公网 DNS 结果，使用 TLS 主机名校验，不跟随重定向；`initialize` 200，`notifications/initialized` 202，`tools/list` 200，协商 `2025-03-26`，首次返回 11 条工具描述。没有发送 `tools/call`、凭据或用户数据。这是 1 项真实在线发现证据，不是 185 项真实业务验收，也不是真机记录。

随后按当前真实业务验收指令，另起一次同样受限的握手，只调用已明确为只读的 `aihot_get_latest` 一次，使用合成请求（不含用户输入）。HTTP 200，返回一个非空结果块、未报告工具错误；不留存正文。不代表 Android 端或其余服务通过。离线 TSV 刻意仍只描述离线当时的证据。
