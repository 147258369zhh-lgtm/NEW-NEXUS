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
import org.junit.Assert.assertTrue
import org.junit.Test

class NexoAppControlConfirmationQueueTest {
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
