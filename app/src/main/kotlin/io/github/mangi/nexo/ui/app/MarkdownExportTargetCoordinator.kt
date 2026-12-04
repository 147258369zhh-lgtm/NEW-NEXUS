package io.github.mangi.nexo.ui.app

/** Pending targets for the two independent CreateDocument launchers in AgentAppRoot. */
internal data class PendingMarkdownExportTargets<C, M>(
    val conversation: C? = null,
    val meetingRoom: M? = null,
)

/** Result receipt paired with the target consumed by its matching launcher callback. */
internal data class MarkdownExportReceiptClaim<C, M, T, R>(
    val pending: PendingMarkdownExportTargets<C, M>,
    val target: T?,
    val receipt: R?,
) {
    val canExport: Boolean get() = target != null && receipt != null
}

internal object MarkdownExportTargetCoordinator {
    fun <C, M> queueConversation(
        pending: PendingMarkdownExportTargets<C, M>,
        target: C,
    ) = pending.copy(conversation = target)

    fun <C, M> queueMeetingRoom(
        pending: PendingMarkdownExportTargets<C, M>,
        target: M,
    ) = pending.copy(meetingRoom = target)

    fun <C, M, R> claimConversation(
        pending: PendingMarkdownExportTargets<C, M>,
        receipt: R?,
    ) = MarkdownExportReceiptClaim(
        pending = pending.copy(conversation = null),
        target = pending.conversation,
        receipt = receipt,
    )

    fun <C, M, R> claimMeetingRoom(
        pending: PendingMarkdownExportTargets<C, M>,
        receipt: R?,
    ) = MarkdownExportReceiptClaim(
        pending = pending.copy(meetingRoom = null),
        target = pending.meetingRoom,
        receipt = receipt,
    )
}
