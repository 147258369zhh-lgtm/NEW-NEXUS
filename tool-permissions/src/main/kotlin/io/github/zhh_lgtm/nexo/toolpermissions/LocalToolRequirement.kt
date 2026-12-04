package io.github.zhh_lgtm.nexo.toolpermissions

enum class RootRequirement { NONE, PARTIAL, REQUIRED }
enum class LsposedRequirement { NONE, OPTIONAL, REQUIRED }

enum class ToolSystemAccess { NONE, NOTIFICATIONS, USAGE, LOCATION, CALENDAR_READ, CALENDAR_WRITE, NOTIFICATION_POLICY }

data class LocalToolRequirement(
    val rootRequirement: RootRequirement,
    val lsposedRequirement: LsposedRequirement = LsposedRequirement.NONE,
    val accessibility: Boolean = false,
    val systemAccess: ToolSystemAccess = ToolSystemAccess.NONE,
    val colorOs: Boolean = false,
    val gui: Boolean = false,
    val freshObservation: Boolean = false,
    /** Android permission strings checked at run time; declaration alone is insufficient. */
    val androidPermissions: Set<String> = emptySet(),
    val wirelessAdbFallback: Boolean = false,
)
