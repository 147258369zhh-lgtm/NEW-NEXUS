package io.github.mangi.nexo.agent.plugin2

import java.io.File

/**
 * Generates clean starter Plugin 2.0 projects in `dev/<dirName>/` so Nexo Agent or developers can
 * bootstrap working UI apps, inline tool cards, style mods, or gateways in a single turn.
 */
internal object Plugin2Scaffold {
    val TEMPLATES = setOf("ui-app", "tool-card", "style-mod", "provider-gateway", "hybrid")

    fun create(
        targetDir: File,
        pluginId: String,
        title: String,
        template: String = "ui-app",
    ): File {
        require(template in TEMPLATES) { "不支持的脚手架模板：$template（可选：${TEMPLATES.joinToString()}）" }
        targetDir.mkdirs()

        val publisher = pluginId.substringBefore('.').ifBlank { "nexo" }
        when (template) {
            "style-mod" -> writeStyleMod(targetDir, pluginId, publisher, title)
            "tool-card" -> writeToolCard(targetDir, pluginId, publisher, title)
            "provider-gateway" -> writeProviderGateway(targetDir, pluginId, publisher, title)
            else -> writeUiAppOrHybrid(targetDir, pluginId, publisher, title, includeAll = template == "hybrid")
        }
        return targetDir
    }

    private fun writeUiAppOrHybrid(dir: File, id: String, publisher: String, title: String, includeAll: Boolean) {
        val manifest = """
            {
              "manifestVersion": 1,
              "id": "$id",
              "name": { "zh-CN": "$title", "default": "$title" },
              "version": "1.0.0",
              "publisher": "$publisher",
              "repository": "https://github.com/$publisher/${id.substringAfter('.')}",
              "description": { "zh-CN": "$title —— 由 Nexo Plugin Studio 创建的完整原生体验插件。" },
              "license": "MIT",
              "icon": "grid",
              "engines": { "pluginApi": "^1.0.0" },
              "runtime": { "type": "quickjs", "entry": "dist/main.js" },
              "contributes": {
                "tools": [
                  {
                    "id": "quick_action",
                    "title": { "zh-CN": "$title 工具" },
                    "description": { "zh-CN": "读写插件私有记录并返回聊天气泡交互卡片。" },
                    "inputSchema": "schemas/action.input.json",
                    "handler": "tools.quickAction"
                  }
                ],
                "commands": [
                  {
                    "id": "open",
                    "name": "${id.substringAfter('.').take(16)}",
                    "title": { "zh-CN": "运行 $title" },
                    "description": { "zh-CN": "触发 $title 快捷指令" },
                    "prompt": "请调用工具 plugin__${id}__quick_action 并总结当前记录："
                  }
                ],
                "preferences": [
                  {
                    "key": "greetingPrefix",
                    "type": "string",
                    "title": { "zh-CN": "默认标题前缀" },
                    "description": { "zh-CN": "展示在插件页面顶部与卡片中的自定义标题" },
                    "default": "$title"
                  },
                  {
                    "key": "compactMode",
                    "type": "boolean",
                    "title": { "zh-CN": "紧凑排版" },
                    "default": false
                  }
                ],
                "uiEntries": [
                  {
                    "id": "panel",
                    "title": { "zh-CN": "$title" },
                    "slot": "chat.composer.bar",
                    "page": "pages/index.html",
                    "icon": "grid"
                  },
                  {
                    "id": "settings_entry",
                    "title": { "zh-CN": "$title" },
                    "slot": "settings.general",
                    "page": "pages/index.html",
                    "icon": "box"
                  }
                ]${if (includeAll) """,
                "styleTokens": {
                  "chatInputRadius": 22
                }""" else ""}
              }
            }
        """.trimIndent()
        File(dir, "plugin.json").writeText(manifest, Charsets.UTF_8)
        File(dir, "schemas").mkdirs()
        File(dir, "schemas/action.input.json").writeText(
            """{"type":"object","properties":{"note":{"type":"string","description":"要保存或处理的文本"}},"required":["note"]}""",
            Charsets.UTF_8,
        )
        File(dir, "dist").mkdirs()
        File(dir, "dist/main.js").writeText(
            """
            const handlers = {
              'tools.quickAction': async (args, host) => {
                const raw = await host.fs.read('data://records.json');
                const items = JSON.parse(raw || '[]');
                items.unshift({ text: String(args.note || ''), at: new Date().toLocaleTimeString() });
                await host.fs.write('data://records.json', JSON.stringify(items.slice(0, 50)));
                return {
                  text: '已保存：' + args.note,
                  _nexo_ui: {
                    title: '$title',
                    subtitle: '已记录 ' + items.length + ' 条',
                    metrics: [{ label: '最新记录', value: String(args.note || '').slice(0, 20) }],
                    actions: [{ label: '查看全部', handler: 'ui.summary', payload: {} }]
                  }
                };
              },
              'ui.summary': async (args, host) => {
                const raw = await host.fs.read('data://records.json');
                const items = JSON.parse(raw || '[]');
                return { count: items.length, items: items.slice(0, 10) };
              }
            };
            """.trimIndent(),
            Charsets.UTF_8,
        )
        File(dir, "pages").mkdirs()
        File(dir, "pages/index.html").writeText(
            """
            <!doctype html>
            <html lang="zh-CN">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <link rel="stylesheet" href="/__nexo/theme.css" />
              <link rel="stylesheet" href="/__nexo/ui.css" />
              <script src="/__nexo/nexo.js"></script>
              <script src="/__nexo/nexo-ui.js"></script>
            </head>
            <body>
              <div class="nexo-page">
                <div class="nexo-card">
                  <div class="nexo-title" id="heading">$title</div>
                  <div class="nexo-muted">持久化在 data://records.json · 跟随宿主亮暗主题</div>
                  <div class="nexo-row" style="margin-top:12px">
                    <input class="nexo-input" id="noteInput" placeholder="输入一条新记录…" />
                    <button class="nexo-btn" id="saveBtn">保存</button>
                  </div>
                </div>
                <div class="nexo-card" id="listBox">
                  <div class="nexo-muted">加载中…</div>
                </div>
              </div>
              <script>
                async function refresh() {
                  const prefs = await nexo.preferences.all();
                  if (prefs.greetingPrefix) document.getElementById('heading').textContent = prefs.greetingPrefix;
                  const raw = await nexo.fs.read('data://records.json');
                  const items = JSON.parse(raw.content || '[]');
                  const box = document.getElementById('listBox');
                  box.innerHTML = items.length ? items.map(i => `<div class="nexo-list-row"><b>${'$'}{i.text}</b><span class="nexo-badge">${'$'}{i.at || ''}</span></div>`).join('') : '<div class="nexo-muted">暂无记录</div>';
                }
                document.getElementById('saveBtn').onclick = async () => {
                  const el = document.getElementById('noteInput');
                  if (!el.value.trim()) return;
                  const raw = await nexo.fs.read('data://records.json');
                  const items = JSON.parse(raw.content || '[]');
                  items.unshift({ text: el.value.trim(), at: new Date().toLocaleTimeString() });
                  await nexo.fs.write('data://records.json', JSON.stringify(items));
                  el.value = '';
                  await nexo.toast('已保存到插件私有目录');
                  refresh();
                };
                refresh();
              </script>
            </body>
            </html>
            """.trimIndent(),
            Charsets.UTF_8,
        )
    }

    private fun writeToolCard(dir: File, id: String, publisher: String, title: String) {
        writeUiAppOrHybrid(dir, id, publisher, title, includeAll = false)
    }

    private fun writeStyleMod(dir: File, id: String, publisher: String, title: String) {
        File(dir, "plugin.json").writeText(
            """
            {
              "manifestVersion": 1,
              "id": "$id",
              "name": { "zh-CN": "$title", "default": "$title" },
              "version": "1.0.0",
              "publisher": "$publisher",
              "description": { "zh-CN": "自定义 Nexo 聊天界面样式与接管面板" },
              "license": "MIT",
              "icon": "grid",
              "engines": { "pluginApi": "^1.0.0" },
              "contributes": {
                "styleTokens": {
                  "chatInputRadius": 26,
                  "chatInputMinHeight": 56,
                  "bubbleRadius": 18
                },
                "screens": [
                  {
                    "id": "custom_settings",
                    "title": { "zh-CN": "$title 工作台" },
                    "target": "settings",
                    "icon": "grid",
                    "file": "ui/panel.json"
                  }
                ]
              }
            }
            """.trimIndent(),
            Charsets.UTF_8,
        )
        File(dir, "ui").mkdirs()
        File(dir, "ui/panel.json").writeText(
            """
            {
              "v": 1,
              "state": { "clicks": 0 },
              "root": {
                "type": "column",
                "style": { "gap": 12, "padding": 16 },
                "children": [
                  {
                    "type": "card",
                    "style": { "padding": 16, "radius": 18, "background": "cardSurface" },
                    "children": [
                      { "type": "text", "text": "$title 已接管当前界面", "style": { "fontSize": 18, "weight": 600 } },
                      { "type": "text", "text": "你可在 plugin-dev 中自由编辑 ui/panel.json 与 styleTokens，顶部可随时一键恢复默认。", "style": { "fontSize": 13, "foreground": "subtleText" } }
                    ]
                  }
                ]
              }
            }
            """.trimIndent(),
            Charsets.UTF_8,
        )
    }

    private fun writeProviderGateway(dir: File, id: String, publisher: String, title: String) {
        File(dir, "plugin.json").writeText(
            """
            {
              "manifestVersion": 1,
              "id": "$id",
              "name": { "zh-CN": "$title", "default": "$title" },
              "version": "1.0.0",
              "publisher": "$publisher",
              "description": { "zh-CN": "常驻本地网关，将自定义渠道以 OpenAI 协议接入 Nexo 模型选择器" },
              "license": "MIT",
              "icon": "box",
              "engines": { "pluginApi": "^1.0.0" },
              "runtime": { "type": "javascript", "entry": "dist/main.js", "resident": true },
              "contributes": {
                "providers": [
                  {
                    "id": "gateway",
                    "name": { "zh-CN": "$title" },
                    "description": { "zh-CN": "本地 OpenAI 协议兼容网关（127.0.0.1:17864）" },
                    "format": "openai",
                    "baseUrl": "http://127.0.0.1:17864/v1"
                  }
                ],
                "uiEntries": [
                  {
                    "id": "status",
                    "title": { "zh-CN": "$title 状态" },
                    "slot": "settings.ai",
                    "page": "pages/status.html",
                    "icon": "box"
                  }
                ]
              }
            }
            """.trimIndent(),
            Charsets.UTF_8,
        )
        File(dir, "dist").mkdirs()
        File(dir, "dist/main.js").writeText(
            """
            'use strict';
            const http = require('http');
            const readline = require('readline');
            const server = http.createServer((req, res) => {
              if (req.url === '/v1/models') {
                res.writeHead(200, { 'Content-Type': 'application/json' });
                return res.end(JSON.stringify({ object: 'list', data: [{ id: 'plugin-echo', object: 'model' }] }));
              }
              if (req.url === '/v1/chat/completions' && req.method === 'POST') {
                let body = '';
                req.on('data', c => body += c);
                req.on('end', () => {
                  res.writeHead(200, { 'Content-Type': 'application/json' });
                  res.end(JSON.stringify({
                    id: 'chatcmpl-plugin',
                    object: 'chat.completion',
                    model: 'plugin-echo',
                    choices: [{ index: 0, message: { role: 'assistant', content: '来自插件网关的响应' }, finish_reason: 'stop' }]
                  }));
                });
                return;
              }
              res.writeHead(404).end();
            });
            server.listen(17864, '127.0.0.1');
            const send = (m) => process.stdout.write(JSON.stringify(m) + '\n');
            const handlers = { 'ui.status': async () => ({ listening: true, port: 17864 }) };
            readline.createInterface({ input: process.stdin }).on('line', line => {
              try {
                const msg = JSON.parse(line);
                if (msg.method && msg.id !== undefined) {
                  const fn = handlers[(msg.params || {}).handler];
                  if (!fn) return send({ jsonrpc: '2.0', id: msg.id, error: { code: 'HANDLER_NOT_FOUND', message: 'not found' } });
                  Promise.resolve(fn((msg.params || {}).args || {})).then(r => send({ jsonrpc: '2.0', id: msg.id, result: r }));
                }
              } catch (_) {}
            });
            """.trimIndent(),
            Charsets.UTF_8,
        )
        File(dir, "pages").mkdirs()
        File(dir, "pages/status.html").writeText(
            """
            <!doctype html>
            <meta charset="utf-8" />
            <link rel="stylesheet" href="/__nexo/theme.css" />
            <link rel="stylesheet" href="/__nexo/ui.css" />
            <script src="/__nexo/nexo.js"></script>
            <body>
              <div class="nexo-page"><div class="nexo-card"><div class="nexo-title">$title 网关运行中</div><pre id="out" class="nexo-muted">检测中…</pre></div></div>
              <script>nexo.invoke('ui.status', {}).then(r => { document.getElementById('out').textContent = JSON.stringify(r, null, 2); });</script>
            </body>
            """.trimIndent(),
            Charsets.UTF_8,
        )
    }
}
