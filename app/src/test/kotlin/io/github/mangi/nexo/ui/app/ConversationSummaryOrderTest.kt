package io.github.mangi.nexo.ui.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationSummaryOrderTest {
    @Test fun unchangedEffectiveOrderReusesTheList() {
        val order = ConversationSummaryOrder()
        val ids = (0 until 4096).mapTo(linkedSetOf()) { "conversation-$it" }
        val first = order.ids(ids, emptySet()) { 42L }
        val unchanged = order.ids(LinkedHashSet(ids), emptySet()) { 42L }
        assertSame(first.ids, unchanged.ids)
        assertFalse(unchanged.membersChanged)
    }

    @Test fun pinTimeTiesAndMembershipRemainStable() {
        val order = ConversationSummaryOrder()
        val times = mutableMapOf("a" to 30L, "b" to 10L, "c" to 30L, "d" to 10L)
        val ids = linkedSetOf("c", "b", "a")
        assertEquals(listOf("c", "a", "b"), order.ids(ids, emptySet(), times::getValue).ids)
        assertEquals(listOf("b", "c", "a"), order.ids(ids, setOf("b"), times::getValue).ids)
        times["a"] = 40L
        val changed = order.ids(ids, setOf("b"), times::getValue)
        assertEquals(listOf("b", "a", "c"), changed.ids)
        assertFalse(changed.membersChanged)
        val replaced = order.ids(linkedSetOf("d", "b", "a"), emptySet(), times::getValue)
        assertEquals(listOf("a", "d", "b"), replaced.ids)
        assertTrue(replaced.membersChanged)
        val reordered = order.ids(linkedSetOf("b", "d", "a"), emptySet(), times::getValue)
        assertEquals(listOf("a", "b", "d"), reordered.ids)
        assertFalse(reordered.membersChanged)
    }
}
