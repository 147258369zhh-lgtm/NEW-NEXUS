package io.github.mangi.nexo.agent.plugin2

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import io.github.mangi.nexo.agent.terminal.LinuxDistribution
import io.github.mangi.nexo.agent.terminal.LinuxEnvironmentPaths
import io.github.mangi.nexo.agent.terminal.LinuxEnvironmentSettingsRepository
import io.github.mangi.nexo.agent.terminal.ProotCommandBuilder
import io.github.mangi.nexo.agent.terminal.shellQuote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

internal data class Plugin2LogEntry(
    val timestamp: Long,
    val level: String,
    val message: String,
)

/**
 * Dual-engine isolated runtime manager for Plugin 2.0:
 * - `quickjs` -> runs inside [Plugin2SandboxService] (`android:isolatedProcess="true"`)
 * - `javascript` / `python` -> runs inside the Nexo Linux container (node / python3) over JSON-RPC 2.0 stdin/stdout
 */
internal class Plugin2RuntimeManager private constructor(context: Context) {
    private val appContext = context.applicationContext
    val store = Plugin2Store(appContext)
    private val quickJsClient = Plugin2QuickJsClient(appContext)
    private val logsByPlugin = ConcurrentHashMap<String, ArrayDeque<Plugin2LogEntry>>()
    private val residentWorkers = ConcurrentHashMap<String, ResidentProcess>()
    private val rpcSeq = AtomicInteger(1)

    @Volatile
    var onToast: ((String) -> Unit)? = null

    @Volatile
    var onAgentChatPrompt: (suspend (pluginId: String, message: String) -> String)? = null

    fun logsFor(pluginId: String): List<Plugin2LogEntry> {
        val q = logsByPlugin[pluginId] ?: return emptyList()
        return synchronized(q) { q.toList() }
    }

    fun clearLogs(pluginId: String) {
        logsByPlugin[pluginId]?.let { synchronized(it) { it.clear() } }
    }

    fun appendLog(pluginId: String, level: String, message: String) {
        val q = logsByPlugin.getOrPut(pluginId) { ArrayDeque(MAX_LOGS_PER_PLUGIN) }
        synchronized(q) {
            if (q.size >= MAX_LOGS_PER_PLUGIN) q.removeFirst()
            q.addLast(Plugin2LogEntry(System.currentTimeMillis(), level, message.take(800)))
        }
    }

    fun stopWorker(pluginId: String) {
        residentWorkers.remove(pluginId)?.close()
    }

    fun stopAllWorkers() {
        residentWorkers.keys.toList().forEach { residentWorkers.remove(it)?.close() }
    }

    suspend fun invokeHandler(
        pluginId: String,
        handler: String,
        args: JSONObject = JSONObject(),
    ): JSONObject = withContext(Dispatchers.IO) {
        if (store.isSafeMode()) error("安全模式已开启，已暂停执行所有第三方插件")
        val record = store.findRecord(pluginId) ?: error("插件未安装：$pluginId")
        if (!record.enabled) error("插件已禁用：$pluginId")
        record.trippedReason?.let { error("插件已熔断：$it") }
        val runtime = record.manifest.runtime ?: error("插件未配置 runtime：$pluginId")

        try {
            val res = when (runtime.type) {
                Plugin2RuntimeTypes.QUICKJS -> invokeQuickJs(record, runtime, handler, args)
                Plugin2RuntimeTypes.JAVASCRIPT, Plugin2RuntimeTypes.PYTHON ->
                    invokeLinuxProcess(record, runtime, handler, args)
                else -> error("不支持的 runtime 类型：${runtime.type}")
            }
            store.recordSuccess(pluginId)
            res
        } catch (t: Throwable) {
            val msg = t.message ?: t.javaClass.simpleName
            appendLog(pluginId, "ERROR", "[$handler] $msg")
            store.recordFailure(pluginId, msg)
            throw t
        }
    }

    suspend fun invokeHostBridge(
        pluginId: String,
        method: String,
        params: JSONObject,
    ): JSONObject {
        val record = store.findRecord(pluginId) ?: error("插件未安装：$pluginId")
        return when (method) {
            "log" -> {
                appendLog(pluginId, "INFO", params.optString("message"))
                JSONObject().put("ok", true).put("result", JSONObject.NULL)
            }
            "fs.read" -> {
                val file = store.resolveDataUri(pluginId, params.getString("uri"))
                val content = if (file.isFile) file.readText(Charsets.UTF_8) else ""
                JSONObject().put("ok", true).put("result", JSONObject().put("content", content).put("exists", file.isFile))
            }
            "fs.write" -> {
                val file = store.resolveDataUri(pluginId, params.getString("uri"))
                file.parentFile?.mkdirs()
                val text = params.optString("content", "")
                require(text.toByteArray(Charsets.UTF_8).size <= 4 * 1024 * 1024) { "单文件写入上限 4MB" }
                file.writeText(text, Charsets.UTF_8)
                JSONObject().put("ok", true).put("result", JSONObject().put("written", true))
            }
            "fs.exists" -> {
                val file = store.resolveDataUri(pluginId, params.getString("uri"))
                JSONObject().put("ok", true).put("result", file.exists())
            }
            "fs.list" -> {
                val uri = params.optString("uri", "data://").ifBlank { "data://" }
                val dir = store.resolveDataUri(pluginId, uri)
                val items = JSONArray()
                dir.listFiles()?.sortedBy { it.name }?.forEach {
                    items.put(JSONObject().put("name", it.name).put("isDir", it.isDirectory).put("size", it.length()))
                }
                JSONObject().put("ok", true).put("result", items)
            }
            "fs.delete" -> {
                val file = store.resolveDataUri(pluginId, params.getString("uri"))
                val deleted = if (file.isDirectory) file.deleteRecursively() else file.delete()
                JSONObject().put("ok", true).put("result", deleted)
            }
            "secrets.get" -> {
                val v = store.secrets().get(pluginId, params.getString("key"))
                JSONObject().put("ok", true).put("result", v)
            }
            "secrets.set" -> {
                store.secrets().set(pluginId, params.getString("key"), params.optString("value", ""))
                JSONObject().put("ok", true).put("result", true)
            }
            "preferences.get" -> {
                val all = store.preferences().getAll(pluginId, record.manifest)
                val k = params.getString("key")
                JSONObject().put("ok", true).put("result", all.opt(k) ?: JSONObject.NULL)
            }
            "preferences.all" -> {
                val all = store.preferences().getAll(pluginId, record.manifest)
                JSONObject().put("ok", true).put("result", all)
            }
            "ui.toast" -> {
                val msg = params.optString("message").trim()
                if (msg.isNotEmpty()) {
                    val custom = onToast
                    if (custom != null) custom(msg)
                    else Handler(Looper.getMainLooper()).post {
                        Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show()
                    }
                }
                JSONObject().put("ok", true).put("result", true)
            }
            "agent.tools" -> {
                val arr = JSONArray()
                store.activeTools().forEach {
                    arr.put(JSONObject().put("name", it.qualifiedName).put("description", it.tool.description.resolve()))
                }
                JSONObject().put("ok", true).put("result", arr)
            }
            "agent.chat" -> {
                val message = params.optString("message").trim()
                val cb = onAgentChatPrompt
                val reply = if (cb != null && message.isNotEmpty()) cb(pluginId, message) else ""
                JSONObject().put("ok", true).put("result", JSONObject().put("dispatched", cb != null).put("reply", reply))
            }
            else -> JSONObject().put("ok", false).put("error", "UNSUPPORTED_HOST_METHOD:$method")
        }
    }

    suspend fun dispatchObserveHook(event: String, payload: JSONObject) {
        if (store.isSafeMode()) return
        store.listOperational().forEach { record ->
            val hooks = record.manifest.contributes.hooks.filter { it.event == event && it.mode == "observe" }
            hooks.forEach { hook ->
                runCatching { invokeHandler(record.id, hook.handler, payload) }
                    .onFailure { appendLog(record.id, "WARN", "hook $event failed: ${it.message}") }
            }
        }
    }

    suspend fun dispatchTransformHook(event: String, initialPayload: JSONObject): JSONObject {
        if (store.isSafeMode()) return initialPayload
        var current = JSONObject(initialPayload.toString())
        store.listOperational().forEach { record ->
            val hooks = record.manifest.contributes.hooks.filter { it.event == event && it.mode == "transform" }
            hooks.forEach { hook ->
                runCatching {
                    val out = invokeHandler(record.id, hook.handler, current)
                    if (out.optBoolean("cancel", false)) {
                        current.put("_cancelled", true)
                        current.put("_reason", out.optString("reason", "被插件 ${record.id} 拦截"))
                        return current
                    }
                    out.optJSONObject("patch")?.let { patch ->
                        val keys = patch.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            current.put(k, patch.get(k))
                        }
                    }
                }.onFailure {
                    appendLog(record.id, "ERROR", "transform hook $event failed: ${it.message}")
                }
            }
        }
        return current
    }

    private fun invokeQuickJs(
        record: Plugin2Record,
        runtime: Plugin2RuntimeRef,
        handler: String,
        args: JSONObject,
    ): JSONObject {
        val entryFile = record.resolveInstallFile(runtime.entry)
        val code = entryFile.readText(Charsets.UTF_8)
        val prefsJson = store.preferences().getAll(record.id, record.manifest)
        val raw = quickJsClient.invoke(
            code = code,
            handler = handler,
            args = args,
            preferences = prefsJson,
        ) { method, params ->
            kotlinx.coroutines.runBlocking { invokeHostBridge(record.id, method, params) }
        }
        if (!raw.optBoolean("ok", false)) {
            error(raw.optString("error", "QUICKJS_EXECUTION_FAILED"))
        }
        val res: Any? = raw.opt("result")
        return when {
            res is JSONObject -> res
            res is JSONArray -> JSONObject().put("items", res)
            res == null || res == JSONObject.NULL -> JSONObject()
            else -> JSONObject().put("text", res.toString())
        }
    }

    private fun invokeLinuxProcess(
        record: Plugin2Record,
        runtime: Plugin2RuntimeRef,
        handler: String,
        args: JSONObject,
    ): JSONObject {
        val dist = LinuxEnvironmentSettingsRepository.current(appContext)
        val backend = LinuxEnvironmentSettingsRepository.backend(appContext, dist)
        val rootfs = LinuxEnvironmentPaths.rootfsDir(appContext, dist, backend).absolutePath
        require(LinuxEnvironmentPaths.rootfsReady(rootfs)) {
            "插件 ${record.id} 需要 Linux 容器运行时（${runtime.type}），请先在「工具与设备 → Linux 环境」初始化容器"
        }

        val entryFile = record.resolveInstallFile(runtime.entry)
        val cmdTokens = runtime.command ?: when (runtime.type) {
            Plugin2RuntimeTypes.PYTHON -> listOf("python3", "-u", entryFile.absolutePath)
            else -> listOf("node", entryFile.absolutePath)
        }
        val innerCommand = buildString {
            append("cd ").append(shellQuote(record.installDir)).append(" && ")
            append("exec ").append(cmdTokens.joinToString(" ", transform = ::shellQuote))
        }
        val shellPayload = ProotCommandBuilder.payload(
            rootfsPath = rootfs,
            command = innerCommand,
            workspace = store.dataDirFor(record.id).absolutePath,
        )

        if (runtime.resident) {
            val worker = residentWorkers.compute(record.id) { _, existing ->
                if (existing != null && existing.isAlive()) existing
                else startProcessWorker(record.id, shellPayload)
            }!!
            return worker.request(rpcSeq.getAndIncrement(), handler, args)
        }

        val oneShot = startProcessWorker(record.id, shellPayload)
        return try {
            oneShot.request(rpcSeq.getAndIncrement(), handler, args)
        } finally {
            oneShot.close()
        }
    }

    private fun startProcessWorker(pluginId: String, shellPayload: String): ResidentProcess {
        val proc = ProcessBuilder("/system/bin/sh", "-c", shellPayload)
            .redirectErrorStream(false)
            .start()
        Thread({
            runCatching {
                BufferedReader(InputStreamReader(proc.errorStream, Charsets.UTF_8)).use { err ->
                    while (true) {
                        val line = err.readLine() ?: break
                        appendLog(pluginId, "STDERR", line)
                    }
                }
            }
        }, "p2-stderr-$pluginId").apply { isDaemon = true }.start()
        return ResidentProcess(pluginId, proc)
    }

    private inner class ResidentProcess(
        private val pluginId: String,
        private val process: Process,
    ) {
        private val lock = Any()
        private val writer = BufferedWriter(OutputStreamWriter(process.outputStream, Charsets.UTF_8))
        private val reader = BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8))

        fun isAlive(): Boolean = process.isAlive

        fun request(id: Int, handler: String, args: JSONObject): JSONObject = synchronized(lock) {
            val req = JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", id)
                .put("method", "plugin.invoke")
                .put("params", JSONObject().put("handler", handler).put("args", args))
            writer.write(req.toString())
            writer.write("\n")
            writer.flush()

            while (true) {
                val line = reader.readLine()
                    ?: error("插件子进程已退出（exit=${runCatching { process.exitValue() }.getOrNull()}）")
                val trimmed = line.trim()
                if (!trimmed.startsWith("{")) {
                    appendLog(pluginId, "STDOUT", trimmed)
                    continue
                }
                val msg = runCatching { JSONObject(trimmed) }.getOrNull() ?: continue
                // Reverse host RPC call from child process
                if (msg.has("method") && !msg.has("result") && !msg.has("error")) {
                    val revId = msg.opt("id")
                    val revMethod = msg.getString("method")
                    val revParams = msg.optJSONObject("params") ?: JSONObject()
                    val reply = kotlinx.coroutines.runBlocking {
                        runCatching { invokeHostBridge(pluginId, revMethod, revParams) }
                            .getOrElse { JSONObject().put("ok", false).put("error", it.message ?: "HOST_ERROR") }
                    }
                    if (revId != null && revId != JSONObject.NULL) {
                        val resp = JSONObject().put("jsonrpc", "2.0").put("id", revId)
                        if (reply.optBoolean("ok", false)) resp.put("result", reply.opt("result") ?: JSONObject.NULL)
                        else resp.put("error", JSONObject().put("message", reply.optString("error", "HOST_ERROR")))
                        writer.write(resp.toString())
                        writer.write("\n")
                        writer.flush()
                    }
                    continue
                }
                if (msg.optInt("id", -1) == id) {
                    if (msg.has("error")) {
                        val errObj = msg.optJSONObject("error")
                        error(errObj?.optString("message") ?: msg.opt("error")?.toString() ?: "PLUGIN2_RPC_ERROR")
                    }
                    val result: Any? = msg.opt("result")
                    return@synchronized when {
                        result is JSONObject -> result
                        result is JSONArray -> JSONObject().put("items", result)
                        result == null || result == JSONObject.NULL -> JSONObject()
                        else -> JSONObject().put("text", result.toString())
                    }
                }
            }
            @Suppress("UNREACHABLE_CODE")
            JSONObject()
        }

        fun close() {
            runCatching { writer.close() }
            runCatching { process.destroy() }
            runCatching {
                if (!process.waitFor(400, TimeUnit.MILLISECONDS)) process.destroyForcibly()
            }
        }
    }

    companion object {
        private const val MAX_LOGS_PER_PLUGIN = 200
        @Volatile
        private var instance: Plugin2RuntimeManager? = null

        fun get(context: Context): Plugin2RuntimeManager =
            instance ?: synchronized(this) {
                instance ?: Plugin2RuntimeManager(context.applicationContext).also { instance = it }
            }
    }
}
