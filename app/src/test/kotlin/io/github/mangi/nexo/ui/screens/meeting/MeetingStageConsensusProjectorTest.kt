package io.github.mangi.nexo.ui.screens.meeting

import io.github.mangi.nexo.fork.meeting.MeetingAuthorType
import io.github.mangi.nexo.fork.meeting.MeetingEventEntity
import io.github.mangi.nexo.fork.meeting.MeetingMessageEntity
import io.github.mangi.nexo.fork.meeting.MeetingParticipantEntity
import io.github.mangi.nexo.fork.meeting.MeetingRoomEntity
import io.github.mangi.nexo.fork.meeting.MeetingRoomSnapshot
import io.github.mangi.nexo.fork.meeting.MeetingRoomStatus
import io.github.mangi.nexo.fork.meeting.MeetingTaskEntity
import io.github.mangi.nexo.fork.meeting.MeetingTaskStatus
import io.github.mangi.nexo.fork.meeting.MeetingWorkflowCatalog
import io.github.mangi.nexo.fork.meeting.toUiState
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeetingStageConsensusProjectorTest {
    private val roomId = "room-stage-test"
    private val participants = listOf(
        MeetingParticipantEntity(roomId, "host", "主持人", "统筹收敛", isHost = true, enabled = true, sortOrder = 0),
        MeetingParticipantEntity(roomId, "arch", "架构师", "架构设计", isHost = false, enabled = true, sortOrder = 1),
        MeetingParticipantEntity(roomId, "qa", "测试专家", "验证验收", isHost = false, enabled = true, sortOrder = 2),
    )

    @Test
    fun projectsWorkflowTemplateStageProgressionAndActiveSpeakers() {
        val workflow = MeetingWorkflowCatalog.all.first { it.id == "M01" }
        val room = MeetingRoomEntity(
            id = roomId,
            title = "架构讨论",
            hostProfile = "host",
            status = MeetingRoomStatus.RUNNING,
            createdAt = 1L,
            updatedAt = 2L,
            workflowSnapshotJson = workflow.encode(),
        )
        val events = listOf(
            MeetingEventEntity(
                id = 1L,
                roomId = roomId,
                type = "workflow_checkpoint:workflow-1:ideas:1:completed",
                payloadJson = JSONObject().put("run_id", "workflow-1").put("stage_id", "ideas").put("state", "completed").toString(),
                createdAt = 10L,
            ),
            MeetingEventEntity(
                id = 2L,
                roomId = roomId,
                type = "workflow_checkpoint:workflow-1:discussion:1:started",
                payloadJson = JSONObject().put("run_id", "workflow-1").put("stage_id", "discussion").put("state", "started").toString(),
                createdAt = 20L,
            ),
        )
        val tasks = listOf(
            MeetingTaskEntity("t1", roomId, "arch", "讨论架构", MeetingTaskStatus.RUNNING, createdAt = 10L, updatedAt = 20L),
            MeetingTaskEntity("t2", roomId, "qa", "评估风险", MeetingTaskStatus.QUEUED, createdAt = 10L, updatedAt = 20L),
        )
        val uiState = MeetingRoomSnapshot(room, participants, emptyList(), tasks, events).toUiState()

        val model = MeetingStageConsensusProjector.project(uiState)
        assertEquals("阶段 2/4 · 公开讨论", model.phasePill)
        assertEquals(MeetingStageTone.Active, model.phaseTone)
        assertEquals(2, model.stageIndex)
        assertEquals(4, model.stageTotal)
        assertTrue(model.progressFraction in 0.25f..0.60f)
        assertEquals("0/2", model.progressCounter)
        assertEquals(listOf("arch", "host", "qa"), model.activeSpeakers.map { it.profileName })
    }

    @Test
    fun projectsFallbackNonWorkflowPhasesAndDistilledConsensusBullets() {
        val room = MeetingRoomEntity(roomId, "自由讨论", "host", MeetingRoomStatus.WAITING_FOR_USER, 1L, 2L)
        val messages = listOf(
            MeetingMessageEntity("m1", roomId, 0, MeetingAuthorType.USER, authorName = "用户", content = "请确定主题方案", createdAt = 1L),
            MeetingMessageEntity(
                "m2",
                roomId,
                1,
                MeetingAuthorType.HOST,
                authorProfile = "host",
                authorName = "主持人",
                content = """
                    ## 本轮阶段共识
                    - 统一收口 NexoThemeTokens 至 ui-foundation，覆盖 Classic 与 Liquid Glass。
                    - 修复 Plugin2PageHost 闭包过期问题，实现零重载实时 CSS 注入。
                    - 会议室长回复默认以 2–3 行摘要卡片呈现，小屏无刷屏压力。
                """.trimIndent(),
                createdAt = 2L,
            ),
        )
        val tasks = listOf(
            MeetingTaskEntity("t1", roomId, "arch", "提案", MeetingTaskStatus.COMPLETED, createdAt = 1L, updatedAt = 2L),
            MeetingTaskEntity("t2", roomId, "qa", "评审", MeetingTaskStatus.COMPLETED, createdAt = 1L, updatedAt = 2L),
        )
        val uiState = MeetingRoomSnapshot(room, participants, messages, tasks, emptyList()).toUiState()

        val model = MeetingStageConsensusProjector.project(uiState)
        assertEquals("本轮已收敛", model.phasePill)
        assertEquals(MeetingStageTone.Completed, model.phaseTone)
        assertEquals("2/2", model.progressCounter)
        assertTrue(model.hasSummaryMessage)
        assertNotNull(model.consensusHeadline)
        assertEquals(3, model.consensusBullets.size)
        assertTrue(model.activeSpeakers.isEmpty())
    }

    @Test
    fun projectsFailedAndIdleFallbackPhasesAccurately() {
        val idleRoom = MeetingRoomEntity(roomId, "待命房间", "host", MeetingRoomStatus.IDLE, 1L, 1L)
        val idleModel = MeetingStageConsensusProjector.project(
            MeetingRoomSnapshot(idleRoom, participants, emptyList(), emptyList(), emptyList()).toUiState(),
        )
        assertEquals("待命", idleModel.phasePill)
        assertEquals(MeetingStageTone.Idle, idleModel.phaseTone)
        assertFalse(idleModel.hasSummaryMessage)

        val failedRoom = idleRoom.copy(status = MeetingRoomStatus.FAILED)
        val failedModel = MeetingStageConsensusProjector.project(
            MeetingRoomSnapshot(failedRoom, participants, emptyList(), emptyList(), emptyList()).toUiState(),
        )
        assertEquals("本轮中断", failedModel.phasePill)
        assertEquals(MeetingStageTone.Failed, failedModel.phaseTone)
    }
}
