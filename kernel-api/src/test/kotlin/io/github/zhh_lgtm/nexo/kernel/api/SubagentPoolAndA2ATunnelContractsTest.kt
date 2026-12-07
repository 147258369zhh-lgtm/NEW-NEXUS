package io.github.zhh_lgtm.nexo.kernel.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SubagentPoolAndA2ATunnelContractsTest {

    @Test
    fun subagentLifecycleModesSeparateEphemeralAndStandingSpecialists() {
        assertFalse(SubagentLifecycleMode.EPHEMERAL.isPersisted)
        assertTrue(SubagentLifecycleMode.STANDING_SPECIALIST.isPersisted)
        assertEquals(SubagentLifecycleMode.EPHEMERAL, SubagentLifecycleMode.fromWireValue("ephemeral"))
        assertEquals(
            SubagentLifecycleMode.STANDING_SPECIALIST,
            SubagentLifecycleMode.fromWireValue("STANDING_SPECIALIST"),
        )
        assertNull(SubagentLifecycleMode.fromWireValue("unknown"))

        val descriptor = StandingSpecialistDescriptor(
            profileName = "reviewer",
            displayName = "独立审查与验证",
            summary = "复现缺陷与独立验收",
            prefersReasoning = true,
        )
        assertEquals(SubagentLifecycleMode.STANDING_SPECIALIST, descriptor.lifecycleMode)
    }

    @Test
    fun meetingOutcomeHandoffRequestAndResultEnforceTargetInvariants() {
        val taskRequest = MeetingOutcomeHandoffRequest(
            roomId = "room-42",
            target = MeetingHandoffTarget.SCHEDULED_TASK,
            title = "每日巡检",
            summaryMarkdown = "汇总会议室决策并每日检查",
            scheduleIntervalMinutes = 60L,
        )
        assertEquals(MeetingHandoffTarget.SCHEDULED_TASK, taskRequest.target)

        // Interval < 15 minutes rejected.
        assertThrows(IllegalArgumentException::class.java) {
            taskRequest.copy(scheduleIntervalMinutes = 5L)
        }
        // Setting both interval and one-shot schedule rejected.
        assertThrows(IllegalArgumentException::class.java) {
            taskRequest.copy(scheduleIntervalMinutes = 30L, scheduleOnceAtMs = 9_999L)
        }

        val handleId = ArtifactHandleIds.format(ArtifactHandleKind.WORKSPACE_FILE, "meeting-42")
        val workspaceResult = MeetingOutcomeHandoffResult(
            target = MeetingHandoffTarget.WORKSPACE_DELIVERABLE,
            roomId = "room-42",
            workspaceRelativePath = "meetings/summary.md",
            workspaceHostPath = "/data/workspace/meetings/summary.md",
            artifactHandleId = handleId,
            createdAtMs = 1_000L,
        )
        assertEquals(handleId, workspaceResult.artifactHandleId)

        // Missing valid artifact handle rejected for workspace deliverable.
        assertThrows(IllegalArgumentException::class.java) {
            MeetingOutcomeHandoffResult(
                target = MeetingHandoffTarget.WORKSPACE_DELIVERABLE,
                roomId = "room-42",
                workspaceRelativePath = "meetings/summary.md",
                artifactHandleId = "invalid-handle",
                createdAtMs = 1_000L,
            )
        }
    }

    @Test
    fun a2aTunnelConfigEnforcesLoopbackInvariantAndStatusMetadata() {
        val defaultConfig = A2ATunnelConfig()
        assertEquals("127.0.0.1", defaultConfig.localTargetHost)
        assertEquals(A2ATunnelKind.NONE, defaultConfig.kind)
        assertEquals(43121, defaultConfig.localTargetPort)

        val tsnetConfig = A2ATunnelConfig(
            kind = A2ATunnelKind.TSNET_USERSPACE,
            localTargetHost = "127.0.0.1",
            localTargetPort = 43121,
            hostname = "nexo-phone",
        )
        assertEquals(A2ATunnelKind.TSNET_USERSPACE, tsnetConfig.kind)

        // Non-loopback bind target must be rejected.
        assertThrows(IllegalArgumentException::class.java) {
            A2ATunnelConfig(localTargetHost = "0.0.0.0")
        }
        assertThrows(IllegalArgumentException::class.java) {
            A2ATunnelConfig(localTargetHost = "192.168.1.5")
        }
        assertThrows(IllegalArgumentException::class.java) {
            A2ATunnelConfig(localTargetPort = 80)
        }

        val tsnetStatus = A2ATunnelStatus(
            kind = A2ATunnelKind.TSNET_USERSPACE,
            state = A2ATunnelState.STOPPED,
            occupiesAndroidVpnSlot = false,
        )
        assertFalse(tsnetStatus.occupiesAndroidVpnSlot)
        assertFalse(tsnetStatus.isExternalExposureActive)

        val connectedExternal = A2ATunnelStatus(
            kind = A2ATunnelKind.SYSTEM_TAILSCALE,
            state = A2ATunnelState.CONNECTED,
            advertisedEndpoint = "https://nexo.tailnet.ts.net/a2a",
            occupiesAndroidVpnSlot = true,
            updatedAtMs = 500L,
        )
        assertTrue(connectedExternal.occupiesAndroidVpnSlot)
        assertTrue(connectedExternal.isExternalExposureActive)
    }
}
