package io.github.mangi.nexo.agent.plugin2

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import io.github.mangi.nexo.agent.runtime.AgentRunCancelledException
import io.github.mangi.nexo.agent.runtime.AgentRunPauseException
import io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope
import io.github.mangi.nexo.agent.terminal.LinuxEnvironmentPaths
import io.github.mangi.nexo.agent.terminal.LinuxEnvironmentSettingsRepository
import io.github.mangi.nexo.agent.terminal.ProotCommandBuilder
import io.github.mangi.nexo.agent.terminal.ShellProcessSupervisor
import io.github.mangi.nexo.agent.terminal.TerminalRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.ConcurrentHashMap
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import java.util.concurrent.atomic.AtomicInteger

internal data class Plugin2LogEntry(
    val timestamp: Long,
    val level: String,
    val message: String,
)

internal open class Plugin2InvocationDenied(
    message: String,
    val code: String = "PLUGIN2_INVOCATION_DENIED",
) : IllegalStateException(message)

internal class Plugin2CallUnconfirmed(cause: Exception) :
    java.io.IOException("插件操作未取得确认回执", cause)

internal fun requirePlugin2InvocationRecord(
    current: Plugin2Record?,
    expected: Plugin2Record?,
    safeMode: Boolean,
): Plugin2Record {
    if (safeMode) throw Plugin2InvocationDenied("安全模式已开启，已暂停执行所有第三方插件", "PLUGIN2_SAFE_MODE")
    val record = current ?: throw Plugin2InvocationDenied("插件未安装", "PLUGIN2_NOT_INSTALLED")
    if (!record.enabled) throw Plugin2InvocationDenied("插件已禁用：${record.id}", "PLUGIN2_DISABLED")
    record.trippedReason?.let { throw Plugin2InvocationDenied("插件已熔断：$it", "PLUGIN2_CIRCUIT_OPEN") }
    if (!record.approved || !record.isOperational(safeMode)) {
        throw Plugin2InvocationDenied("插件尚未获得执行批准", "PLUGIN2_APPROVAL_REQUIRED")
    }
    if (expected != null && (record.id != expected.id || record.installDir != expected.installDir ||
            record.version != expected.version || record.installedAt != expected.installedAt || record.updatedAt != expected.updatedAt)) {
        throw Plugin2InvocationDenied("插件安装或批准已变化，请重新发起调用", "PLUGIN2_INSTALLATION_CHANGED")
    }
    return record
}

/**
 * Dual-engine isolated runtime manager for Plugin 2.0:
 * - `quickjs` -> runs inside [Plugin2SandboxService] (`android:isolatedProcess="true"`)
 * - `javascript` / `python` -> runs inside the Nexo Linux container (node / python3) over JSON-RPC 2.0 stdin/stdout
 */
internal class Plugin2RuntimeManager private constructor(context: Context) {
    private val appContext = context.applicationContext
    val store = Plugin2Store(appContext)
    val storageEngine = MiniAppStorageEngine(File(store.rootDir, "data"))
    val permissionStore = MiniAppPermissionStore(appContext)
    val capabilityBroker: MiniAppCapabilityBroker = MiniAppCapabilityBroker(
        appContext = appContext,
        store = store,
        storage = storageEngine,
        permissions = permissionStore,
        toolInvoker = { target, args, isolatedExport ->
            invokeHandler(target.plugin.id, target.tool.handler, args, expectedRecord = target.plugin, isolatedExport = isolatedExport)
        },
        checkToolRuntime = { target, isolatedExport ->
            val runtime = requireToolRuntime(target.plugin, isolatedExport)
            if (runtime.type != Plugin2RuntimeTypes.QUICKJS) currentPluginLinuxRootfs()
        },
    )
    private val quickJsClient = Plugin2QuickJsClient(appContext)
    private val logsByPlugin = ConcurrentHashMap<String, ArrayDeque<Plugin2LogEntry>>()
    private val residentWorkers = ConcurrentHashMap<String, ResidentProcess>()
    private val activeWorkers = ConcurrentHashMap.newKeySet<ResidentProcess>()
    private val rpcSeq = AtomicInteger(1)

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            store.revisionFlow().collect {
                activeWorkers.forEach { worker ->
                    if (!isCurrentInvocation(worker.record)) {
                        residentWorkers.remove(worker.record.id, worker)
                        runCatching { worker.close() }
                    }
                }
            }
        }
    }

    @Volatile
    var onToast: ((String) -> Unit)? = null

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
        activeWorkers.filter { it.record.id == pluginId }.forEach { it.close() }
        storageEngine.closeApp(pluginId)
    }

    suspend fun uninstallApp(pluginId: String) {
        stopWorker(pluginId)
        storageEngine.deleteAppData(pluginId)
        permissionStore.clearForApp(pluginId)
        store.uninstall(pluginId)
    }

    fun verifyPreparedProject(project: GitHubPluginProject, sample: JSONObject?): String {
        require(project.digest.contentEquals(GitHubPluginProject.digest(project.directory))) { "待安装文件已变化" }
        return verifyIsolatedSample(project.directory, project.manifest, sample)
    }

    fun verifyDevelopmentSample(directory: File, manifest: Plugin2Manifest, sample: JSONObject): String =
        verifyIsolatedSample(directory, manifest, sample)

    private fun verifyIsolatedSample(directory: File, manifest: Plugin2Manifest, sample: JSONObject?): String {
        check(!store.isSafeMode() || manifest.runtime == null) { "安全模式已暂停运行插件样例" }
        return verifyGitHubPluginSample(directory, manifest, sample) { code, handler, args ->
            quickJsClient.invoke(code, handler, args, JSONObject()) { _, _ -> error("样例不提供宿主工具或账号访问") }
        }
    }

    fun stopAllWorkers() {
        residentWorkers.keys.toList().forEach { residentWorkers.remove(it)?.close() }
        activeWorkers.toList().forEach { it.close() }
    }

    suspend fun invokeHandler(
        pluginId: String,
        handler: String,
        args: JSONObject = JSONObject(),
        expectedRecord: Plugin2Record? = null,
        isolatedExport: Boolean = false,
    ): JSONObject = withContext(Dispatchers.IO + RuntimeInvocationScope.coroutineContext()) {
        val record = requireCurrentInvocation(pluginId, expectedRecord)
        val runtime = requireToolRuntime(record, isolatedExport)

        try {
            val res = when (runtime.type) {
                Plugin2RuntimeTypes.QUICKJS -> invokeQuickJs(record, runtime, handler, args, isolatedExport)
                Plugin2RuntimeTypes.JAVASCRIPT, Plugin2RuntimeTypes.PYTHON ->
                    invokeLinuxProcess(record, runtime, handler, args)
                else -> error("不支持的 runtime 类型：${runtime.type}")
            }
            requireCurrentInvocation(pluginId, record)
            store.recordSuccess(pluginId)
            res
        } catch (t: Throwable) {
            if (t is CancellationException || t is AgentRunCancelledException || t is Plugin2InvocationDenied ||
                RuntimeInvocationScope.controller?.isOnDeviceOnly == true || !isCurrentInvocation(record)) throw t
            val msg = t.message ?: t.javaClass.simpleName
            appendLog(pluginId, "ERROR", "[$handler] $msg")
            store.recordFailure(pluginId, msg)
            throw t
        }
    }

    private fun requireToolRuntime(record: Plugin2Record, isolatedExport: Boolean): Plugin2RuntimeRef {
        val runtime = record.manifest.runtime
            ?: throw Plugin2InvocationDenied("插件未配置运行时", "PLUGIN2_TOOL_RUNTIME_UNAVAILABLE")
        if (runtime.type == Plugin2RuntimeTypes.PYTHON || runtime.type == Plugin2RuntimeTypes.JAVASCRIPT) {
            throw Plugin2InvocationDenied("独立隔离就绪前，Python 和 Node 插件已暂停运行", "PLUGIN2_LINUX_RUNTIME_PAUSED")
        }
        if (isolatedExport && runtime.type != Plugin2RuntimeTypes.QUICKJS) {
            throw Plugin2InvocationDenied("跨插件工具须在隔离 QuickJS 中运行", "PLUGIN2_TOOL_RUNTIME_DENIED")
        }
        if (!runCatching { record.resolveInstallFile(runtime.entry).let { it.isFile && it.canRead() } }.getOrDefault(false)) {
            throw Plugin2InvocationDenied("插件运行入口不可用", "PLUGIN2_TOOL_ENTRY_UNAVAILABLE")
        }
        return runtime
    }

    private fun isBrokerMethod(method: String): Boolean =
        method.startsWith("storage.") ||
            method.startsWith("db.") ||
            method == "files.readBase64" ||
            method == "files.writeBase64" ||
            method == "network.getResource" ||
            method.startsWith("models.") ||
            method.startsWith("tools.") ||
            method.startsWith("permissions.") ||
            method == "app.info" ||
            method.substringBefore('.').lowercase() in setOf("root", "shell", "adb", "accessibility", "device", "gui", "hostdb", "system")

    private fun isCurrentInvocation(record: Plugin2Record): Boolean = runCatching {
        requireCurrentInvocation(record.id, record)
    }.isSuccess

    private fun requireCurrentInvocation(pluginId: String, expectedRecord: Plugin2Record? = null): Plugin2Record {
        if (RuntimeInvocationScope.controller?.isOnDeviceOnly == true) throw Plugin2InvocationDenied("PLUGIN2_ON_DEVICE_ONLY")
        return requirePlugin2InvocationRecord(store.findRecord(pluginId), expectedRecord, store.isSafeMode())
    }

    suspend fun invokeHostBridge(
        pluginId: String,
        method: String,
        params: JSONObject,
        expectedRecord: Plugin2Record? = null,
        fromPage: Boolean = false,
        approveToolCall: (suspend (MiniAppToolApprovalRequest) -> Boolean)? = null,
        onStreamChunk: ((String) -> Unit)? = null,
    ): JSONObject {
        val record = requireCurrentInvocation(pluginId, expectedRecord)
        if (isBrokerMethod(method)) {
            val brokerResult = capabilityBroker.dispatch(pluginId, method, params, record,
                approveToolCall = approveToolCall.takeIf { fromPage }, onStreamChunk = onStreamChunk, fromPage = fromPage)
            requireCurrentInvocation(pluginId, record)
            return JSONObject().put("ok", true).put("result", brokerResult)
        }
        if (method in PLUGIN2_PRIVATE_FILE_METHODS) {
            capabilityBroker.authorizeHostFileAction(pluginId, MiniAppPermissions.FILES_PRIVATE, method, record)
        }
        val response = when (method) {
            "log" -> {
                val level = params.optString("level", "INFO").trim().uppercase().takeIf {
                    it in setOf("INFO", "WARN", "WARNING", "ERROR", "DEBUG")
                } ?: "INFO"
                appendLog(pluginId, level, params.optString("message"))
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
                // Only a mounted plugin page can hand over a draft. Headless plugins have no chat dispatcher.
                JSONObject().put("ok", true).put("result", JSONObject().put("dispatched", false).put("reply", ""))
            }
            else -> JSONObject().put("ok", false).put("error", "UNSUPPORTED_HOST_METHOD:$method")
        }
        requireCurrentInvocation(pluginId, record)
        return response
    }

    suspend fun dispatchObserveHook(event: String, payload: JSONObject) {
        require(event != Plugin2HookEvents.AGENT_TOOL_BEFORE && event != Plugin2HookEvents.AGENT_TOOL_AFTER)
        observeHooks(event, payload)
    }

    suspend fun dispatchToolAfter(target: Plugin2ToolEntry, result: JSONObject) {
        val payload = JSONObject().put("tool", target.qualifiedName).put("result", result)
        observeHooks(Plugin2HookEvents.AGENT_TOOL_AFTER, payload, target.plugin)
    }

    private suspend fun observeHooks(event: String, payload: JSONObject, recipient: Plugin2Record? = null) {
        if (RuntimeInvocationScope.controller?.isOnDeviceOnly == true || store.isSafeMode()) return
        val recipients = (recipient?.let(::listOf) ?: store.listOperational())
            .filter { it.manifest.runtime?.type == Plugin2RuntimeTypes.QUICKJS }
        recipients.forEach { record ->
            val hooks = record.manifest.contributes.hooks.filter { it.event == event && it.mode == "observe" }
            hooks.forEach { hook ->
                if (RuntimeInvocationScope.controller?.isOnDeviceOnly == true) return
                runCatching { invokeHandler(record.id, hook.handler, payload, expectedRecord = record) }
                    .onFailure { appendLog(record.id, "WARN", "hook $event failed: ${it.message}") }
            }
        }
    }

    suspend fun dispatchToolBefore(target: Plugin2ToolEntry, arguments: JSONObject): JSONObject {
        val event = Plugin2HookEvents.AGENT_TOOL_BEFORE
        val initialPayload = JSONObject().put("tool", target.qualifiedName).put("arguments", arguments)
        if (RuntimeInvocationScope.controller?.isOnDeviceOnly == true || store.isSafeMode()) return initialPayload
        val record = target.plugin
        val hooks = record.manifest.contributes.hooks.filter { it.event == event && it.mode == "transform" }
        if (hooks.isEmpty()) return initialPayload
        val current = JSONObject(initialPayload.toString())
        hooks.forEach { hook ->
            if (RuntimeInvocationScope.controller?.isOnDeviceOnly == true) return initialPayload
            runCatching {
                val out = invokeHandler(record.id, hook.handler, current, expectedRecord = record)
                if (RuntimeInvocationScope.controller?.isOnDeviceOnly == true) return initialPayload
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
        return if (RuntimeInvocationScope.controller?.isOnDeviceOnly == true) initialPayload else current
    }

    private fun invokeQuickJs(
        record: Plugin2Record,
        runtime: Plugin2RuntimeRef,
        handler: String,
        args: JSONObject,
        isolatedExport: Boolean,
    ): JSONObject {
        val entryFile = record.resolveInstallFile(runtime.entry)
        val code = entryFile.readText(Charsets.UTF_8)
        val prefsJson = if (isolatedExport) JSONObject() else store.preferences().getAll(record.id, record.manifest)
        val owner = RuntimeInvocationScope.controller
        val invocationContext = RuntimeInvocationScope.coroutineContext()
        requireCurrentInvocation(record.id, record)
        val raw = quickJsClient.invoke(
            code = code,
            handler = handler,
            args = args,
            preferences = prefsJson,
        ) { method, params ->
            check(owner?.isOnDeviceOnly != true) { "PLUGIN2_ON_DEVICE_ONLY" }
            if (isolatedExport) throw Plugin2InvocationDenied("跨插件工具不可访问宿主桥", "PLUGIN2_TOOL_HOST_ACCESS_DENIED")
            kotlinx.coroutines.runBlocking(invocationContext) { invokeHostBridge(record.id, method, params, expectedRecord = record) }.also {
                check(owner?.isOnDeviceOnly != true) { "PLUGIN2_ON_DEVICE_ONLY" }
            }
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

    private suspend fun currentPluginLinuxRootfs(): String {
        val dist = LinuxEnvironmentSettingsRepository.selectedFlow(appContext).first()
        val backend = LinuxEnvironmentSettingsRepository.backendFlow(appContext, dist).first()
        val rootfs = LinuxEnvironmentPaths.rootfsDir(appContext, dist, backend).absolutePath
        requirePlugin2LinuxBackend(backend, TerminalRuntime.rootAvailable,
            LinuxEnvironmentPaths.rootfsReady(rootfs), ProotCommandBuilder.available())
        return rootfs
    }

    private suspend fun invokeLinuxProcess(
        record: Plugin2Record,
        runtime: Plugin2RuntimeRef,
        handler: String,
        args: JSONObject,
    ): JSONObject {
        val rootfs = try {
            currentPluginLinuxRootfs()
        } catch (unavailable: Plugin2LinuxUnavailable) {
            stopWorker(record.id)
            throw unavailable
        }
        requireCurrentInvocation(record.id, record)
        val target = LinuxWorkerTarget(rootfs, record.installDir, record.updatedAt)
        if (runtime.resident) {
            val worker = residentWorkers.compute(record.id) { _, existing ->
                if (existing != null && existing.target == target && existing.isAlive()) existing
                else {
                    existing?.close()
                    startProcessWorker(record, target, runtime)
                }
            }!!
            return worker.request(rpcSeq.getAndIncrement(), handler, args)
        }

        residentWorkers.remove(record.id)?.close()
        val oneShot = startProcessWorker(record, target, runtime)
        return try {
            oneShot.request(rpcSeq.getAndIncrement(), handler, args)
        } finally {
            oneShot.close()
        }
    }

    private data class LinuxWorkerTarget(val rootfs: String, val installDir: String, val updatedAt: Long)

    @OptIn(ExperimentalPathApi::class)
    private fun startProcessWorker(record: Plugin2Record, target: LinuxWorkerTarget, runtime: Plugin2RuntimeRef): ResidentProcess {
        val pluginId = record.id
        val workspace = store.dataDirFor(pluginId).absolutePath
        val staging = Files.createTempDirectory(appContext.cacheDir.toPath(), "p2-linux-")
        val supervisor = ShellProcessSupervisor(allowTreeFallback = false, rootAvailable = { false }, workspacePath = workspace)
        var started: Process? = null
        try {
            val codeDir = staging.resolve("code").toFile()
            copyPlugin2LinuxCode(File(target.installDir), codeDir)
            val entry = codeDir.toPath().resolve(runtime.entry).normalize()
            require(entry.startsWith(codeDir.toPath()) && Files.isRegularFile(entry)) { "插件运行入口无效" }
            val payload = ProotCommandBuilder.payload(target.rootfs, plugin2GuestCommand(runtime),
                workspace = workspace, inputsWorkspace = codeDir.absolutePath,
                tempDirectory = staging.resolve("tmp").toFile(), publicStorageGranted = false)
            requireCurrentInvocation(pluginId, record)
            val proc = supervisor.startShellProcess(identity = "user", command = payload, mergeStderr = false)
                ?: throw Plugin2LinuxUnavailable("无法为 PRoot 插件启动受管进程组")
            started = proc
            val worker = ResidentProcess(record, target, proc, supervisor, staging)
            activeWorkers.add(worker)
            try {
                requireCurrentInvocation(pluginId, record)
            } catch (failure: Plugin2InvocationDenied) {
                worker.close()
                started = null
                throw failure
            }
            Thread({
                runCatching {
                    proc.errorStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                        lines.forEach { appendLog(pluginId, "STDERR", it) }
                    }
                }
            }, "p2-stderr-$pluginId").apply { isDaemon = true }.start()
            return worker
        } catch (failure: Throwable) {
            started?.let { supervisor.terminateAndReap(it); supervisor.unregisterProcess(it) }
            staging.deleteRecursively()
            throw failure
        }
    }

    private inner class ResidentProcess(
        val record: Plugin2Record,
        val target: LinuxWorkerTarget,
        private val process: Process,
        private val supervisor: ShellProcessSupervisor,
        private val staging: java.nio.file.Path,
    ) {
        private val pluginId = record.id
        private val lock = Any()
        private val closed = AtomicBoolean()
        private val writer = BufferedWriter(OutputStreamWriter(process.outputStream, Charsets.UTF_8))
        private val reader = BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8))

        fun isAlive(): Boolean = !closed.get() && process.isAlive

        suspend fun request(id: Int, handler: String, args: JSONObject): JSONObject = suspendCancellableCoroutine { result ->
            synchronized(lock) {
                if (!result.isActive) return@synchronized
                result.invokeOnCancellation { close() }
                val controller = RuntimeInvocationScope.controller
                val binding = controller?.register(::close)
                val restriction = controller?.onDeviceProcessingRequired(::close)
                try {
                    result.resumeWith(runCatching {
                        controller?.throwIfCancelled()
                        try {
                            requireCurrentInvocation(pluginId, record)
                            exchange(id, handler, args)
                        } catch (denied: Plugin2InvocationDenied) {
                            close()
                            throw denied
                        } finally { controller?.throwIfCancelled() }
                    })
                } finally {
                    restriction?.close()
                    binding?.close()
                }
            }
        }

        private fun exchange(id: Int, handler: String, args: JSONObject): JSONObject {
            check(isAlive()) { "PLUGIN2_WORKER_NOT_RUNNING" }
            val req = JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", id)
                .put("method", "plugin.invoke")
                .put("params", JSONObject().put("handler", handler).put("args", args))
                .toString()
            val reply = try {
                writer.write(req)
                writer.write("\n")
                writer.flush()
                readReceipt(id)
            } catch (failure: Exception) {
                if (failure is CancellationException || failure is AgentRunCancelledException ||
                    failure is AgentRunPauseException) throw failure
                runCatching { close() }.exceptionOrNull()?.let { failure.addSuppressed(it) }
                throw Plugin2CallUnconfirmed(failure)
            }
            if (reply.has("error")) {
                val errObj = reply.optJSONObject("error")
                error(errObj?.optString("message") ?: reply.opt("error")?.toString() ?: "PLUGIN2_RPC_ERROR")
            }
            val result = reply.opt("result")
            return when {
                result is JSONObject -> result
                result is JSONArray -> JSONObject().put("items", result)
                result == null || result == JSONObject.NULL -> JSONObject()
                else -> JSONObject().put("text", result.toString())
            }
        }

        private fun readReceipt(id: Int): JSONObject {
            while (true) {
                val line = reader.readLine()
                    ?: error("插件子进程已退出（exit=${runCatching { process.exitValue() }.getOrNull()}）")
                requireCurrentInvocation(pluginId, record)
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
                    val reply = kotlinx.coroutines.runBlocking(RuntimeInvocationScope.coroutineContext()) {
                        runCatching { invokeHostBridge(pluginId, revMethod, revParams, expectedRecord = record) }
                            .getOrElse { JSONObject().put("ok", false).put("error", it.message ?: "HOST_ERROR") }
                    }
                    if (revId != null && revId != JSONObject.NULL) {
                        requireCurrentInvocation(pluginId, record)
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
                    check(msg.has("result") || msg.has("error")) { "PLUGIN2_RPC_RESPONSE_INVALID" }
                    return msg
                }
            }
        }

        @OptIn(ExperimentalPathApi::class)
        fun close() {
            if (!closed.compareAndSet(false, true)) return
            activeWorkers.remove(this)
            try {
                supervisor.terminateAndReap(process)
            } finally {
                supervisor.unregisterProcess(process)
                staging.deleteRecursively()
            }
        }
    }

    companion object {
        private const val MAX_LOGS_PER_PLUGIN = 200
        @Volatile
        private var instance: Plugin2RuntimeManager? = null

        fun get(context: Context): Plugin2RuntimeManager {
            val app = context.applicationContext
            return instance?.takeIf { it.appContext === app } ?: synchronized(this) {
                instance?.takeIf { it.appContext === app } ?: Plugin2RuntimeManager(app).also { instance = it }
            }
        }
    }
}
