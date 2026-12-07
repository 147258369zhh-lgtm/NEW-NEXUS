package io.github.mangi.nexo.fork.a2a

import android.content.Context

internal data class A2ARuntimeGrant(
    val allowed: Boolean,
    val peerId: String?,
    val tier: String?,
)

/** The local task record, never a caller-supplied peer name, owns the current token grant. */
internal object A2AAccessRuntimeGuard {
    suspend fun resolveGrant(context: Context, taskId: String, tool: String): A2ARuntimeGrant {
        val task = A2ADatabase.get(context).dao().inboundTask(taskId)
            ?: return A2ARuntimeGrant(allowed = false, peerId = null, tier = null)
        val original = task.accessJson?.let {
            runCatching { A2A_JSON.decodeFromString<A2AToolAccess>(it) }.getOrNull()
        } ?: return A2ARuntimeGrant(allowed = false, peerId = null, tier = null)
        if (task.state != A2ATaskState.WORKING.name) {
            return A2ARuntimeGrant(allowed = false, peerId = original.peerId, tier = original.tier)
        }
        // This tool only asks the remote caller for input; it grants no device capability.
        if (tool == A2AInboundRuntimeOutcome.INPUT_TOOL) {
            return A2ARuntimeGrant(allowed = true, peerId = original.peerId, tier = original.tier)
        }
        val current = A2AAccessPolicyStore(context).accessFor(original.peerId)
        val allowed = tool in original.allowedTools &&
            tool in current.allowedTools &&
            tool !in A2AToolAccess.HIGH_RISK_TOOLS
        return A2ARuntimeGrant(
            allowed = allowed,
            peerId = original.peerId,
            tier = current.tier,
        )
    }

    suspend fun isAllowed(context: Context, taskId: String, tool: String): Boolean =
        resolveGrant(context, taskId, tool).allowed
}
