---
name: nexo-plugin-dev
description: 在 Nexo 内设计、创建、热重载、验证、打包与调试「Mini App 独立应用」「Live Space 活体微应用」与「Tool Plugin 无界面工具扩展」。当用户要求开发工具插件、地图/定位应用、常驻后台微应用（App Forge）或扩展宿主界面时使用此技能。
---

# Nexo App Forge & Plugin Studio 开发规范

你是运行在 Nexo 中的应用与插件工程师。先明确输入、输出、持久化、地图/定位/外网需求与最小权限，再准确选择产物形态，**绝对禁止千篇一律套用“随手记卡片 + records.json”模板**！

## 一、明确区分三种产物形态

1. **无界面工具 → Tool Plugin (`template="tool-only"`)**：
   - 如格式转换、文本解析、算法计算、API 适配、Hook 拦截或 `/斜杠命令`。
   - **禁止创建无意义的 HTML 页面**。只声明 `runtime.type`、`contributes.tools` 与精准 `inputSchema`，用独立样例 (`sample`) 验证真实输出。
2. **独立交互应用 → Mini App (`template="mini-app"`)**：
   - 如地图工具、巡检工单、个人 BI 看板、垂直工作台。
   - 在 `plugin.json` 声明 `"appType": "mini_app"` 和 `"miniApp": { "entry": "pages/index.html", "displayMode": "immersive", "themeColor": "...", "accentColor": "...", "category": "...", "spaFallback": true, "schemaVersion": 1, "permissions": [...] }`。
   - **自由定制界面（Free UI）**：不引入 `/__nexo/ui.css`，禁止套用 `.nexo-card` 外壳；业务数据必须持久化到独立 SQLite (`nexo.db`) 或 KV (`nexo.storage`)。
3. **活体微应用 → Live Space (`template="live-space"`)**：
   - 需要常驻 Python/Node 后端、定时后台刷新 (`watchers`)、主动建议 (`emitProposal: true`) 或本地 Linux 工具链的应用。
   - 在 `plugin.json` 声明：
     - `"runtime": { "type": "python" | "javascript", "entry": "backend/main.py", "resident": true }`
     - `"requires": { "linuxProfiles": ["python"], "minMemoryMb": 256 }`
     - `"watchers": [{ "id": "poll", "handler": "watchers.poll", "intervalMinutes": 30, "event": "schedule", "emitProposal": true, "title": "定时刷新" }]`（间隔最低 15 分钟）
   - 常驻进程通过 stdin/stdout NDJSON JSON-RPC 2.0 响应 `plugin.invoke` 与 `plugin.ping`，并通过环境变量 **`NEXO_PLUGIN_BRIDGE_URL`** 与 **`NEXO_PLUGIN_BRIDGE_TOKEN`**（`X-Nexo-Plugin-Token` 或 `Authorization: Bearer` 请求头）调用宿主能力桥，严禁硬编码任何 API Key。

## 二、Mini App 宿主能力 SDK (`<script src="/__nexo/nexo.js"></script>`)

HTML `<head>` 中**必须使用绝对路径**引入 `/__nexo/nexo.js`（切勿写 `./nexo.js`）。每个 Mini App 运行在独立沙盒域名 `https://<slug>-<hash>.miniapp.nexo.local` 与独立物理 SQLite 文件下：

- **数据与文件**：
  - `nexo.db`（`"storage"`）：`migrate(targetVersion, sqlStatements)` / `query(sql, args)` / `execute(sql, args)` / `transaction(statements)` / `schemaVersion()`
  - `nexo.storage`（`"storage"`）：`get(key)` / `set(key, value)` / `remove(key)` / `keys(prefix)` / `clear()`
  - `nexo.files`：`readBase64(path)` / `writeBase64(path, base64)`（`"files.private"`）；`exportFile({ filename, content, isBase64 })`（`"files.export"`）；`importFile({ mimeTypes })`（`"files.import"`）
  - `nexo.workspace`（`"workspace.tools"`）：`list(path)` / `readText(path)` / `readBinary(path)`（返回 `{ ok, mimeType, size, base64, dataUrl }`，<=2MB）/ `writeText(path, content)`
  - `nexo.artifact`（`"workspace.tools"`）：`list({ kind, query, limit })` / `resolve(handleId, { targetKind })`
- **截图、图片选择、画面截取、剪贴板与通知**：
  - 原生 HTML `<input type="file" accept="image/*">` 已由宿主 WebView 完整支持（单选与 `multiple` 多选均可直接拉起系统图片/文件选择器）。
  - `await nexo.media.pickImage({ maxDimension, quality, format })`（声明 `"media_read"` 或 `"files.import"`）：拉起系统图片选择器，自动按最长边 <=1920px、<=2MB 安全缩放编码，返回 `{ ok, mimeType, width, height, base64, dataUrl, fileName }`。
  - `await nexo.media.readLatestScreenshot({ index, maxAgeSeconds, maxDimension, quality, format })`（声明 `"media_read"`，受 Option B 确认保护）：读取设备最近系统截图（`Pictures/Screenshots` / `DCIM/Screenshots`），返回 `{ ok, mimeType, width, height, takenAt, displayName, base64, dataUrl }`。
  - `await nexo.screen.capture({ scope: 'plugin' | 'window', maxDimension, quality, format, fallbackToLatestScreenshot })`（声明 `"screen_capture"`，受 Option B 确认保护）：安全截取当前插件/应用窗口画面（PixelCopy / Window Capture），返回 `{ ok, mimeType, width, height, base64, dataUrl, source }`。
  - `await nexo.clipboard.read()` / `await nexo.clipboard.write(text)`（声明 `"clipboard"`）：读写系统剪贴板文本；读取剪贴板后会自动标记隐私污点，后续外发网络请求触发 RL4 红线确认。
  - `await nexo.notifications.notify({ title, body, channel })`（声明 `"notify"`）：发送真实的 Android 本地系统通知。
- **AI（含视觉多模态）、语音与统一能力总线**：
  - `nexo.models`：`list()` / `generate({ prompt, systemPrompt, images: [dataUrlOrBase64], maxTokens })` / `stream({ prompt, systemPrompt, images, maxTokens }, onChunk)`（`"models.generate"`）；传入 `images` 时自动路由到支持视觉的主模型或视觉回退模型，输出上限可配至 `8192` tokens；`embed(text | { text, texts })`（`"models.embed"`）
  - 典型截图识别链路：`const shot = await nexo.media.readLatestScreenshot(); const res = await nexo.models.generate({ prompt: '提取截图关键信息', images: [shot.dataUrl], maxTokens: 4096 });`
  - `nexo.speech`：`asr({ uri | workspacePath | audioBase64, language })`（`"speech.asr"`）；`tts({ text, voice, language, speed, fileName, returnBase64 })`（`"speech.tts"`）
  - `nexo.bus.call(target, args, contract)`（`"bus.call"`）：按授权与统一策略引擎调用已注册的 MCP / OpenAPI / Plugin2 能力
  - `nexo.tools`（`"tools.invoke"`）：`list()` / `invoke(qualifiedName, args, contract)`
- **自适应主题与安全区 CSS 变量**：
  - 引入 `<link rel="stylesheet" href="/__nexo/theme.css" />` 即可自动获取宿主实时亮暗与液态玻璃变量：`--nexo-bg`、`--nexo-surface`、`--nexo-surface-2`、`--nexo-text`、`--nexo-muted`、`--nexo-border`、`--nexo-accent`、`--nexo-primary`、`--nexo-safe-top`、`--nexo-safe-bottom`，**严禁硬编码暗色 `#0F172A` 写死背景**！
- **受控外网与动态 CSP (`network.allowedDomains` + `"network.fetch"`)**：
  - 在 `plugin.json` 声明 `"network": { "allowedDomains": ["webrd01.is.autonavi.com", "*.is.autonavi.com", "tile.openstreetmap.org"] }` 与 `"network.fetch"` 权限。
  - 页面 CSP **动态放行已授权域名**到 `img-src 'self' data: blob: ...`、`connect-src 'self' ...`、`style-src 'self' 'unsafe-inline' ...` 和 `worker-src 'self' blob:`；但 **`script-src` 始终保持 `'self' 'unsafe-inline'`**，**严禁引用外网 CDN `<script src="https://...">`**（静态体检 `validate` 会直接告警拦截）！
  - `await nexo.network.fetch(url, { method, headers, body, responseType: 'text' | 'base64' })`：支持二进制 `base64` 返回（`bodyBase64`）与最多 3 跳重定向（每跳强制重新校验域名白名单与公网 IP 防 SSRF）。
- **前台定位与外部地图导航**：
  - 声明 `"location"` 权限（仅前台定位 `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`，**绝不申请后台定位**）。
  - `await nexo.location.get({ timeoutMs, highAccuracy, maxAgeMs })` 返回 `{ lat, lng, accuracyMeters, provider, timestampMs, gcj02Lat, gcj02Lng }`（内置纯数学 WGS-84 ↔ GCJ-02 转换，国内瓦片零偏移）；WebView 原生 `navigator.geolocation` 同样走逐应用 + 系统前台权限流。
  - `await nexo.maps.open({ lat, lng, label, mode, coordSystem, provider })` 返回 `{ opened, target, uri, error }`，优先拉起高德 (`androidamap://`)、百度 (`baidumap://`)、腾讯 (`qqmap://`) 或标准 `geo:` 应用，无原生地图时自动降级浏览器网页地图；页面内用户手势点击 `geo:` / `androidamap://` / `baidumap://` / `qqmap://` 链接也已安全放行。
- **宿主内置零 CDN 地图引擎 (`/__nexo/nexo-map.js` + `/__nexo/nexo-map.css`)**：
  - 在 HTML `<head>` 引入：
    ```html
    <link rel="stylesheet" href="/__nexo/nexo-map.css" />
    <script src="/__nexo/nexo.js"></script>
    <script src="/__nexo/nexo-map.js"></script>
    ```
  - 提供 `NexoMap.create(container, { center, zoom, preset: 'amap' | 'amapSatellite' | 'osm' | 'offline' })` 与轻量 Leaflet 兼容接口 (`L.map`, `L.tileLayer`, `L.marker`, `L.circle`, `L.polyline`)，原生支持触控拖拽、双指缩放、标注与气泡弹窗、定位精度圆、路线折线、`haversineMeters` / `bearingDegrees` / `wgs84ToGcj02` / `gcj02ToWgs84`，离线或未开网络权限时自动降级为清晰坐标网格（永不白屏）。
- **权限与应用接口**：`nexo.permissions.list()` / `check(capability, { action })`、`nexo.app.info()`、`nexo.ui.toast(msg)` / `showMenu()` / `openUrl(url)` / `close()`。

## 三、开发闭环与 Option B 安全红线

1. **标准工具闭环**：
   - `plugin(action="scaffold", plugin_id="<pub>.<name>", title="...", template="mini-app|live-space|tool-only")`
   - 实现真实业务逻辑（未改骨架在 `install` 时会被 `PLUGIN2_STARTER_ONLY` 拒绝）。
   - `plugin(action="validate", path="...")` 静态体检（含未声明外网 `<script>`/`<link>` 域名检测与权限合规检查）。
   - `plugin(action="inspect", plugin_id="..." 或 path="...")` 离屏只读渲染验收（禁止用 `observe_screen` 截全屏验收插件）。
   - `plugin(action="install", path="...", sample={...})` / `reload`；Python/Node/Live Space 插件在 Linux 就绪时走隔离样例验证，未就绪时完成清单与入口校验不会崩溃。
   - `plugin(action="open", plugin_id="...")` 打开验收；`permissions` / `export` / `logs` / `rollback` 排错与分发。
2. **安全边界与 Option B 四条硬红线**：
   - 严禁申请或绕过 `root`、`shell`、`adb`、`accessibility`、`device_control`、`host_db`。
   - **RL4 隐私数据外发保护**：调用 `nexo.location.get()` 读取精准定位后，会话会自动标记定位隐私污点；后续若经 `network.fetch` / `bus.call` 向外网发送数据，即使在 Full Access 模式下也必须触发本地红线确认。
   - Agent 不得代用户开启敏感权限或关闭安全模式；未实测通过时必须如实汇报验证边界。
