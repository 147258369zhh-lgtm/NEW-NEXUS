package io.github.mangi.nexo.agent.plugin2

import org.json.JSONArray
import org.json.JSONObject

internal object Plugin2ToolCatalog {
    const val TOOL_NAME = "plugin"

    fun schema(): JSONObject = JSONObject()
        .put("type", "function")
        .put(
            "function",
            JSONObject()
                .put("name", TOOL_NAME)
                .put(
                    "description",
                    "创建、验证、安装、热重载、回滚和排错 Nexo Plugin 2.0 扩展包（含完整 UI 页面、Compose 接管、styleTokens、工具卡片、/ 命令、反代网关）。建议先阅读 builtin skill: nexo-plugin-dev。",
                )
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "object")
                        .put(
                            "properties",
                            JSONObject()
                                .put(
                                    "action",
                                    JSONObject()
                                        .put("type", "string")
                                        .put(
                                            "enum",
                                            JSONArray(
                                                listOf(
                                                    "list",
                                                    "scaffold",
                                                    "validate",
                                                    "install",
                                                    "reload",
                                                    "rollback",
                                                    "enable",
                                                    "disable",
                                                    "uninstall",
                                                    "logs",
                                                ),
                                            ),
                                        )
                                        .put("description", "操作类型"),
                                )
                                .put(
                                    "plugin_id",
                                    JSONObject()
                                        .put("type", "string")
                                        .put("description", "插件 ID（如 nexo.todo_panel，用于 scaffold/reload/rollback/enable/disable/uninstall/logs）"),
                                )
                                .put(
                                    "title",
                                    JSONObject()
                                        .put("type", "string")
                                        .put("description", "插件显示名称（scaffold 使用）"),
                                )
                                .put(
                                    "template",
                                    JSONObject()
                                        .put("type", "string")
                                        .put("enum", JSONArray(Plugin2Scaffold.TEMPLATES.toList()))
                                        .put("description", "脚手架模板（ui-app / tool-card / style-mod / provider-gateway / hybrid）"),
                                )
                                .put(
                                    "path",
                                    JSONObject()
                                        .put("type", "string")
                                        .put("description", "插件源码目录绝对路径或 dev/ 下相对路径（validate / install 使用）"),
                                )
                                .put(
                                    "version",
                                    JSONObject()
                                        .put("type", "string")
                                        .put("description", "目标回滚版本号（可选）"),
                                ),
                        )
                        .put("required", JSONArray(listOf("action"))),
                ),
        )

    fun appendTo(tools: JSONArray) {
        tools.put(schema())
    }
}
