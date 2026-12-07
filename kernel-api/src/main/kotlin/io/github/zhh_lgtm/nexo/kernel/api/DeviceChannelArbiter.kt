package io.github.zhh_lgtm.nexo.kernel.api

/**
 * High-level device operation classes routed by [DeviceChannelArbiter] across
 * Accessibility, `NexoPrivilegedServer` (Root `uid=0` / Wireless ADB `uid=2000`),
 * and legacy shell fallbacks.
 */
enum class DeviceOperationKind {
    OBSERVE_SEMANTIC_TREE,
    CAPTURE_SCREENSHOT,
    TAP_COORDINATE,
    LONG_PRESS_COORDINATE,
    SWIPE_COORDINATE,
    PRESS_KEY,
    TAP_ELEMENT_SEMANTIC,
    LONG_PRESS_ELEMENT_SEMANTIC,
    SCROLL_ELEMENT_SEMANTIC,
    INPUT_TEXT_FOCUSED,
    INPUT_TEXT_SECURE_OR_FALLBACK,
    QUERY_TOP_WINDOW,
    QUERY_DISPLAY_SIZE,
    PACKAGE_ADMIN,
    EXEC_SHELL,
}

/**
 * Execution channels ordered by [DeviceChannelArbiter.route].
 */
enum class DeviceRouteChannel {
    ACCESSIBILITY,
    PRIVILEGED_SERVER_ROOT,
    PRIVILEGED_SERVER_ADB,
    ROOT_SHELL_FALLBACK,
    WIRELESS_ADB_SHELL_FALLBACK,
}

/**
 * Pure snapshot of runtime channel availability and policy gates for deterministic routing.
 */
data class DeviceChannelSnapshot(
    val rootAvailable: Boolean = false,
    val wirelessAdbConnected: Boolean = false,
    val accessibilityConnected: Boolean = false,
    val privilegedServerState: PrivilegedServerState = PrivilegedServerState.STOPPED,
    val privilegedServerTier: PrivilegedTier = PrivilegedTier.TIER_3_ACCESSIBILITY,
    val targetDisplayId: Int = 0,
    val apiLevel: Int = 34,
    val excludedOverlaysPresent: Boolean = false,
    val allowRootGestureFallback: Boolean = false,
    val rootPrivilegedRevoked: Boolean = false,
    val wirelessAdbPrivilegedRevoked: Boolean = false,
) {
    val isMainDisplay: Boolean
        get() = targetDisplayId == 0

    val isPrivilegedRootConnected: Boolean
        get() = privilegedServerState == PrivilegedServerState.CONNECTED &&
            privilegedServerTier == PrivilegedTier.TIER_1_ROOT &&
            !rootPrivilegedRevoked

    val isPrivilegedAdbConnected: Boolean
        get() = privilegedServerState == PrivilegedServerState.CONNECTED &&
            privilegedServerTier == PrivilegedTier.TIER_2_WIRELESS_ADB &&
            !wirelessAdbPrivilegedRevoked

    val isPrivilegedServerConnected: Boolean
        get() = isPrivilegedRootConnected || isPrivilegedAdbConnected

    private val isLazyStartupAllowed: Boolean
        get() = privilegedServerState == PrivilegedServerState.STOPPED ||
            privilegedServerState == PrivilegedServerState.STARTING

    /** True when Tier 1 Root daemon is already connected OR eligible for lazy startup. */
    val isPrivilegedRootEligible: Boolean
        get() = isPrivilegedRootConnected || (
            rootAvailable &&
                !rootPrivilegedRevoked &&
                isLazyStartupAllowed
            )

    /** True when Tier 2 Wireless ADB daemon is already connected OR eligible for lazy startup. */
    val isPrivilegedAdbEligible: Boolean
        get() = isPrivilegedAdbConnected || (
            wirelessAdbConnected &&
                !wirelessAdbPrivilegedRevoked &&
                !isPrivilegedRootEligible &&
                isLazyStartupAllowed
            )

    val isPrivilegedServerEligible: Boolean
        get() = isPrivilegedRootEligible || isPrivilegedAdbEligible
}

data class ChannelRoutePlan(
    val activeTier: PrivilegedTier,
    val orderedChannels: List<DeviceRouteChannel>,
    val reason: String,
) {
    val primaryChannel: DeviceRouteChannel?
        get() = orderedChannels.firstOrNull()
}

/**
 * Deterministic 3-tier channel arbiter enforcing complementarity between
 * Accessibility (semantic tree, overlay-excluding screenshot, node actions)
 * and `NexoPrivilegedServer` (fast in-memory screenshot, InputManagerGlobal
 * gesture/secure-input injection, task/package management).
 */
object DeviceChannelArbiter {

    fun resolveActiveTier(snapshot: DeviceChannelSnapshot): PrivilegedTier = when {
        snapshot.isPrivilegedRootConnected || snapshot.rootAvailable -> PrivilegedTier.TIER_1_ROOT
        snapshot.isPrivilegedAdbConnected || snapshot.wirelessAdbConnected -> PrivilegedTier.TIER_2_WIRELESS_ADB
        else -> PrivilegedTier.TIER_3_ACCESSIBILITY
    }

    fun route(
        operation: DeviceOperationKind,
        snapshot: DeviceChannelSnapshot,
    ): ChannelRoutePlan {
        val tier = resolveActiveTier(snapshot)
        return when (operation) {
            DeviceOperationKind.OBSERVE_SEMANTIC_TREE -> routeSemanticTree(tier, snapshot)
            DeviceOperationKind.CAPTURE_SCREENSHOT -> routeScreenshot(tier, snapshot)
            DeviceOperationKind.TAP_COORDINATE,
            DeviceOperationKind.LONG_PRESS_COORDINATE,
            DeviceOperationKind.SWIPE_COORDINATE,
            DeviceOperationKind.PRESS_KEY,
            -> routeCoordinateOrKey(tier, snapshot)
            DeviceOperationKind.TAP_ELEMENT_SEMANTIC,
            DeviceOperationKind.LONG_PRESS_ELEMENT_SEMANTIC,
            DeviceOperationKind.SCROLL_ELEMENT_SEMANTIC,
            -> routeSemanticElementAction(tier, snapshot)
            DeviceOperationKind.INPUT_TEXT_FOCUSED -> routeFocusedTextInput(tier, snapshot)
            DeviceOperationKind.INPUT_TEXT_SECURE_OR_FALLBACK -> routeSecureTextInput(tier, snapshot)
            DeviceOperationKind.QUERY_TOP_WINDOW,
            DeviceOperationKind.QUERY_DISPLAY_SIZE,
            -> routeWindowOrDisplayQuery(tier, snapshot)
            DeviceOperationKind.PACKAGE_ADMIN,
            DeviceOperationKind.EXEC_SHELL,
            -> routePrivilegedAdminOrShell(tier, snapshot)
        }
    }

    private fun routeSemanticTree(
        tier: PrivilegedTier,
        s: DeviceChannelSnapshot,
    ): ChannelRoutePlan {
        if (!s.isMainDisplay) {
            return ChannelRoutePlan(tier, emptyList(), "semantic_tree_main_display_only")
        }
        val channels = buildList {
            if (s.accessibilityConnected) add(DeviceRouteChannel.ACCESSIBILITY)
            if (s.isPrivilegedRootEligible) add(DeviceRouteChannel.PRIVILEGED_SERVER_ROOT)
            if (s.rootAvailable) add(DeviceRouteChannel.ROOT_SHELL_FALLBACK)
            if (s.isPrivilegedAdbEligible) add(DeviceRouteChannel.PRIVILEGED_SERVER_ADB)
            if (s.wirelessAdbConnected) add(DeviceRouteChannel.WIRELESS_ADB_SHELL_FALLBACK)
        }
        val reason = if (s.accessibilityConnected) {
            "accessibility_first_for_semantic_tree"
        } else {
            "privileged_fallback_for_semantic_tree"
        }
        return ChannelRoutePlan(tier, channels, reason)
    }

    private fun routeScreenshot(
        tier: PrivilegedTier,
        s: DeviceChannelSnapshot,
    ): ChannelRoutePlan {
        val preferOverlayExcludingA11y = s.excludedOverlaysPresent &&
            s.apiLevel >= 34 &&
            s.isMainDisplay &&
            s.accessibilityConnected
        val channels = buildList {
            if (preferOverlayExcludingA11y) {
                add(DeviceRouteChannel.ACCESSIBILITY)
            }
            if (s.isPrivilegedRootEligible) add(DeviceRouteChannel.PRIVILEGED_SERVER_ROOT)
            if (s.isPrivilegedAdbEligible) add(DeviceRouteChannel.PRIVILEGED_SERVER_ADB)
            if (!preferOverlayExcludingA11y && s.accessibilityConnected && s.isMainDisplay) {
                add(DeviceRouteChannel.ACCESSIBILITY)
            }
            if (s.rootAvailable) add(DeviceRouteChannel.ROOT_SHELL_FALLBACK)
            if (s.wirelessAdbConnected) add(DeviceRouteChannel.WIRELESS_ADB_SHELL_FALLBACK)
        }
        val reason = when {
            preferOverlayExcludingA11y -> "accessibility_overlay_excluding_screenshot_api34"
            s.isPrivilegedServerEligible -> "privileged_server_memory_screenshot"
            s.accessibilityConnected && s.isMainDisplay -> "accessibility_screenshot"
            else -> "shell_screenshot_fallback"
        }
        return ChannelRoutePlan(tier, channels, reason)
    }

    private fun routeCoordinateOrKey(
        tier: PrivilegedTier,
        s: DeviceChannelSnapshot,
    ): ChannelRoutePlan {
        val channels = buildList {
            if (s.isPrivilegedServerEligible) {
                if (s.isPrivilegedRootEligible) add(DeviceRouteChannel.PRIVILEGED_SERVER_ROOT)
                if (s.isPrivilegedAdbEligible) add(DeviceRouteChannel.PRIVILEGED_SERVER_ADB)
                if (s.accessibilityConnected && s.isMainDisplay) add(DeviceRouteChannel.ACCESSIBILITY)
                if (s.rootAvailable) add(DeviceRouteChannel.ROOT_SHELL_FALLBACK)
                if (s.wirelessAdbConnected) add(DeviceRouteChannel.WIRELESS_ADB_SHELL_FALLBACK)
            } else if (s.accessibilityConnected && s.isMainDisplay) {
                add(DeviceRouteChannel.ACCESSIBILITY)
                if (s.allowRootGestureFallback) {
                    if (s.rootAvailable) add(DeviceRouteChannel.ROOT_SHELL_FALLBACK)
                    if (s.wirelessAdbConnected) add(DeviceRouteChannel.WIRELESS_ADB_SHELL_FALLBACK)
                }
            } else {
                if (s.rootAvailable) add(DeviceRouteChannel.ROOT_SHELL_FALLBACK)
                if (s.wirelessAdbConnected) add(DeviceRouteChannel.WIRELESS_ADB_SHELL_FALLBACK)
            }
        }
        val reason = when {
            s.isPrivilegedServerEligible -> "privileged_server_input_injection"
            s.accessibilityConnected && s.isMainDisplay -> if (s.allowRootGestureFallback) {
                "accessibility_with_authorized_shell_fallback"
            } else {
                "accessibility_only_gesture_policy"
            }
            else -> "shell_input_fallback"
        }
        return ChannelRoutePlan(tier, channels, reason)
    }

    private fun routeSemanticElementAction(
        tier: PrivilegedTier,
        s: DeviceChannelSnapshot,
    ): ChannelRoutePlan {
        val channels = buildList {
            if (s.accessibilityConnected && s.isMainDisplay) add(DeviceRouteChannel.ACCESSIBILITY)
            if (s.isPrivilegedRootEligible) add(DeviceRouteChannel.PRIVILEGED_SERVER_ROOT)
            if (s.isPrivilegedAdbEligible) add(DeviceRouteChannel.PRIVILEGED_SERVER_ADB)
            if (s.allowRootGestureFallback || !s.accessibilityConnected || !s.isMainDisplay) {
                if (s.rootAvailable) add(DeviceRouteChannel.ROOT_SHELL_FALLBACK)
                if (s.wirelessAdbConnected) add(DeviceRouteChannel.WIRELESS_ADB_SHELL_FALLBACK)
            }
        }
        val reason = if (s.accessibilityConnected && s.isMainDisplay) {
            "accessibility_node_action_first"
        } else {
            "privileged_fallback_for_element_action"
        }
        return ChannelRoutePlan(tier, channels, reason)
    }

    private fun routeFocusedTextInput(
        tier: PrivilegedTier,
        s: DeviceChannelSnapshot,
    ): ChannelRoutePlan {
        val channels = buildList {
            if (s.accessibilityConnected && s.isMainDisplay) add(DeviceRouteChannel.ACCESSIBILITY)
            if (s.isPrivilegedRootEligible) add(DeviceRouteChannel.PRIVILEGED_SERVER_ROOT)
            if (s.isPrivilegedAdbEligible) add(DeviceRouteChannel.PRIVILEGED_SERVER_ADB)
            if (s.rootAvailable) add(DeviceRouteChannel.ROOT_SHELL_FALLBACK)
            if (s.wirelessAdbConnected) add(DeviceRouteChannel.WIRELESS_ADB_SHELL_FALLBACK)
        }
        val reason = if (s.accessibilityConnected && s.isMainDisplay) {
            "accessibility_set_text_first"
        } else {
            "privileged_text_input"
        }
        return ChannelRoutePlan(tier, channels, reason)
    }

    private fun routeSecureTextInput(
        tier: PrivilegedTier,
        s: DeviceChannelSnapshot,
    ): ChannelRoutePlan {
        val channels = buildList {
            if (s.isPrivilegedRootEligible) add(DeviceRouteChannel.PRIVILEGED_SERVER_ROOT)
            if (s.isPrivilegedAdbEligible) add(DeviceRouteChannel.PRIVILEGED_SERVER_ADB)
            if (s.rootAvailable) add(DeviceRouteChannel.ROOT_SHELL_FALLBACK)
            if (s.wirelessAdbConnected) add(DeviceRouteChannel.WIRELESS_ADB_SHELL_FALLBACK)
        }
        return ChannelRoutePlan(tier, channels, "privileged_secure_text_bypass")
    }

    private fun routeWindowOrDisplayQuery(
        tier: PrivilegedTier,
        s: DeviceChannelSnapshot,
    ): ChannelRoutePlan {
        val channels = buildList {
            if (s.accessibilityConnected && s.isMainDisplay) add(DeviceRouteChannel.ACCESSIBILITY)
            if (s.isPrivilegedRootEligible) add(DeviceRouteChannel.PRIVILEGED_SERVER_ROOT)
            if (s.isPrivilegedAdbEligible) add(DeviceRouteChannel.PRIVILEGED_SERVER_ADB)
            if (s.rootAvailable) add(DeviceRouteChannel.ROOT_SHELL_FALLBACK)
            if (s.wirelessAdbConnected) add(DeviceRouteChannel.WIRELESS_ADB_SHELL_FALLBACK)
        }
        val reason = if (s.accessibilityConnected && s.isMainDisplay) {
            "accessibility_window_query_first"
        } else {
            "privileged_window_query"
        }
        return ChannelRoutePlan(tier, channels, reason)
    }

    private fun routePrivilegedAdminOrShell(
        tier: PrivilegedTier,
        s: DeviceChannelSnapshot,
    ): ChannelRoutePlan {
        val channels = buildList {
            if (s.isPrivilegedRootEligible) add(DeviceRouteChannel.PRIVILEGED_SERVER_ROOT)
            if (s.rootAvailable) add(DeviceRouteChannel.ROOT_SHELL_FALLBACK)
            if (s.isPrivilegedAdbEligible) add(DeviceRouteChannel.PRIVILEGED_SERVER_ADB)
            if (s.wirelessAdbConnected) add(DeviceRouteChannel.WIRELESS_ADB_SHELL_FALLBACK)
        }
        return ChannelRoutePlan(tier, channels, "privileged_admin_or_shell")
    }
}
