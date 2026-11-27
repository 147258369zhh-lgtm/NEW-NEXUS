package io.github.mangi.nexo.agent.approval

import android.app.Application
import io.github.mangi.nexo.agent.model.ProviderResponse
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

        val prefs = context.getSharedPreferences("nexo_execution_approval_v1", 0)
        val audit = JSONArray(prefs.getString("audit", "[]"))
        val denial = (0 until audit.length()).map(audit::getJSONObject)
            .single { it.optString("request_id") == "first-denial" }
        assertFalse(denial.getBoolean("approved"))

        assertTrue(store.revokeFromUi(scope.key))
        assertTrue(store.matching(scope)?.revoked ?: false)
        assertEquals(0, store.matching(scope)?.approvals)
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
}
