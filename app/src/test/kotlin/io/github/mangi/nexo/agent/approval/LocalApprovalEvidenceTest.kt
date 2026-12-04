package io.github.mangi.nexo.agent.approval

import android.app.Application
import io.github.mangi.nexo.agent.model.ProviderResponse
import io.github.mangi.nexo.agent.runtime.DeviceExecutionChannel
import io.github.mangi.nexo.agent.runtime.DeviceExecutionStage
import io.github.mangi.nexo.agent.runtime.DeviceExecutionTrace
import io.github.zhh_lgtm.nexo.approval.ApprovalReviewCause
import io.github.zhh_lgtm.nexo.kernel.api.EffectClass
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class LocalApprovalEvidenceTest {
    @Test fun localApprovalClearsOnlyItsExactBlockAndDoesNotRecoverOldEvidence() {
        val context = RuntimeEnvironment.getApplication()
        val store = ApprovalLearningStore(context)
        val scope = ActionScope("write_file", "native-android", "schema", EffectClass.REVERSIBLE_WRITE,
            "project", "file-one-arguments", true)
        val other = scope.copy(argumentsDigest = "file-two-arguments")
        repeat(3) { store.recordLocalUserDecision(scope, true, "run", "previous-$it") }
        store.recordLocalUserDecision(scope, false, "run", "first-denial")
        store.recordLocalUserDecision(other, false, "run", "other-denial")
        assertEquals(1, store.matching(scope)?.refusals)
        assertEquals(0, store.matching(scope)?.approvals)

        store.recordLocalUserDecision(scope, true, "run", "new-approval")
        assertEquals(0, store.matching(scope)?.refusals)
        assertEquals(1, store.matching(scope)?.approvals)
        assertFalse(store.matching(scope)?.isCandidate ?: true)
        assertEquals(1, store.matching(other)?.refusals)

        val denial = ApprovalAuditJournal.get(context).records().single { it.optString("request_id") == "first-denial" }
        assertFalse(denial.getBoolean("approved"))

        assertTrue(store.revokeFromUi(scope.key))
        assertTrue(store.matching(scope)?.revoked ?: false)
        assertEquals(0, store.matching(scope)?.approvals)
    }

    @Test fun legacyAuditMigratesOnceAndAuditOnlyWritesDoNotInvalidatePreferences() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("nexo_execution_approval_v1", 0)
        val legacy = JSONArray((0..503).map { JSONObject().put("at", it) }).toString()
        assertTrue(prefs.edit().putString("audit", legacy).putInt("validity_days", 30).commit())
        val revision = ApprovalLearningStore.changes.value
        val store = ApprovalLearningStore(context)
        store.executionResult("run", "read_file", "digest", "success")
        assertFalse(prefs.contains("audit"))

        // Simulate a restart after the SQLite commit but before removing the legacy XML key.
        assertTrue(prefs.edit().putString("audit", legacy).commit())
        ApprovalAuditJournal.closeForRestore()
        ApprovalLearningStore(context).executionResult("next", "read_file", "digest", "success")
        val rows = ApprovalAuditJournal.get(context).records()
        assertEquals(500, rows.size)
        assertEquals(6, rows.first().getInt("at"))
        assertEquals(listOf("run", "next"), rows.takeLast(2).map { it.getString("run_id") })
        assertFalse(prefs.contains("audit"))
        assertEquals(30, store.validityDays())
        assertEquals(revision, ApprovalLearningStore.changes.value)
    }

    @Test fun restoreNeverActivatesAuditFromEitherStorage() {
        val context = RuntimeEnvironment.getApplication()
        val store = ApprovalLearningStore(context)
        store.executionResult("old", "read_file", "digest", "success")
        val prefs = context.getSharedPreferences("nexo_execution_approval_v1", 0)
        assertTrue(prefs.edit().putString("audit", """[{"type":"grant_consumed","run_id":"imported"}]""").commit())
        store.restoreEvidence(ApprovalPreferenceBackup(exportedAt = 1), clearRuntimeState = true)
        val rows = ApprovalAuditJournal.get(context).records()
        assertEquals(listOf("evidence_restored_pending_review"), rows.map { it.getString("type") })
        assertFalse(prefs.contains("audit"))
        assertFalse(store.learningEnabled())
    }

    @Test fun toolDecisionAndExecutionRemainLinkedAfterReopeningJournal() {
        val context = RuntimeEnvironment.getApplication()
        val store = ApprovalLearningStore(context)
        val scope = ActionScope("read_file", "native-android", "schema", EffectClass.READ,
            "project", "arguments-digest", false)
        store.auditDecision(scope, "run", "ask_user", "manual_approval", callId = "provider-call")
        store.recordLocalUserDecision(scope, true, "run", "fixture-approval", callId = "provider-call")
        store.consumeSingleActionGrant(scope, "run", "local_user", System.currentTimeMillis() + 60_000L,
            callId = "provider-call")
        store.executionResult("run", scope.tool, scope.argumentsDigest, "returned",
            "provider-call", "native-android", setOf("fixture.plugin"), listOf(
                DeviceExecutionTrace.Observation(DeviceExecutionChannel.ACCESSIBILITY, DeviceExecutionStage.REPLY_RECEIVED),
                DeviceExecutionTrace.Observation(DeviceExecutionChannel.ROOT, DeviceExecutionStage.ROOT_VERIFIED),
            ))
        store.executionResult("run", scope.tool, "other-digest", "not_dispatched", callId = "different-call")

        ApprovalAuditJournal.closeForRestore()
        val (decision, approval, grant, executed, denied) = ApprovalAuditJournal.get(context).records()
        assertEquals(1, listOf(decision, approval, grant, executed).map { it.getString("call_ref") }.distinct().size)
        assertNotEquals(decision.getString("call_ref"), denied.getString("call_ref"))
        assertEquals("native-android", executed.getString("handler_host"))
        assertEquals("handler_handoff", executed.getString("dispatch_state"))
        assertEquals("fixture.plugin", executed.getJSONArray("source_plugin_ids").getString(0))
        val channels = executed.getJSONArray("device_execution")
        assertEquals("accessibility", channels.getJSONObject(0).getString("channel"))
        assertEquals("reply_received", channels.getJSONObject(0).getString("stage"))
        assertEquals("root", channels.getJSONObject(1).getString("channel"))
        assertEquals("root_verified", channels.getJSONObject(1).getString("stage"))
        assertEquals("not_dispatched", denied.getString("dispatch_state"))
        assertFalse(denied.has("handler_host"))
        assertFalse(denied.has("device_execution"))
        assertFalse(executed.toString().contains("provider-call"))
    }

    @Test fun reviewerRejectsInvalidAndIncompleteProviderResponsesWithDistinctCauses() {
        fun parse(stop: String, text: String) = IndependentApprovalReviewer.parse(
            ProviderResponse(JSONObject().put("finish_reason", stop).put("content", text)))
        assertEquals(ApprovalReviewCause.INVALID_RESPONSE, parse("stop", "not json").cause)
        assertEquals(ApprovalReviewCause.FILTERED_RESPONSE, parse("content_filter", "").cause)
        assertEquals(ApprovalReviewCause.INCOMPLETE_RESPONSE, parse("length", "").cause)
        val unsure = parse("stop", """{"decision":"ask_user","reason":"unclear"}""")
        assertEquals("ask_user", unsure.decision)
        assertEquals(ApprovalReviewCause.UNCERTAIN, unsure.cause)
        assertEquals("allow", parse("stop", """{"decision":"allow","reason":"review opinion"}""").decision)
    }

    @Test fun pluginPageDraftAndToolResultStayLinkedAcrossAuditReopen() {
        val context = RuntimeEnvironment.getApplication()
        val requestId = PluginChatAudit.begin(context, "fixture.plugin", "1.0.0")
        val other = PluginChatAudit.begin(context, "fixture.plugin", "1.0.0")
        PluginChatAudit.draftResult(context, requestId, "draft_saved")
        PluginChatAudit.draftResult(context, other, "draft_not_admitted")
        PluginChatAudit.linkRun(context, "run", setOf(requestId), "prompt")
        PluginChatAudit.linkRun(context, "resumed", setOf(requestId), "recovered_input")
        val store = ApprovalLearningStore(context)
        val scope = ActionScope("read_file", "native-android", "schema", EffectClass.READ,
            "project", "arguments-digest", false)
        store.auditDecision(scope, "run", "allow", "fixture", callId = "provider-call")
        store.executionResult("run", scope.tool, scope.argumentsDigest, "returned", "provider-call",
            "native-android", setOf("fixture.plugin"))

        ApprovalAuditJournal.forPluginBridge(context).close()
        ApprovalAuditJournal.closeForRestore()
        val bridgeRows = ApprovalAuditJournal.forPluginBridge(context).records()
        val request = bridgeRows.single { it.optString("request_id") == requestId &&
            it.optString("type") == "plugin_chat_requested" }
        assertEquals("fixture.plugin", request.getString("source_plugin_id"))
        assertEquals("draft_saved", bridgeRows.single { it.optString("request_id") == requestId &&
            it.optString("type") == "plugin_chat_draft_result" }.getString("outcome"))
        val links = bridgeRows.filter { it.optJSONArray("request_ids")?.optString(0) == requestId }
        assertEquals(listOf("run", "resumed"), links.map { it.getString("run_id") })
        assertFalse(bridgeRows.any { it.optJSONArray("request_ids")?.optString(0) == other })
        val toolRows = ApprovalAuditJournal.get(context).records().filter { it.getString("run_id") == links.first().getString("run_id") }
        assertEquals(listOf("decision", "execution_result"), toolRows.map { it.getString("type") })
        assertEquals(toolRows[0].getString("call_ref"), toolRows[1].getString("call_ref"))
    }
}
