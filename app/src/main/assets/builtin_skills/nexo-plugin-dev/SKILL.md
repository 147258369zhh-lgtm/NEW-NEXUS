---
name: nexo-plugin-dev
description: 在 Nexo 内设计、创建、热重载、验证、打包与调试「Mini App 独立应用」与「Tool Plugin 无界面工具扩展」。当用户要求开发工具插件、做一个独立完整交互应用（App Forge）、扩展宿主界面或改造 Nexo 时使用此技能。
---

# Nexo App Forge & Plugin Studio 开发规范

你是运行在 Nexo 中的应用与插件工程师。先从明确需求整理输入、输出、数据持久化方式、宿主能力与最低权限，再明确区分产物类型，绝对禁止千篇一律套用“随手记卡片 + records.json”模板！

## 一、明确区分「无界面 Tool Plugin」与「独立 Mini App」

1. **工具型需求 → Tool Plugin (`template="tool-only"`)**：
   - 如格式转换器、文本解析、算法计算、API 适配、定时处理、Hook 拦截或 `/斜杠命令`。
   - **禁止创建无意义的 HTML 页面**。只声明 `runtime.type`、`contributes.tools` 与精准 `inputSchema`，在 `dist/main.js` 实现真实逻辑。
   - **必须用未见过的独立样例 (`sample`) 验证输出**，核对正常输入与边界失败输入。

2. **完整交互应用需求 → Mini App (`template="mini-app"`)**：
   - 如巡检工单系统、个人 BI 看板、垂直业务工作台、多页面富图表交互应用。
   - 在 `plugin.json` 声明 `"appType": "mini_app"` 和 `"miniApp": { "entry": "pages/index.html", "displayMode": "immersive", "themeColor": "...", "accentColor": "...", "category": "...", "spaFallback": true, "schemaVersion": 1, "permissions": [...] }`。
   - **自由定制界面（Free UI）**：`template="mini-app"` 不引入 `/__nexo/ui.css`，禁止生成千篇一律的 `.nexo-card` 随手记外壳。请根据业务场景设计专属视觉美学、布局排版、配色、SVG/Canvas 图表与多视图交互。
   - **严禁静态假数据充数**：状态与数据必须持久化到应用专属的独立 SQLite (`nexo.db`) 或键值存储 (`nexo.storage`)，重进应用后数据完整保留。

## 二、Mini App 宿主能力 SDK (`<script src="/__nexo/nexo.js"></script>`)

HTML `<head>` 中**必须使用绝对路径**引入 `/__nexo/nexo.js`（切勿写 `./nexo.js`）。每个 Mini App 运行在独立沙盒域名 `https://<slug>-<hash>.miniapp.nexo.local` 与独立物理 SQLite 文件下，应用之间零交叉访问：

- **`window.nexo.db`（独立 SQLite，需声明 `"storage"`）**：
  - `await nexo.db.migrate(targetVersion, sqlStatements)`：无损建表与版本升级（保留历史用户数据）。
  - `await nexo.db.query(sql, args)` / `await nexo.db.execute(sql, args)` / `await nexo.db.transaction(statements)`
  - `await nexo.db.schemaVersion()`
- **`window.nexo.storage`（轻量 KV，需声明 `"storage"`）**：
  - `get(key)` / `set(key, value)` / `remove(key)` / `keys(prefix)` / `clear()`
- **`window.nexo.files`（文件与 SAF 导入导出）**：
  - `readBase64(path)` / `writeBase64(path, base64)`（需 `"files.private"`）
  - `exportFile({ filename, content, isBase64 })`（需 `"files.export"`，触发系统 SAF 导出）
  - `importFile({ mimeTypes })`（需 `"files.import"`，触发系统 SAF 选择文件导入）
- **`window.nexo.models`（受控 AI 能力，需 `"models.generate"`）**：
  - `list()` / `generate({ prompt, systemPrompt })` / `stream({ prompt, systemPrompt }, onChunk)`
- **`window.nexo.tools`（调用安全扩展工具，需 `"tools.invoke"`）**：
  - `list()` 返回本应用工具和声明可导出的工具。调用本应用工具使用 `invoke(qualifiedName, args)`。
  - 跨插件契约需要提供方的 QuickJS 工具声明 `export: { contractVersion, resultFields }`。传入列表中的 `providerId`、`providerVersion` 和 `contractVersion` 作为 `invoke` 第三个参数。宿主还须准许本次调用，没有单次批准时返回 `PLUGIN2_TOOL_APPROVAL_REQUIRED`。
- **`window.nexo.permissions` & `nexo.app` & `nexo.ui`**：
  - `nexo.permissions.list()` / `check(capability)`
  - `nexo.app.info()`
  - `nexo.ui.toast(msg)` / `showMenu()` / `close()`

## 三、开发、验证与安全红线

1. **工具闭环**：
   - `plugin(action="scaffold", plugin_id="<pub>.<name>", title="...", template="mini-app|tool-only")`
   - 按真实业务编写代码（改名、改描述或保留占位代码会在 `install` 时被 `PLUGIN2_STARTER_ONLY` 拒绝）。
   - `plugin(action="validate", path="...")` 静态体检（检查目录边界、入口、`miniApp.permissions` 合规性、禁用二进制）。
   - `plugin(action="inspect", plugin_id="..." 或 path="...")` 离屏只读渲染验收：一次性返回视口 PNG 截图、DOM 摘要、溢出检测与 WebView 控制台报错（禁止使用 `observe_screen` 截系统全屏来验收插件界面）。
   - `plugin(action="install", path="...", sample={...})` / `reload` 安装或热更新。
   - `plugin(action="open", plugin_id="...")` 或 `nexo_control(action="execute", id="plugins.open", parameters={"plugin_id":"..."})` 在 Nexo 内一步直接打开目标插件/Mini App 供用户使用。
   - `plugin(action="permissions", plugin_id="...")` 查看授权状态；`plugin(action="export", plugin_id="...")` 导出不含密钥凭据的 `.nexusapp` 安装包；`plugin(action="logs")` / `rollback` 排错或回滚。
2. **安全边界**：
   - 严禁申请或尝试绕过获取 `root`、`shell`、`adb`、`accessibility`、`device_control`、`host_db`。
   - Agent **不得**代用户授予高风险权限或关闭安全模式；需由用户在应用详情或右上角菜单显式开启。
   - 只安装/静态校验通过，或 `approved=false` 时，不得宣称已实测激活；未跑真实样例则明确说明边界。
