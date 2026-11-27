package io.github.zhh_lgtm.nexo.approval

import io.github.zhh_lgtm.nexo.toolpermissions.AgentToolPolicy
import kotlinx.serialization.ExperimentalSerializationApi
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ApprovalBoundaryTest {
    @Test fun refusalAndRevocationBothPreventIndependentApproval() {
        for (evidence in listOf(ApprovalEvidence(5, 1, 200, false, false), ApprovalEvidence(5, 0, 200, true, false))) {
            val result = ApprovalReviewRouter.review(AgentPermissionMode.SMART_APPROVAL, "task", true,
                { error("Must not prepare an independent review") }, JSONObject(), { evidence },
                { error("Prior refusal or revocation must win") })
            assertEquals("ask_user", result.decision)
        }
    }

    @Test fun noReviewerFallsBackToTheUserAndVerifiedEvidenceRetainsExpiry() {
        val result = ApprovalReviewRouter.review(AgentPermissionMode.SMART_APPROVAL, "task", true,
            ::JSONObject, JSONObject(), { null }, null)
        assertEquals("ask_user", result.decision)
        val reviewed = ApprovalReviewRouter.review(AgentPermissionMode.SMART_APPROVAL, "task", true,
            ::JSONObject, JSONObject(), { ApprovalEvidence(3, 0, 200, false, true) }) {
            assertEquals(3, it.getJSONObject("user_preference_evidence").getInt("matching_approvals"))
            ApprovalReview("allow", "independent")
        }
        assertEquals(200L, reviewed.evidenceExpiresAt)
        assertTrue(reviewed.usesLearnedPreference)
    }

    @Test fun restrictionObservedDuringRunCanBeRestoredWithoutRelyingOnCurrentMode() {
        val full = AgentPermissionMode.FULL_ACCESS
        val manual = AgentPermissionMode.MANUAL_APPROVAL
        val run = RunPolicySnapshot("run", 12, 1, full, AgentToolPolicy.UNRESTRICTED)
        var persisted = JSONObject()
        run.persistRestriction = { persisted = run.toJson() }
        assertEquals(manual, run.effectiveMode(AgentPermissionState(manual, 2, 0, 0)))
        val restored = RunPolicySnapshot("restored", 12, 1, full, AgentToolPolicy.UNRESTRICTED,
            AgentPermissionMode.fromWireValue(persisted.getString("effective_mode")))
        assertEquals(manual, restored.effectiveMode(AgentPermissionState(full, 3, 0, 0)))
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test fun activeRunCannotRecoverAuthorityFromLaterGlobalRelaxation() {
        val full = AgentPermissionMode.FULL_ACCESS
        val manual = AgentPermissionMode.MANUAL_APPROVAL
        val run = RunPolicySnapshot("run", 12, 1, full, AgentToolPolicy(listOf("notes_*")))
        assertEquals(manual, run.effectiveMode(AgentPermissionState(full, 3, 0, 2)))
        assertEquals(manual, run.effectiveMode(AgentPermissionState(full, 3, 0, 0)))
        run.restrictTools(AgentToolPolicy(listOf("notes_read")))
        run.restrictTools(AgentToolPolicy.UNRESTRICTED)
        assertTrue(run.toolPolicy.isAllowed("notes_read"))
        assertFalse(run.toolPolicy.isAllowed("notes_write"))
        assertEquals("full_access", run.toJson().getString("mode"))
        assertEquals("io.github.mangi.nexo.data.model.AgentPermissionMode", AgentPermissionMode.serializer().descriptor.serialName)
    }
}
