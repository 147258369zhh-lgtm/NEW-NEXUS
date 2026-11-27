package io.github.mangi.nexo.agent.model

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LiteRtLmJniException
import com.google.ai.edge.litertlm.SpeculativeDecodingConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingMode
import com.google.ai.edge.litertlm.SpeculativeDecodingMode.ADAPTIVE
import com.google.ai.edge.litertlm.SpeculativeDecodingMode.OFF
import java.util.concurrent.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LiteRtLmSpeculationPolicyTest {
    @Test
    fun `only GPU engines without a vision executor and with positive metadata opt in`() {
        assertEquals(ADAPTIVE, engineMode(Backend.GPU()) { true })
        assertEquals(OFF, engineMode(Backend.GPU()) { false })
        assertEquals(OFF, engineMode(Backend.CPU()) { error("must not probe CPU") })
        assertEquals(OFF, engineMode(Backend.NPU("unused")) { error("must not probe NPU") })
        assertEquals(OFF, engineMode(Backend.GPU(), Backend.GPU()) { error("must not probe vision") })
    }

    @Test
    fun `JNI model metadata failure leaves plain inference available`() {
        assertEquals(OFF, engineMode(Backend.GPU()) { throw LiteRtLmJniException("unknown bundle") })
    }

    @Test
    fun `plain conversational text alone is eligible`() {
        val tools = JSONArray()
        val text = JSONArray("""[{"role":"user","content":"hello"}]""")
        val textParts = JSONArray("""[{"role":"user","content":[{"type":"input_text","text":"hello"}]}]""")
        assertTrue(LiteRtLmSpeculationPolicy.isPlainTextChat(true, tools, text))
        assertTrue(LiteRtLmSpeculationPolicy.isPlainTextChat(true, tools, textParts))
        assertFalse(LiteRtLmSpeculationPolicy.isPlainTextChat(false, tools, text))
        assertFalse(LiteRtLmSpeculationPolicy.isPlainTextChat(true, JSONArray().put(JSONObject()), text))
        for (history in listOf(
            """[{"role":"tool","content":"result"},{"role":"user","content":"continue"}]""",
            """[{"role":"assistant","content":"call","tool_calls":[{}]},{"role":"user","content":"continue"}]""",
            """[{"role":"user","content":[{"type":"image_url","image_url":{"url":"image"}}]}]""",
            """[{"role":"user","content":[{"type":"input_audio"}]}]""",
            """[{"role":"user","content":[null]}]""",
        )) {
            assertFalse(history, LiteRtLmSpeculationPolicy.isPlainTextChat(true, tools, JSONArray(history)))
        }
    }

    @Test
    fun `per conversation override keeps ineligible paths off even on a capable engine`() {
        val mode = LiteRtLmSpeculationPolicy::conversationMode
        assertEquals(ADAPTIVE, mode(ADAPTIVE, true, false, false))
        assertEquals(OFF, mode(ADAPTIVE, false, false, false))
        assertEquals(OFF, mode(ADAPTIVE, true, true, false))
        assertEquals(OFF, mode(ADAPTIVE, true, false, true))
        assertEquals(OFF, mode(OFF, true, false, false))
    }

    @Test
    fun `managed JNI creation failure retries once with the same backend and mode off`() {
        val called = mutableListOf<SpeculativeDecodingMode>()
        val gpu = Backend.GPU()
        val (config, mode) = LiteRtLmSpeculationPolicy.createWithFallback(ADAPTIVE) {
            called += it
            if (it == ADAPTIVE) throw LiteRtLmJniException("rejected drafter")
            EngineConfig("model.litertlm", gpu, speculativeDecodingConfig = SpeculativeDecodingConfig(it))
        }
        assertEquals(listOf(ADAPTIVE, OFF), called)
        assertSame(gpu, config.backend)
        assertEquals(OFF, config.speculativeDecodingConfig?.mode)
        assertEquals(OFF, mode)
    }

    @Test
    fun `successful creation retains the requested mode without a retry`() {
        val called = mutableListOf<SpeculativeDecodingMode>()
        val (result, mode) = LiteRtLmSpeculationPolicy.createWithFallback(ADAPTIVE) {
            called += it
            "loaded"
        }
        assertEquals(listOf(ADAPTIVE), called)
        assertEquals("loaded", result)
        assertEquals(ADAPTIVE, mode)
    }

    @Test
    fun `does not retry cancellation programming errors or already plain creation`() {
        for ((mode, failure) in listOf(
            ADAPTIVE to CancellationException(),
            ADAPTIVE to IllegalStateException(),
            OFF to LiteRtLmJniException("plain failed"),
        )) {
            val called = mutableListOf<SpeculativeDecodingMode>()
            val actual = assertThrows(failure.javaClass) {
                LiteRtLmSpeculationPolicy.createWithFallback<Unit>(mode) {
                    called += it
                    throw failure
                }
            }
            assertSame(failure, actual)
            assertEquals(listOf(mode), called)
        }
    }

    @Test
    fun `keeps the plain error and the initial JNI cause when both creations fail`() {
        val speculative = LiteRtLmJniException("speculative failed")
        val plain = LiteRtLmJniException("plain failed")
        val actual = assertThrows(LiteRtLmJniException::class.java) {
            LiteRtLmSpeculationPolicy.createWithFallback<Unit>(ADAPTIVE) {
                throw if (it == ADAPTIVE) speculative else plain
            }
        }
        assertSame(plain, actual)
        assertEquals(listOf(speculative), actual.suppressed.toList())
    }

    private fun engineMode(backend: Backend, vision: Backend? = null, probe: () -> Boolean) =
        LiteRtLmSpeculationPolicy.engineMode(backend, vision, probe)
}
