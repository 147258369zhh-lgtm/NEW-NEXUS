package io.github.zhh_lgtm.nexo.toolpermissions

/** Frozen platform facts, never permission requests or user approval settings. */
interface ToolCapabilityFacts {
    val rootAvailable: Boolean
    val lsposedAvailable: Boolean
    val accessibilityAvailable: Boolean
    val accessibilityRecoveryAvailable: Boolean
    val wirelessAdbAvailable: Boolean get() = false
    val notificationsAllowed: Boolean
    val usageAllowed: Boolean
    val locationAllowed: Boolean
    val colorOs: Boolean
    val calendarReadable: Boolean
    val calendarWritable: Boolean
    val notificationPolicyAllowed: Boolean
    val flashlightAvailable: Boolean
    val hotspotAvailable: Boolean
    val grantedAndroidPermissions: Set<String>
}

/** The same denial is consulted at both publication and execution. */
object ToolAvailability {
    fun unavailableCode(
        name: String, facts: ToolCapabilityFacts, requirementFor: (String) -> LocalToolRequirement?,
    ): String? = with(facts) {
        if (name in setOf("get_flashlight", "set_flashlight") && !flashlightAvailable) return "DEVICE_UNSUPPORTED"
        if (name in setOf("get_hotspot", "set_hotspot") && !hotspotAvailable) return "DEVICE_UNSUPPORTED"
        val requirement = requirementFor(name) ?: return "UNKNOWN_TOOL"
        if (requirement.rootRequirement == RootRequirement.REQUIRED && !rootAvailable) return "ROOT_REQUIRED"
        if (requirement.lsposedRequirement == LsposedRequirement.REQUIRED && !lsposedAvailable) return "LSPOSED_REQUIRED"
        if (requirement.colorOs && !colorOs) return "DEVICE_UNSUPPORTED"
        if (requirement.accessibility && !accessibilityAvailable && !accessibilityRecoveryAvailable &&
            !(requirement.wirelessAdbFallback && wirelessAdbAvailable)
        ) {
            return "ACCESSIBILITY_UNAVAILABLE"
        }
        if (!rootAvailable) {
            val missingPermission = requirement.androidPermissions.firstOrNull { it !in grantedAndroidPermissions }
            if (missingPermission != null) return "ANDROID_PERMISSION_REQUIRED:$missingPermission"
        }
        when (requirement.systemAccess) {
            ToolSystemAccess.CALENDAR_READ -> if (rootAvailable || calendarReadable) null else "CALENDAR_PERMISSION_REQUIRED"
            ToolSystemAccess.CALENDAR_WRITE -> if (rootAvailable || calendarWritable) null else "CALENDAR_PERMISSION_REQUIRED"
            ToolSystemAccess.NONE -> null
            ToolSystemAccess.NOTIFICATIONS -> if (notificationsAllowed ||
                (rootAvailable && (name == "recent_notifications" ||
                    (name == "search_personal_orders" && colorOs)))
            ) null else "NOTIFICATION_ACCESS_REQUIRED"
            ToolSystemAccess.USAGE -> if (usageAllowed) null else "APP_USAGE_ACCESS_REQUIRED"
            ToolSystemAccess.LOCATION -> if (locationAllowed) null else "LOCATION_PERMISSION_REQUIRED"
            ToolSystemAccess.NOTIFICATION_POLICY -> if (notificationPolicyAllowed) null else "NOTIFICATION_POLICY_ACCESS_REQUIRED"
        }
    }
}
