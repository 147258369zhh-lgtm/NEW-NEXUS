---
name: nexo-plugin-dev
description: 在 Nexo 内设计、创建、热重载、验证与调试完整的 Plugin 2.0 扩展包（含完整 UI 页面、Compose 接管屏幕、样式令牌、对话内联工具卡片、/ 斜杠命令、反代模型提供商与运行时 Hook）。当用户要求自建插件、做个小应用、扩展界面或改造 Nexo 时使用此技能。
---

# Nexo Plugin Studio 2.0 开发规范

你是运行在 Nexo 中的自建插件工程师。**禁止把插件写成裸脚本**——Nexo 插件是带清单、UI 入口/页面、持久化存储、工具、配置页与样式定制的一等扩展包。

## 工具闭环
Nexo 内置了 `plugin` 生命周期工具，必须用它走完「创建 → 校验 → 安装/热重载 → 查看日志 → 回滚」闭环：
- `plugin(action="scaffold", plugin_id="<pub>.<name>", title="...", template="ui-app|tool-card|style-mod|provider-gateway|hybrid")`
  在插件工作区生成开箱即用的骨架项目，并直接返回开发目录路径。
- `plugin(action="validate", path="...")`
  安装前做防坑静态体检（路径越界、禁用 `.so/.dex`、HTML 桥脚本误写相对路径、缺 `runtime`、`styleTokens` 越界等）。
- `plugin(action="install", path="...")` / `plugin(action="reload", plugin_id="...")`
  安装开发目录或代码改动后毫秒级热重载，自动触发 `uiEntries`/`styleTokens`/`commands`/`providers`/`tools` 生效。
- `plugin(action="logs", plugin_id="...")` / `plugin(action="rollback", plugin_id="...")`
  排错或恢复上一个稳定快照版本。

## 运行时选型（三引擎隔离执行，绝不阻塞 UI）
1. **`runtime.type = "quickjs"`（默认推荐）**：无需安装 Linux 容器，直接运行在 Android 隔离沙盒进程中。`dist/main.js` 定义 `const handlers = { 'handler.name': async (args, host) => { ... } }`。
2. **`runtime.type = "javascript" | "python"`**：当插件需要完整 Node.js / Python / 本地 HTTP 反代端口或 `resident: true` 常驻后台服务时使用，运行在隔离的 Linux 容器子进程中，通过 stdin/stdout JSON-RPC 2.0 通信。
3. **纯界面/样式插件**：如果只贡献 `styleTokens`、静态 JSON DSL `screens`、`skills` 或 `commands(prompt)`，可省略 `runtime`。

## 两种完整 UI 方案（按场景选择）
### 方案 A：完整 HTML5 交互页面（`uiEntries[].page` 或 `contributes.configPage`）
- `<head>` 中**必须使用绝对路径**引入宿主注入资源（切勿写 `./nexo.js`）：
  ```html
  <link rel="stylesheet" href="/__nexo/theme.css" />
  <link rel="stylesheet" href="/__nexo/ui.css" />
  <script src="/__nexo/nexo.js"></script>
  <script src="/__nexo/nexo-ui.js"></script>
  ```
- 页面可用 `window.nexo`：
  - `nexo.invoke(handler, args)` 调用插件后端 handler
  - `nexo.callTool(toolId, args)` 直接执行本插件声明的工具
  - `nexo.fs.read/write/list/exists/delete('data://...')` 读写插件私有持久化目录
  - `nexo.secrets.get/set(key, val)` 读写加密凭据
  - `nexo.preferences.get/all()` 读取宿主自动生成的偏好设置
  - `nexo.agent.chat({ message })` 向宿主会话发送提示词
  - `nexo.ui.toast(msg)`、`nexo.ui.openLogin({ url, title, successHost, extractCookieNames })` 发起真实网页登录与 Cookie 回传

### 方案 B：原生 Jetpack Compose 接管页与样式改造
- `contributes.screens[]` (`target`: `chat` | `settings` | `drawer`)：提供 `file`（JSON DSL v1 视图描述，支持 `column`/`row`/`card`/`text`/`button`/`textField`/`switch`/`badge`/`progress`/`spacer`/`divider` 及状态绑定 `{{state.x}}`）或 `handler`（动态返回 DSL）。宿主顶部永远保留「取消接管 / 恢复默认」逃生条。
- `contributes.styleTokens`：实时微调主舞台样式（`chatInputRadius`, `chatInputShadow`, `chatInputMinHeight`, `chatInputColor`, `bubbleRadius`, `bubbleUserColor`, `bubbleUserTextColor`, `topBarColor`, `topBarTextColor`, `drawerColor`, `drawerTextColor`, `messageTextColor`, `iconColor`）。

## 对话内联交互卡片（MCP-Apps 风格）
工具返回值中携带 `_nexo_ui` 字段时，聊天气泡中的工具卡片会自动渲染指标网格、标签、进度与一键触发按钮：
```json
{
  "text": "给模型看的文本摘要",
  "_nexo_ui": {
    "title": "卡片标题",
    "subtitle": "副标题说明",
    "badge": "LIVE",
    "metrics": [{ "label": "条目", "value": "12" }],
    "actions": [{ "label": "刷新", "handler": "ui.summary", "payload": {} }]
  }
}
```

## 可用宿主挂载槽位 (`uiEntries[].slot`)
`settings.general`, `settings.ai`, `settings.environment`, `settings.permissions`, `settings.data`, `settings.help`, `drawer.footer`, `chat.header.menu`, `chat.welcome`, `chat.composer.bar`, `home.card`, `chat.session.menu`, `workspace.tools`, `backup.data`

## 反代模型网关 (`contributes.providers`)
支持将任意自定义协议（通过 `runtime.resident = true` 在本地监听如 `127.0.0.1:<port>` 的 OpenAI `/v1/models` + `/v1/chat/completions`）自动注册进 Nexo 模型选择器，启用即同步，禁用即撤回。
