package io.github.zhh_lgtm.nexo.kernel.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillEvolutionContractsTest {

    @Test
    fun triggerKindAllowsOnlyErrorRecoveryAndExplicitUserCorrection() {
        assertFalse(SkillEvolutionTriggerKind.NONE.allowsEvolution)
        assertTrue(SkillEvolutionTriggerKind.RECOVERED_AFTER_ERROR.allowsEvolution)
        assertTrue(SkillEvolutionTriggerKind.EXPLICIT_USER_CORRECTION.allowsEvolution)
        assertEquals(
            SkillEvolutionTriggerKind.RECOVERED_AFTER_ERROR,
            SkillEvolutionTriggerKind.fromWireValue("recovered_after_error"),
        )
        assertEquals(SkillEvolutionTriggerKind.NONE, SkillEvolutionTriggerKind.fromWireValue("unknown"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun recoveredAfterErrorRequiresErrorCodes() {
        SkillEvolutionEvidence(
            runId = "run-1",
            skillId = "skill.pdf",
            triggerKind = SkillEvolutionTriggerKind.RECOVERED_AFTER_ERROR,
            errorCodes = emptyList(),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun explicitUserCorrectionRequiresExcerpt() {
        SkillEvolutionEvidence(
            runId = "run-2",
            skillId = "skill.pdf",
            triggerKind = SkillEvolutionTriggerKind.EXPLICIT_USER_CORRECTION,
            correctionExcerpt = "   ",
        )
    }

    @Test
    fun diffDraftValidatesHunksAndRejectsNoOpOrNoneTrigger() {
        val evidence = SkillEvolutionEvidence(
            runId = "run-3",
            skillId = "skill.pdf",
            triggerKind = SkillEvolutionTriggerKind.RECOVERED_AFTER_ERROR,
            errorCodes = listOf("STALE_CONTENT"),
            verifiedTools = listOf("read_file", "run_terminal"),
            timestampMs = 1_700_000_000_000L,
        )
        val hunk = SkillDiffHunk(
            oldStart = 1,
            oldCount = 1,
            newStart = 1,
            newCount = 2,
            lines = listOf(
                SkillDiffLine(DiffLineKind.REMOVED, oldLineNumber = 1, text = "Step 1: run old"),
                SkillDiffLine(DiffLineKind.ADDED, newLineNumber = 1, text = "Step 1: verify file first"),
                SkillDiffLine(DiffLineKind.ADDED, newLineNumber = 2, text = "Step 2: run new"),
            ),
        )
        assertEquals("@@ -1,1 +1,2 @@", hunk.header)

        val draft = SkillEvolutionDiffDraft(
            draftId = "draft-1",
            skillId = "skill.pdf",
            baseVersion = 1,
            title = "PDF Inspector",
            evidence = evidence,
            oldBody = "Step 1: run old",
            proposedBody = "Step 1: verify file first\nStep 2: run new",
            hunks = listOf(hunk),
            addedLines = 2,
            removedLines = 1,
            summary = "Add stale-content check",
            createdAtMs = 1_700_000_000_100L,
        )
        assertEquals(SkillEvolutionDraftStatus.PENDING, draft.status)
    }

    @Test(expected = IllegalArgumentException::class)
    fun diffDraftRejectsNoneTrigger() {
        val evidence = SkillEvolutionEvidence(
            runId = "run-smooth",
            skillId = "skill.pdf",
            triggerKind = SkillEvolutionTriggerKind.NONE,
        )
        SkillEvolutionDiffDraft(
            draftId = "draft-bad",
            skillId = "skill.pdf",
            baseVersion = 1,
            title = "PDF Inspector",
            evidence = evidence,
            oldBody = "a",
            proposedBody = "b",
            hunks = listOf(SkillDiffHunk(1, 1, 1, 1, listOf(SkillDiffLine(DiffLineKind.ADDED, null, 1, "b")))),
            addedLines = 1,
            removedLines = 0,
            summary = "Speculative change",
            createdAtMs = 1L,
        )
    }

    @Test
    fun immutableVersionRequiresValidSha256AndParentOrdering() {
        val sha = "a".repeat(64)
        val v2 = SkillImmutableVersion(
            skillId = "skill.pdf",
            version = 2,
            title = "PDF Inspector",
            body = "Updated body",
            tools = listOf("run_terminal"),
            contentSha256 = sha,
            parentVersion = 1,
            triggerKind = SkillEvolutionTriggerKind.EXPLICIT_USER_CORRECTION,
            evidenceRunId = "run-5",
            createdAtMs = 1_700_000_000_200L,
        )
        assertEquals(2, v2.version)
        assertEquals(1, v2.parentVersion)
    }

    @Test(expected = IllegalArgumentException::class)
    fun immutableVersionRejectsMalformedSha256() {
        SkillImmutableVersion(
            skillId = "skill.pdf",
            version = 1,
            title = "PDF Inspector",
            body = "Body",
            contentSha256 = "not-a-sha256",
            createdAtMs = 1L,
        )
    }
}
