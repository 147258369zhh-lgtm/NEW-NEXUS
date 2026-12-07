package io.github.zhh_lgtm.nexo.approval

import io.github.zhh_lgtm.nexo.kernel.api.HardRedLine
import io.github.zhh_lgtm.nexo.toolpermissions.AgentToolPolicy
import kotlinx.serialization.ExperimentalSerializationApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApprovalBoundaryTest {

    @Test
    fun refusalAndRevocationBothPreventAutomaticApproval() {
        for (evidence in listOf(
            ApprovalEvidence(5, 1, 200, false, false),
            ApprovalEvidence(5, 0, 200, true, false),
        )) {
            val result = ApprovalReviewRouter.review(
                mode = AgentPermissionMode.SMART_APPROVAL,
                scopeLearnable = true,
                matchingEvidence = { evidence },
                nowMs = 100L,
            )
            assertEquals("ask_user", result.decision)
            assertEquals(ApprovalReviewCause.PRIOR_BLOCK, result.cause)
            assertFalse(result.usesLearnedPreference)
        }
    }

    @Test
    fun deterministicLocalRouterAutoAllowsQualifiedPreferenceWithZeroLlmAndBlocksRedLines() {
        val noEvidence = ApprovalReviewRouter.review(
            mode = AgentPermissionMode.SMART_APPROVAL,
            scopeLearnable = true,
            matchingEvidence = { null },
            nowMs = 100L,
        )
        assertEquals("ask_user", noEvidence.decision)
        assertEquals(ApprovalReviewCause.NO_SCOPED_GRANT, noEvidence.cause)

        val qualified = ApprovalEvidence(approvals = 3, refusals = 0, expiresAt = 200L, revoked = false, isCandidate = true)
        val allowed = ApprovalReviewRouter.review(
            mode = AgentPermissionMode.SMART_APPROVAL,
            scopeLearnable = true,
            matchingEvidence = { qualified },
            nowMs = 100L,
        )
        assertEquals("allow", allowed.decision)
        assertEquals(200L, allowed.evidenceExpiresAt)
        assertTrue(allowed.usesLearnedPreference)
        assertEquals(ApprovalReviewCause.LEARNED_PREFERENCE, allowed.cause)

        // Expired evidence does not auto-allow.
        val expired = ApprovalReviewRouter.review(
            mode = AgentPermissionMode.SMART_APPROVAL,
            scopeLearnable = true,
            matchingEvidence = { qualified },
            nowMs = 200L,
        )
        assertEquals("ask_user", expired.decision)
        assertFalse(expired.usesLearnedPreference)

        // Hard red lines NEVER auto-allow even with qualified evidence or FULL_ACCESS.
        for (mode in AgentPermissionMode.entries) {
            val redLineBlocked = ApprovalReviewRouter.review(
                mode = mode,
                scopeLearnable = true,
                matchingEvidence = { qualified },
                redLine = HardRedLine.FINANCIAL_TRANSACTION,
                nowMs = 100L,
            )
            assertEquals("ask_user", redLineBlocked.decision)
            assertEquals(ApprovalReviewCause.HARD_RED_LINE, redLineBlocked.cause)
            assertFalse(redLineBlocked.usesLearnedPreference)
        }
    }

    @Test
    fun restrictionObservedDuringRunCanBeRestoredWithoutRelyingOnCurrentMode() {
        val full = AgentPermissionMode.FULL_ACCESS
        val manual = AgentPermissionMode.MANUAL_APPROVAL
        val run = RunPolicySnapshot("run", 12, 1, full, AgentToolPolicy.UNRESTRICTED)
        var persisted = org.json.JSONObject()
        run.persistRestriction = { persisted = run.toJson() }
        assertEquals(manual, run.effectiveMode(AgentPermissionState(manual, 2, 0, 0)))
        val restored = RunPolicySnapshot(
            "restored", 12, 1, full, AgentToolPolicy.UNRESTRICTED,
            AgentPermissionMode.fromWireValue(persisted.getString("effective_mode")),
        )
        assertEquals(manual, restored.effectiveMode(AgentPermissionState(full, 3, 0, 0)))
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun activeRunCannotRecoverAuthorityFromLaterGlobalRelaxation() {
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
