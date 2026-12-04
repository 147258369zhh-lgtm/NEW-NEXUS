package io.github.mangi.nexo.ui.screens.tasks

import io.github.mangi.nexo.fork.tasks.AutomationCondition
import io.github.mangi.nexo.fork.tasks.AutomationSpec
import io.github.mangi.nexo.fork.tasks.WorkflowFailure
import io.github.mangi.nexo.fork.tasks.WorkflowLoopMode
import io.github.mangi.nexo.fork.tasks.WorkflowStep
import io.github.mangi.nexo.fork.tasks.WorkflowStepKind
import io.github.zhh_lgtm.nexo.ui.automation.StepAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AutomationWorkflowStepAdapterTest {
    @Test fun changingOnlyTheActionKeepsHiddenFieldsAndOriginalStepId() {
        val existing = WorkflowStep("verify", WorkflowStepKind.SKILL, "verify document", "details", "local", "reviewer",
            waitSeconds = 35, conditions = AutomationCondition(network = true, minimumBattery = 35),
            skipOnFalse = 2, repeats = 3, retries = 1, timeoutSeconds = 80, failure = WorkflowFailure.CONTINUE,
            loopMode = WorkflowLoopMode.UNTIL)
        val draft = existing.toEditorDraft()
        assertEquals(existing, existing.withEditorDraft(draft))
        for (action in StepAction.entries) {
            assertEquals(existing.copy(kind = WorkflowStepKind.valueOf(action.name)), existing.withEditorDraft(draft.copy(kind = action)))
        }
    }

    @Test fun selectingConditionDoesNotSilentlyCoerceAnInvalidLoopOnSave() {
        val source = WorkflowStep("step", WorkflowStepKind.AGENT, "check", loopMode = WorkflowLoopMode.WHILE)
        val edited = source.withEditorDraft(source.toEditorDraft().copy(kind = StepAction.CONDITION))
        assertEquals(WorkflowLoopMode.WHILE, edited.loopMode)
        assertThrows(IllegalArgumentException::class.java) { AutomationSpec(listOf(edited)).validate() }
    }
}
