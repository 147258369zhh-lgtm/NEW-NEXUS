package io.github.zhh_lgtm.nexo.ui.chat

import org.junit.Assert.*
import org.junit.Test

class ChatAttachmentIntakeTest {
    @Test fun previousVisitNeverBecomesCurrentAgain() {
        val intake = ChatAttachmentIntake()
        val first = intake.capture()
        assertTrue(intake.isCurrent(first))
        intake.invalidate()
        intake.invalidate()
        assertFalse(intake.isCurrent(first))
        assertTrue(intake.isCurrent(intake.capture()))
    }

    @Test fun duplicatePathsKeepFirstResultAndShareAddsEveryImage() {
        val result = ChatAttachmentIntake().additions(ChatAttachmentIntake.Source.SHARE, setOf("/old"),
            listOf("/old" to 1, "/new" to 2, "/new" to 3), imageCount = 2, failureCount = 0) { it.first }
        assertEquals(listOf("/new" to 2), result.files)
        assertEquals(3, result.addedCount)
    }

    @Test fun duplicatePlusFailureRetainsTheOriginalPickerAndShareNotices() {
        fun notice(source: ChatAttachmentIntake.Source) = ChatAttachmentIntake().additions(source,
            setOf("/old"), listOf("/old"), 0, 1) { it }.notice
        assertEquals(ChatAttachmentIntake.Notice.SINGLE_FAILURE, notice(ChatAttachmentIntake.Source.SHARE))
        assertEquals(ChatAttachmentIntake.Notice.PARTIAL_FAILURE, notice(ChatAttachmentIntake.Source.PICKER))
    }
}
