package io.github.zhh_lgtm.nexo.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatContextBudgetDialogTest {
    @Test fun keepsTheCompleteInclusiveRangeInsideTheCurrentHistory() {
        assertEquals(0..0, parseChatCompactionRange("0-0", 1))
        assertEquals(2..5, parseChatCompactionRange("2-5", 6))
        assertNull(parseChatCompactionRange("2-5", 5))
        assertNull(parseChatCompactionRange("0-0", 0))
    }

    @Test fun rejectsAmbiguousInvertedAndOverflowingSelections() {
        for (raw in listOf("6-5", "-1-2", "0-2-3", "0-2147483648", "2", "0-")) {
            assertNull(raw, parseChatCompactionRange(raw, 10))
        }
    }
}
