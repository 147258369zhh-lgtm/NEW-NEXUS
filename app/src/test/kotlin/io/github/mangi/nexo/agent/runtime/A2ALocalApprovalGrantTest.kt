package io.github.mangi.nexo.agent.runtime

import io.github.zhh_lgtm.nexo.kernel.api.EffectClass
import io.github.zhh_lgtm.nexo.kernel.api.HostId
import io.github.zhh_lgtm.nexo.kernel.api.RunId
import io.github.zhh_lgtm.nexo.kernel.api.RunMode
import io.github.zhh_lgtm.nexo.kernel.api.RunRequest
import io.github.zhh_lgtm.nexo.kernel.api.RunSource
import io.github.mangi.nexo.agent.capability.A2AToolCallIdentity
import io.github.mangi.nexo.agent.control.NexoAppControlConfirmation
import io.github.mangi.nexo.agent.control.NexoControlCapabilityInfo
import io.github.mangi.nexo.agent.control.NexoControlDanger
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class A2ALocalApprovalGrantTest {
    @Test
    fun exactToolAndEffectAreConsumedOnce() {
        val controller = controller(RunSource.A2A_INBOUND)
        controller.bindLocalA2AApproval(grant(), expectedTaskId = TASK_ID, expectedContinuationCount = 2)

        val first = controller.beginApproval("write_file", EffectClass.REVERSIBLE_WRITE, argumentsDigest)
        assertTrue(first.isPreapproved)

        val second = runCatching {
            controller.beginApproval("write_file", EffectClass.REVERSIBLE_WRITE, argumentsDigest)
        }.exceptionOrNull()
        assertTrue(second is AgentRunPauseException)
    }

    @Test
    fun mismatchedTaskCountEffectAndFingerprintsFailClosed() {
        val cases = listOf(
            Case(grant(), "other-task", 2, "write_file", EffectClass.REVERSIBLE_WRITE),
            Case(grant(), TASK_ID, 1, "write_file", EffectClass.REVERSIBLE_WRITE),
            Case(grant(), TASK_ID, 2, "write_file", EffectClass.GUI_ACTION),
            Case(grant(currentFingerprint = ""), TASK_ID, 2, "write_file", EffectClass.REVERSIBLE_WRITE),
            Case(
                grant(allowedEffects = setOf("write_file=REVERSIBLE_WRITE", "terminal=HIGH_RISK")),
                TASK_ID,
                2,
                "terminal",
                EffectClass.HIGH_RISK,
            ),
        )
        cases.forEach { case ->
            val controller = controller(RunSource.A2A_INBOUND)
            controller.bindLocalA2AApproval(
                case.grant,
                expectedTaskId = case.taskId,
                expectedContinuationCount = case.count,
            )
            val failure = runCatching {
                controller.beginApproval(case.tool, case.effect, argumentsDigest)
            }.exceptionOrNull()
            assertTrue(failure is AgentRunPauseException)
            assertFalse(controller.waitingForApproval)
        }
    }

    @Test
    fun nonA2ARunCannotUseAnInboundGrant() {
        val controller = controller(RunSource.CHAT)
        controller.bindLocalA2AApproval(grant(), expectedTaskId = TASK_ID, expectedContinuationCount = 2)

        val wait = controller.beginApproval("write_file", EffectClass.REVERSIBLE_WRITE, argumentsDigest)

        assertFalse(wait.isPreapproved)
        assertTrue(controller.waitingForApproval)
        wait.resolve(RunApprovalPhase.REJECTED)
    }

    @Test
    fun confirmationCapabilityIdIsNormalizedToTheGrantedTool() = runBlocking {
        val controller = controller(RunSource.A2A_INBOUND)
        controller.bindLocalA2AApproval(grant(), expectedTaskId = TASK_ID, expectedContinuationCount = 2)

        assertTrue(
            NexoAppControlConfirmation.awaitApproval(
                info = confirmation("runtime_tool:write_file"),
                parameters = JSONObject(),
                effect = EffectClass.REVERSIBLE_WRITE,
                controller = controller,
            ),
        )
        assertNull(NexoAppControlConfirmation.pending.value)
        assertFalse(controller.waitingForApproval)

        val outsideGrant = runCatching {
            NexoAppControlConfirmation.awaitApproval(
                info = confirmation("runtime_tool:edit_file"),
                parameters = JSONObject(),
                effect = EffectClass.REVERSIBLE_WRITE,
                controller = controller,
            )
        }.exceptionOrNull()
        assertTrue(outsideGrant is AgentRunPauseException)
        assertNull(NexoAppControlConfirmation.pending.value)
    }

    private fun confirmation(capabilityId: String) = NexoControlCapabilityInfo(
        id = capabilityId,
        title = "confirmation fixture",
        category = "agent_runtime",
        summary = "confirmation fixture",
        danger = NexoControlDanger.CONFIRM,
        parameters = JSONObject(),
        canRead = false,
    )

    private fun controller(source: RunSource): AgentRunController = AgentRunController().apply {
        bindRecoverySurface(source)
        bindExecutionIdentity(
            RunRequest(RunId("canonical-run"), source, RunMode.A2A, HostId("test")),
        )
    }

    private fun grant(
        currentFingerprint: String = "current",
        allowedEffects: Set<String> = setOf(
            "write_file=REVERSIBLE_WRITE",
            "request_user_input=READ",
        ),
    ) = AgentRuntimeWire.A2ALocalApprovalGrant(
        taskId = TASK_ID,
        messageId = "continuation-message",
        continuationCount = 2,
        allowedTools = setOf("write_file", "request_user_input"),
        allowedToolEffects = allowedEffects,
        originalGrantFingerprint = "original",
        currentGrantFingerprint = currentFingerprint,
        pendingTool = "write_file",
        pendingEffect = EffectClass.REVERSIBLE_WRITE.name,
        pendingArgumentsDigest = argumentsDigest,
    )

    @Test
    fun differentArgumentsCannotConsumeTheApprovedCall() {
        val controller = controller(RunSource.A2A_INBOUND)
        controller.bindLocalA2AApproval(grant(), expectedTaskId = TASK_ID, expectedContinuationCount = 2)
        val other = A2AToolCallIdentity.canonicalArgumentsDigest(JSONObject().put("fixture", true))
        val failure = runCatching { controller.beginApproval("write_file", EffectClass.REVERSIBLE_WRITE, other) }.exceptionOrNull()
        assertTrue(failure is AgentRunPauseException)
        // A denied call pauses this Run; the model cannot continue on the same controller.
        val stopped = runCatching {
            controller.beginApproval("write_file", EffectClass.REVERSIBLE_WRITE, argumentsDigest)
        }.exceptionOrNull()
        assertTrue(stopped === failure)
    }

    private val argumentsDigest = A2AToolCallIdentity.canonicalArgumentsDigest(JSONObject())

    private companion object {
        const val TASK_ID = "peer-task"
    }

    private data class Case(
        val grant: AgentRuntimeWire.A2ALocalApprovalGrant,
        val taskId: String,
        val count: Int,
        val tool: String,
        val effect: EffectClass,
    )
}
