package io.github.mangi.nexo.fork.meeting

import io.github.mangi.nexo.agent.subagent.SubagentProfile
import io.github.mangi.nexo.fork.tasks.TaskTestApplication
import io.github.mangi.nexo.ui.screens.meeting.MeetingParticipantDialog
import io.github.mangi.nexo.ui.screens.meeting.MeetingStageConsensusCard
import io.github.mangi.nexo.ui.screens.meeting.MeetingStageConsensusProjector
import io.github.mangi.nexo.ui.screens.memory.MemoryLearningPresentationTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = TaskTestApplication::class, qualifiers = "zh-rCN-w411dp-h896dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MeetingDefaultHostAndRetryUiTest {
    @Test
    fun meetingSettingsStorePersistsDefaultHostAndBridgePrefersItOverLegacySetting() {
        val store = MeetingSettingsStore.get(RuntimeEnvironment.getApplication())
        try {
            store.update { it.copy(defaultHostProfileId = "  plan  ") }
            assertEquals("plan", store.current.defaultHostProfileId)

            val profiles = MeetingRoomCreationBridge.profileOptions(SubagentProfile.BUILTIN_PROFILES)
            assertEquals(
                "plan",
                MeetingRoomCreationBridge.resolvePreferredDefaultHost(
                    meetingDefaultHostProfileId = store.current.defaultHostProfileId,
                    legacySubagentDefaultHost = SubagentProfile.TYPE_CODER,
                    profiles = profiles,
                ),
            )

            store.update { it.copy(defaultHostProfileId = "   ") }
            assertNull(store.current.defaultHostProfileId)
            assertEquals(
                SubagentProfile.TYPE_CODER,
                MeetingRoomCreationBridge.resolvePreferredDefaultHost(
                    meetingDefaultHostProfileId = store.current.defaultHostProfileId,
                    legacySubagentDefaultHost = SubagentProfile.TYPE_CODER,
                    profiles = profiles,
                ),
            )
        } finally {
            store.update { MeetingSettings() }
        }
    }

    @Test
    fun failedMeetingRoundAndParticipantDialogExposeRetryActions() {
        val roomId = "room-retry-1"
        val room = MeetingRoomEntity(roomId, "排障评审", "host", MeetingRoomStatus.FAILED, 1L, 2L)
        val host = MeetingParticipantEntity(roomId, "host", "主持人", "统筹", isHost = true, enabled = true, sortOrder = 0)
        val coder = MeetingParticipantEntity(roomId, "coder", "代码专家", "代码实现", isHost = false, enabled = true, sortOrder = 1)
        val failedTask = MeetingTaskEntity(
            id = "task-1",
            roomId = roomId,
            participantProfile = "coder",
            instruction = "审查异常堆栈并给出修复方案",
            status = MeetingTaskStatus.FAILED,
            errorMessage = "请求超时",
            createdAt = 1L,
            updatedAt = 2L,
        )
        val snapshot = MeetingRoomSnapshot(
            room = room,
            participants = listOf(host, coder),
            messages = listOf(
                MeetingMessageEntity("u-1", roomId, 0, MeetingAuthorType.USER, null, "You", "请分析登录崩溃", createdAt = 1L),
            ),
            tasks = listOf(failedTask),
            timelineEvents = emptyList(),
        ).toUiState()
        val consensus = MeetingStageConsensusProjector.project(snapshot)

        var retriedRound = false
        var retriedParticipant = false

        MemoryLearningPresentationTest.Panel {
            MeetingStageConsensusCard(
                state = snapshot,
                consensus = consensus,
                selectedParticipant = coder,
                onParticipantClick = {},
                onOpenParticipantDetails = {},
                onJumpToSummary = null,
                onOpenManagement = {},
                onStop = {},
                onRetryRound = { retriedRound = true },
            )
        }.use { panel ->
            panel.await { "重试本轮" in panel.texts() }
            panel.click("重试本轮")
            assertTrue(retriedRound)
        }

        MemoryLearningPresentationTest.Panel {
            MeetingParticipantDialog(
                participant = coder,
                modelLabel = "Test Provider · Model",
                task = failedTask,
                latestActivity = null,
                roomStatus = MeetingRoomStatus.FAILED,
                waiting = false,
                onMention = {},
                onDismiss = {},
                onRetryParticipant = { retriedParticipant = true },
            )
        }.use { panel ->
            panel.await { "重试该成员" in panel.texts() }
            panel.click("重试该成员")
            assertTrue(retriedParticipant)
        }
    }
}
