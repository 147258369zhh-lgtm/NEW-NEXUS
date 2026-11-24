package io.github.zhh_lgtm.nexo.approval

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName

@Serializable
@SerialName("io.github.mangi.nexo.data.model.AgentPermissionMode")
enum class AgentPermissionMode(val wireValue: String) {
    FULL_ACCESS("full_access"),
    SMART_APPROVAL("smart_approval"),
    MANUAL_APPROVAL("manual_approval"),
    ;

    companion object {
        fun fromWireValue(value: String?): AgentPermissionMode =
            entries.firstOrNull { it.wireValue == value } ?: SMART_APPROVAL
    }
}

/** Durable restriction revisions survive a restrict-then-relax sequence between tool calls. */
data class AgentPermissionState(
    val mode: AgentPermissionMode,
    val revision: Long,
    val lastSmartRestrictionRevision: Long,
    val lastManualRestrictionRevision: Long,
)
