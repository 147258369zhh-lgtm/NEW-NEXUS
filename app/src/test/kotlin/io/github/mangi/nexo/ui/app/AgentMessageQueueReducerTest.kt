package io.github.mangi.nexo.ui.app

import io.github.mangi.nexo.agent.model.AgentFileReference
import io.github.mangi.nexo.agent.model.AgentFileReferenceKind
import io.github.mangi.nexo.ui.model.AgentChatUiState
import io.github.mangi.nexo.ui.model.PendingFileReferenceUi
import io.github.mangi.nexo.ui.model.PendingImageUi
import io.github.mangi.nexo.ui.model.QueuedMessageUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentMessageQueueReducerTest {

    @Test
    fun enqueueAppendsInOrderAndClearsCurrentDraft() {
        val image = PendingImageUi(id = "img-1", uri = "file:///1.jpg", dataUrl = "data:image/jpeg;base64,1", mimeType = "image/jpeg")
        val initial = baseState(
            isStreaming = true,
            input = "草稿",
            images = listOf(image),
        )

        val firstState = AgentMessageQueueReducer.enqueue(
            state = initial,
            item = QueuedMessageUi(id = "q-1", content = "第一条", pendingImages = listOf(image)),
        )
        val secondState = AgentMessageQueueReducer.enqueue(
            state = firstState,
            item = QueuedMessageUi(id = "q-2", content = "第二条"),
        )

        assertEquals("", secondState.input)
        assertTrue(secondState.pendingImages.isEmpty())
        assertEquals(listOf("q-1", "q-2"), secondState.queuedMessages.map { it.id })
    }

    @Test
    fun queuedTurnKeepsItsSkillSnapshotAfterComposerSelectionChanges() {
        val initial = baseState(isStreaming = true).copy(selectedSkillIds = listOf("skill-a"))
        val enqueued = AgentMessageQueueReducer.enqueue(
            initial,
            QueuedMessageUi(id = "q-skill", content = "queued", selectedSkillIds = initial.selectedSkillIds),
        ).copy(selectedSkillIds = listOf("skill-b"))
        val (afterPromotion, promoted) = AgentMessageQueueReducer.promoteToInterrupt(enqueued, "q-skill")
        assertNotNull(promoted)
        assertEquals(listOf("skill-b"), afterPromotion.selectedSkillIds)
        assertEquals(listOf("skill-a"), promoted!!.selectedSkillIds)
    }

    @Test
    fun immediateInterruptPreemptsQueueHeadAndDemotesPreviousInterrupt() {
        val state = baseState(isStreaming = true).let {
            val s1 = AgentMessageQueueReducer.enqueue(it, QueuedMessageUi(id = "q-1", content = "普通排队"))
            AgentMessageQueueReducer.enqueue(s1, QueuedMessageUi(id = "q-2", content = "第一次插话", immediateInterrupt = true))
        }
        assertEquals(listOf("q-2", "q-1"), state.queuedMessages.map { it.id })
        assertTrue(state.queuedMessages[0].immediateInterrupt)

        val next = AgentMessageQueueReducer.enqueue(
            state = state,
            item = QueuedMessageUi(id = "q-3", content = "第二次插话", immediateInterrupt = true),
        )
        assertEquals(listOf("q-3", "q-2", "q-1"), next.queuedMessages.map { it.id })
        assertTrue(next.queuedMessages[0].immediateInterrupt)
        assertFalse(next.queuedMessages[1].immediateInterrupt)
    }

    @Test
    fun promoteToInterruptMovesItemToFrontWhenStreamingAndSelectsItWhenIdle() {
        val queued = listOf(
            QueuedMessageUi(id = "q-1", content = "第一条"),
            QueuedMessageUi(id = "q-2", content = "第二条"),
        )
        val streamingState = baseState(isStreaming = true).copy(queuedMessages = queued)
        val (promotedStreaming, promotedItem) = AgentMessageQueueReducer.promoteToInterrupt(streamingState, "q-2")
        assertNotNull(promotedItem)
        assertEquals(listOf("q-2", "q-1"), promotedStreaming.queuedMessages.map { it.id })
        assertTrue(promotedStreaming.queuedMessages.first().immediateInterrupt)

        val idleState = baseState(isStreaming = false).copy(queuedMessages = queued)
        val (idleSelection, selectedItem) = AgentMessageQueueReducer.promoteToInterrupt(idleState, "q-2")
        assertEquals("q-2", selectedItem?.id)
        assertEquals(queued, idleSelection.queuedMessages)
    }

    @Test
    fun recallToDraftMergesWithUnsentTextAndAttachmentsAndBumpsSyncVersion() {
        val existingImage = PendingImageUi(id = "img-1", uri = "u1", dataUrl = "d1", mimeType = "image/png")
        val queuedImage = PendingImageUi(id = "img-2", uri = "u2", dataUrl = "d2", mimeType = "image/png")
        val queuedFile = PendingFileReferenceUi(
            id = "file-1",
            reference = AgentFileReference(
                displayName = "doc.txt",
                absolutePath = "/sdcard/doc.txt",
                kind = AgentFileReferenceKind.File,
            ),
        )
        val state = baseState(
            isStreaming = true,
            input = "",
            images = listOf(existingImage),
        ).copy(
            queuedMessages = listOf(
                QueuedMessageUi(
                    id = "q-1",
                    content = "撤回的内容",
                    pendingImages = listOf(existingImage, queuedImage),
                    pendingFileReferences = listOf(queuedFile),
                    selectedSkillIds = listOf("selected-skill"),
                ),
                QueuedMessageUi(id = "q-2", content = "保留的内容"),
            ),
        )

        val recalled = AgentMessageQueueReducer.recallToDraft(
            state = state,
            currentInputText = "正在敲的半句话",
            id = "q-1",
        )
        assertNotNull(recalled)
        assertEquals("正在敲的半句话\n撤回的内容", recalled!!.input)
        assertEquals(listOf("img-1", "img-2"), recalled.pendingImages.map { it.id })
        assertEquals(listOf("file-1"), recalled.pendingFileReferences.map { it.id })
        assertEquals(listOf("selected-skill"), recalled.selectedSkillIds)
        assertEquals(listOf("q-2"), recalled.queuedMessages.map { it.id })
        assertEquals(state.inputSyncVersion + 1, recalled.inputSyncVersion)
    }

    @Test
    fun nextToSendAfterRunRespectsUserStopIncludingImmediateInterrupt() {
        val normalQueue = listOf(
            QueuedMessageUi(id = "q-1", content = "第一条"),
            QueuedMessageUi(id = "q-2", content = "第二条"),
        )
        val state = baseState(isStreaming = false).copy(queuedMessages = normalQueue)

        // 用户主动点击停止按钮：队列保留，不自动发出
        val (stoppedState, stoppedNext) = AgentMessageQueueReducer.nextToSendAfterRun(
            state = state,
            stoppedByUser = true,
        )
        assertNull(stoppedNext)
        assertEquals(2, stoppedState.queuedMessages.size)

        // 自然完成：选出队首第 1 条，发送检查可能拒绝它。
        val (completedState, completedNext) = AgentMessageQueueReducer.nextToSendAfterRun(
            state = state,
            stoppedByUser = false,
        )
        assertEquals("q-1", completedNext?.id)
        assertEquals(normalQueue, completedState.queuedMessages)

        // 显式停止优先于待发送的插话。
        val interruptState = state.copy(
            queuedMessages = listOf(
                QueuedMessageUi(id = "q-interrupt", content = "立即插话", immediateInterrupt = true),
                QueuedMessageUi(id = "q-1", content = "第一条"),
            ),
        )
        val (afterInterruptState, interruptNext) = AgentMessageQueueReducer.nextToSendAfterRun(
            state = interruptState,
            stoppedByUser = true,
        )
        assertNull(interruptNext)
        assertFalse(afterInterruptState.queuedMessages.first().immediateInterrupt)
        assertEquals(listOf("q-interrupt", "q-1"), afterInterruptState.queuedMessages.map { it.id })
    }

    @Test fun fileReferenceRejectedAtDispatchStaysQueuedForManualRetryAfterStopOrNaturalCompletion() {
        val file = PendingFileReferenceUi("file-1", AgentFileReference(
            displayName = "notes.txt", absolutePath = "/sdcard/notes.txt", kind = AgentFileReferenceKind.File,
        ))
        val item = QueuedMessageUi("q-file", "读取附件", pendingFileReferences = listOf(file), selectedSkillIds = listOf("read"))
        val tail = QueuedMessageUi("q-tail", "下一条")
        val queued = AgentMessageQueueReducer.enqueue(
            AgentMessageQueueReducer.enqueue(baseState(isStreaming = true), item), tail,
        ).copy(isStreaming = false, input = "保留草稿")
        for (stopped in listOf(false, true)) {
            val (settled, automatic) = AgentMessageQueueReducer.nextToSendAfterRun(queued, stopped)
            val (selected, candidate) = if (stopped) {
                assertNull(automatic)
                AgentMessageQueueReducer.promoteToInterrupt(settled, item.id)
            } else settled to automatic
            assertNull(AgentMessageQueueReducer.stateForDispatch(selected, requireNotNull(candidate), terminalToolsEnabled = false))
            assertEquals(listOf(item, tail), selected.queuedMessages)
            val (retry, sameItem) = AgentMessageQueueReducer.promoteToInterrupt(selected, item.id)
            val accepted = requireNotNull(AgentMessageQueueReducer.stateForDispatch(retry, requireNotNull(sameItem), true))
            assertEquals(listOf(tail), accepted.queuedMessages)
            assertEquals("保留草稿", accepted.input)
            assertNull(AgentMessageQueueReducer.promoteToInterrupt(accepted, item.id).second)
        }
    }

    @Test fun onlyPureTextCanEnterAnExistingRuntimeWithoutRebindingCapabilities() {
        val text = QueuedMessageUi("plain", "new detail")
        assertTrue(AgentMessageQueueReducer.canSupplement(text))
        assertFalse(AgentMessageQueueReducer.canSupplement(text.copy(selectedSkillIds = listOf("skill"))))
        assertFalse(AgentMessageQueueReducer.canSupplement(text.copy(pendingImages =
            listOf(PendingImageUi("p", "uri", "data", "image/png")))))
        assertFalse(AgentMessageQueueReducer.canSupplement(text.copy(content = "x".repeat(12_001))))
    }

    private fun baseState(
        isStreaming: Boolean,
        input: String = "",
        images: List<PendingImageUi> = emptyList(),
    ) = AgentChatUiState(
        messages = emptyList(),
        input = input,
        isStreaming = isStreaming,
        thinkingEnabled = true,
        pendingImages = images,
    )
}
