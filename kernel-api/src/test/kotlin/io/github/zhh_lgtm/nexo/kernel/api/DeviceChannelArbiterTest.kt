package io.github.zhh_lgtm.nexo.kernel.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceChannelArbiterTest {

    @Test
    fun tier1RootStillPrefersAccessibilityFirstForSemanticTree() {
        val snapshot = DeviceChannelSnapshot(
            rootAvailable = true,
            wirelessAdbConnected = true,
            accessibilityConnected = true,
            privilegedServerState = PrivilegedServerState.CONNECTED,
            privilegedServerTier = PrivilegedTier.TIER_1_ROOT,
        )
        val plan = DeviceChannelArbiter.route(DeviceOperationKind.OBSERVE_SEMANTIC_TREE, snapshot)
        assertEquals(PrivilegedTier.TIER_1_ROOT, plan.activeTier)
        assertEquals(DeviceRouteChannel.ACCESSIBILITY, plan.primaryChannel)
        assertEquals(
            listOf(
                DeviceRouteChannel.ACCESSIBILITY,
                DeviceRouteChannel.PRIVILEGED_SERVER_ROOT,
                DeviceRouteChannel.ROOT_SHELL_FALLBACK,
                DeviceRouteChannel.WIRELESS_ADB_SHELL_FALLBACK,
            ),
            plan.orderedChannels,
        )
    }

    @Test
    fun semanticTreeIsMainDisplayOnly() {
        val virtualSnapshot = DeviceChannelSnapshot(
            rootAvailable = true,
            accessibilityConnected = true,
            privilegedServerState = PrivilegedServerState.CONNECTED,
            privilegedServerTier = PrivilegedTier.TIER_1_ROOT,
            targetDisplayId = 4,
        )
        val plan = DeviceChannelArbiter.route(DeviceOperationKind.OBSERVE_SEMANTIC_TREE, virtualSnapshot)
        assertTrue(plan.orderedChannels.isEmpty())
    }

    @Test
    fun screenshotPrefersPrivilegedServerWhenNoExcludedOverlaysPresent() {
        val rootConnected = DeviceChannelSnapshot(
            rootAvailable = true,
            accessibilityConnected = true,
            privilegedServerState = PrivilegedServerState.CONNECTED,
            privilegedServerTier = PrivilegedTier.TIER_1_ROOT,
            apiLevel = 35,
            excludedOverlaysPresent = false,
        )
        val plan = DeviceChannelArbiter.route(DeviceOperationKind.CAPTURE_SCREENSHOT, rootConnected)
        assertEquals(DeviceRouteChannel.PRIVILEGED_SERVER_ROOT, plan.primaryChannel)
        assertEquals(
            listOf(
                DeviceRouteChannel.PRIVILEGED_SERVER_ROOT,
                DeviceRouteChannel.ACCESSIBILITY,
                DeviceRouteChannel.ROOT_SHELL_FALLBACK,
            ),
            plan.orderedChannels,
        )
    }

    @Test
    fun screenshotPreservesOverlayExclusionContractOnApi34Plus() {
        val withOverlays = DeviceChannelSnapshot(
            rootAvailable = true,
            accessibilityConnected = true,
            privilegedServerState = PrivilegedServerState.CONNECTED,
            privilegedServerTier = PrivilegedTier.TIER_1_ROOT,
            apiLevel = 34,
            excludedOverlaysPresent = true,
        )
        val plan = DeviceChannelArbiter.route(DeviceOperationKind.CAPTURE_SCREENSHOT, withOverlays)
        assertEquals(DeviceRouteChannel.ACCESSIBILITY, plan.primaryChannel)
        assertEquals("accessibility_overlay_excluding_screenshot_api34", plan.reason)

        val api33WithOverlays = withOverlays.copy(apiLevel = 33)
        val plan33 = DeviceChannelArbiter.route(DeviceOperationKind.CAPTURE_SCREENSHOT, api33WithOverlays)
        assertEquals(DeviceRouteChannel.PRIVILEGED_SERVER_ROOT, plan33.primaryChannel)
    }

    @Test
    fun coordinateGesturesPreferPrivilegedServerWhenConnectedAndRespectFallbackPolicyWhenDisconnected() {
        val adbConnected = DeviceChannelSnapshot(
            rootAvailable = false,
            wirelessAdbConnected = true,
            accessibilityConnected = true,
            privilegedServerState = PrivilegedServerState.CONNECTED,
            privilegedServerTier = PrivilegedTier.TIER_2_WIRELESS_ADB,
        )
        val connectedPlan = DeviceChannelArbiter.route(DeviceOperationKind.TAP_COORDINATE, adbConnected)
        assertEquals(PrivilegedTier.TIER_2_WIRELESS_ADB, connectedPlan.activeTier)
        assertEquals(DeviceRouteChannel.PRIVILEGED_SERVER_ADB, connectedPlan.primaryChannel)

        val disconnectedNoFallback = DeviceChannelSnapshot(
            rootAvailable = true,
            accessibilityConnected = true,
            privilegedServerState = PrivilegedServerState.DEGRADED_SHELL_FALLBACK,
            allowRootGestureFallback = false,
        )
        val blockedFallbackPlan = DeviceChannelArbiter.route(DeviceOperationKind.SWIPE_COORDINATE, disconnectedNoFallback)
        assertEquals(listOf(DeviceRouteChannel.ACCESSIBILITY), blockedFallbackPlan.orderedChannels)

        val disconnectedWithFallback = disconnectedNoFallback.copy(allowRootGestureFallback = true)
        val allowedFallbackPlan = DeviceChannelArbiter.route(DeviceOperationKind.SWIPE_COORDINATE, disconnectedWithFallback)
        assertEquals(
            listOf(DeviceRouteChannel.ACCESSIBILITY, DeviceRouteChannel.ROOT_SHELL_FALLBACK),
            allowedFallbackPlan.orderedChannels,
        )
    }

    @Test
    fun semanticElementAndTextInputRespectComplementarity() {
        val tier1 = DeviceChannelSnapshot(
            rootAvailable = true,
            accessibilityConnected = true,
            privilegedServerState = PrivilegedServerState.CONNECTED,
            privilegedServerTier = PrivilegedTier.TIER_1_ROOT,
        )
        assertEquals(
            DeviceRouteChannel.ACCESSIBILITY,
            DeviceChannelArbiter.route(DeviceOperationKind.TAP_ELEMENT_SEMANTIC, tier1).primaryChannel,
        )
        assertEquals(
            DeviceRouteChannel.ACCESSIBILITY,
            DeviceChannelArbiter.route(DeviceOperationKind.SCROLL_ELEMENT_SEMANTIC, tier1).primaryChannel,
        )
        assertEquals(
            DeviceRouteChannel.ACCESSIBILITY,
            DeviceChannelArbiter.route(DeviceOperationKind.INPUT_TEXT_FOCUSED, tier1).primaryChannel,
        )
        assertEquals(
            DeviceRouteChannel.PRIVILEGED_SERVER_ROOT,
            DeviceChannelArbiter.route(DeviceOperationKind.INPUT_TEXT_SECURE_OR_FALLBACK, tier1).primaryChannel,
        )
        val adminPlan = DeviceChannelArbiter.route(DeviceOperationKind.PACKAGE_ADMIN, tier1)
        assertFalse(DeviceRouteChannel.ACCESSIBILITY in adminPlan.orderedChannels)
        assertEquals(DeviceRouteChannel.PRIVILEGED_SERVER_ROOT, adminPlan.primaryChannel)
    }

    @Test
    fun degradesGracefullyFromTier1ToTier2ToTier3() {
        val tier1 = DeviceChannelSnapshot(rootAvailable = true, wirelessAdbConnected = true, accessibilityConnected = true)
        assertEquals(PrivilegedTier.TIER_1_ROOT, DeviceChannelArbiter.resolveActiveTier(tier1))
        assertEquals(
            DeviceRouteChannel.PRIVILEGED_SERVER_ROOT,
            DeviceChannelArbiter.route(DeviceOperationKind.EXEC_SHELL, tier1).primaryChannel,
        )

        val tier2 = tier1.copy(rootAvailable = false)
        assertEquals(PrivilegedTier.TIER_2_WIRELESS_ADB, DeviceChannelArbiter.resolveActiveTier(tier2))
        assertEquals(
            listOf(DeviceRouteChannel.PRIVILEGED_SERVER_ADB, DeviceRouteChannel.WIRELESS_ADB_SHELL_FALLBACK),
            DeviceChannelArbiter.route(DeviceOperationKind.EXEC_SHELL, tier2).orderedChannels,
        )
        val tier2Degraded = tier2.copy(privilegedServerState = PrivilegedServerState.DEGRADED_SHELL_FALLBACK)
        assertEquals(
            DeviceRouteChannel.WIRELESS_ADB_SHELL_FALLBACK,
            DeviceChannelArbiter.route(DeviceOperationKind.EXEC_SHELL, tier2Degraded).primaryChannel,
        )

        val tier3 = tier2.copy(wirelessAdbConnected = false)
        assertEquals(PrivilegedTier.TIER_3_ACCESSIBILITY, DeviceChannelArbiter.resolveActiveTier(tier3))
        assertEquals(
            listOf(DeviceRouteChannel.ACCESSIBILITY),
            DeviceChannelArbiter.route(DeviceOperationKind.TAP_COORDINATE, tier3).orderedChannels,
        )
        assertTrue(DeviceChannelArbiter.route(DeviceOperationKind.EXEC_SHELL, tier3).orderedChannels.isEmpty())
    }

    @Test
    fun lazyStartupRoutesToEligiblePrivilegedTierEvenWhenStopped() {
        val stoppedRoot = DeviceChannelSnapshot(
            rootAvailable = true,
            accessibilityConnected = true,
            privilegedServerState = PrivilegedServerState.STOPPED,
        )
        assertTrue(stoppedRoot.isPrivilegedRootEligible)
        assertEquals(
            DeviceRouteChannel.PRIVILEGED_SERVER_ROOT,
            DeviceChannelArbiter.route(DeviceOperationKind.TAP_COORDINATE, stoppedRoot).primaryChannel,
        )
        assertEquals(
            DeviceRouteChannel.PRIVILEGED_SERVER_ROOT,
            DeviceChannelArbiter.route(DeviceOperationKind.CAPTURE_SCREENSHOT, stoppedRoot).primaryChannel,
        )

        val stoppedAdb = DeviceChannelSnapshot(
            rootAvailable = false,
            wirelessAdbConnected = true,
            accessibilityConnected = false,
            privilegedServerState = PrivilegedServerState.STOPPED,
        )
        assertTrue(stoppedAdb.isPrivilegedAdbEligible)
        assertEquals(
            listOf(DeviceRouteChannel.PRIVILEGED_SERVER_ADB, DeviceRouteChannel.WIRELESS_ADB_SHELL_FALLBACK),
            DeviceChannelArbiter.route(DeviceOperationKind.TAP_COORDINATE, stoppedAdb).orderedChannels,
        )
        assertEquals(
            listOf(DeviceRouteChannel.PRIVILEGED_SERVER_ADB, DeviceRouteChannel.WIRELESS_ADB_SHELL_FALLBACK),
            DeviceChannelArbiter.route(DeviceOperationKind.CAPTURE_SCREENSHOT, stoppedAdb).orderedChannels,
        )
    }

    @Test
    fun perTierRevocationLeavesSiblingPrivilegedTierEligible() {
        val rootRevokedAdbHealthy = DeviceChannelSnapshot(
            rootAvailable = false,
            wirelessAdbConnected = true,
            accessibilityConnected = false,
            privilegedServerState = PrivilegedServerState.STOPPED,
            rootPrivilegedRevoked = true,
            wirelessAdbPrivilegedRevoked = false,
        )
        assertFalse(rootRevokedAdbHealthy.isPrivilegedRootEligible)
        assertTrue(rootRevokedAdbHealthy.isPrivilegedAdbEligible)
        assertEquals(
            DeviceRouteChannel.PRIVILEGED_SERVER_ADB,
            DeviceChannelArbiter.route(DeviceOperationKind.TAP_COORDINATE, rootRevokedAdbHealthy).primaryChannel,
        )

        val adbRevokedRootHealthy = DeviceChannelSnapshot(
            rootAvailable = true,
            wirelessAdbConnected = false,
            accessibilityConnected = false,
            privilegedServerState = PrivilegedServerState.STOPPED,
            rootPrivilegedRevoked = false,
            wirelessAdbPrivilegedRevoked = true,
        )
        assertTrue(adbRevokedRootHealthy.isPrivilegedRootEligible)
        assertFalse(adbRevokedRootHealthy.isPrivilegedAdbEligible)
        assertEquals(
            DeviceRouteChannel.PRIVILEGED_SERVER_ROOT,
            DeviceChannelArbiter.route(DeviceOperationKind.TAP_COORDINATE, adbRevokedRootHealthy).primaryChannel,
        )
    }
}
