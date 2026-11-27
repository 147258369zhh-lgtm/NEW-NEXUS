package io.github.mangi.nexo.agent.plugin2

import org.json.JSONArray
import org.json.JSONObject

/** Localized text supporting plain string or `{ "default": "...", "zh-CN": "...", "en": "..." }` map. */
internal data class Plugin2LocalizedText(
    val entries: Map<String, String>,
) {
    fun resolve(localeTag: String = "zh-CN"): String {
        val norm = localeTag.lowercase().replace('_', '-')
        return entries[norm]
            ?: entries[norm.substringBefore('-')]
            ?: entries["zh-cn"]
            ?: entries["zh"]
            ?: entries["default"]
            ?: entries["en"]
            ?: entries.values.firstOrNull().orEmpty()
    }

    fun toJson(): Any = if (entries.size == 1 && entries.containsKey("default")) {
        entries.getValue("default")
    } else {
        JSONObject().apply { entries.forEach { (k, v) -> put(k, v) } }
    }

    companion object {
        fun parse(raw: Any?): Plugin2LocalizedText = when (raw) {
            is String -> Plugin2LocalizedText(mapOf("default" to raw.trim()))
            is JSONObject -> {
                val map = linkedMapOf<String, String>()
                val keys = raw.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val v = raw.optString(key).trim()
                    if (v.isNotEmpty()) map[key.lowercase().replace('_', '-')] = v
                }
                Plugin2LocalizedText(map)
            }
            else -> Plugin2LocalizedText(emptyMap())
        }
    }
}

internal object Plugin2RuntimeTypes {
    const val JAVASCRIPT = "javascript"
    const val PYTHON = "python"
    const val QUICKJS = "quickjs"
    val ALL = setOf(JAVASCRIPT, PYTHON, QUICKJS)
}

internal object Plugin2UiSlots {
    const val SETTINGS_GENERAL = "settings.general"
    const val SETTINGS_AI = "settings.ai"
    const val SETTINGS_ENVIRONMENT = "settings.environment"
    const val SETTINGS_PERMISSIONS = "settings.permissions"
    const val SETTINGS_DATA = "settings.data"
    const val SETTINGS_HELP = "settings.help"
    const val DRAWER_FOOTER = "drawer.footer"
    const val CHAT_HEADER_MENU = "chat.header.menu"
    const val CHAT_WELCOME = "chat.welcome"
    const val CHAT_COMPOSER_BAR = "chat.composer.bar"
    const val HOME_CARD = "home.card"
    const val CHAT_SESSION_MENU = "chat.session.menu"
    const val WORKSPACE_TOOLS = "workspace.tools"
    const val BACKUP_DATA = "backup.data"

    val ALL = setOf(
        SETTINGS_GENERAL, SETTINGS_AI, SETTINGS_ENVIRONMENT, SETTINGS_PERMISSIONS,
        SETTINGS_DATA, SETTINGS_HELP, DRAWER_FOOTER, CHAT_HEADER_MENU,
        CHAT_WELCOME, CHAT_COMPOSER_BAR, HOME_CARD, CHAT_SESSION_MENU,
        WORKSPACE_TOOLS, BACKUP_DATA,
    )
}

internal object Plugin2ScreenTargets {
    const val CHAT = "chat"
    const val SETTINGS = "settings"
    const val DRAWER = "drawer"
    val ALL = setOf(CHAT, SETTINGS, DRAWER)
}

internal object Plugin2HookEvents {
    const val APP_STARTED = "app.started"
    const val AGENT_RUN_STARTED = "agent.run.started"
    const val AGENT_RUN_FINISHED = "agent.run.finished"
    const val AGENT_TOOL_BEFORE = "agent.tool.before"
    const val AGENT_TOOL_AFTER = "agent.tool.after"
    const val AGENT_HTTP_BEFORE = "agent.http.before"
    const val PLUGIN_INSTALLED = "plugin.installed"
    const val PLUGIN_ENABLED = "plugin.enabled"
    const val PLUGIN_DISABLED = "plugin.disabled"
    const val PLUGIN_UNINSTALLED = "plugin.uninstalled"

    val TRANSFORM = setOf(AGENT_TOOL_BEFORE, AGENT_TOOL_AFTER, AGENT_HTTP_BEFORE)
    val ALL = setOf(
        APP_STARTED, AGENT_RUN_STARTED, AGENT_RUN_FINISHED,
        AGENT_TOOL_BEFORE, AGENT_TOOL_AFTER, AGENT_HTTP_BEFORE,
        PLUGIN_INSTALLED, PLUGIN_ENABLED, PLUGIN_DISABLED, PLUGIN_UNINSTALLED,
    )
}

internal data class Plugin2RuntimeRef(
    val type: String,
    val entry: String,
    val command: List<String>? = null,
    val resident: Boolean = false,
)

internal data class Plugin2ToolRef(
    val id: String,
    val title: Plugin2LocalizedText,
    val description: Plugin2LocalizedText,
    val inputSchema: String,
    val handler: String,
    val ui: String? = null,
)

internal data class Plugin2CommandRef(
    val id: String,
    val name: String,
    val title: Plugin2LocalizedText,
    val description: Plugin2LocalizedText,
    val prompt: String? = null,
    val handler: String? = null,
    val argsHint: String = "",
)

internal data class Plugin2FileRef(
    val id: String,
    val file: String,
)

internal data class Plugin2ProviderRef(
    val id: String,
    val name: Plugin2LocalizedText,
    val description: Plugin2LocalizedText,
    val format: String,
    val baseUrl: String,
)

internal data class Plugin2HookRef(
    val id: String,
    val event: String,
    val mode: String = "observe",
    val handler: String,
)

internal data class Plugin2PreferenceOption(
    val value: String,
    val label: Plugin2LocalizedText,
)

internal data class Plugin2PreferenceRef(
    val key: String,
    val type: String, // string | password | boolean | select | number
    val title: Plugin2LocalizedText,
    val description: Plugin2LocalizedText,
    val defaultValue: String? = null,
    val options: List<Plugin2PreferenceOption> = emptyList(),
    val required: Boolean = false,
)

internal data class Plugin2UiEntryRef(
    val id: String,
    val title: Plugin2LocalizedText,
    val slot: String,
    val page: String? = null,
    val handler: String? = null,
    val icon: String = "box",
    val confirm: Boolean = false,
)

internal data class Plugin2ScreenRef(
    val id: String,
    val title: Plugin2LocalizedText,
    val target: String,
    val icon: String = "grid",
    val file: String? = null,
    val handler: String? = null,
)

internal data class Plugin2StyleTokens(
    val chatInputRadius: Float? = null,
    val chatInputShadow: Float? = null,
    val chatInputMinHeight: Float? = null,
    val chatInputColor: String? = null,
    val bubbleRadius: Float? = null,
    val bubbleUserColor: String? = null,
    val bubbleUserTextColor: String? = null,
    val topBarColor: String? = null,
    val topBarTextColor: String? = null,
    val drawerColor: String? = null,
    val drawerTextColor: String? = null,
    val messageTextColor: String? = null,
    val iconColor: String? = null,
) {
    val isEmpty: Boolean
        get() = listOf(
            chatInputRadius, chatInputShadow, chatInputMinHeight, chatInputColor,
            bubbleRadius, bubbleUserColor, bubbleUserTextColor,
            topBarColor, topBarTextColor, drawerColor, drawerTextColor, messageTextColor, iconColor,
        ).all { it == null }
}

internal fun mergePlugin2StyleTokens(tokens: List<Plugin2StyleTokens>): Plugin2StyleTokens? {
    if (tokens.isEmpty()) return null
    fun <T> pick(selector: (Plugin2StyleTokens) -> T?): T? = tokens.firstNotNullOfOrNull(selector)
    val merged = Plugin2StyleTokens(
        chatInputRadius = pick { it.chatInputRadius },
        chatInputShadow = pick { it.chatInputShadow },
        chatInputMinHeight = pick { it.chatInputMinHeight },
        chatInputColor = pick { it.chatInputColor },
        bubbleRadius = pick { it.bubbleRadius },
        bubbleUserColor = pick { it.bubbleUserColor },
        bubbleUserTextColor = pick { it.bubbleUserTextColor },
        topBarColor = pick { it.topBarColor },
        topBarTextColor = pick { it.topBarTextColor },
        drawerColor = pick { it.drawerColor },
        drawerTextColor = pick { it.drawerTextColor },
        messageTextColor = pick { it.messageTextColor },
        iconColor = pick { it.iconColor },
    )
    return merged.takeUnless { it.isEmpty }
}

internal data class Plugin2Contributes(
    val tools: List<Plugin2ToolRef> = emptyList(),
    val commands: List<Plugin2CommandRef> = emptyList(),
    val skills: List<Plugin2FileRef> = emptyList(),
    val agents: List<Plugin2FileRef> = emptyList(),
    val mcp: List<Plugin2FileRef> = emptyList(),
    val providers: List<Plugin2ProviderRef> = emptyList(),
    val hooks: List<Plugin2HookRef> = emptyList(),
    val preferences: List<Plugin2PreferenceRef> = emptyList(),
    val uiEntries: List<Plugin2UiEntryRef> = emptyList(),
    val screens: List<Plugin2ScreenRef> = emptyList(),
    val styleTokens: Plugin2StyleTokens? = null,
    val configPage: String? = null,
) {
    val isEmpty: Boolean
        get() = tools.isEmpty() && commands.isEmpty() && skills.isEmpty() &&
            agents.isEmpty() && mcp.isEmpty() && providers.isEmpty() &&
            hooks.isEmpty() && preferences.isEmpty() && uiEntries.isEmpty() &&
            screens.isEmpty() && (styleTokens == null || styleTokens.isEmpty) &&
            configPage.isNullOrBlank()
}

internal data class Plugin2Manifest(
    val manifestVersion: Int,
    val id: String,
    val name: Plugin2LocalizedText,
    val version: String,
    val publisher: String,
    val repository: String,
    val description: Plugin2LocalizedText,
    val license: String,
    val icon: String,
    val enginesPluginApi: String,
    val runtime: Plugin2RuntimeRef?,
    val contributes: Plugin2Contributes,
) {
    fun requiresApprovalForUiOrPrivileged(): Boolean =
        contributes.screens.isNotEmpty() ||
            (contributes.styleTokens != null && !contributes.styleTokens.isEmpty) ||
            contributes.uiEntries.isNotEmpty() ||
            contributes.providers.isNotEmpty() ||
            contributes.hooks.any { it.mode == "transform" } ||
            runtime != null

    fun permissionSummaryLines(): List<String> = buildList {
        if (runtime != null) add("独立${runtime.type}进程${if (runtime.resident) "（常驻服务）" else ""}")
        if (contributes.tools.isNotEmpty()) add("提供 ${contributes.tools.size} 个 AI 工具")
        if (contributes.commands.isNotEmpty()) add("注册 ${contributes.commands.size} 个 / 斜杠命令")
        if (contributes.uiEntries.isNotEmpty()) add("挂载 ${contributes.uiEntries.size} 处宿主界面入口")
        if (contributes.screens.isNotEmpty()) add("接管屏幕（${contributes.screens.joinToString { it.target }}）")
        if (contributes.styleTokens != null && !contributes.styleTokens.isEmpty) add("覆写 Nexo 外观样式令牌")
        if (contributes.providers.isNotEmpty()) add("注册 ${contributes.providers.size} 个模型反代供应商")
        if (contributes.hooks.isNotEmpty()) add("监听/拦截 ${contributes.hooks.size} 个运行生命周期")
        if (contributes.preferences.isNotEmpty()) add("生成 ${contributes.preferences.size} 项原生配置")
    }
}

internal object Plugin2ManifestParser {
    private val ID_PATTERN = Regex("""^[\p{L}][\p{L}\p{N}_-]*\.[\p{L}][\p{L}\p{N}_-]*$""")
    private val SEMVER_PATTERN = Regex("""^\d+\.\d+\.\d+(?:-[A-Za-z0-9.-]+)?$""")
    private val COLOR_TOKENS = setOf(
        "primary", "surface", "onSurface", "cardSurface", "pageBackground",
        "mutedSurface", "subtleText", "subtleBorder", "success", "warning", "info", "error",
    )
    private val HEX_COLOR = Regex("^#(?:[0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$")

    fun isValidColorSpec(raw: String): Boolean = raw in COLOR_TOKENS || HEX_COLOR.matches(raw)

    fun parse(rawJson: String): Plugin2Manifest {
        val root = JSONObject(rawJson)
        val manifestVersion = root.optInt("manifestVersion", -1)
        require(manifestVersion == 1) { "manifestVersion 必须为 1" }
        val id = root.getString("id").trim()
        require(ID_PATTERN.matches(id)) { "插件 id 格式无效：$id（应为 publisher.name）" }
        val name = Plugin2LocalizedText.parse(root.opt("name"))
        require(name.resolve().isNotBlank()) { "插件 name 不能为空" }
        val version = root.getString("version").trim()
        require(SEMVER_PATTERN.matches(version)) { "version 必须符合语义化版本 x.y.z：$version" }
        val publisher = root.optString("publisher").trim().ifBlank { id.substringBefore('.') }
        val repository = root.optString("repository").trim()
        val description = Plugin2LocalizedText.parse(root.opt("description"))
        val license = root.optString("license", "MIT").trim()
        val icon = root.optString("icon", "box").trim()
        val enginesPluginApi = root.optJSONObject("engines")?.optString("pluginApi", "^1.0.0")?.trim().orEmpty().ifBlank { "^1.0.0" }

        val runtime = root.optJSONObject("runtime")?.let { rt ->
            val type = rt.getString("type").trim().lowercase()
            require(type in Plugin2RuntimeTypes.ALL) { "不支持的 runtime.type：$type" }
            val entry = rt.getString("entry").trim()
            require(entry.isNotEmpty()) { "runtime.entry 不能为空" }
            val cmdArr = rt.optJSONArray("command")
            val command = if (cmdArr != null) {
                (0 until cmdArr.length()).map { cmdArr.getString(it) }
            } else null
            Plugin2RuntimeRef(
                type = type,
                entry = entry,
                command = command,
                resident = rt.optBoolean("resident", false),
            )
        }

        val c = root.optJSONObject("contributes") ?: throw IllegalArgumentException("缺少 contributes 字段")

        fun parseFileList(key: String): List<Plugin2FileRef> {
            val arr = c.optJSONArray(key) ?: return emptyList()
            return (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                Plugin2FileRef(id = obj.getString("id").trim(), file = obj.getString("file").trim())
            }
        }

        val tools = (c.optJSONArray("tools") ?: JSONArray()).let { arr ->
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                Plugin2ToolRef(
                    id = obj.getString("id").trim(),
                    title = Plugin2LocalizedText.parse(obj.opt("title")),
                    description = Plugin2LocalizedText.parse(obj.opt("description")),
                    inputSchema = obj.getString("inputSchema").trim(),
                    handler = obj.getString("handler").trim(),
                    ui = obj.optString("ui").trim().takeIf(String::isNotEmpty),
                )
            }
        }

        val commands = (c.optJSONArray("commands") ?: JSONArray()).let { arr ->
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                val cmdName = obj.getString("name").trim().removePrefix("/")
                require(cmdName.isNotEmpty()) { "commands[$i].name 不能为空" }
                val prompt = obj.optString("prompt").trim().takeIf(String::isNotEmpty)
                val handler = obj.optString("handler").trim().takeIf(String::isNotEmpty)
                require(prompt != null || handler != null) { "command $cmdName 必须声明 prompt 或 handler" }
                Plugin2CommandRef(
                    id = obj.optString("id", cmdName).trim(),
                    name = cmdName,
                    title = Plugin2LocalizedText.parse(obj.opt("title") ?: cmdName),
                    description = Plugin2LocalizedText.parse(obj.opt("description")),
                    prompt = prompt,
                    handler = handler,
                    argsHint = obj.optString("argsHint").trim(),
                )
            }
        }

        val providers = (c.optJSONArray("providers") ?: JSONArray()).let { arr ->
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                val format = obj.getString("format").trim().lowercase()
                require(format == "openai") { "providers.format 目前只支持 openai" }
                Plugin2ProviderRef(
                    id = obj.getString("id").trim(),
                    name = Plugin2LocalizedText.parse(obj.opt("name")),
                    description = Plugin2LocalizedText.parse(obj.opt("description")),
                    format = format,
                    baseUrl = obj.getString("baseUrl").trim(),
                )
            }
        }

        val hooks = (c.optJSONArray("hooks") ?: JSONArray()).let { arr ->
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                val event = obj.getString("event").trim()
                require(event in Plugin2HookEvents.ALL) { "不支持的 hook event：$event" }
                val mode = obj.optString("mode", "observe").trim().lowercase()
                require(mode in setOf("observe", "transform")) { "不支持的 hook mode：$mode" }
                Plugin2HookRef(
                    id = obj.getString("id").trim(),
                    event = event,
                    mode = mode,
                    handler = obj.getString("handler").trim(),
                )
            }
        }

        val preferences = (c.optJSONArray("preferences") ?: JSONArray()).let { arr ->
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                val type = obj.getString("type").trim().lowercase()
                require(type in setOf("string", "password", "boolean", "select", "number")) { "不支持的 preference type：$type" }
                val opts = (obj.optJSONArray("options") ?: JSONArray()).let { oArr ->
                    (0 until oArr.length()).map { j ->
                        val o = oArr.getJSONObject(j)
                        Plugin2PreferenceOption(o.getString("value"), Plugin2LocalizedText.parse(o.opt("label") ?: o.getString("value")))
                    }
                }
                Plugin2PreferenceRef(
                    key = obj.getString("key").trim(),
                    type = type,
                    title = Plugin2LocalizedText.parse(obj.opt("title") ?: obj.getString("key")),
                    description = Plugin2LocalizedText.parse(obj.opt("description")),
                    defaultValue = obj.opt("default")?.takeUnless { it == JSONObject.NULL }?.toString(),
                    options = opts,
                    required = obj.optBoolean("required", false),
                )
            }
        }

        val uiEntries = (c.optJSONArray("uiEntries") ?: JSONArray()).let { arr ->
            require(arr.length() <= 6) { "每个插件最多声明 6 条 uiEntries" }
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                val slot = obj.getString("slot").trim()
                require(slot in Plugin2UiSlots.ALL) { "无效的 uiEntries.slot：$slot" }
                val page = obj.optString("page").trim().takeIf(String::isNotEmpty)
                val handler = obj.optString("handler").trim().takeIf(String::isNotEmpty)
                require((page != null) xor (handler != null)) { "uiEntries[$i] 的 page 与 handler 必须二选一" }
                Plugin2UiEntryRef(
                    id = obj.getString("id").trim(),
                    title = Plugin2LocalizedText.parse(obj.opt("title")),
                    slot = slot,
                    page = page,
                    handler = handler,
                    icon = obj.optString("icon", "box").trim(),
                    confirm = obj.optBoolean("confirm", false),
                )
            }
        }

        val screens = (c.optJSONArray("screens") ?: JSONArray()).let { arr ->
            require(arr.length() <= 3) { "每个插件最多声明 3 条 screens" }
            val seenTargets = mutableSetOf<String>()
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                val target = obj.getString("target").trim()
                require(target in Plugin2ScreenTargets.ALL) { "无效的 screens.target：$target" }
                require(seenTargets.add(target)) { "同一插件对同一 target($target) 只能声明一条接管" }
                val file = obj.optString("file").trim().takeIf(String::isNotEmpty)
                val handler = obj.optString("handler").trim().takeIf(String::isNotEmpty)
                require((file != null) xor (handler != null)) { "screens[$i] 的 file 与 handler 必须恰好声明一个" }
                Plugin2ScreenRef(
                    id = obj.getString("id").trim(),
                    title = Plugin2LocalizedText.parse(obj.opt("title")),
                    target = target,
                    icon = obj.optString("icon", "grid").trim(),
                    file = file,
                    handler = handler,
                )
            }
        }

        val styleTokens = c.optJSONObject("styleTokens")?.let { st ->
            fun optFloatBounded(key: String, min: Float, max: Float): Float? {
                if (!st.has(key) || st.isNull(key)) return null
                val v = st.getDouble(key).toFloat()
                require(v in min..max) { "styleTokens.$key 超出范围 ($min..$max): $v" }
                return v
            }
            fun optColor(key: String): String? {
                if (!st.has(key) || st.isNull(key)) return null
                val raw = st.getString(key).trim()
                require(isValidColorSpec(raw)) { "styleTokens.$key 颜色格式无效：$raw" }
                return raw
            }
            Plugin2StyleTokens(
                chatInputRadius = optFloatBounded("chatInputRadius", 0f, 48f),
                chatInputShadow = optFloatBounded("chatInputShadow", 0f, 40f),
                chatInputMinHeight = optFloatBounded("chatInputMinHeight", 0f, 160f),
                chatInputColor = optColor("chatInputColor"),
                bubbleRadius = optFloatBounded("bubbleRadius", 0f, 32f),
                bubbleUserColor = optColor("bubbleUserColor"),
                bubbleUserTextColor = optColor("bubbleUserTextColor"),
                topBarColor = optColor("topBarColor"),
                topBarTextColor = optColor("topBarTextColor"),
                drawerColor = optColor("drawerColor"),
                drawerTextColor = optColor("drawerTextColor"),
                messageTextColor = optColor("messageTextColor"),
                iconColor = optColor("iconColor"),
            )
        }

        val contributes = Plugin2Contributes(
            tools = tools,
            commands = commands,
            skills = parseFileList("skills"),
            agents = parseFileList("agents"),
            mcp = parseFileList("mcp"),
            providers = providers,
            hooks = hooks,
            preferences = preferences,
            uiEntries = uiEntries,
            screens = screens,
            styleTokens = styleTokens,
            configPage = c.optString("configPage").trim().takeIf(String::isNotEmpty),
        )
        require(!contributes.isEmpty) { "contributes 至少要有一项有效贡献" }
        return Plugin2Manifest(
            manifestVersion = manifestVersion,
            id = id,
            name = name,
            version = version,
            publisher = publisher,
            repository = repository,
            description = description,
            license = license,
            icon = icon,
            enginesPluginApi = enginesPluginApi,
            runtime = runtime,
            contributes = contributes,
        )
    }
}
