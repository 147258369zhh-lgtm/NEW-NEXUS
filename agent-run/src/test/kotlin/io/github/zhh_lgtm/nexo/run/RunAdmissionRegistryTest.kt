package io.github.zhh_lgtm.nexo.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RunAdmissionRegistryTest {
    private data class Run(val id: String, val conversation: String)
    private val runs = RunAdmissionRegistry(2, Run::id, Run::conversation)

    private fun admit(run: Run, replace: Boolean = false, create: () -> Run = { run }) = runs.admit(
        runId = run.id,
        conversationId = { run.conversation },
        sameCommand = { existing, conversation -> existing.conversation == conversation },
        mayReplace = { replace },
        onAccepted = { _, _ -> },
        create = create,
    )

    @Test fun goalEditBlocksOnlyItsConversationAndClosingTwiceCannotReleaseANewerEdit() {
        val active = Run("first", "A")
        assertTrue(admit(active) is RunAdmissionRegistry.Admission.Accepted)
        val first = runs.reserveGoalEdit("A") { it === active }
        assertSame(active, first.run)
        assertEquals(RunAdmissionRegistry.Rejection.GOAL_EDIT_IN_PROGRESS,
            (admit(active) { error("goal edit must be checked before duplicate attach") } as RunAdmissionRegistry.Admission.Rejected).reason)
        assertTrue(admit(Run("other", "B")) is RunAdmissionRegistry.Admission.Accepted)
        first.close()
        runs.reserveGoalEdit("A") { it === active }.use {
            first.close()
            assertThrows(IllegalStateException::class.java) { runs.reserveGoalEdit("A") { true } }
        }
        assertSame(active, (admit(active) { error("duplicate must not create") } as RunAdmissionRegistry.Admission.Duplicate).run)
    }

    @Test fun replacementKeepsPredecessorRegisteredAndOnlyItsOwnerCanFinishIt() {
        val first = Run("first", "A")
        val second = Run("second", "A")
        admit(first)
        val replacement = admit(second, replace = true) as RunAdmissionRegistry.Admission.Accepted
        assertEquals(listOf(first), replacement.predecessors)
        runs.reconcile { assertEquals(setOf("first", "second"), it) }
        assertNull(runs.finish("first", { it === first.copy() }) { error("not the registered owner") })
        assertSame(first, runs.finish("first", { it === first }) { assertFalse(runs.contains(it)) })
        assertEquals(listOf(second), runs.all())
    }
}
