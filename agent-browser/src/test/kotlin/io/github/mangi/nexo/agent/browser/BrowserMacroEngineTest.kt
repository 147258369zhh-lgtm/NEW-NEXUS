package io.github.mangi.nexo.agent.browser

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BrowserMacroEngineTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newEngine(now: () -> Long = { 1_700_000_000_000L }): Pair<File, BrowserMacroEngine> {
        val file = File(tempFolder.root, "browser_macros.json")
        return file to BrowserMacroEngine(BrowserMacroStore(file), clock = now)
    }

    @Test
    fun recordPersistListReplayAndDeleteMacroRoundTrip() {
        val (file, engine) = newEngine()
        val start = engine.startRecording("daily_report", "Fetch dashboard summary")
        assertTrue(start.getBoolean("recording"))
        assertTrue(engine.isRecording())

        assertTrue(
            engine.recordStepFromAction(
                "navigate",
                JSONObject().put("url", "https://example.com/dashboard"),
                JSONObject().put("ok", true).put("url", "https://example.com/dashboard"),
            ),
        )
        assertTrue(
            engine.recordStepFromAction(
                "click",
                JSONObject().put("ref", "e4"),
                JSONObject().put("ok", true).put(
                    "matched_element",
                    JSONObject()
                        .put("selector", "#refresh-btn")
                        .put("tag", "button")
                        .put("text", "Refresh Now")
                        .put("aria_label", "Refresh dashboard"),
                ),
            ),
        )
        assertTrue(
            engine.recordStepFromAction(
                "get_text",
                JSONObject().put("selector", "#summary"),
                JSONObject().put("ok", true).put("selector_used", "#summary").put("text", "OK"),
            ),
        )

        val stopped = engine.stopRecording(save = true)
        assertFalse(stopped.getBoolean("recording"))
        assertTrue(stopped.getBoolean("saved"))
        assertTrue("Macro JSON must persist to disk", file.isFile)

        // Reload in a fresh engine instance to verify atomic JSON persistence.
        val reloaded = BrowserMacroEngine(BrowserMacroStore(file))
        val listed = reloaded.listMacros()
        assertEquals(1, listed.size)
        assertEquals("daily_report", listed.first().name)
        assertEquals(3, listed.first().steps.size)
        assertEquals("extract", listed.first().steps[2].action)

        val log = mutableListOf<String>()
        val outcome = reloaded.replay(
            "daily_report",
            object : BrowserMacroStepExecutor {
                override fun navigate(url: String, timeoutMs: Long?): JSONObject {
                    log += "nav:$url"
                    return JSONObject().put("ok", true).put("url", url)
                }

                override fun runStep(step: BrowserMacroStep, resolvedSelector: String?): JSONObject {
                    log += "${step.action}:$resolvedSelector"
                    return JSONObject().put("ok", true).put("text", "Metric=42")
                }

                override fun findFallbackSelector(signature: BrowserElementSignature): String? = null
            },
        )
        assertTrue(outcome.ok)
        assertEquals(3, outcome.executedSteps)
        assertEquals(0, outcome.healedSteps)
        assertEquals(0, outcome.toJson().getInt("llm_tokens_used"))
        assertEquals(listOf("nav:https://example.com/dashboard", "click:#refresh-btn", "extract:#summary"), log)
        assertEquals(1, outcome.extractedOutputs.size)
        assertEquals("Metric=42", outcome.extractedOutputs.first().getString("text"))

        assertTrue(reloaded.deleteMacro("daily_report"))
        assertNull(reloaded.getMacro("daily_report"))
        assertFalse(reloaded.deleteMacro("daily_report"))
    }

    @Test
    fun selfHealsDriftedPrimarySelectorUsingFallbackSignatureAndPersistsUpdatedSelector() {
        val (file, engine) = newEngine()
        engine.saveMacro(
            BrowserMacro(
                name = "checkout_submit",
                steps = listOf(
                    BrowserMacroStep(
                        action = "click",
                        selector = "#old-submit-v1",
                        fallbackSignature = BrowserElementSignature(
                            textHint = "Submit Report",
                            ariaLabel = "Submit daily report",
                            role = "button",
                            tag = "button",
                        ),
                    ),
                ),
                createdAtMs = 1_000L,
                updatedAtMs = 1_000L,
            ),
        )

        var healLookups = 0
        val executor = object : BrowserMacroStepExecutor {
            override fun navigate(url: String, timeoutMs: Long?) = JSONObject().put("ok", true)

            override fun runStep(step: BrowserMacroStep, resolvedSelector: String?): JSONObject {
                if (resolvedSelector == "#old-submit-v1") {
                    throw BrowserSessionFailure("SCRIPT_FAILED", "TARGET_NOT_FOUND")
                }
                if (resolvedSelector == "button[data-testid='submit-v2']") {
                    return JSONObject().put("ok", true).put("clicked", true)
                }
                throw BrowserSessionFailure("SCRIPT_FAILED", "TARGET_NOT_FOUND")
            }

            override fun findFallbackSelector(signature: BrowserElementSignature): String? {
                healLookups++
                assertEquals("Submit Report", signature.textHint)
                assertEquals("Submit daily report", signature.ariaLabel)
                return "button[data-testid='submit-v2']"
            }
        }

        val firstRun = engine.replay("checkout_submit", executor)
        assertTrue(firstRun.ok)
        assertEquals(1, firstRun.healedSteps)
        assertEquals(1, healLookups)

        // Reload from disk and confirm the healed selector was persisted and hits directly on next run.
        val reloaded = BrowserMacroEngine(BrowserMacroStore(file))
        val healedMacro = reloaded.getMacro("checkout_submit")
        assertNotNull(healedMacro)
        assertEquals("button[data-testid='submit-v2']", healedMacro!!.steps.first().selector)
        assertEquals(1, healedMacro.healCount)

        val secondRun = reloaded.replay("checkout_submit", executor)
        assertTrue(secondRun.ok)
        assertEquals(0, secondRun.healedSteps)
        assertEquals(1, healLookups)
    }

    @Test
    fun selfHealingDomScriptWrapsCleanlyWithoutForbiddenTextApisAndRejectsBadMacroNames() {
        val wrapped = BrowserDomScripts.wrap(
            BrowserMacroEngine.buildSelfHealingSelectorScript(
                BrowserElementSignature(
                    textHint = "Confirm",
                    ariaLabel = "Confirm order",
                    role = "button",
                    tag = "button",
                    nameAttr = "confirm_btn",
                ),
            ),
        )
        assertTrue(wrapped.contains("pierceQuerySelectorAll"))
        assertTrue(wrapped.contains("visibleText("))
        assertTrue(wrapped.contains("aria-label"))
        assertTrue(wrapped.contains("selectorFor(best)"))
        assertFalse("Must never reference innerText", wrapped.contains("innerText"))
        assertFalse("Must never reference textContent", wrapped.contains("textContent"))

        val (_, engine) = newEngine()
        listOf("", "   ", "../escape", "has space", "a/b").forEach { bad ->
            val err = assertThrows(BrowserSessionFailure::class.java) {
                engine.startRecording(bad)
            }
            assertEquals("INVALID_ARGUMENT", err.code)
        }
    }
}
