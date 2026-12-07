package io.github.mangi.nexo.agent.cli

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.artifact.ArtifactBusEndpointBridges
import io.github.mangi.nexo.agent.artifact.NexoArtifactBus
import io.github.mangi.nexo.agent.browser.BrowserLocalPreviewResolver
import io.github.mangi.nexo.agent.browser.BrowserSessionRegistry
import io.github.mangi.nexo.agent.capability.NexoCapabilityDirectory
import io.github.mangi.nexo.agent.memory.MemoryReviewRepository
import io.github.mangi.nexo.agent.memory.MemoryWriteOrigin
import io.github.mangi.nexo.agent.terminal.TerminalPrivateStorage
import io.github.mangi.nexo.agent.terminal.TerminalRuntime
import io.github.mangi.nexo.agent.tool.BrowserSessionArtifactWiring
import io.github.mangi.nexo.agent.tool.WorkspaceLocalPreviewResolver
import io.github.mangi.nexo.appBrowserSessions
import io.github.mangi.nexo.application.memory.MemoryGraphReads
import io.github.mangi.nexo.data.repository.AgentMemoryRepository
import io.github.mangi.nexo.data.repository.NexoBackupOperations
import io.github.zhh_lgtm.nexo.kernel.api.ArtifactBus
import io.github.zhh_lgtm.nexo.kernel.api.ArtifactFilter
import io.github.zhh_lgtm.nexo.kernel.api.ArtifactHandle
import io.github.zhh_lgtm.nexo.kernel.api.ArtifactHandleIds
import io.github.zhh_lgtm.nexo.kernel.api.ArtifactHandleKind
import io.github.zhh_lgtm.nexo.kernel.api.CliBridgeCommand
import io.github.zhh_lgtm.nexo.kernel.api.CliBridgeHandler
import io.github.zhh_lgtm.nexo.kernel.api.CliBridgeRegistry
import io.github.zhh_lgtm.nexo.kernel.api.CliBridgeRequest
import io.github.zhh_lgtm.nexo.kernel.api.CliBridgeResponse
import io.github.zhh_lgtm.nexo.kernel.api.EffectClass
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScope
import io.github.zhh_lgtm.nexo.memory.MemoryGraphTriple
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject

/**
 * 宿主内置 `nexo` CLI 命名空间处理器：
 * `capabilities`、`memory`、`browser`、`artifact`、`notify`，以及在 Stage 5B 未注册前的 `plugin` 兜底提示。
 */
internal object NexoCliBuiltInHandlers {
    private val defaultsRegistered = AtomicBoolean(false)

    fun registerDefaults(
        context: Context,
        registry: CliBridgeRegistry = NexoCliBridgeRegistryImpl.shared,
        artifactBus: ArtifactBus = NexoArtifactBus.shared,
    ) {
        if (registry === NexoCliBridgeRegistryImpl.shared && !defaultsRegistered.compareAndSet(false, true)) {
            return
        }
        val app = context.applicationContext
        if (registry.resolve("capabilities") == null) {
            registry.register(CapabilitiesCliBridgeHandler(app, registry))
        }
        if (registry.resolve("memory") == null) {
            registry.register(MemoryCliBridgeHandler(context = app))
        }
        if (registry.resolve("browser") == null) {
            registry.register(BrowserCliBridgeHandler(app))
        }
        if (registry.resolve("artifact") == null) {
            registry.register(ArtifactCliBridgeHandler(artifactBus))
        }
        if (registry.resolve("notify") == null) {
            registry.register(NotifyCliBridgeHandler(app))
        }
        // 仅当 Stage 5B 的 Plugin2CliBridgeHandler 尚未注册时挂载兜底提示，绝不覆盖 5B 处理器。
        if (registry.resolve("plugin") == null) {
            registry.register(PluginFallbackCliBridgeHandler())
        }
        NexoCliHostSuperpowers.registerAll(app, registry, artifactBus)
    }
}

internal class CapabilitiesCliBridgeHandler(
    private val context: Context? = null,
    private val registry: CliBridgeRegistry,
    private val capabilityLister: ((String) -> List<JSONObject>)? = null,
) : CliBridgeHandler {
    override val namespace: String = "capabilities"

    override fun commands(): List<CliBridgeCommand> = listOf(
        CliBridgeCommand("capabilities", "list", "List available Nexo host tools and CLI commands", EffectClass.READ),
    )

    override suspend fun handle(request: CliBridgeRequest): CliBridgeResponse {
        val query = request.args["query"] ?: request.positional.firstOrNull().orEmpty()
        val tools = capabilityLister?.invoke(query) ?: runCatching {
            val ctx = context ?: return@runCatching emptyList()
            NexoCapabilityDirectory.get(ctx).list(query).map { item ->
                JSONObject()
                    .put("id", item.id)
                    .put("namespace", item.namespace)
                    .put("description", item.description)
                    .put("effect_class", item.effectClass.name)
                    .put("available", item.available)
            }
        }.getOrDefault(emptyList())

        val matchedCli = registry.listCommands()
            .filter { cmd ->
                query.isBlank() ||
                    cmd.fullName.contains(query, ignoreCase = true) ||
                    cmd.summary.contains(query, ignoreCase = true)
            }
        val cliCommands = matchedCli.map { cmd ->
            JSONObject()
                .put("command", "nexo ${cmd.namespace} ${cmd.action}")
                .put("namespace", cmd.namespace)
                .put("action", cmd.action)
                .put("summary", cmd.summary)
                .put("effect_class", cmd.effectClass.name)
        }
        val cliNamespaces = matchedCli.groupBy { it.namespace }.entries.sortedBy { it.key }.map { (ns, cmds) ->
            JSONObject()
                .put("namespace", ns)
                .put("actions", JSONArray(cmds.map { it.action }))
                .put("commands", JSONArray(cmds.map { "nexo ${it.namespace} ${it.action}" }))
        }
        val hostToolsArray = JSONArray(tools)
        val payload = JSONObject()
            .put("query", query)
            .put(
                "usage_hint",
                "Run CLI commands as 'nexo <namespace> <action> [--key value] [args...]' using cli_namespaces/cli_commands. " +
                    "Items in host_agent_tools are in-app Agent tools and CANNOT be invoked as 'nexo <tool_id>' (e.g., do NOT run 'nexo read_file').",
            )
            .put("cli_namespaces", JSONArray(cliNamespaces))
            .put("cli_commands", JSONArray(cliCommands))
            .put("host_agent_tools", hostToolsArray)
            .put("tools", hostToolsArray)
        return CliBridgeResponse.ok(payload.toString())
    }
}

internal data class MemoryAppendInput(
    val text: String,
    val topic: String,
    val domain: String,
    val tags: List<String>,
    val layer: String,
    val scope: AgentMemoryScope = AgentMemoryScope.task("cli_notes"),
)

internal class MemoryCliBridgeHandler(
    private val context: Context? = null,
    private val reader: (query: String, maxChars: Int) -> JSONObject = { query, maxChars ->
        val result = AgentMemoryRepository.read(query = query, maxChars = maxChars)
        JSONObject()
            .put("query", query)
            .put("matched_lines", result.matchedLines)
            .put("has_more", result.hasMore)
            .put("revision", result.snapshot.revision)
            .put("content", result.content)
    },
    private val appender: (suspend (MemoryAppendInput) -> JSONObject)? = null,
    private val graphQuerier: (suspend (query: String, limit: Int, includeArchived: Boolean) -> JSONObject)? = null,
) : CliBridgeHandler {
    override val namespace: String = "memory"

    override fun commands(): List<CliBridgeCommand> = listOf(
        CliBridgeCommand("memory", "search", "Search local Nexo memory read-only", EffectClass.READ),
        CliBridgeCommand("memory", "append", "Append a structured entry to Nexo memory", EffectClass.REVERSIBLE_WRITE),
        CliBridgeCommand("memory", "graph", "Query Nexo 3-layer memory knowledge graph", EffectClass.READ),
    )

    override suspend fun handle(request: CliBridgeRequest): CliBridgeResponse = when (request.action) {
        "search" -> handleSearch(request)
        "append" -> handleAppend(request)
        "graph" -> handleGraph(request)
        else -> CliBridgeResponse.error(
            "UNKNOWN_ACTION",
            "Unsupported memory action: ${request.action}",
            CliBridgeResponse.EXIT_NOT_FOUND,
        )
    }

    private fun handleSearch(request: CliBridgeRequest): CliBridgeResponse {
        val query = request.args["query"] ?: request.positional.joinToString(" ").trim()
        if (query.isBlank()) {
            return CliBridgeResponse.error("MISSING_QUERY", "Usage: nexo memory search <query>")
        }
        val limitLines = request.args["limit"]?.toIntOrNull()?.coerceIn(1, 200) ?: 40
        val maxChars = (limitLines * 160).coerceIn(512, 16_000)
        return runCatching {
            CliBridgeResponse.ok(reader(query, maxChars).toString())
        }.getOrElse { err ->
            CliBridgeResponse.error("MEMORY_UNAVAILABLE", err.message ?: "Memory repository unavailable")
        }
    }

    private suspend fun handleAppend(request: CliBridgeRequest): CliBridgeResponse {
        val text = (
            request.args["text"]
                ?: request.args["content"]
                ?: request.positional.joinToString(" ").trim().ifBlank { request.args["stdin"].orEmpty() }
            ).trim()
        if (text.isBlank()) {
            return CliBridgeResponse.error(
                "MISSING_TEXT",
                "Usage: nexo memory append <text> [--scope <project:id|conversation:id|global>] [--topic <t>] [--domain <d>] [--tags <a,b>]",
            )
        }
        val rawScope = request.args["scope"]?.trim().orEmpty()
        val resolvedScope = resolveMemoryScope(rawScope, request.sessionKey, request.runId)
            ?: return CliBridgeResponse.error(
                "INVALID_SCOPE",
                "Invalid --scope '$rawScope'. Expected global, project:<id>, conversation:<id>, task:<id>, or meeting:<id>",
            )
        val tags = request.args["tags"]
            ?.split(',', ';')
            ?.map(String::trim)
            ?.filter(String::isNotEmpty)
            ?.distinct()
            ?.take(12)
            .orEmpty()
        val domain = request.args["domain"]?.trim().orEmpty()
        val layer = request.args["layer"]?.trim()?.lowercase()?.takeIf { it in setOf("core", "long_term") } ?: "long_term"
        val topic = request.args["topic"]?.trim()?.take(100)?.ifBlank { null }
            ?: text.lineSequence().firstOrNull()?.trim()?.take(48)?.ifBlank { "CLI 记忆" }
            ?: "CLI 记忆"
        val input = MemoryAppendInput(
            text = text.take(1_200),
            topic = topic,
            domain = domain,
            tags = tags,
            layer = layer,
            scope = resolvedScope,
        )
        return runCatching {
            val payload = appender?.invoke(input) ?: appendToHostMemory(input)
            if (payload.optBoolean("ok", true)) {
                CliBridgeResponse.ok(payload.toString())
            } else {
                CliBridgeResponse.error(
                    payload.optString("code").ifBlank { "MEMORY_APPEND_FAILED" },
                    payload.optString("message").ifBlank { "Failed to append memory" },
                )
            }
        }.getOrElse { err ->
            CliBridgeResponse.error("MEMORY_APPEND_FAILED", err.message ?: "Memory append unavailable")
        }
    }

    private suspend fun appendToHostMemory(input: MemoryAppendInput): JSONObject {
        val ctx = context ?: error("Memory context unavailable")
        if (!AgentMemoryRepository.isEnabled()) {
            return JSONObject().put("ok", false).put("code", "MEMORY_DISABLED").put("message", "记忆功能已关闭")
        }
        val tagTriples = input.tags.map { tag ->
            MemoryGraphTriple(
                source = input.topic,
                sourceType = "topic",
                relation = "tag",
                target = tag,
                targetType = "concept",
            )
        }
        val contentWithTags = if (input.tags.isEmpty()) {
            input.text
        } else {
            val suffix = input.tags.joinToString(" ") { "#$it" }
            if (input.text.length + suffix.length + 1 <= 1_200) "${input.text}\n$suffix" else input.text
        }
        val saved = NexoBackupOperations.exclusive {
            MemoryReviewRepository.open(ctx).writeActive(
                scope = input.scope,
                layer = input.layer,
                topic = input.topic,
                content = contentWithTags,
                evidence = input.text,
                source = "nexo_cli",
                origin = MemoryWriteOrigin.USER,
                explicitDomain = input.domain,
                extraTriples = tagTriples,
            )
        } ?: return JSONObject()
            .put("ok", false)
            .put("code", "MEMORY_NOT_SAVED")
            .put("message", "内容不符合记忆安全规则或包含敏感凭据，未写入")
        return JSONObject()
            .put("ok", true)
            .put("id", saved.id)
            .put("scope", saved.scope)
            .put("layer", saved.layer)
            .put("topic", saved.topic)
            .put("domain", saved.domain)
            .put("tags", JSONArray(input.tags))
            .put("status", saved.status)
    }

    private suspend fun handleGraph(request: CliBridgeRequest): CliBridgeResponse {
        val query = (request.args["query"] ?: request.positional.joinToString(" ")).trim()
        val limit = request.args["limit"]?.toIntOrNull()?.coerceIn(1, 200) ?: 40
        val includeArchived = request.args["include_archived"].equals("true", ignoreCase = true) ||
            request.args["include-archived"].equals("true", ignoreCase = true)
        return runCatching {
            val payload = graphQuerier?.invoke(query, limit, includeArchived)
                ?: queryHostGraph(query, limit, includeArchived)
            CliBridgeResponse.ok(payload.toString())
        }.getOrElse { err ->
            CliBridgeResponse.error("MEMORY_GRAPH_FAILED", err.message ?: "Memory graph unavailable")
        }
    }

    private suspend fun queryHostGraph(query: String, limit: Int, includeArchived: Boolean): JSONObject {
        val ctx = context ?: error("Memory context unavailable")
        val snapshot = MemoryGraphReads.loadGraph(ctx, scopeNames = emptyMap(), includeArchived = includeArchived)
        val matchedNodes = if (query.isBlank()) {
            snapshot.nodes.take(limit)
        } else {
            val direct = snapshot.nodes.filter { node ->
                node.label.contains(query, ignoreCase = true) ||
                    node.summary.contains(query, ignoreCase = true) ||
                    node.scope.contains(query, ignoreCase = true) ||
                    node.domain?.wire?.contains(query, ignoreCase = true) == true
            }
            val directIds = direct.mapTo(mutableSetOf()) { it.id }
            val neighborIds = buildSet {
                snapshot.edges.forEach { edge ->
                    if (edge.sourceId in directIds) add(edge.targetId)
                    if (edge.targetId in directIds) add(edge.sourceId)
                }
            }
            val expanded = snapshot.nodes.filter { it.id in directIds || it.id in neighborIds }
            expanded.take(limit)
        }
        val visibleIds = matchedNodes.mapTo(mutableSetOf()) { it.id }
        val visibleEdges = snapshot.edges.filter { it.sourceId in visibleIds && it.targetId in visibleIds }.take(limit * 2)
        val nodesJson = JSONArray().apply {
            matchedNodes.forEach { node ->
                put(
                    JSONObject()
                        .put("id", node.id)
                        .put("label", node.label)
                        .put("kind", node.kind.name.lowercase())
                        .put("scope", node.scope)
                        .put("importance", node.importance)
                        .put("degree", node.degree)
                        .put("summary", node.summary.take(240)),
                )
            }
        }
        val edgesJson = JSONArray().apply {
            visibleEdges.forEach { edge ->
                put(
                    JSONObject()
                        .put("id", edge.id)
                        .put("source", edge.sourceId)
                        .put("target", edge.targetId)
                        .put("relation", edge.relation)
                        .put("weight", edge.weight)
                        .put("active", edge.active),
                )
            }
        }
        return JSONObject()
            .put("query", query)
            .put("node_count", nodesJson.length())
            .put("edge_count", edgesJson.length())
            .put("nodes", nodesJson)
            .put("edges", edgesJson)
    }

    internal companion object {
        private val SCOPE_ID_SANITIZE = Regex("[^A-Za-z0-9_-]+")

        internal fun resolveMemoryScope(
            rawScope: String,
            sessionKey: String?,
            runId: String?,
        ): AgentMemoryScope? {
            if (rawScope.isNotBlank()) {
                val lowered = rawScope.trim().lowercase()
                if (lowered == "global") return AgentMemoryScope.GLOBAL
                val colon = rawScope.indexOf(':')
                if (colon <= 0 || colon >= rawScope.lastIndex) return null
                val type = rawScope.substring(0, colon).trim().lowercase()
                val id = rawScope.substring(colon + 1).trim()
                return AgentMemoryScope.fromPath(type, id)
            }
            val safeSession = sessionKey?.trim()?.replace(SCOPE_ID_SANITIZE, "_")?.trim('_')?.take(128)
            if (!safeSession.isNullOrBlank()) {
                AgentMemoryScope.fromPath("conversation", safeSession)?.let { return it }
            }
            val safeRun = runId?.trim()?.replace(SCOPE_ID_SANITIZE, "_")?.trim('_')?.take(128)
            if (!safeRun.isNullOrBlank()) {
                AgentMemoryScope.fromPath("task", safeRun)?.let { return it }
            }
            return AgentMemoryScope.task("cli_notes")
        }
    }
}

internal class BrowserCliBridgeHandler(
    private val context: Context? = null,
    private val executor: ((sessionKey: String, args: JSONObject, runId: String) -> String)? = null,
    private val localPreviewResolver: BrowserLocalPreviewResolver? = null,
    private val previewAwareExecutor: ((sessionKey: String, args: JSONObject, runId: String, resolver: BrowserLocalPreviewResolver?) -> String)? = null,
) : CliBridgeHandler {
    override val namespace: String = "browser"

    override fun commands(): List<CliBridgeCommand> = listOf(
        CliBridgeCommand("browser", "inspect", "Inspect built-in browser DOM, console, network, and storage", EffectClass.READ),
        CliBridgeCommand("browser", "open", "Open URL or local preview file in built-in browser", EffectClass.GUI_ACTION),
        CliBridgeCommand("browser", "tabs", "List open tabs in built-in browser", EffectClass.READ),
        CliBridgeCommand("browser", "click", "Click an element by ref, CSS selector, or coordinates", EffectClass.GUI_ACTION),
        CliBridgeCommand("browser", "type", "Type text into an element by ref or CSS selector", EffectClass.GUI_ACTION),
        CliBridgeCommand("browser", "scroll", "Scroll page or element in a direction", EffectClass.GUI_ACTION),
        CliBridgeCommand("browser", "screenshot", "Capture a screenshot of the active browser tab", EffectClass.READ),
        CliBridgeCommand("browser", "readable", "Extract clean readable Markdown content from active tab", EffectClass.READ),
        CliBridgeCommand("browser", "text", "Extract visible text from active tab or CSS selector", EffectClass.READ),
        CliBridgeCommand("browser", "console", "Read captured browser console logs", EffectClass.READ),
        CliBridgeCommand("browser", "network", "Read captured browser network requests", EffectClass.READ),
        CliBridgeCommand("browser", "wait", "Wait for a CSS selector to appear or change state", EffectClass.READ),
        CliBridgeCommand("browser", "close", "Close a browser tab by tab_id", EffectClass.GUI_ACTION),
    )

    override suspend fun handle(request: CliBridgeRequest): CliBridgeResponse {
        val sessionKey = request.args["session"]
            ?: request.sessionKey
            ?: BrowserSessionRegistry.MANUAL_SESSION_KEY
        val runId = request.runId ?: "cli-browser"
        val argsJson = buildBrowserArgs(request)
            ?: return CliBridgeResponse.error(
                "UNKNOWN_ACTION",
                "Unsupported browser action: ${request.action}",
                CliBridgeResponse.EXIT_NOT_FOUND,
            )
        if (argsJson.has("_cli_error")) {
            return CliBridgeResponse.error(
                argsJson.getString("_cli_error"),
                argsJson.getString("_cli_message"),
            )
        }
        val resolver: BrowserLocalPreviewResolver? = localPreviewResolver ?: context?.let(::defaultLocalPreviewResolver)
        return runCatching {
            val content = previewAwareExecutor?.invoke(sessionKey, argsJson, runId, resolver)
                ?: executor?.invoke(sessionKey, argsJson, runId)
                ?: run {
                    val ctx = context ?: error("Browser context unavailable")
                    BrowserSessionArtifactWiring.executeBound(
                        context = ctx,
                        session = appBrowserSessions.get(sessionKey),
                        args = argsJson,
                        runId = runId,
                        toolCallId = "cli-${UUID.randomUUID()}",
                        checkCancellation = {},
                        localPreviewResolver = resolver,
                    ).content
                }
            CliBridgeResponse.ok(content)
        }.getOrElse { err ->
            CliBridgeResponse.error("BROWSER_ERROR", err.message ?: "Browser action failed")
        }
    }

    private fun buildBrowserArgs(request: CliBridgeRequest): JSONObject? {
        fun JSONObject.applyTabId(): JSONObject = apply {
            (request.args["tab_id"] ?: request.args["tab"])?.takeIf(String::isNotBlank)?.let { put("tab_id", it) }
        }
        fun argError(code: String, message: String): JSONObject =
            JSONObject().put("_cli_error", code).put("_cli_message", message)

        return when (request.action) {
            "inspect" -> JSONObject()
                .put("action", "inspect")
                .applyTabId()
                .apply {
                    request.args["selector"]?.let { put("selector", it) }
                    if (request.args["errors_only"] == "true") put("errors_only", true)
                }

            "open" -> {
                val target = request.args["url"] ?: request.args["path"] ?: request.positional.firstOrNull().orEmpty()
                if (target.isBlank()) {
                    return argError("MISSING_TARGET", "Usage: nexo browser open <url-or-path>")
                }
                val isLocalPath = target.startsWith("/") || target.startsWith("./")
                JSONObject()
                    .put("action", if (isLocalPath) "preview_file" else "navigate")
                    .put(if (isLocalPath) "path" else "url", target)
                    .applyTabId()
            }

            "tabs" -> JSONObject().put("action", "tab_list")

            "click" -> {
                val ref = request.args["ref"]?.trim()?.takeIf(String::isNotEmpty)
                val selector = request.args["selector"]?.trim()?.takeIf(String::isNotEmpty)
                    ?: request.positional.firstOrNull()?.takeIf { ref == null && !it.matches(Regex("^e\\d+$")) }
                val inferredRef = ref ?: request.positional.firstOrNull()?.takeIf { it.matches(Regex("^e\\d+$")) }
                val x = (request.args["coordinate_x"] ?: request.args["x"])?.toDoubleOrNull()
                val y = (request.args["coordinate_y"] ?: request.args["y"])?.toDoubleOrNull()
                if (inferredRef == null && selector == null && (x == null || y == null)) {
                    return argError("MISSING_TARGET", "Usage: nexo browser click <ref-or-selector> | --x <n> --y <n>")
                }
                JSONObject().put("action", "click").applyTabId().apply {
                    inferredRef?.let { put("ref", it) }
                    selector?.let { put("selector", it) }
                    if (x != null && y != null) {
                        put("coordinate_x", x)
                        put("coordinate_y", y)
                    }
                    if (request.args["trusted"].equals("true", ignoreCase = true)) put("trusted", true)
                }
            }

            "type" -> {
                val ref = request.args["ref"]?.trim()?.takeIf(String::isNotEmpty)
                val selector = request.args["selector"]?.trim()?.takeIf(String::isNotEmpty)
                val targetPos = if (ref == null && selector == null) request.positional.getOrNull(0) else null
                val text = request.args["text"]
                    ?: if (targetPos != null) request.positional.drop(1).joinToString(" ") else request.positional.joinToString(" ")
                if ((ref == null && selector == null && targetPos.isNullOrBlank()) || text.isEmpty()) {
                    return argError("MISSING_ARGUMENT", "Usage: nexo browser type <ref-or-selector> <text> | --selector <s> --text <t>")
                }
                val inferredRef = ref ?: targetPos?.takeIf { it.matches(Regex("^e\\d+$")) }
                val inferredSelector = selector ?: targetPos?.takeUnless { it.matches(Regex("^e\\d+$")) }
                JSONObject().put("action", "type").put("text", text).applyTabId().apply {
                    inferredRef?.let { put("ref", it) }
                    inferredSelector?.let { put("selector", it) }
                    request.args["clear"]?.toBooleanStrictOrNull()?.let { put("clear", it) }
                    if (request.args["submit"].equals("true", ignoreCase = true)) put("submit", true)
                }
            }

            "scroll" -> {
                val direction = (request.args["direction"] ?: request.positional.firstOrNull() ?: "down").trim().lowercase()
                val amount = (request.args["amount"] ?: request.args["pixels"] ?: request.positional.getOrNull(1))?.toIntOrNull()
                JSONObject().put("action", "scroll").put("direction", direction).applyTabId().apply {
                    amount?.let { put("amount", it) }
                    request.args["ref"]?.takeIf(String::isNotBlank)?.let { put("ref", it) }
                    request.args["selector"]?.takeIf(String::isNotBlank)?.let { put("selector", it) }
                }
            }

            "screenshot" -> JSONObject().put("action", "screenshot").applyTabId().apply {
                if (request.args["annotate"].equals("true", ignoreCase = true)) put("annotate", true)
                if (request.args["full_page"].equals("true", ignoreCase = true) ||
                    request.args["full-page"].equals("true", ignoreCase = true)
                ) {
                    put("full_page", true)
                }
            }

            "readable" -> JSONObject().put("action", "get_readable").applyTabId().apply {
                (request.args["max_chars"] ?: request.args["max-chars"])?.toIntOrNull()?.let { put("max_chars", it) }
            }

            "text" -> JSONObject().put("action", "get_text").applyTabId().apply {
                (request.args["selector"] ?: request.positional.firstOrNull())?.takeIf(String::isNotBlank)?.let { put("selector", it) }
                (request.args["max_chars"] ?: request.args["max-chars"])?.toIntOrNull()?.let { put("max_chars", it) }
            }

            "console" -> JSONObject().put("action", "get_console").applyTabId().apply {
                if (request.args["errors_only"].equals("true", ignoreCase = true) ||
                    request.args["errors-only"].equals("true", ignoreCase = true)
                ) {
                    put("errors_only", true)
                }
                request.args["limit"]?.toIntOrNull()?.let { put("limit", it) }
            }

            "network" -> JSONObject().put("action", "get_network").applyTabId().apply {
                request.args["limit"]?.toIntOrNull()?.let { put("limit", it) }
                (request.args["url_pattern"] ?: request.args["url-pattern"])?.takeIf(String::isNotBlank)?.let { put("url_pattern", it) }
                if (request.args["include_bodies"].equals("true", ignoreCase = true) ||
                    request.args["include-bodies"].equals("true", ignoreCase = true)
                ) {
                    put("include_bodies", true)
                }
            }

            "wait" -> {
                val selector = (request.args["selector"] ?: request.positional.firstOrNull()).orEmpty().trim()
                if (selector.isBlank()) {
                    return argError("MISSING_SELECTOR", "Usage: nexo browser wait <css-selector> [--timeout-ms 10000]")
                }
                JSONObject().put("action", "wait_for_selector").put("selector", selector).applyTabId().apply {
                    val timeoutMs = (request.args["timeout_ms"] ?: request.args["timeout-ms"])?.toIntOrNull()
                        ?: request.args["timeout"]?.toIntOrNull()?.times(1000)
                    timeoutMs?.let { put("timeout_ms", it) }
                    request.args["state"]?.takeIf(String::isNotBlank)?.let { put("state", it) }
                }
            }

            "close" -> {
                val tabId = (request.args["tab_id"] ?: request.args["tab"] ?: request.positional.firstOrNull()).orEmpty().trim()
                JSONObject().put("action", "tab_close").apply {
                    if (tabId.isNotEmpty()) put("tab_id", tabId)
                }
            }

            else -> null
        }
    }

    internal companion object {
        fun defaultLocalPreviewResolver(context: Context): BrowserLocalPreviewResolver {
            val workspaceRoot = TerminalPrivateStorage.workspace(context.applicationContext.filesDir)
            return { requestedPath ->
                WorkspaceLocalPreviewResolver.resolve(
                    requestedPath = requestedPath,
                    androidWorkspaceRoot = workspaceRoot,
                    linuxWorkspacePath = TerminalRuntime.LINUX_WORKSPACE_PATH,
                    linuxHostWorkspacePath = workspaceRoot.absolutePath,
                    projectHostPath = null,
                )
            }
        }
    }
}

internal class ArtifactCliBridgeHandler(
    private val bus: ArtifactBus = NexoArtifactBus.shared,
) : CliBridgeHandler {
    override val namespace: String = "artifact"

    override fun commands(): List<CliBridgeCommand> = listOf(
        CliBridgeCommand("artifact", "list", "List registered cross-runtime artifact handles", EffectClass.READ),
        CliBridgeCommand("artifact", "get", "Inspect a single artifact handle by URI", EffectClass.READ),
        CliBridgeCommand("artifact", "route", "Resolve transfer route from a handle to a target runtime", EffectClass.READ),
        CliBridgeCommand("artifact", "register", "Register a workspace or local port handle on the bus", EffectClass.REVERSIBLE_WRITE),
    )

    override suspend fun handle(request: CliBridgeRequest): CliBridgeResponse = when (request.action) {
        "list" -> {
            val kind = request.args["kind"]?.let(ArtifactHandleKind::fromWireValue)
            if (bus === NexoArtifactBus.shared && (kind == null || kind == ArtifactHandleKind.VIRTUAL_DISPLAY)) {
                runCatching { ArtifactBusEndpointBridges.projectActiveVirtualDisplay(bus) }
            }
            val limit = request.args["limit"]?.toIntOrNull()?.coerceIn(1, 200) ?: 50
            val handles = bus.list(
                ArtifactFilter(
                    kind = kind,
                    runId = request.args["run_id"],
                    query = request.args["query"] ?: request.positional.firstOrNull(),
                    limit = limit,
                ),
            )
            val payload = JSONObject()
                .put("count", handles.size)
                .put("handles", NexoArtifactBus.listToJson(handles))
            CliBridgeResponse.ok(payload.toString())
        }

        "get" -> {
            val id = request.args["id"] ?: request.positional.firstOrNull().orEmpty()
            val handle = bus.get(id)
                ?: return CliBridgeResponse.error("HANDLE_NOT_FOUND", "Artifact handle not found: $id", CliBridgeResponse.EXIT_NOT_FOUND)
            CliBridgeResponse.ok(NexoArtifactBus.toJson(handle).toString())
        }

        "route" -> {
            val id = request.args["id"] ?: request.positional.firstOrNull().orEmpty()
            val targetRaw = request.args["target"] ?: request.positional.getOrNull(1)
            val targetKind = ArtifactHandleKind.fromWireValue(targetRaw)
                ?: return CliBridgeResponse.error("INVALID_TARGET", "Valid --target required (workspace_file|browser_tab|local_port|plugin_page|virtual_display)")
            val route = bus.resolveForTarget(id, targetKind)
                ?: return CliBridgeResponse.error("ROUTE_NOT_FOUND", "No transfer route from $id to ${targetKind.wireValue}", CliBridgeResponse.EXIT_NOT_FOUND)
            CliBridgeResponse.ok(NexoArtifactBus.routeToJson(route).toString())
        }

        "register" -> {
            val kind = ArtifactHandleKind.fromWireValue(request.args["kind"])
                ?: ArtifactHandleKind.WORKSPACE_FILE
            val uriOrPath = request.args["path"] ?: request.args["uri"] ?: request.positional.firstOrNull().orEmpty()
            if (uriOrPath.isBlank()) {
                return CliBridgeResponse.error("MISSING_URI", "Usage: nexo artifact register <uri-or-path> [--kind workspace_file] [--label name]")
            }
            val label = request.args["label"]?.takeIf(String::isNotBlank) ?: uriOrPath.substringAfterLast('/').ifBlank { uriOrPath }
            val rawId = request.args["id"]?.takeIf(String::isNotBlank) ?: UUID.randomUUID().toString().take(12)
            val registered = bus.register(
                ArtifactHandle(
                    id = ArtifactHandleIds.format(kind, rawId),
                    kind = kind,
                    label = label,
                    runId = request.runId,
                    uriOrPath = uriOrPath,
                    hostPath = request.args["host_path"],
                    guestPath = request.args["guest_path"],
                    mimeType = request.args["mime_type"],
                ),
            )
            CliBridgeResponse.ok(NexoArtifactBus.toJson(registered).toString())
        }

        else -> CliBridgeResponse.error("UNKNOWN_ACTION", "Unsupported artifact action: ${request.action}", CliBridgeResponse.EXIT_NOT_FOUND)
    }
}

internal class NotifyCliBridgeHandler(
    private val context: Context? = null,
    private val notifier: ((title: String, body: String) -> Boolean)? = null,
) : CliBridgeHandler {
    override val namespace: String = "notify"

    override fun commands(): List<CliBridgeCommand> = listOf(
        CliBridgeCommand("notify", "send", "Post a local Android notification from CLI", EffectClass.REVERSIBLE_WRITE),
    )

    override suspend fun handle(request: CliBridgeRequest): CliBridgeResponse {
        val title = request.args["title"] ?: request.positional.getOrNull(0).orEmpty()
        val body = request.args["body"] ?: request.positional.drop(1).joinToString(" ").trim()
        if (title.isBlank()) {
            return CliBridgeResponse.error("MISSING_TITLE", "Usage: nexo notify <title> <body>")
        }
        val delivered = notifier?.invoke(title, body) ?: postLocalNotification(title, body)
        val payload = JSONObject()
            .put("delivered", delivered)
            .put("title", title)
            .put("body", body)
        return CliBridgeResponse.ok(payload.toString())
    }

    private fun postLocalNotification(title: String, body: String): Boolean {
        val ctx = context ?: return false
        val manager = ctx.getSystemService(NotificationManager::class.java) ?: return false
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Nexo CLI 通知", NotificationManager.IMPORTANCE_DEFAULT),
        )
        if (!manager.areNotificationsEnabled()) return false
        val notification = Notification.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title.take(120))
            .setContentText(body.take(500))
            .setAutoCancel(true)
            .build()
        manager.notify("nexo-cli-${System.currentTimeMillis()}", NOTIFICATION_ID, notification)
        return true
    }

    companion object {
        private const val CHANNEL_ID = "nexo_cli_notifications"
        private const val NOTIFICATION_ID = 1190
    }
}

internal class PluginFallbackCliBridgeHandler : CliBridgeHandler {
    override val namespace: String = "plugin"

    override fun commands(): List<CliBridgeCommand> = listOf(
        CliBridgeCommand("plugin", "reload", "Reload a Nexo plugin runtime", EffectClass.REVERSIBLE_WRITE),
        CliBridgeCommand("plugin", "inspect", "Inspect a plugin page", EffectClass.READ),
        CliBridgeCommand("plugin", "invoke", "Invoke a plugin capability", EffectClass.HIGH_RISK),
        CliBridgeCommand("plugin", "list", "List installed plugins", EffectClass.READ),
    )

    override suspend fun handle(request: CliBridgeRequest): CliBridgeResponse =
        CliBridgeResponse.error(
            errorCode = "PLUGIN_BRIDGE_UNAVAILABLE",
            message = "Plugin CLI bridge handler has not been registered yet",
            exitCode = CliBridgeResponse.EXIT_ERROR,
        )
}
