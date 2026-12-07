package io.github.mangi.nexo.agent.overlay

import android.app.Application
import android.graphics.Rect
import android.os.Looper
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class OverlayHostCoordinationTest {

    @Test
    fun surfacePrioritiesAndVoiceCapabilitiesMatchArchitecturalContract() {
        val host = OverlayHost { false }
        assertEquals(10, OverlaySurface.RUNNING_CAPSULE.zPriority)
        assertEquals(20, OverlaySurface.VIRTUAL_DISPLAY_BAR.zPriority)
        assertEquals(30, OverlaySurface.VOICE_ASSISTANT_PANEL.zPriority)
        assertFalse(host.hasVoiceControls(OverlaySurface.RUNNING_CAPSULE))
        assertFalse(host.hasVoiceControls(OverlaySurface.VIRTUAL_DISPLAY_BAR))
        assertTrue(host.hasVoiceControls(OverlaySurface.VOICE_ASSISTANT_PANEL))
    }

    @Test
    fun voiceAssistantPanelSuppressesRunningCapsuleAndVirtualDisplayBarWhileActive() {
        val host = OverlayHost { false }
        val capsuleEvents = mutableListOf<Boolean>()
        val vdEvents = mutableListOf<Boolean>()
        host.register(OverlaySurface.RUNNING_CAPSULE, "capsule", onSuppressedChanged = capsuleEvents::add)
        host.register(OverlaySurface.VIRTUAL_DISPLAY_BAR, "vd", onSuppressedChanged = vdEvents::add)
        host.register(OverlaySurface.VOICE_ASSISTANT_PANEL, "voice")

        assertFalse(host.isSuppressed(OverlaySurface.RUNNING_CAPSULE))
        assertFalse(host.isSuppressed(OverlaySurface.VIRTUAL_DISPLAY_BAR))
        assertFalse(host.isSuppressed(OverlaySurface.VOICE_ASSISTANT_PANEL))

        host.setActive(OverlaySurface.VOICE_ASSISTANT_PANEL, true)
        assertTrue(host.isSuppressed(OverlaySurface.RUNNING_CAPSULE))
        assertTrue(host.isSuppressed(OverlaySurface.VIRTUAL_DISPLAY_BAR))
        assertFalse(host.isSuppressed(OverlaySurface.VOICE_ASSISTANT_PANEL))
        assertEquals(setOf(OverlaySurface.VOICE_ASSISTANT_PANEL), host.activeSurfaces())
        assertEquals(listOf(true), capsuleEvents)
        assertEquals(listOf(true), vdEvents)

        host.setActive(OverlaySurface.VOICE_ASSISTANT_PANEL, false)
        assertFalse(host.isSuppressed(OverlaySurface.RUNNING_CAPSULE))
        assertFalse(host.isSuppressed(OverlaySurface.VIRTUAL_DISPLAY_BAR))
        assertEquals(emptySet<OverlaySurface>(), host.activeSurfaces())
        assertEquals(listOf(true, false), capsuleEvents)
        assertEquals(listOf(true, false), vdEvents)
    }

    @Test
    fun foregroundSuppressesNonVoiceOverlaysUnlessOverriddenWhileVoicePanelStaysVisible() {
        var foreground = false
        val host = OverlayHost { foreground }
        val capsuleEvents = mutableListOf<Boolean>()
        host.register(OverlaySurface.RUNNING_CAPSULE, "capsule", onSuppressedChanged = capsuleEvents::add)
        host.register(OverlaySurface.VIRTUAL_DISPLAY_BAR, "vd")
        host.register(OverlaySurface.VOICE_ASSISTANT_PANEL, "voice")

        foreground = true
        host.onForegroundChanged(true)
        assertTrue(host.isSuppressed(OverlaySurface.RUNNING_CAPSULE))
        assertTrue(host.isSuppressed(OverlaySurface.VIRTUAL_DISPLAY_BAR))
        assertFalse(host.isSuppressed(OverlaySurface.VOICE_ASSISTANT_PANEL))
        assertEquals(listOf(true), capsuleEvents)

        host.setForegroundOverride(OverlaySurface.VIRTUAL_DISPLAY_BAR, true)
        assertFalse(host.isSuppressed(OverlaySurface.VIRTUAL_DISPLAY_BAR))
        assertTrue(host.isSuppressed(OverlaySurface.RUNNING_CAPSULE))

        // Foreground override must never bypass active VOICE_ASSISTANT_PANEL mutual avoidance.
        host.setActive(OverlaySurface.VOICE_ASSISTANT_PANEL, true)
        assertTrue(host.isSuppressed(OverlaySurface.VIRTUAL_DISPLAY_BAR))
        host.setActive(OverlaySurface.VOICE_ASSISTANT_PANEL, false)
        assertFalse(host.isSuppressed(OverlaySurface.VIRTUAL_DISPLAY_BAR))

        foreground = false
        host.onForegroundChanged(false)
        assertFalse(host.isSuppressed(OverlaySurface.RUNNING_CAPSULE))
        assertEquals(listOf(true, false), capsuleEvents)
    }

    @Test
    fun yieldNotificationsAndOwnerScopedUnregisterAreConsistent() {
        val host = OverlayHost { false }
        val yields = mutableListOf<Boolean>()
        host.register(OverlaySurface.RUNNING_CAPSULE, "owner-1", onYieldChanged = yields::add)
        host.setActive(OverlaySurface.RUNNING_CAPSULE, true)
        host.setYielded(OverlaySurface.RUNNING_CAPSULE, true)
        assertTrue(host.isYielded(OverlaySurface.RUNNING_CAPSULE))
        assertEquals(listOf(true), yields)

        // Unregistering an unknown owner must not disturb the active registration.
        host.unregister(OverlaySurface.RUNNING_CAPSULE, "stale-owner")
        assertTrue(host.isYielded(OverlaySurface.RUNNING_CAPSULE))
        assertEquals(setOf(OverlaySurface.RUNNING_CAPSULE), host.activeSurfaces())

        host.setYielded(OverlaySurface.RUNNING_CAPSULE, false)
        assertFalse(host.isYielded(OverlaySurface.RUNNING_CAPSULE))
        assertEquals(listOf(true, false), yields)

        host.unregister(OverlaySurface.RUNNING_CAPSULE, "owner-1")
        assertEquals(emptySet<OverlaySurface>(), host.activeSurfaces())
    }

    @Test
    fun clearanceCoordinatesYieldThroughOverlayHostWithoutCountDownLatch() {
        val coordinator = OverlayHost { false }
        val yieldEvents = mutableListOf<Boolean>()
        var yieldCalls = 0
        var restoreDelayMs = -1L
        coordinator.register(OverlaySurface.RUNNING_CAPSULE, "test", onYieldChanged = yieldEvents::add)

        val clearanceHost = object : AgentOverlayClearance.Host {
            override fun capsuleTouchBounds(): Rect = Rect(0, 0, 100, 100)
            override fun yieldCapsule() { yieldCalls++ }
            override fun scheduleCapsuleRestore(delayMs: Long) { restoreDelayMs = delayMs }
            override fun cancelRestore() = Unit
        }
        AgentOverlayClearance.attach(clearanceHost, coordinator)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val hitTask = executor.submit<String> {
                AgentOverlayClearance.around(Rect(20, 20, 40, 40)) { "hit-ok" }
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!hitTask.isDone && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(5)
            }
            assertEquals("hit-ok", hitTask.get(1, TimeUnit.SECONDS))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, yieldCalls)
            assertTrue(coordinator.isYielded(OverlaySurface.RUNNING_CAPSULE))
            assertEquals(listOf(true), yieldEvents)
            assertEquals(900L, restoreDelayMs)

            // Disjoint gesture does not re-yield.
            val missTask = executor.submit<String> {
                AgentOverlayClearance.around(Rect(500, 500, 520, 520)) { "miss-ok" }
            }
            val missDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!missTask.isDone && System.nanoTime() < missDeadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(5)
            }
            assertEquals("miss-ok", missTask.get(1, TimeUnit.SECONDS))
            assertEquals(1, yieldCalls)
        } finally {
            executor.shutdownNow()
            AgentOverlayClearance.detach(clearanceHost)
            assertFalse(coordinator.isYielded(OverlaySurface.RUNNING_CAPSULE))
        }
    }
}
