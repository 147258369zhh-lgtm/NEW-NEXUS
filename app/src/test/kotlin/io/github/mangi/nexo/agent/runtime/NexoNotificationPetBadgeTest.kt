package io.github.mangi.nexo.agent.runtime

import io.github.mangi.nexo.agent.overlay.AgentOverlayStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NexoNotificationPetBadgeTest {
    @Test
    fun mapsAllOverlayStatusesToDistinctNotificationMoods() {
        assertEquals(
            NotificationPetMood.THINKING,
            NexoNotificationPetBadge.moodForOverlayStatus(AgentOverlayStatus.Reasoning),
        )
        assertEquals(
            NotificationPetMood.WORKING,
            NexoNotificationPetBadge.moodForOverlayStatus(AgentOverlayStatus.RunningTool("read_file")),
        )
        assertEquals(
            NotificationPetMood.WORKING,
            NexoNotificationPetBadge.moodForOverlayStatus(AgentOverlayStatus.HostedToolRunning("web_search")),
        )
        assertEquals(
            NotificationPetMood.WORKING,
            NexoNotificationPetBadge.moodForOverlayStatus(AgentOverlayStatus.GeneratingAnswer),
        )
        assertEquals(
            NotificationPetMood.WORKING,
            NexoNotificationPetBadge.moodForOverlayStatus(AgentOverlayStatus.Continuing),
        )
        assertEquals(
            NotificationPetMood.APPROVAL,
            NexoNotificationPetBadge.moodForOverlayStatus(AgentOverlayStatus.WaitingAccessibility),
        )
        assertEquals(
            NotificationPetMood.APPROVAL,
            NexoNotificationPetBadge.moodForOverlayStatus(AgentOverlayStatus.Paused),
        )
        assertEquals(
            NotificationPetMood.ERROR,
            NexoNotificationPetBadge.moodForOverlayStatus(AgentOverlayStatus.RunFailed),
        )
        assertEquals(
            NotificationPetMood.IDLE,
            NexoNotificationPetBadge.moodForOverlayStatus(null),
        )
        assertEquals(
            NotificationPetMood.IDLE,
            NexoNotificationPetBadge.moodForOverlayStatus(AgentOverlayStatus.ResultReady),
        )
    }

    @Test
    fun mapsApprovalSeverityToExpectedMood() {
        assertEquals(NotificationPetMood.ERROR, NexoNotificationPetBadge.moodForApproval(isRedLine = true))
        assertEquals(NotificationPetMood.APPROVAL, NexoNotificationPetBadge.moodForApproval(isRedLine = false))
    }

    @Test
    fun everyMoodHasUniqueWebpAssetAndLuminousNonBlackMedallionPalette() {
        val moods = NotificationPetMood.entries
        assertEquals(moods.size, moods.map { it.assetPath }.toSet().size)
        moods.forEach { mood ->
            assertTrue("Expected pet/*.webp asset for $mood", mood.assetPath.startsWith("pet/pet_") && mood.assetPath.endsWith(".webp"))
            assertEquals("Inner color must be fully opaque for $mood", 0xFF, (mood.innerColor ushr 24) and 0xFF)
            assertEquals("Outer color must be fully opaque for $mood", 0xFF, (mood.outerColor ushr 24) and 0xFF)
            assertTrue("Inner color should be luminous pastel for $mood", channelAverage(mood.innerColor) >= 220)
            assertTrue("Outer color should be luminous pastel for $mood", channelAverage(mood.outerColor) >= 190)
        }
    }

    @Test
    fun badgeDimensionsMatchAndroidNotificationLargeAndTrackerTargets() {
        assertEquals(192, NexoNotificationPetBadge.LARGE_BADGE_PX)
        assertEquals(64, NexoNotificationPetBadge.TRACKER_BADGE_PX)
    }

    private fun channelAverage(argb: Int): Int {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return (r + g + b) / 3
    }
}
