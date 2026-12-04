package io.github.mangi.nexo.agent.packages

import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/** Execute requirement examples through the real recipe interpreter, with strictly matched local fixtures. */
internal object PackageWorkshopCases {
    const val MAX_BYTES = 24 * 1024
    private val meaningfulResults = setOf("text", "path", "sha256", "size_bytes", "mime_type", "docx_base64", "artifact_id", "csv_dedup")
    private val usefulParams = mapOf("read_file" to setOf("path"), "file_sha256" to setOf("path"),
        "fetch_url" to setOf("url"), "write_file" to setOf("path", "content"), "move_file" to setOf("destination"))

    fun verify(recipe: PackageWorkshopRecipe, raw: String): Int {
        require(raw.toByteArray(Charsets.UTF_8).size <= MAX_BYTES && PackageWorkshopRecipe.safeJsonDepth(raw, 12)) { "WORKSHOP_CASES_TOO_LARGE" }
        val cases = JSONArray(raw)
        require(cases.length() in 2..6) { "WORKSHOP_CASE_COUNT_INVALID" }
        val inputSets = mutableSetOf<Map<String, Any?>>()
        repeat(cases.length()) { index ->
            val example = cases.getJSONObject(index)
            require(example.keys().asSequence().toSet() == setOf("args", "expect", "calls")) { "WORKSHOP_CASE_FIELDS_INVALID:${index + 1}" }
            val args = example.getJSONObject("args")
            val expected = example.getJSONObject("expect")
            require(expected.keys().asSequence().any { it in meaningfulResults }) { "WORKSHOP_CASE_EXPECTATION_REQUIRED:${index + 1}" }
            require(inputSets.add(args.keys().asSequence().associateWith(args::get))) { "WORKSHOP_CASE_INPUT_REPEATED:${index + 1}" }
            val calls = example.getJSONArray("calls")
            require(calls.length() <= 24) { "WORKSHOP_CASE_CALL_COUNT_INVALID:${index + 1}" }
            var next = 0
            fun fixture(tool: String, parameters: JSONObject): JSONObject {
                val entry = calls.optJSONObject(next++) ?: error("WORKSHOP_CASE_UNEXPECTED_EFFECT:${index + 1}")
                val expectedParams = entry.getJSONObject("params")
                val requiredParams = usefulParams[tool] ?: error("WORKSHOP_CASE_UNKNOWN_TOOL:${index + 1}")
                check(entry.keys().asSequence().toSet() == setOf("tool", "params", "reply") &&
                    entry.getString("tool") == tool && requiredParams.all(expectedParams::has) && matches(expectedParams, parameters)) {
                    "WORKSHOP_CASE_EFFECT_MISMATCH:${index + 1}"
                }
                return JSONObject(entry.getJSONObject("reply").toString())
            }
            val actual = recipe.run(args, saveDocx = { name, bytes ->
                val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                fixture("move_file", JSONObject().put("destination", name).put("sha256", hash))
            }, call = ::fixture)
            check(next == calls.length()) { "WORKSHOP_CASE_MISSING_EFFECT:${index + 1}" }
            check(actual.optBoolean("ok") && matches(expected, actual)) { "WORKSHOP_CASE_OUTPUT_MISMATCH:${index + 1}" }
        }
        return cases.length()
    }

    private fun matches(expected: Any?, actual: Any?): Boolean = when (expected) {
        is JSONObject -> actual is JSONObject && expected.keys().asSequence().all { key ->
            actual.has(key) && matches(expected.get(key), actual.get(key))
        }
        is JSONArray -> actual is JSONArray && expected.length() == actual.length() &&
            (0 until expected.length()).all { matches(expected.get(it), actual.get(it)) }
        else -> expected == actual
    }
}
