package io.github.mangi.nexo.agent.model

import io.github.zhh_lgtm.nexo.approval.OtpPlaceholderVault
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentSensitiveTranscriptTest {
    @Test
    fun classifiesPrivateReadOnlyAndNormalToolsPerSection14() {
        // PRIVATE_READ_ONLY
        assertTrue(AgentSensitiveToolPolicy.isSensitive("wifi_credentials"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("read_sms_code"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("get_clipboard"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("search_clipboard_history"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("search_contacts"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("search_messages"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("search_call_history"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("recent_notifications"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("search_notification_history"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("search_bills"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("summarize_bills"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("search_personal_orders"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("get_current_location"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("get_current_context", """{"include_location":true}"""))

        // NORMAL (no longer over-broadly flagged as sensitive)
        assertFalse(AgentSensitiveToolPolicy.isSensitive("memory_get"))
        assertFalse(AgentSensitiveToolPolicy.isSensitive("memory_write"))
        assertFalse(AgentSensitiveToolPolicy.isSensitive("mcp_server_search_deadbeef"))
        assertFalse(AgentSensitiveToolPolicy.isSensitive("read_file"))
        assertFalse(AgentSensitiveToolPolicy.isSensitive("search_files"))
        assertFalse(AgentSensitiveToolPolicy.isSensitive("read_image"))
        assertFalse(AgentSensitiveToolPolicy.isSensitive("get_logcat"))
        assertFalse(AgentSensitiveToolPolicy.isSensitive("observe_screen"))
        assertFalse(AgentSensitiveToolPolicy.isSensitive("browser_use"))
        assertFalse(AgentSensitiveToolPolicy.isSensitive("get_flashlight"))
        assertFalse(AgentSensitiveToolPolicy.isSensitive("get_current_context"))
    }

    @Test
    fun sensitiveToolArgumentsResultsAndOtpDigitsAreRedactedBeforePersistence() {
        val callId = "call_sensitive"
        OtpPlaceholderVault.Default.registerDisplaySecret("transcript-run", "619428")
        try {
            val messages = JSONArray()
                .put(
                    JSONObject()
                        .put("role", "assistant")
                        .put("content", JSONObject.NULL)
                        .put(
                            "tool_calls",
                            JSONArray().put(
                                JSONObject()
                                    .put("id", callId)
                                    .put("type", "function")
                                    .put(
                                        "function",
                                        JSONObject()
                                            .put("name", "read_sms_code")
                                            .put("arguments", """{"max_age_minutes":5,"display_to_user":true}"""),
                                    ),
                            ),
                        ),
                )
                .put(
                    JSONObject()
                        .put("role", "tool")
                        .put("tool_call_id", callId)
                        .put("content", """{"ok":true,"code":"619428"}"""),
                )
                .put(
                    JSONObject()
                        .put("role", "assistant")
                        .put("content", "你的短信验证码是 619428"),
                )

            val encoded = AgentConversationCodec.transcript(
                messages = messages,
                startIndex = 0,
                sensitiveToolCallIds = setOf(callId),
            ).joinToString { it.content + it.toolCallsJson }

            assertFalse("Real OTP digits must never enter persisted transcript", encoded.contains("619428"))
            assertTrue(encoded.contains("redacted"))
            assertTrue(encoded.contains("未写入持久会话"))
            assertTrue(encoded.contains(OtpPlaceholderVault.REDACTED_OTP_TOKEN))
        } finally {
            OtpPlaceholderVault.Default.clearRun("transcript-run")
        }
    }
}
