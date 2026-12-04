package io.github.mangi.nexo.agent.control

import io.github.mangi.nexo.agent.runtime.AgentRunController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexoAppControlConfirmationQueueTest {
    @Test
    fun parentCorrectionClosesOldChildApprovalAndAllowsNewDelegation(): Unit = runBlocking {
        val info = NexoControlCapabilityInfo(id = "fixture.send", title = "发送", category = "fixture",
            summary = "发送测试结果", danger = NexoControlDanger.CONFIRM, parameters = JSONObject(), canRead = false)
        val parent = AgentRunController()
        val child = AgentRunController(parent)
        val calls = java.util.concurrent.atomic.AtomicInteger()
        suspend fun send(controller: AgentRunController) {
            if (NexoAppControlConfirmation.awaitApproval(info, JSONObject(), controller = controller)) calls.incrementAndGet()
        }
        val sending = async(Dispatchers.Default) {
            runCatching { send(child) }.exceptionOrNull()
        }
        try {
            val old = withTimeout(3_000) { NexoAppControlConfirmation.pending.filterNotNull().first() }
            assertTrue(parent.steer("先别发送，给我看一下"))
            assertFalse(NexoAppControlConfirmation.approve(old.id))
            val failure = withTimeout(3_000) { sending.await() }
            assertEquals("USER_UPDATED_TASK", (failure as NexoControlException).code)
            assertEquals(0, calls.get())
            assertTrue(parent.hasPendingSteering)
            assertFalse(parent.isCancelled)
            val createdWhilePending = AgentRunController(parent)
            parent.pollSteeringMessage()
            assertTrue(child.delegationOutdated)
            assertTrue(createdWhilePending.delegationOutdated)
            val fresh = AgentRunController(parent)
            val updated = async(Dispatchers.Default) { send(fresh) }
            val next = withTimeout(3_000) { NexoAppControlConfirmation.pending.filterNotNull().first { it.id != old.id } }
            assertTrue(NexoAppControlConfirmation.approve(next.id))
            withTimeout(3_000) { updated.await() }
            assertEquals(1, calls.get())
        } finally {
            child.cancel()
            NexoAppControlConfirmation.pending.value?.let { NexoAppControlConfirmation.cancel(it.id) }
        }
    }

    @Test
    fun parallelDangerousOperationsAreQueuedInsteadOfFailing(): Unit = runBlocking {
        val info = NexoControlCapabilityInfo(
            id = "fixture.danger", title = "危险操作", category = "fixture", summary = "测试审批队列",
            danger = NexoControlDanger.CONFIRM, parameters = JSONObject(), canRead = false,
        )
        val firstController = AgentRunController()
        val secondController = AgentRunController()
        val first = async(Dispatchers.Default) {
            NexoAppControlConfirmation.awaitApproval(
                info, JSONObject().put("effect", "HIGH_RISK").put("index", 1), controller = firstController,
            )
        }
        val firstRequest = withTimeout(2_000) { NexoAppControlConfirmation.pending.filterNotNull().first() }
        val second = async(Dispatchers.Default) {
            NexoAppControlConfirmation.awaitApproval(
                info, JSONObject().put("effect", "HIGH_RISK").put("index", 2), controller = secondController,
            )
        }
        withTimeout(2_000) {
            NexoAppControlConfirmation.pendingCount.first { it == 2 }
        }
        assertEquals(firstRequest.id, NexoAppControlConfirmation.pending.value?.id)
        assertTrue(NexoAppControlConfirmation.approve(firstRequest.id))
        assertEquals(true, first.await())

        val secondRequest = withTimeout(2_000) {
            NexoAppControlConfirmation.pending.filterNotNull().first { it.id != firstRequest.id }
        }
        assertTrue(NexoAppControlConfirmation.cancel(secondRequest.id))
        assertEquals(false, second.await())
        withTimeout(2_000) { NexoAppControlConfirmation.pendingCount.first { it == 0 } }
        @Suppress("UNUSED_EXPRESSION")
        Unit
    }
}
