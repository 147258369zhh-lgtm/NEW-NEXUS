package io.github.mangi.nexo.agent.plugin2

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal object Plugin2AgentTool {
    val READ_ONLY_ACTIONS = setOf("list", "validate", "logs")

    suspend fun execute(context: Context, args: JSONObject): String {
        val manager = Plugin2RuntimeManager.get(context)
        val store = manager.store
        val action = args.optString("action").trim().lowercase()
        val pluginId = args.optString("plugin_id").trim()

        return when (action) {
            "list" -> {
                val records = store.listRecords()
                val arr = JSONArray()
                records.forEach { r ->
                    arr.put(
                        JSONObject()
                            .put("id", r.id)
                            .put("name", r.manifest.name.resolve())
                            .put("version", r.version)
                            .put("enabled", r.enabled)
                            .put("tripped_reason", r.trippedReason ?: JSONObject.NULL)
                            .put("source_path", r.sourcePath)
                            .put("tools", r.manifest.contributes.tools.size)
                            .put("ui_entries", r.manifest.contributes.uiEntries.size)
                            .put("screens", r.manifest.contributes.screens.size),
                    )
                }
                JSONObject()
                    .put("ok", true)
                    .put("safe_mode", store.isSafeMode())
                    .put("dev_root", store.devRoot.absolutePath)
                    .put("plugins", arr)
                    .put("dev_directories", JSONArray(store.listDevDirectories().map { it.absolutePath }))
                    .toString(2)
            }

            "scaffold" -> {
                require(pluginId.contains('.')) { "plugin_id 格式应为 publisher.name，例如 dev.notes" }
                val title = args.optString("title").trim().ifBlank { pluginId.substringAfter('.') }
                val template = args.optString("template", "ui-app").trim().ifBlank { "ui-app" }
                val folderName = pluginId.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val dir = File(store.devRoot, folderName)
                Plugin2Scaffold.create(dir, pluginId, title, template)
                val report = Plugin2Validator.validateDirectory(dir)
                JSONObject()
                    .put("ok", true)
                    .put("plugin_id", pluginId)
                    .put("template", template)
                    .put("dev_dir", dir.absolutePath)
                    .put("manifest", File(dir, "plugin.json").absolutePath)
                    .put("validation", report.toJson())
                    .put("next_step", "编辑 ${dir.absolutePath} 下的文件后，调用 plugin(action='install', path='${dir.absolutePath}') 安装生效。")
                    .toString(2)
            }

            "validate" -> {
                val dir = resolveSourceDir(store, args.optString("path").trim(), pluginId)
                Plugin2Validator.validateDirectory(dir).toJson().toString(2)
            }

            "install" -> {
                val dir = resolveSourceDir(store, args.optString("path").trim(), pluginId)
                val installed = store.installFromDirectory(dir, sourceKind = "dev", approvePrivileged = true)
                manager.dispatchObserveHook(
                    Plugin2HookEvents.PLUGIN_INSTALLED,
                    JSONObject().put("pluginId", installed.id).put("version", installed.version),
                )
                JSONObject()
                    .put("ok", true)
                    .put("installed_id", installed.id)
                    .put("version", installed.version)
                    .put("enabled", installed.enabled)
                    .put("capabilities", JSONArray(installed.manifest.permissionSummaryLines()))
                    .put(
                        "_nexo_ui",
                        JSONObject()
                            .put("title", "${installed.manifest.name.resolve()} v${installed.version}")
                            .put("subtitle", "已安装并激活（dev 热重载就绪）")
                            .put("badge", "INSTALLED")
                            .put(
                                "metrics",
                                JSONArray()
                                    .put(JSONObject().put("label", "工具").put("value", installed.manifest.contributes.tools.size.toString()))
                                    .put(JSONObject().put("label", "界面入口").put("value", installed.manifest.contributes.uiEntries.size.toString()))
                                    .put(JSONObject().put("label", "屏幕接管").put("value", installed.manifest.contributes.screens.size.toString())),
                            ),
                    )
                    .toString(2)
            }

            "reload" -> {
                require(pluginId.isNotEmpty()) { "reload 需要提供 plugin_id" }
                manager.stopWorker(pluginId)
                val reloaded = store.reload(pluginId)
                JSONObject()
                    .put("ok", true)
                    .put("plugin_id", reloaded.id)
                    .put("version", reloaded.version)
                    .put("reloaded_at", reloaded.updatedAt)
                    .toString(2)
            }

            "rollback" -> {
                require(pluginId.isNotEmpty()) { "rollback 需要提供 plugin_id" }
                manager.stopWorker(pluginId)
                val ver = args.optString("version").trim().takeIf(String::isNotEmpty)
                val rolled = store.rollback(pluginId, ver)
                JSONObject()
                    .put("ok", true)
                    .put("plugin_id", rolled.id)
                    .put("version", rolled.version)
                    .put("available_snapshots", JSONArray(store.listSnapshots(pluginId)))
                    .toString(2)
            }

            "enable" -> {
                require(pluginId.isNotEmpty()) { "enable 需要提供 plugin_id" }
                val rec = store.setEnabled(pluginId, true)
                manager.dispatchObserveHook(Plugin2HookEvents.PLUGIN_ENABLED, JSONObject().put("pluginId", pluginId))
                JSONObject().put("ok", true).put("plugin_id", rec.id).put("enabled", rec.enabled).toString(2)
            }

            "disable" -> {
                require(pluginId.isNotEmpty()) { "disable 需要提供 plugin_id" }
                manager.stopWorker(pluginId)
                val rec = store.setEnabled(pluginId, false)
                manager.dispatchObserveHook(Plugin2HookEvents.PLUGIN_DISABLED, JSONObject().put("pluginId", pluginId))
                JSONObject().put("ok", true).put("plugin_id", rec.id).put("enabled", rec.enabled).toString(2)
            }

            "uninstall" -> {
                require(pluginId.isNotEmpty()) { "uninstall 需要提供 plugin_id" }
                manager.stopWorker(pluginId)
                store.uninstall(pluginId)
                manager.dispatchObserveHook(Plugin2HookEvents.PLUGIN_UNINSTALLED, JSONObject().put("pluginId", pluginId))
                JSONObject().put("ok", true).put("uninstalled", pluginId).toString(2)
            }

            "logs" -> {
                require(pluginId.isNotEmpty()) { "logs 需要提供 plugin_id" }
                val entries = manager.logsFor(pluginId)
                val arr = JSONArray()
                entries.forEach {
                    arr.put(JSONObject().put("ts", it.timestamp).put("level", it.level).put("message", it.message))
                }
                JSONObject().put("ok", true).put("plugin_id", pluginId).put("logs", arr).toString(2)
            }

            else -> JSONObject().put("ok", false).put("error", "不支持的 plugin action：$action").toString()
        }
    }

    private fun resolveSourceDir(store: Plugin2Store, rawPath: String, pluginId: String): File {
        if (rawPath.isNotEmpty()) {
            val direct = File(rawPath)
            if (direct.isDirectory) return direct
            val underDev = File(store.devRoot, rawPath)
            if (underDev.isDirectory) return underDev
        }
        if (pluginId.isNotEmpty()) {
            val fromRegistry = store.findRecord(pluginId)?.sourcePath?.let(::File)
            if (fromRegistry != null && fromRegistry.isDirectory) return fromRegistry
            val folder = File(store.devRoot, pluginId.replace(Regex("[^A-Za-z0-9._-]"), "_"))
            if (folder.isDirectory) return folder
        }
        error("找不到插件目录：$rawPath")
    }
}
