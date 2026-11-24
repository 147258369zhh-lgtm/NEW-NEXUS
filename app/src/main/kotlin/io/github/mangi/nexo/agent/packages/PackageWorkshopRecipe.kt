package io.github.mangi.nexo.agent.packages

import java.net.URI
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/** Shareable definitions contain logic and names, never concrete file paths, endpoints or account values. */
internal class PackageWorkshopRecipe private constructor(
    val id: String, val title: String, val version: String, val inputs: List<String>,
    private val steps: List<Step>, val json: String,
) {
    private data class Step(val id: String, val op: String, val from: String, val target: String?, val other: String?)
    private data class Value(val text: String, val urls: List<String> = emptyList())
    val requiredTools: Set<String> = steps.mapNotNull { effects[it.op] }.toSet()
    val yieldsFileDigest = steps.last().op == "hash_file"
    val savesFile: Boolean = steps.last().op == "save_markdown"
    val tool = PackageTool("run", "运行 $title，返回 ${if (savesFile) "实际保存回执" else "处理结果"}", FILE,
        JSONObject().put("type", "object").put("additionalProperties", false).put("required", JSONArray(inputs))
            .put("properties", JSONObject().apply { inputs.forEach { put(it, JSONObject().put("type", "string")) } }).toString())

    fun describe() = JSONObject().put("package_id", id).put("version", version).put("definition", JSONObject(json))
        .put("required_tools", JSONArray(requiredTools.sorted())).put("output", when { savesFile -> "path, revision"; yieldsFileDigest -> "name, size_bytes, sha256"; else -> "text, source_url? or source_urls?" })
        .put("host_dependency", "Nexo").put("has_external_effects", requiredTools.isNotEmpty())

    fun run(args: JSONObject, checkActive: () -> Unit = {}, call: (String, JSONObject) -> JSONObject): JSONObject {
        require(args.keys().asSequence().toSet() == inputs.toSet()) { "WORKSHOP_ARGUMENTS_MISMATCH" }
        val values = inputs.associateWithTo(mutableMapOf()) { name ->
            val text = args.get(name) as? String ?: error("WORKSHOP_INPUT_NOT_TEXT:$name")
            require(text.isNotBlank() && text.toByteArray().size <= MAX_TEXT_BYTES) { "WORKSHOP_INPUT_INVALID:$name" }
            Value(text)
        }
        fun invoke(tool: String, params: JSONObject): JSONObject {
            checkActive()
            val result = call(tool, params)
            check(result.optBoolean("ok", false) && !result.optBoolean("uncertain")) {
                val code = result.optString("code").takeIf { it.matches(Regex("[A-Z0-9_]{1,64}")) } ?: "NO_SUCCESS_RECEIPT"
                "WORKSHOP_STEP_FAILED:$tool:$code"
            }
            return result
        }
        for (step in steps) {
            checkActive()
            val input = values.getValue(step.from)
            val output = when (step.op) {
                "read_text" -> invoke("read_file", deviceFile(path(input.text)).put("max_bytes", 16000)).let { result ->
                    check(!result.optBoolean("truncated", true)) { "WORKSHOP_SOURCE_TRUNCATED" }
                    Value(result.getString("content"))
                }
                "hash_file" -> {
                    val result = invoke("file_sha256", deviceFile(path(input.text)))
                    val hash = result.getString("sha256").also { check(it.matches(Regex("[a-f0-9]{64}"))) { "WORKSHOP_DIGEST_INVALID" } }
                    return JSONObject().put("ok", true).put("name", result.getString("name"))
                        .put("size_bytes", result.getLong("size_bytes")).put("sha256", hash)
                }
                "fetch_public" -> invoke("fetch_url", JSONObject().put("url", publicUrl(input.text))).let { result ->
                    check(!result.optBoolean("truncated", true)) { "WORKSHOP_SOURCE_TRUNCATED" }
                    Value(result.getString("text"), listOf(publicUrl(result.getString("final_url"))))
                }
                "unique_lines" -> input.copy(text = input.text.lineSequence().map(String::trim).filter(String::isNotBlank).distinct().joinToString("\n"))
                "trim_text" -> input.copy(text = input.text.trim())
                "sort_lines" -> input.copy(text = input.text.lineSequence().sorted().joinToString("\n"))
                "count_lines" -> input.copy(text = input.text.lineSequence().count(String::isNotBlank).toString())
                "join_text" -> values.getValue(requireNotNull(step.other)).let { other ->
                    Value(input.text + "\n" + other.text, (input.urls + other.urls).distinct())
                }
                "sha256_text" -> Value(MessageDigest.getInstance("SHA-256").digest(input.text.toByteArray(Charsets.UTF_8))
                    .joinToString("") { "%02x".format(it) })
                "format_markdown" -> input.copy(text = "# $title\n\n" +
                    input.urls.joinToString("") { "来源：<$it>\n\n" } + input.text + "\n")
                "save_markdown" -> {
                    val target = path(values.getValue(requireNotNull(step.target)).text)
                    require(target.endsWith(".md", ignoreCase = true)) { "WORKSHOP_OUTPUT_NOT_MARKDOWN" }
                    require(input.text.isNotBlank()) { "WORKSHOP_NOTHING_TO_SAVE" }
                    val result = invoke("write_file", deviceFile(target).put("content", input.text))
                    return JSONObject().put("ok", true).put("path", result.getString("path")).put("revision", result.getString("revision"))
                }
                else -> error("WORKSHOP_UNKNOWN_STEP")
            }
            require(output.text.toByteArray().size <= MAX_TEXT_BYTES) { "WORKSHOP_TEXT_LIMIT" }
            values[step.id] = output
        }
        val output = values.getValue(steps.last().id)
        return JSONObject().put("ok", true).put("text", output.text).apply {
            if (output.urls.size == 1) put("source_url", output.urls.single())
            if (output.urls.size > 1) put("source_urls", JSONArray(output.urls))
        }
    }

    /** Exercises the actual interpreter with virtual effects. It never opens a real file or sends a request. */
    fun verify(): JSONObject {
        val args = JSONObject().apply { inputs.forEach { put(it, "example.md") } }
        steps.filter { it.op == "fetch_public" }.forEach { args.put(it.from, "https://example.invalid/source") }
        val effectsInOrder = steps.mapNotNull { effects[it.op] }
        fun fixture(tool: String, params: JSONObject) = JSONObject().put("ok", true).apply {
            when (tool) {
                "read_file" -> put("truncated", false).put("content", "alpha\nalpha\nbeta")
                "fetch_url" -> put("truncated", false).put("text", "alpha\nalpha\nbeta").put("final_url", "https://example.invalid/source")
                "file_sha256" -> put("name", "example.md").put("size_bytes", 0)
                    .put("sha256", "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")
                "write_file" -> put("path", params.getString("path")).put("revision", "simulated_revision")
            }
        }
        val seen = mutableListOf<String>()
        val result = run(args) { tool, params -> seen += tool; fixture(tool, params) }
        check(result.getBoolean("ok") && when { savesFile -> result.getString("revision") == "simulated_revision"; yieldsFileDigest -> result.getLong("size_bytes") == 0L; else -> result.has("text") })
        check(seen == effectsInOrder)
        check(runCatching { run(JSONObject()) { _, _ -> error("UNEXPECTED_EFFECT") } }.exceptionOrNull()?.message == "WORKSHOP_ARGUMENTS_MISMATCH")
        val blank = JSONObject(args.toString()).put(inputs.first(), " ")
        check(runCatching { run(blank) { _, _ -> error("UNEXPECTED_EFFECT") } }.exceptionOrNull()?.message?.startsWith("WORKSHOP_INPUT_INVALID:") == true)
        effectsInOrder.forEachIndexed { index, expected ->
            var called = 0
            val failure = runCatching {
                run(args) { tool, params -> if (called++ == index) JSONObject().put("ok", false).put("code", "SIMULATED_DENIAL") else fixture(tool, params) }
            }.exceptionOrNull()
            check(called == index + 1 && failure?.message == "WORKSHOP_STEP_FAILED:$expected:SIMULATED_DENIAL")
        }
        val wrongType = JSONObject(args.toString()).put(inputs.first(), 123)
        check(runCatching { run(wrongType) { _, _ -> error("UNEXPECTED_EFFECT") } }.exceptionOrNull()
            ?.message?.startsWith("WORKSHOP_INPUT_NOT_TEXT:") == true)
        return JSONObject().put("mode", "simulated_io").put("passed", 4 + effectsInOrder.size).put("real_side_effects", false)
    }

    companion object {
        const val FILE = "workshop.json"
        const val FORMAT = "nexo-plugin-v1"
        const val MAX_BYTES = 32 * 1024
        private const val MAX_TEXT_BYTES = 32 * 1024
        private val key = Regex("[a-z][a-z0-9_]{0,31}")
        private val effects = mapOf("read_text" to "read_file", "hash_file" to "file_sha256", "fetch_public" to "fetch_url", "save_markdown" to "write_file")
        private val ops = effects.keys + setOf("unique_lines", "sha256_text", "format_markdown",
            "trim_text", "sort_lines", "count_lines", "join_text")
        private val label = Regex("[\\p{L}\\p{N} _.-]{1,64}")

        fun parse(raw: String): PackageWorkshopRecipe {
            require(raw.toByteArray().size <= MAX_BYTES && safeJsonDepth(raw, 12)) { "WORKSHOP_DEFINITION_TOO_LARGE" }
            val definition = JSONObject(raw)
            require(definition.keys().asSequence().toSet() == setOf("format", "id", "title", "version", "inputs", "steps")) { "WORKSHOP_FIELDS_INVALID" }
            require(definition.getString("format") == FORMAT) { "WORKSHOP_FORMAT_UNSUPPORTED" }
            val id = definition.getString("id").also { require(it.startsWith("workshop_") && key.matches(it)) { "WORKSHOP_ID_INVALID" } }
            val title = definition.getString("title").also { require(label.matches(it) && it.isNotBlank()) { "WORKSHOP_TITLE_INVALID" } }
            val version = definition.getString("version").also { require(it.matches(Regex("[0-9]{1,4}\\.[0-9]{1,4}\\.[0-9]{1,4}"))) { "WORKSHOP_VERSION_INVALID" } }
            val inputArray = definition.getJSONArray("inputs")
            require(inputArray.length() in 1..8) { "WORKSHOP_INPUT_COUNT_INVALID" }
            val inputs = (0 until inputArray.length()).map(inputArray::getString)
            require(inputs.all(key::matches) && inputs.distinct().size == inputs.size) { "WORKSHOP_INPUT_NAMES_INVALID" }
            val available = inputs.toMutableSet()
            val purpose = mutableMapOf<String, String>()
            val stepArray = definition.getJSONArray("steps")
            require(stepArray.length() in 1..24) { "WORKSHOP_STEP_COUNT_INVALID" }
            val steps = (0 until stepArray.length()).map { index ->
                val item = stepArray.getJSONObject(index)
                val op = item.getString("op").also { require(it in ops) { "WORKSHOP_STEP_UNSUPPORTED" } }
                val saving = op == "save_markdown"
                val extra = when (op) { "save_markdown" -> setOf("target"); "join_text" -> setOf("other"); else -> emptySet() }
                require(item.keys().asSequence().toSet() == setOf("id", "op", "from") + extra) { "WORKSHOP_STEP_FIELDS_INVALID" }
                val from = item.getString("from").also { require(it in available) { "WORKSHOP_REFERENCE_INVALID" } }
                val target = if (saving) item.getString("target").also {
                    require(index == stepArray.length() - 1 && it in inputs && it != from) { "WORKSHOP_SAVE_TARGET_INVALID" }
                } else null
                if (op == "hash_file") require(index == stepArray.length() - 1) { "WORKSHOP_HASH_MUST_FINISH" }
                val bound = when (op) { "read_text", "fetch_public", "hash_file" -> from; "save_markdown" -> target; else -> null }
                if (bound != null) {
                    val kind = if (op == "fetch_public") "url" else "path"
                    require(bound in inputs && (purpose.putIfAbsent(bound, kind) ?: kind) == kind) { "WORKSHOP_EFFECT_REQUIRES_EXPLICIT_INPUT" }
                }
                val stepId = item.getString("id").also { require(key.matches(it) && available.add(it)) { "WORKSHOP_STEP_ID_CONFLICT" } }
                val other = if (op == "join_text") item.getString("other").also {
                    require(it in available && it != stepId) { "WORKSHOP_REFERENCE_INVALID" }
                } else null
                Step(stepId, op, from, target, other)
            }
            val canonical = JSONObject().put("format", FORMAT).put("id", id).put("title", title).put("version", version)
                .put("inputs", JSONArray(inputs)).put("steps", JSONArray(steps.map { step ->
                    JSONObject().put("id", step.id).put("op", step.op).put("from", step.from).apply {
                        step.target?.let { put("target", it) }
                        step.other?.let { put("other", it) }
                    }
                })).toString()
            return PackageWorkshopRecipe(id, title, version, inputs, steps, canonical)
        }

        internal fun safeJsonDepth(raw: String, max: Int): Boolean {
            var depth = 0
            var quoted = false
            var escaped = false
            for (ch in raw) {
                if (quoted) {
                    if (escaped) escaped = false
                    else if (ch == '\\') escaped = true
                    else if (ch == '"') quoted = false
                } else when (ch) {
                    '"' -> quoted = true
                    '{', '[' -> if (++depth > max) return false
                    '}', ']' -> if (--depth < 0) return false
                    '\'', '#', ';', '=' -> return false // Reject org.json's relaxed non-JSON syntax outside strings.
                }
            }
            return depth == 0 && !quoted
        }

        private fun publicUrl(raw: String): String {
            val uri = URI(raw)
            require(uri.scheme in setOf("http", "https") && uri.host != null && uri.rawUserInfo == null && uri.rawFragment == null &&
                raw.length <= 8192 && '<' !in raw && '>' !in raw) { "WORKSHOP_PUBLIC_URL_REQUIRED" }
            return raw // Actual network access and redirect validation belong to fetch_url.
        }

        private fun deviceFile(path: String) = JSONObject().put("path", path).put("environment", "android").put("identity", "user")

        private fun path(raw: String): String {
            require(raw.isNotBlank() && raw.length <= 4096 && raw.none(Char::isISOControl)) { "WORKSHOP_FILE_PATH_INVALID" }
            return raw // The file tool resolves SAF/workspace paths and performs its own scope checks.
        }
    }
}
