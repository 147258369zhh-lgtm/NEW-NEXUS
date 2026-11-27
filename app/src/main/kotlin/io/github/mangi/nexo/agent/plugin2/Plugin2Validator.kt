package io.github.mangi.nexo.agent.plugin2

import org.json.JSONObject
import java.io.File

internal data class Plugin2ValidationReport(
    val ok: Boolean,
    val manifest: Plugin2Manifest?,
    val errors: List<String>,
    val warnings: List<String>,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("ok", ok)
        .put("plugin_id", manifest?.id ?: JSONObject.NULL)
        .put("version", manifest?.version ?: JSONObject.NULL)
        .put("errors", org.json.JSONArray(errors))
        .put("warnings", org.json.JSONArray(warnings))
}

/**
 * 安装/热更前防坑静态体检器：提前拦住常见致命错误（路径越界、禁用二进制、
 * 写错 slot、缺 runtime、providers 漏 resident:true、HTML 页面误写相对桥路径）。
 */
internal object Plugin2Validator {
    private val BANNED_EXTENSIONS = setOf("so", "dex", "apk", "jar", "wasm", "class", "exe", "dll")
    private const val MAX_FILE_COUNT = 500
    private const val MAX_TOTAL_BYTES = 24L * 1024L * 1024L

    fun validateDirectory(dir: File): Plugin2ValidationReport {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        if (!dir.isDirectory) {
            return Plugin2ValidationReport(false, null, listOf("目录不存在：${dir.path}"), emptyList())
        }
        val manifestFile = File(dir, "plugin.json")
        if (!manifestFile.isFile) {
            return Plugin2ValidationReport(false, null, listOf("包根目录缺少 plugin.json"), emptyList())
        }

        val canonicalRoot = dir.canonicalFile
        var totalFiles = 0
        var totalBytes = 0L
        dir.walkTopDown().filter { it.isFile }.forEach { file ->
            totalFiles++
            totalBytes += file.length()
            if (!file.canonicalFile.path.startsWith(canonicalRoot.path)) {
                errors += "检测到路径越界或非法链接：${file.name}"
            }
            val ext = file.extension.lowercase()
            if (ext in BANNED_EXTENSIONS) {
                errors += "不允许打包可执行/二进制文件：${file.relativeTo(dir).invariantSeparatorsPath}"
            }
        }
        if (totalFiles > MAX_FILE_COUNT) errors += "文件数量超过上限 ($MAX_FILE_COUNT)：$totalFiles"
        if (totalBytes > MAX_TOTAL_BYTES) errors += "插件总体积超过上限 24MB"

        val manifest = try {
            Plugin2ManifestParser.parse(manifestFile.readText(Charsets.UTF_8))
        } catch (err: Throwable) {
            errors += "plugin.json 解析失败：${err.message ?: err.javaClass.simpleName}"
            return Plugin2ValidationReport(false, null, errors, warnings)
        }

        fun checkRelFile(rel: String, label: String, requiredExt: Set<String>? = null): File? {
            if (rel.startsWith("/") || ".." in rel.split('/')) {
                errors += "$label 必须是包内安全相对路径：$rel"
                return null
            }
            val target = File(dir, rel)
            if (!target.isFile || !target.canonicalFile.path.startsWith(canonicalRoot.path)) {
                errors += "$label 指向的文件不存在：$rel"
                return null
            }
            if (requiredExt != null && target.extension.lowercase() !in requiredExt) {
                errors += "$label 扩展名不符合要求（期望 ${requiredExt.joinToString("/")}）：$rel"
            }
            return target
        }

        manifest.runtime?.let { rt ->
            checkRelFile(rt.entry, "runtime.entry")
        }

        val needsRuntime = manifest.contributes.tools.isNotEmpty() ||
            manifest.contributes.hooks.isNotEmpty() ||
            manifest.contributes.screens.any { it.handler != null } ||
            manifest.contributes.uiEntries.any { it.handler != null } ||
            manifest.contributes.commands.any { it.handler != null }

        if (needsRuntime && manifest.runtime == null) {
            errors += "声明了 tools / hooks / handler，但未配置 runtime"
        }
        if (manifest.contributes.providers.isNotEmpty() && manifest.runtime?.resident != true) {
            warnings += "contributes.providers 建议设置 runtime.resident=true，否则后台服务可能被回收导致模型接口断连"
        }

        manifest.contributes.tools.forEach { t ->
            val schemaFile = checkRelFile(t.inputSchema, "tools[${t.id}].inputSchema", setOf("json"))
            if (schemaFile != null) {
                runCatching { JSONObject(schemaFile.readText(Charsets.UTF_8)) }
                    .onFailure { errors += "tools[${t.id}].inputSchema 不是合法 JSON：${it.message}" }
            }
            t.ui?.takeIf { !it.startsWith("ui://") }?.let { uiPath ->
                checkRelFile(uiPath, "tools[${t.id}].ui")
            }
        }

        fun checkHtmlBridge(file: File, rel: String) {
            val html = file.readText(Charsets.UTF_8)
            val relativeBridge = Regex("""src\s*=\s*["'](?!/__nexo/|/__aicode/|https?://)[^"']*(?:nexo|aicode)\.js["']""")
            if (relativeBridge.containsMatchIn(html)) {
                warnings += "$rel 中桥脚本写成了相对路径，请改为绝对路径 /__nexo/nexo.js，否则 window.nexo 为 undefined"
            }
        }

        manifest.contributes.uiEntries.forEach { entry ->
            entry.page?.let { rel ->
                val f = checkRelFile(rel, "uiEntries[${entry.id}].page", setOf("html", "htm"))
                if (f != null) checkHtmlBridge(f, rel)
            }
        }
        manifest.contributes.configPage?.let { rel ->
            val f = checkRelFile(rel, "contributes.configPage", setOf("html", "htm"))
            if (f != null) checkHtmlBridge(f, rel)
        }
        manifest.contributes.screens.forEach { scr ->
            scr.file?.let { rel ->
                val f = checkRelFile(rel, "screens[${scr.id}].file", setOf("json"))
                if (f != null) {
                    runCatching {
                        val doc = JSONObject(f.readText(Charsets.UTF_8))
                        require(doc.optInt("v", -1) == 1) { "DSL v 必须为 1" }
                        require(doc.optJSONObject("root") != null) { "缺少 root 节点" }
                    }.onFailure { errors += "screens[${scr.id}].file 无效：${it.message}" }
                }
            }
        }
        manifest.contributes.skills.forEach { checkRelFile(it.file, "skills[${it.id}].file", setOf("md")) }
        manifest.contributes.agents.forEach { checkRelFile(it.file, "agents[${it.id}].file", setOf("md")) }
        manifest.contributes.mcp.forEach { checkRelFile(it.file, "mcp[${it.id}].file", setOf("json")) }

        return Plugin2ValidationReport(
            ok = errors.isEmpty(),
            manifest = manifest,
            errors = errors,
            warnings = warnings,
        )
    }
}
