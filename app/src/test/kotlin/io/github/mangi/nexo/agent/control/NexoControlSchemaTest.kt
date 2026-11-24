package io.github.mangi.nexo.agent.control

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NexoControlSchemaTest {
    @Test fun nullArrayBoundsAndDuplicateValuesCannotBypassTheDeclaredContract() {
        val schema = JSONObject().put("type", "object").put("properties", JSONObject()
            .put("values", JSONObject().put("type", "array").put("maxItems", 2).put("uniqueItems", true)
                .put("items", JSONObject().put("type", "string"))))
        for (values in listOf(org.json.JSONArray().put(JSONObject.NULL), org.json.JSONArray(listOf("a", "a")),
            org.json.JSONArray(listOf("a", "b", "c")))) {
            org.junit.Assert.assertThrows(NexoControlException::class.java) { NexoControlSchema.validate(schema, JSONObject().put("values", values)) }
        }
        org.junit.Assert.assertThrows(NexoControlException::class.java) { NexoControlSchema.validate(schema, JSONObject().put("values", JSONObject.NULL)) }
        NexoControlSchema.validate(schema, JSONObject().put("values", org.json.JSONArray(listOf("a", "b"))))
    }
    private val schema = JSONObject()
        .put("type", "object")
        .put(
            "properties",
            JSONObject()
                .put("enabled", JSONObject().put("type", "boolean"))
                .put("mode", JSONObject().put("type", "string").put("enum", JSONArray(listOf("safe", "full"))))
                .put("modelId", JSONObject().put("type", JSONArray().put("string").put("null")))
                .put(
                    "tools",
                    JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")),
                ),
        )
        .put("required", JSONArray(listOf("enabled", "mode")))
        .put("additionalProperties", false)

    @Test
    fun acceptsValidParameters() {
        NexoControlSchema.validate(
            schema,
            JSONObject().put("enabled", true).put("mode", "safe").put("modelId", JSONObject.NULL),
        )
    }

    @Test
    fun rejectsMissingOrUnexpectedParameters() {
        val missing = assertThrows(NexoControlException::class.java) {
            NexoControlSchema.validate(schema, JSONObject().put("enabled", true))
        }
        assertEquals("INVALID_PARAMETERS", missing.code)

        val unexpected = assertThrows(NexoControlException::class.java) {
            NexoControlSchema.validate(
                schema,
                JSONObject().put("enabled", true).put("mode", "safe").put("extra", true),
            )
        }
        assertEquals("INVALID_PARAMETERS", unexpected.code)
    }

    @Test
    fun rejectsInvalidTypeAndEnumValue() {
        assertThrows(NexoControlException::class.java) {
            NexoControlSchema.validate(schema, JSONObject().put("enabled", "yes").put("mode", "safe"))
        }
        assertThrows(NexoControlException::class.java) {
            NexoControlSchema.validate(schema, JSONObject().put("enabled", true).put("mode", "unknown"))
        }
        assertThrows(NexoControlException::class.java) {
            NexoControlSchema.validate(
                schema,
                JSONObject().put("enabled", true).put("mode", "safe").put("tools", JSONArray(listOf(1))),
            )
        }
    }
}
