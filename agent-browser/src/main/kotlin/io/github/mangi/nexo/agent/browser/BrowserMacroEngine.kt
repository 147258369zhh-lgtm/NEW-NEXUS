package io.github.mangi.nexo.agent.browser

import android.content.Context
import java.io.File
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** Fallback DOM signature captured during macro recording for 0-LLM-token self-healing replay. */
data class BrowserElementSignature(
    val textHint: String? = null,
    val ariaLabel: String? = null,
    val role: String? = null,
    val tag: String? = null,
    val nameAttr: String? = null,
    val placeholder: String? = null,
) {
    fun hasMatchableSignal(): Boolean =
        !textHint.isNullOrBlank() || !ariaLabel.isNullOrBlank() || !nameAttr.isNullOrBlank() || !placeholder.isNullOrBlank()

    fun toJson(): JSONObject = JSONObject().apply {
        textHint?.takeIf(String::isNotBlank)?.let { put("text_hint", it) }
        ariaLabel?.takeIf(String::isNotBlank)?.let { put("aria_label", it) }
        role?.takeIf(String::isNotBlank)?.let { put("role", it) }
        tag?.takeIf(String::isNotBlank)?.let { put("tag", it) }
        nameAttr?.takeIf(String::isNotBlank)?.let { put("name_attr", it) }
        placeholder?.takeIf(String::isNotBlank)?.let { put("placeholder", it) }
    }

    companion object {
        fun fromJson(json: JSONObject?): BrowserElementSignature? {
            if (json == null || json.length() == 0) return null
            val sig = BrowserElementSignature(
                textHint = json.optString("text_hint").trim().ifEmpty { json.optString("text").trim() }.takeIf(String::isNotEmpty)?.take(120),
                ariaLabel = json.optString("aria_label").trim().takeIf(String::isNotEmpty)?.take(100),
                role = json.optString("role").trim().takeIf(String::isNotEmpty)?.take(48),
                tag = json.optString("tag").trim().lowercase(Locale.ROOT).takeIf(String::isNotEmpty)?.take(32),
                nameAttr = json.optString("name_attr").trim().ifEmpty { json.optString("name").trim() }.takeIf(String::isNotEmpty)?.take(80),
                placeholder = json.optString("placeholder").trim().takeIf(String::isNotEmpty)?.take(100),
            )
            return sig.takeIf { it.hasMatchableSignal() || !it.tag.isNullOrBlank() || !it.role.isNullOrBlank() }
        }
    }
}

/** Single deterministic recorded browser action step. */
data class BrowserMacroStep(
    val action: String,
    val url: String? = null,
    val selector: String? = null,
    val fallbackSignature: BrowserElementSignature? = null,
    val text: String? = null,
    val clear: Boolean = true,
    val submit: Boolean = false,
    val value: String? = null,
    val label: String? = null,
    val index: Int? = null,
    val checked: Boolean? = null,
    val key: String? = null,
    val ctrl: Boolean = false,
    val meta: Boolean = false,
    val shift: Boolean = false,
    val alt: Boolean = false,
    val direction: String? = null,
    val amount: Int? = null,
    val state: String? = null,
    val timeoutMs: Long? = null,
    val readable: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("action", action)
        url?.let { put("url", it) }
        selector?.let { put("selector", it) }
        fallbackSignature?.let { put("fallback_signature", it.toJson()) }
        text?.let { put("text", it) }
        if (action == "type") { put("clear", clear); put("submit", submit) }
        value?.let { put("value", it) }; label?.let { put("label", it) }
        index?.let { put("index", it) }; checked?.let { put("checked", it) }
        key?.let { put("key", it) }
        if (action == "press_key") {
            if (ctrl) put("ctrl", true); if (meta) put("meta", true)
            if (shift) put("shift", true); if (alt) put("alt", true)
        }
        direction?.let { put("direction", it) }; amount?.let { put("amount", it) }
        state?.let { put("state", it) }; timeoutMs?.let { put("timeout_ms", it) }
        if (action == "extract" && readable) put("readable", true)
    }

    companion object {
        val SUPPORTED_STEP_ACTIONS: Set<String> = setOf(
            "navigate", "click", "type", "select_option", "press_key", "scroll", "wait_for_selector", "extract",
        )

        private fun JSONObject.strOrNull(k: String) = if (has(k) && !isNull(k)) optString(k) else null
        private fun JSONObject.nonBlank(k: String) = optString(k).trim().takeIf(String::isNotEmpty)
        private fun JSONObject.intOrNull(k: String) = if (has(k) && !isNull(k)) optInt(k) else null
        private fun JSONObject.boolOrNull(k: String) = if (has(k) && !isNull(k)) optBoolean(k) else null
        private fun JSONObject.longOrNull(k: String) = if (has(k) && !isNull(k)) optLong(k) else null

        fun fromJson(json: JSONObject): BrowserMacroStep? {
            val action = json.optString("action").trim().lowercase(Locale.ROOT)
            if (action !in SUPPORTED_STEP_ACTIONS) return null
            return BrowserMacroStep(
                action = action, url = json.nonBlank("url"), selector = json.nonBlank("selector"),
                fallbackSignature = BrowserElementSignature.fromJson(json.optJSONObject("fallback_signature")),
                text = json.strOrNull("text"), clear = json.optBoolean("clear", true), submit = json.optBoolean("submit", false),
                value = json.strOrNull("value"), label = json.strOrNull("label"), index = json.intOrNull("index"),
                checked = json.boolOrNull("checked"), key = json.nonBlank("key"),
                ctrl = json.optBoolean("ctrl", false), meta = json.optBoolean("meta", false),
                shift = json.optBoolean("shift", false), alt = json.optBoolean("alt", false),
                direction = json.nonBlank("direction"), amount = json.intOrNull("amount"),
                state = json.nonBlank("state"), timeoutMs = json.longOrNull("timeout_ms"),
                readable = json.optBoolean("readable", false),
            )
        }
    }
}

/** Named deterministic browser macro persisted in `browser_macros.json`. */
data class BrowserMacro(
    val name: String,
    val description: String = "",
    val steps: List<BrowserMacroStep>,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val healCount: Int = 0,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name).put("description", description)
        .put("steps", JSONArray().apply { steps.forEach { put(it.toJson()) } })
        .put("created_at_ms", createdAtMs).put("updated_at_ms", updatedAtMs).put("heal_count", healCount)

    fun summaryJson(): JSONObject = JSONObject()
        .put("name", name).put("description", description)
        .put("step_count", steps.size).put("heal_count", healCount).put("updated_at_ms", updatedAtMs)

    companion object {
        fun fromJson(json: JSONObject): BrowserMacro? {
            val name = json.optString("name").trim()
            if (!BrowserMacroEngine.isValidMacroName(name)) return null
            val rawSteps = json.optJSONArray("steps") ?: JSONArray()
            val steps = (0 until rawSteps.length()).mapNotNull { rawSteps.optJSONObject(it)?.let(BrowserMacroStep::fromJson) }
            return BrowserMacro(
                name = name, description = json.optString("description").trim().take(200), steps = steps,
                createdAtMs = json.optLong("created_at_ms", 0L), updatedAtMs = json.optLong("updated_at_ms", 0L),
                healCount = json.optInt("heal_count", 0).coerceAtLeast(0),
            )
        }
    }
}

/** Replay execution report returned by [BrowserMacroEngine.replay]. */
data class BrowserMacroReplayOutcome(
    val ok: Boolean,
    val macroName: String,
    val executedSteps: Int,
    val totalSteps: Int,
    val healedSteps: Int,
    val extractedOutputs: List<JSONObject>,
    val failedStepIndex: Int? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val stepResults: List<JSONObject> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("ok", ok).put("macro_name", macroName)
        put("executed_steps", executedSteps).put("total_steps", totalSteps)
        put("healed_steps", healedSteps).put("llm_tokens_used", 0)
        put("extracted", JSONArray(extractedOutputs)).put("steps", JSONArray(stepResults))
        failedStepIndex?.let { put("failed_step_index", it) }
        errorCode?.let { put("code", it) }; errorMessage?.let { put("message", it) }
    }
}

/** Execution seam allowing [BrowserMacroEngine] to replay against WebView or unit-test fakes. */
interface BrowserMacroStepExecutor {
    fun navigate(url: String, timeoutMs: Long?): JSONObject
    fun runStep(step: BrowserMacroStep, resolvedSelector: String?): JSONObject
    fun findFallbackSelector(signature: BrowserElementSignature): String?
    fun checkInterrupted() {}
}

/** Atomic JSON file store for [BrowserMacro] definitions (`browser_macros.json`, zero SQLite DB). */
class BrowserMacroStore(private val storageFile: File) {
    private val lock = Any()

    fun loadAll(): LinkedHashMap<String, BrowserMacro> = synchronized(lock) {
        val result = LinkedHashMap<String, BrowserMacro>()
        if (!storageFile.isFile) return@synchronized result
        val arr = runCatching { JSONObject(storageFile.readText(Charsets.UTF_8)).optJSONArray("macros") }
            .getOrNull() ?: return@synchronized result
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let(BrowserMacro::fromJson)?.let { result[it.name] = it }
        }
        result
    }

    fun saveAll(macros: Map<String, BrowserMacro>) = synchronized(lock) {
        storageFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val payload = JSONObject().put("version", 1)
            .put("macros", JSONArray().apply { macros.values.forEach { put(it.toJson()) } }).toString()
        val tmp = File(storageFile.parentFile ?: File("."), "${storageFile.name}.tmp")
        tmp.writeText(payload, Charsets.UTF_8)
        if (!tmp.renameTo(storageFile)) {
            storageFile.writeText(payload, Charsets.UTF_8)
            runCatching { tmp.delete() }
        }
    }

    companion object {
        const val DEFAULT_FILE_NAME = "browser_macros.json"
        fun defaultFor(context: Context): BrowserMacroStore = BrowserMacroStore(File(context.filesDir, DEFAULT_FILE_NAME))
    }
}

/**
 * Deterministic Browser Action Macro recorder & self-healing replay engine (0-LLM-token cost).
 * When a primary CSS selector drifts, automatically searches live DOM via saved fallback
 * signatures (`textHint`, `ariaLabel`, `role`, `tag`, `name` attribute), heals & persists it.
 */
class BrowserMacroEngine(
    private val store: BrowserMacroStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()
    private class ActiveRecording(
        val name: String,
        val description: String,
        val startedAtMs: Long,
        val steps: MutableList<BrowserMacroStep> = mutableListOf(),
    )

    private var activeRecording: ActiveRecording? = null

    fun isRecording(): Boolean = synchronized(lock) { activeRecording != null }
    fun activeRecordingName(): String? = synchronized(lock) { activeRecording?.name }

    fun startRecording(name: String, description: String = ""): JSONObject = synchronized(lock) {
        val normalized = normalizeName(name)
        val cleanDesc = description.trim().take(200)
        activeRecording = ActiveRecording(normalized, cleanDesc, clock())
        JSONObject().put("recording", true).put("macro_name", normalized).put("description", cleanDesc).put("step_count", 0)
    }

    fun recordStep(step: BrowserMacroStep): Boolean = synchronized(lock) {
        val current = activeRecording ?: return false
        if (step.action !in BrowserMacroStep.SUPPORTED_STEP_ACTIONS || current.steps.size >= MAX_STEPS_PER_MACRO) return false
        current.steps.add(step)
        true
    }

    /** Captures a recordable browser action result while recording is active. */
    fun recordStepFromAction(action: String, args: JSONObject, resultJson: JSONObject): Boolean {
        val normalizedAction = action.trim().lowercase(Locale.ROOT)
        val mapped = when (normalizedAction) {
            "get_text", "get_readable" -> "extract"
            in BrowserMacroStep.SUPPORTED_STEP_ACTIONS -> normalizedAction
            else -> return false
        }
        if (!resultJson.optBoolean("ok", true)) return false
        val matched = resultJson.optJSONObject("matched_element")
        val resolvedSelector = matched?.optString("selector")?.trim()?.takeIf(String::isNotEmpty)
            ?: resultJson.optString("selector_used").trim().takeIf(String::isNotEmpty)
            ?: args.optString("selector").trim().takeIf(String::isNotEmpty)
        val step = BrowserMacroStep(
            action = mapped,
            url = if (mapped == "navigate") args.optString("url").trim().ifEmpty { resultJson.optString("url").trim() }.takeIf(String::isNotEmpty) else null,
            selector = if (mapped == "navigate") null else resolvedSelector,
            fallbackSignature = if (mapped == "navigate") null else BrowserElementSignature.fromJson(matched),
            text = if (mapped == "type" && args.has("text") && !args.isNull("text")) args.optString("text") else null,
            clear = args.optBoolean("clear", true),
            submit = args.optBoolean("submit", false),
            value = if (mapped == "select_option" && args.has("value") && !args.isNull("value")) args.optString("value") else null,
            label = if (mapped == "select_option" && args.has("label") && !args.isNull("label")) args.optString("label") else null,
            index = if (mapped == "select_option" && args.has("index") && !args.isNull("index")) args.optInt("index") else null,
            checked = if (mapped == "select_option" && args.has("checked") && !args.isNull("checked")) args.optBoolean("checked") else null,
            key = if (mapped == "press_key") args.optString("key").trim().takeIf(String::isNotEmpty) else null,
            ctrl = args.optBoolean("ctrl", false), meta = args.optBoolean("meta", false),
            shift = args.optBoolean("shift", false), alt = args.optBoolean("alt", false),
            direction = if (mapped == "scroll") args.optString("direction", "down").trim().lowercase(Locale.ROOT) else null,
            amount = if (mapped == "scroll") args.optInt("amount", 600) else null,
            state = if (mapped == "wait_for_selector") args.optString("state", "visible").trim().lowercase(Locale.ROOT) else null,
            timeoutMs = if (args.has("timeout_ms") && !args.isNull("timeout_ms")) args.optLong("timeout_ms") else null,
            readable = normalizedAction == "get_readable",
        )
        return recordStep(step)
    }

    fun stopRecording(save: Boolean = true): JSONObject = synchronized(lock) {
        val current = activeRecording ?: throw BrowserSessionFailure("MACRO_NOT_RECORDING", "当前没有正在录制的浏览器宏")
        activeRecording = null
        if (!save) {
            return@synchronized JSONObject().put("recording", false).put("saved", false)
                .put("macro_name", current.name).put("step_count", current.steps.size)
        }
        val existing = store.loadAll()
        val prev = existing[current.name]
        if (prev == null && existing.size >= MAX_MACROS) {
            throw BrowserSessionFailure("MACRO_LIMIT_REACHED", "浏览器宏数量已达上限 ($MAX_MACROS)")
        }
        val saved = BrowserMacro(
            name = current.name, description = current.description, steps = current.steps.toList(),
            createdAtMs = prev?.createdAtMs ?: current.startedAtMs, updatedAtMs = clock(), healCount = prev?.healCount ?: 0,
        )
        existing[saved.name] = saved
        store.saveAll(existing)
        JSONObject().put("recording", false).put("saved", true).put("macro", saved.summaryJson())
    }

    fun saveMacro(macro: BrowserMacro): BrowserMacro = synchronized(lock) {
        val normalized = normalizeName(macro.name)
        val existing = store.loadAll()
        if (normalized !in existing && existing.size >= MAX_MACROS) {
            throw BrowserSessionFailure("MACRO_LIMIT_REACHED", "浏览器宏数量已达上限 ($MAX_MACROS)")
        }
        val stored = macro.copy(
            name = normalized,
            steps = macro.steps.filter { it.action in BrowserMacroStep.SUPPORTED_STEP_ACTIONS }.take(MAX_STEPS_PER_MACRO),
            updatedAtMs = clock(),
        )
        existing[normalized] = stored
        store.saveAll(existing)
        stored
    }

    fun getMacro(name: String): BrowserMacro? = synchronized(lock) { store.loadAll()[name.trim()] }
    fun listMacros(): List<BrowserMacro> = synchronized(lock) { store.loadAll().values.toList() }

    fun deleteMacro(name: String): Boolean = synchronized(lock) {
        val normalized = normalizeName(name)
        val existing = store.loadAll()
        val removed = existing.remove(normalized) != null
        if (removed) store.saveAll(existing)
        removed
    }

    /** Replays [name] deterministically with automatic DOM self-healing on primary selector drift. */
    fun replay(name: String, executor: BrowserMacroStepExecutor, maxSteps: Int = MAX_STEPS_PER_MACRO): BrowserMacroReplayOutcome {
        val normalized = normalizeName(name)
        val macro = getMacro(normalized) ?: throw BrowserSessionFailure("MACRO_NOT_FOUND", "未找到浏览器宏：$normalized")
        val targetSteps = macro.steps.take(maxSteps.coerceIn(1, MAX_STEPS_PER_MACRO))
        val updatedSteps = macro.steps.toMutableList()
        val extractedOutputs = mutableListOf<JSONObject>()
        val stepResults = mutableListOf<JSONObject>()
        var executed = 0
        var healedCount = 0
        var dirty = false

        for (index in targetSteps.indices) {
            executor.checkInterrupted()
            val step = targetSteps[index]
            var healed = false
            var healedSelector: String? = null
            val stepResult: JSONObject = try {
                executeSingleStep(step, step.selector, executor)
            } catch (primaryError: Throwable) {
                val sig = step.fallbackSignature?.takeIf { step.action != "navigate" && it.hasMatchableSignal() && isSelectorMissError(primaryError) }
                val candidate = sig?.let { runCatching { executor.findFallbackSelector(it) }.getOrNull()?.trim()?.takeIf(String::isNotEmpty) }
                if (candidate == null) {
                    return failReplay(macro, updatedSteps, dirty, healedCount, executed, targetSteps.size, extractedOutputs, stepResults, index, primaryError)
                }
                try {
                    executeSingleStep(step, candidate, executor).also {
                        healed = true; healedSelector = candidate; healedCount++
                        updatedSteps[index] = step.copy(selector = candidate); dirty = true
                    }
                } catch (healError: Throwable) {
                    return failReplay(macro, updatedSteps, dirty, healedCount, executed, targetSteps.size, extractedOutputs, stepResults, index, healError)
                }
            }
            executed++
            if (step.action == "extract") extractedOutputs += stepResult
            stepResults += JSONObject().put("index", index).put("action", step.action).put("ok", true).put("healed", healed)
                .apply { (healedSelector ?: step.selector)?.let { put("selector", it) } }
        }
        if (dirty) persistHealedMacro(macro, updatedSteps, healedCount)
        return BrowserMacroReplayOutcome(true, macro.name, executed, targetSteps.size, healedCount, extractedOutputs, stepResults = stepResults)
    }

    private fun executeSingleStep(step: BrowserMacroStep, resolvedSelector: String?, executor: BrowserMacroStepExecutor): JSONObject {
        if (step.action == "navigate") {
            val url = step.url?.trim().orEmpty().ifEmpty { throw BrowserSessionFailure("INVALID_MACRO_STEP", "navigate 步骤缺少 url") }
            return executor.navigate(url, step.timeoutMs)
        }
        val res = executor.runStep(step, resolvedSelector)
        if (!res.optBoolean("ok", true)) {
            throw BrowserSessionFailure(res.optString("code", "MACRO_STEP_FAILED"), res.optString("message", "步骤执行失败"))
        }
        return res
    }

    private fun failReplay(
        macro: BrowserMacro, updatedSteps: List<BrowserMacroStep>, dirty: Boolean, healedCount: Int,
        executed: Int, total: Int, extracted: List<JSONObject>, stepResults: List<JSONObject>, failedIndex: Int, error: Throwable,
    ): BrowserMacroReplayOutcome {
        if (dirty) persistHealedMacro(macro, updatedSteps, healedCount)
        val failure = error as? BrowserSessionFailure
        return BrowserMacroReplayOutcome(
            ok = false, macroName = macro.name, executedSteps = executed, totalSteps = total, healedSteps = healedCount,
            extractedOutputs = extracted, failedStepIndex = failedIndex,
            errorCode = failure?.code ?: "MACRO_STEP_FAILED", errorMessage = failure?.message ?: error.message ?: "宏步骤执行失败",
            stepResults = stepResults,
        )
    }

    private fun persistHealedMacro(macro: BrowserMacro, updatedSteps: List<BrowserMacroStep>, healedDelta: Int) {
        synchronized(lock) {
            val all = store.loadAll()
            if (macro.name in all) {
                all[macro.name] = macro.copy(steps = updatedSteps, updatedAtMs = clock(), healCount = macro.healCount + healedDelta)
                store.saveAll(all)
            }
        }
    }

    private fun isSelectorMissError(error: Throwable): Boolean {
        val code = (error as? BrowserSessionFailure)?.code.orEmpty()
        if (code in SELECTOR_MISS_CODES) return true
        val msg = error.message.orEmpty().uppercase(Locale.ROOT)
        return SELECTOR_MISS_TOKENS.any(msg::contains)
    }

    private fun normalizeName(raw: String): String = raw.trim().takeIf(::isValidMacroName)
        ?: throw BrowserSessionFailure("INVALID_ARGUMENT", "宏名称无效，仅支持 1-64 位字母、数字、._-")

    companion object {
        const val MAX_MACROS = 64
        const val MAX_STEPS_PER_MACRO = 60
        private val NAME_PATTERN = Regex("^[a-zA-Z0-9][a-zA-Z0-9._-]{0,63}$")
        private val SELECTOR_MISS_CODES = setOf("ELEMENT_NOT_FOUND", "TARGET_NOT_FOUND", "SCRIPT_FAILED")
        private val SELECTOR_MISS_TOKENS = listOf("TARGET_NOT_FOUND", "ELEMENT_NOT_FOUND", "TARGET_NOT_VISIBLE")

        fun isValidMacroName(name: String): Boolean = NAME_PATTERN.matches(name.trim())

        /** Self-healing DOM search script compatible with [BrowserDomScripts.wrap] (no `innerText`/`textContent`). */
        fun buildSelfHealingSelectorScript(signature: BrowserElementSignature): String {
            val tagLit = signature.tag?.let(JSONObject::quote) ?: "null"
            val roleLit = signature.role?.let(JSONObject::quote) ?: "null"
            val ariaLit = signature.ariaLabel?.let(JSONObject::quote) ?: "null"
            val textLit = signature.textHint?.let(JSONObject::quote) ?: "null"
            val nameLit = signature.nameAttr?.let(JSONObject::quote) ?: "null"
            val phLit = signature.placeholder?.let(JSONObject::quote) ?: "null"
            return """
            var doc = activeDoc();
            var wantTag = $tagLit, wantRole = $roleLit ? String($roleLit).toLowerCase() : null;
            var wantAria = $ariaLit ? String($ariaLit).toLowerCase() : null, wantText = $textLit ? String($textLit).toLowerCase() : null;
            var wantName = $nameLit ? String($nameLit).toLowerCase() : null, wantPh = $phLit ? String($phLit).toLowerCase() : null;
            var pool = pierceQuerySelectorAll(doc, wantTag || 'a,button,input,textarea,select,[role],[aria-label],[name],[placeholder]', 1500);
            if (!pool.length && wantTag) pool = pierceQuerySelectorAll(doc, 'a,button,input,textarea,select,[role],[aria-label],[name]', 1500);
            var best = null, bestScore = 0, deadline = Date.now() + 450;
            for (var i = 0; i < pool.length && Date.now() <= deadline; i++) {
              var el = pool[i];
              if (!visible(el)) continue;
              var score = 0;
              var elTag = String(el.tagName || '').toLowerCase();
              var elRole = cleanInline(el.getAttribute('role'), 48).toLowerCase();
              var elAria = cleanInline(el.getAttribute('aria-label'), 100).toLowerCase();
              var elName = cleanInline(el.getAttribute('name'), 80).toLowerCase();
              var elPh = cleanInline(el.getAttribute('placeholder'), 100).toLowerCase();
              var elText = visibleText(el, 160, 200, deadline).toLowerCase();
              if (wantAria && elAria) score += (elAria === wantAria) ? 60 : ((elAria.indexOf(wantAria) >= 0 || wantAria.indexOf(elAria) >= 0) ? 35 : 0);
              if (wantName && elName) score += (elName === wantName) ? 55 : (elName.indexOf(wantName) >= 0 ? 25 : 0);
              if (wantText && elText) score += (elText === wantText) ? 50 : ((elText.indexOf(wantText) >= 0 || wantText.indexOf(elText) >= 0) ? 30 : 0);
              if (wantPh && elPh) score += (elPh === wantPh) ? 45 : (elPh.indexOf(wantPh) >= 0 ? 20 : 0);
              if (wantRole && elRole === wantRole) score += 15;
              if (wantTag && elTag === wantTag) score += 10;
              if (score > bestScore) { bestScore = score; best = el; }
            }
            if (!best || bestScore < 30) return { found: false, score: bestScore, selector: null };
            var healed = selectorFor(best);
            return { found: !!healed, score: bestScore, selector: healed, matched_element: describe(best, deadline) };
            """.trimIndent()
        }
    }
}
