package io.github.mangi.nexo.agent.packages

import java.net.URI
import java.security.MessageDigest
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/** Shareable definitions contain logic and names, never concrete file paths, endpoints or account values. */
internal class PackageWorkshopRecipe private constructor(
    val id: String, val title: String, val version: String, val inputs: List<String>,
    private val steps: List<Step>, val json: String,
) {
    private data class Step(
        val id: String, val op: String, val from: String, val target: String?, val other: String?,
        val keyColumns: List<String>?,
    )
    private data class Value(val text: String, val urls: List<String> = emptyList())
    val requiredTools: Set<String> = steps.mapNotNull { effects[it.op] }.toSet()
    val yieldsFileDigest = steps.last().op == "hash_file"
    private val savesDocx = steps.last().op == "save_docx"
    val savesFile: Boolean = savesDocx || steps.last().op in textSaveOps
    private val yieldsDocx = steps.last().op == "csv_to_docx"
    private val stepsById = steps.associateBy { it.id }
    private val csvBranches = steps.filter { it.op in csvOps }.groupBy { csvOrigin(it.from) }

    private fun csvOrigin(reference: String): String {
        val producer = stepsById[reference]
        return when (producer?.op) {
            "csv_dedup" -> csvOrigin(producer.from)
            "read_text" -> "file:${producer.from}"
            else -> reference
        }
    }
    val tool = PackageTool("run", "运行 $title，" + when {
        savesDocx -> "保存 Word 文件并按设置归档"
        savesFile -> "返回 实际保存回执"
        else -> "返回 处理结果"
    }, FILE,
        JSONObject().put("type", "object").put("additionalProperties", false).put("required", JSONArray(inputs))
            .put("properties", JSONObject().apply { inputs.forEach { put(it, JSONObject().put("type", "string")) } }).toString())

    fun describe() = JSONObject().put("package_id", id).put("version", version).put("definition", JSONObject(json))
        .put("required_tools", JSONArray(requiredTools.sorted())).put("output", when {
            savesDocx -> "name, mime_type, size_bytes, path, artifact_id?, publication?, visible_path?, visible_uri?"
            savesFile -> "path, revision"
            yieldsFileDigest -> "name, size_bytes, sha256"
            yieldsDocx -> "name, mime_type, size_bytes, docx_base64"
            else -> "text, source_url? or source_urls?"
        } + if (steps.any { it.op == "csv_dedup" }) "; csv_dedup (per-step counts and text digests)" else "")
        .put("host_dependency", "Nexo").put("has_external_effects", requiredTools.isNotEmpty())

    fun run(
        args: JSONObject,
        checkActive: () -> Unit = {},
        saveDocx: (String, ByteArray) -> JSONObject = { _, _ -> error("WORKSHOP_DOCX_SAVE_UNAVAILABLE") },
        call: (String, JSONObject) -> JSONObject,
    ): JSONObject {
        require(args.keys().asSequence().toSet() == inputs.toSet()) { "WORKSHOP_ARGUMENTS_MISMATCH" }
        val values = inputs.associateWithTo(mutableMapOf()) { name ->
            val text = args.get(name) as? String ?: error("WORKSHOP_INPUT_NOT_TEXT:$name")
            require(text.isNotBlank() && text.length <= MAX_TEXT_BYTES && text.toByteArray().size <= MAX_TEXT_BYTES) { "WORKSHOP_INPUT_INVALID:$name" }
            Value(text)
        }
        val csvSummaries = JSONObject()
        fun JSONObject.withCsvSummaries() = apply {
            if (csvSummaries.length() > 0) put("csv_dedup", csvSummaries)
        }
        fun invoke(tool: String, effect: () -> JSONObject): JSONObject {
            checkActive()
            val result = effect()
            check(result.optBoolean("ok", false) && !result.optBoolean("uncertain")) {
                val code = result.optString("code").takeIf { it.matches(Regex("[A-Z0-9_]{1,64}")) } ?: "NO_SUCCESS_RECEIPT"
                "WORKSHOP_STEP_FAILED:$tool:$code"
            }
            return result
        }
        fun invoke(tool: String, params: JSONObject) = invoke(tool) { call(tool, params) }
        for (step in steps) {
            checkActive()
            val input = values.getValue(step.from)
            val output = when (step.op) {
                "read_text" -> {
                    val csvSource = "file:${step.from}" in csvBranches
                    val params = deviceFile(path(input.text)).put("max_bytes", 16_000)
                    if (csvSource) params.put("max_lines", 2_000)
                    val result = invoke("read_file", params)
                    check(!result.optBoolean("truncated", true)) { "WORKSHOP_SOURCE_TRUNCATED" }
                    val text = if (csvSource) {
                        result.get("content") as? String ?: error("WORKSHOP_SOURCE_NOT_TEXT")
                    } else result.getString("content")
                    Value(text)
                }
                "hash_file" -> {
                    val result = invoke("file_sha256", deviceFile(path(input.text)))
                    val hash = result.getString("sha256").also { check(it.matches(Regex("[a-f0-9]{64}"))) { "WORKSHOP_DIGEST_INVALID" } }
                    return JSONObject().put("ok", true).put("name", result.getString("name"))
                        .put("size_bytes", result.getLong("size_bytes")).put("sha256", hash).withCsvSummaries()
                }
                "fetch_public" -> invoke("fetch_url", JSONObject().put("url", publicUrl(input.text))).let { result ->
                    check(!result.optBoolean("truncated", true)) { "WORKSHOP_SOURCE_TRUNCATED" }
                    Value(result.getString("text"), listOf(publicUrl(result.getString("final_url"))))
                }
                "csv_to_markdown" -> input.copy(text = WorkshopCsv.markdown(input.text))
                "csv_dedup" -> {
                    val (text, summary) = WorkshopCsv.dedup(input.text, step.keyColumns)
                    csvSummaries.put(step.id, summary)
                    input.copy(text = text)
                }
                "csv_to_docx", "save_docx" -> {
                    val docx = WorkshopCsvDocx.convert(input.text)
                    val name = "$id.docx"
                    val receipt = if (savesDocx) {
                        invoke(DOCX_SAVE_TOOL) { saveDocx(name, docx) }.apply {
                            if (optString("artifact_id").isBlank()) {
                                put("ok", false).put("code", "WORKSHOP_DOCX_REGISTRATION_UNCONFIRMED")
                                    .put("message", "文件已保存，尚未确认成品登记。请先核对 path，再决定是否交付。")
                            }
                        }
                    } else {
                        checkActive()
                        JSONObject().put("ok", true).put("name", name)
                            .put("docx_base64", Base64.getEncoder().encodeToString(docx))
                    }
                    return receipt.put("mime_type", WorkshopCsvDocx.MIME).put("size_bytes", docx.size).withCsvSummaries()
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
                "save_markdown", "save_csv" -> {
                    val target = path(values.getValue(requireNotNull(step.target)).text)
                    if (step.op == "save_csv") {
                        require(target.endsWith(".csv", ignoreCase = true)) { "WORKSHOP_OUTPUT_NOT_CSV" }
                    } else {
                        require(target.endsWith(".md", ignoreCase = true)) { "WORKSHOP_OUTPUT_NOT_MARKDOWN" }
                    }
                    require(input.text.isNotBlank()) { "WORKSHOP_NOTHING_TO_SAVE" }
                    val result = invoke("write_file", deviceFile(target).put("content", input.text))
                    return JSONObject().put("ok", true).put("path", result.getString("path")).put("revision", result.getString("revision"))
                        .withCsvSummaries()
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
        }.withCsvSummaries()
    }

    /** Exercises the actual interpreter with virtual effects. It never opens a real file or sends a request. */
    fun verify(): JSONObject {
        fun examplePath(name: String) = if (csvBranches.isEmpty()) "example.md" else "example-$name.md"
        val args = JSONObject().apply { inputs.forEach { put(it, examplePath(it)) } }
        val csvFixtures = csvBranches.mapValues { (_, branch) ->
            val headers = branch.flatMap { it.keyColumns.orEmpty() }.distinct().ifEmpty { listOf("name", "count") }
            val sample = WorkshopCsv.encodeRecord(headers.mapIndexed { i, _ ->
                if (i == 0) "sample, with \"quotes\"\nand another line" else "x"
            })
            WorkshopCsv.encodeRecord(headers) + sample + "\r\n" + sample
        }
        csvFixtures.filterKeys { it in inputs }.forEach { (name, text) -> args.put(name, text) }
        steps.last().takeIf { it.op == "save_csv" }?.let { args.put(requireNotNull(it.target), "example-${it.target}.csv") }
        steps.filter { it.op == "fetch_public" }.forEach { args.put(it.from, "https://example.invalid/source") }
        val readFixtures = steps.filter { it.op == "read_text" }.mapNotNull { step ->
            csvFixtures["file:${step.from}"]?.let { args.getString(step.from) to it }
        }.toMap()
        val effectsInOrder = steps.mapNotNull { effects[it.op] }
        fun fixture(tool: String, params: JSONObject) = JSONObject().put("ok", true).apply {
            when (tool) {
                "read_file" -> put("truncated", false)
                    .put("content", readFixtures[params.getString("path")] ?: "alpha\nalpha\nbeta")
                "fetch_url" -> put("truncated", false).put("text", "alpha\nalpha\nbeta").put("final_url", "https://example.invalid/source")
                "file_sha256" -> put("name", "example.md").put("size_bytes", 0)
                    .put("sha256", "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")
                "write_file" -> put("path", params.getString("path")).put("revision", "simulated_revision")
                DOCX_SAVE_TOOL -> put("path", params.getString("destination"))
                    .put("name", params.getString("destination")).put("artifact_id", "simulated_artifact")
            }
        }
        fun simulate(args: JSONObject, effect: (String, JSONObject) -> JSONObject) = run(args, saveDocx = { name, bytes ->
            check(bytes.isNotEmpty())
            effect(DOCX_SAVE_TOOL, JSONObject().put("destination", name))
        }, call = effect)
        val seen = mutableListOf<String>()
        val result = simulate(args) { tool, params -> seen += tool; fixture(tool, params) }
        check(result.getBoolean("ok") && when {
            savesDocx -> result.getString("path") == "$id.docx" && result.getString("mime_type") == WorkshopCsvDocx.MIME
            savesFile -> result.getString("revision") == "simulated_revision"
            yieldsFileDigest -> result.getLong("size_bytes") == 0L
            yieldsDocx -> result.getString("mime_type") == WorkshopCsvDocx.MIME &&
                result.getString("docx_base64").isNotEmpty()
            else -> result.has("text")
        })
        check(seen == effectsInOrder)
        check(runCatching { run(JSONObject()) { _, _ -> error("UNEXPECTED_EFFECT") } }.exceptionOrNull()?.message == "WORKSHOP_ARGUMENTS_MISMATCH")
        val blank = JSONObject(args.toString()).put(inputs.first(), " ")
        check(runCatching { run(blank) { _, _ -> error("UNEXPECTED_EFFECT") } }.exceptionOrNull()?.message?.startsWith("WORKSHOP_INPUT_INVALID:") == true)
        effectsInOrder.forEachIndexed { index, expected ->
            var called = 0
            val failure = runCatching {
                simulate(args) { tool, params -> if (called++ == index) JSONObject().put("ok", false).put("code", "SIMULATED_DENIAL") else fixture(tool, params) }
            }.exceptionOrNull()
            check(called == index + 1 && failure?.message == "WORKSHOP_STEP_FAILED:$expected:SIMULATED_DENIAL")
        }
        val wrongType = JSONObject(args.toString()).put(inputs.first(), 123)
        check(runCatching { run(wrongType) { _, _ -> error("UNEXPECTED_EFFECT") } }.exceptionOrNull()
            ?.message?.startsWith("WORKSHOP_INPUT_NOT_TEXT:") == true)
        return JSONObject().put("mode", "simulated_io").put("passed", 4 + effectsInOrder.size).put("real_side_effects", false)
            .apply { result.optJSONObject("csv_dedup")?.let { put("csv_dedup", it) } }
    }

    companion object {
        const val FILE = "workshop.json"
        const val FORMAT = "nexo-plugin-v1"
        const val MAX_BYTES = 32 * 1024
        const val DOCX_SAVE_TOOL = "move_file"
        private const val MAX_TEXT_BYTES = WorkshopCsv.MAX_BYTES
        private val key = Regex("[a-z][a-z0-9_]{0,31}")
        private val textSaveOps = setOf("save_markdown", "save_csv")
        private val docxOps = setOf("csv_to_docx", "save_docx")
        private val csvOps = setOf("csv_to_markdown", "csv_dedup") + docxOps
        private val effects = mapOf("read_text" to "read_file", "hash_file" to "file_sha256", "fetch_public" to "fetch_url",
            "save_markdown" to "write_file", "save_csv" to "write_file", "save_docx" to DOCX_SAVE_TOOL)
        private val ops = effects.keys + csvOps + setOf("unique_lines", "sha256_text", "format_markdown",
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
            val csvSources = inputs.toMutableSet()
            val dedupOutputs = mutableSetOf<String>()
            val stepArray = definition.getJSONArray("steps")
            require(stepArray.length() in 1..24) { "WORKSHOP_STEP_COUNT_INVALID" }
            val steps = (0 until stepArray.length()).map { index ->
                val item = stepArray.getJSONObject(index)
                val op = item.getString("op").also { require(it in ops) { "WORKSHOP_STEP_UNSUPPORTED" } }
                val saving = op in textSaveOps
                val extra = when {
                    saving -> setOf("target")
                    op == "join_text" -> setOf("other")
                    op == "csv_dedup" && item.has("key_columns") -> setOf("key_columns")
                    else -> emptySet()
                }
                require(item.keys().asSequence().toSet() == setOf("id", "op", "from") + extra) { "WORKSHOP_STEP_FIELDS_INVALID" }
                val from = item.getString("from").also { require(it in available) { "WORKSHOP_REFERENCE_INVALID" } }
                val target = if (saving) item.getString("target").also {
                    require(index == stepArray.length() - 1 && it in inputs && it != from) { "WORKSHOP_SAVE_TARGET_INVALID" }
                } else null
                if (op == "hash_file") require(index == stepArray.length() - 1) { "WORKSHOP_HASH_MUST_FINISH" }
                if (op in docxOps) require(index == stepArray.length() - 1) { "WORKSHOP_DOCX_MUST_FINISH" }
                if (op == "save_csv") require(from in dedupOutputs) { "WORKSHOP_SAVE_CSV_REQUIRES_DEDUP" }
                if (op in csvOps) {
                    require(from in csvSources) { "WORKSHOP_CSV_SOURCE_INVALID" }
                    if (from in inputs) require((purpose.putIfAbsent(from, "csv") ?: "csv") == "csv") { "WORKSHOP_CSV_SOURCE_INVALID" }
                }
                val bound = when {
                    op in setOf("read_text", "fetch_public", "hash_file") -> from
                    saving -> target
                    else -> null
                }
                if (bound != null) {
                    val kind = if (op == "fetch_public") "url" else "path"
                    require(bound in inputs && (purpose.putIfAbsent(bound, kind) ?: kind) == kind) { "WORKSHOP_EFFECT_REQUIRES_EXPLICIT_INPUT" }
                }
                val stepId = item.getString("id").also { require(key.matches(it) && available.add(it)) { "WORKSHOP_STEP_ID_CONFLICT" } }
                val other = if (op == "join_text") item.getString("other").also {
                    require(it in available && it != stepId) { "WORKSHOP_REFERENCE_INVALID" }
                } else null
                if (op == "read_text" || op == "csv_dedup") csvSources.add(stepId)
                if (op == "csv_dedup") dedupOutputs.add(stepId)
                val keyColumns = if ("key_columns" in extra) parseKeyColumns(item.get("key_columns")) else null
                Step(stepId, op, from, target, other, keyColumns)
            }
            val canonical = JSONObject().put("format", FORMAT).put("id", id).put("title", title).put("version", version)
                .put("inputs", JSONArray(inputs)).put("steps", JSONArray(steps.map { step ->
                    JSONObject().put("id", step.id).put("op", step.op).put("from", step.from).apply {
                        step.target?.let { put("target", it) }
                        step.other?.let { put("other", it) }
                        step.keyColumns?.let { put("key_columns", JSONArray(it)) }
                    }
                })).toString()
            return PackageWorkshopRecipe(id, title, version, inputs, steps, canonical)
        }

        private fun parseKeyColumns(value: Any): List<String> {
            require(value is JSONArray && value.length() in 1..WorkshopCsv.MAX_COLUMNS) { "WORKSHOP_CSV_KEYS_INVALID" }
            val keys = (0 until value.length()).map { index ->
                val key = value.get(index)
                require(key is String && key.isNotBlank() && key.length <= WorkshopCsv.MAX_FIELD_LENGTH &&
                    key.none { it == '\r' || (it.isISOControl() && it !in "\t\n") }) { "WORKSHOP_CSV_KEYS_INVALID" }
                key
            }
            require(keys.distinct().size == keys.size) { "WORKSHOP_CSV_KEYS_INVALID" }
            return keys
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
