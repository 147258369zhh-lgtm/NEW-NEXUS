package io.github.mangi.nexo.ui.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownExportTargetCoordinatorTest {
    @Test
    fun canceledConversationReceiptConsumesItsPendingTarget() {
        val pending = MarkdownExportTargetCoordinator.queueConversation(
            PendingMarkdownExportTargets<String, String>(),
            "conversation-1",
        )

        val claim = MarkdownExportTargetCoordinator.claimConversation<String, String, String>(pending, receipt = null)

        assertEquals("conversation-1", claim.target)
        assertEquals(null, claim.receipt)
        assertFalse(claim.canExport)
        assertEquals(null, claim.pending.conversation)
        assertEquals(null, MarkdownExportTargetCoordinator.claimConversation(claim.pending, "file://again").target)
    }

    @Test
    fun eachLauncherReceiptConsumesOnlyItsOwnTarget() {
        val pending = MarkdownExportTargetCoordinator.queueMeetingRoom(
            MarkdownExportTargetCoordinator.queueConversation(
                PendingMarkdownExportTargets<String, String>(),
                "conversation-42",
            ),
            "meeting-7",
        )

        val meetingClaim = MarkdownExportTargetCoordinator.claimMeetingRoom(pending, "meeting-file")
        val conversationClaim = MarkdownExportTargetCoordinator.claimConversation(
            meetingClaim.pending,
            "conversation-file",
        )

        assertEquals("meeting-7", meetingClaim.target)
        assertEquals("meeting-file", meetingClaim.receipt)
        assertEquals("conversation-42", conversationClaim.target)
        assertEquals("conversation-file", conversationClaim.receipt)
        assertTrue(meetingClaim.canExport)
        assertTrue(conversationClaim.canExport)
        assertEquals(null, conversationClaim.pending.conversation)
        assertEquals(null, conversationClaim.pending.meetingRoom)
    }
}
