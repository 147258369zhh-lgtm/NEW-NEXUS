package io.github.mangi.nexo.ui.navigation

import androidx.navigationevent.NavigationEventDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubpageBackRegistryTest {
    @Test
    fun `dispatches innermost active handler in LIFO order`() {
        val registry = SubpageBackRegistry()
        val calls = mutableListOf<String>()
        val outer = SubpageBackRegistry.Registration(dispatcher = null, enabled = true, onBack = { calls += "outer" })
        val inner = SubpageBackRegistry.Registration(dispatcher = null, enabled = true, onBack = { calls += "inner" })

        registry.register(outer)
        registry.register(inner)

        assertTrue(registry.hasActiveHandler())
        assertTrue(registry.dispatchTopBack())
        assertEquals(listOf("inner"), calls)

        inner.enabled = false
        registry.notifyStateChanged()
        assertTrue(registry.dispatchTopBack())
        assertEquals(listOf("inner", "outer"), calls)

        registry.unregister(outer)
        registry.unregister(inner)
        assertFalse(registry.hasActiveHandler())
        assertFalse(registry.dispatchTopBack())
    }

    @Test
    fun `skips registrations owned by covered disabled entry dispatchers`() {
        val registry = SubpageBackRegistry()
        val rootDispatcher = NavigationEventDispatcher()
        val coveredEntryDispatcher = NavigationEventDispatcher(parent = rootDispatcher).apply { isEnabled = false }
        val topEntryDispatcher = NavigationEventDispatcher(parent = rootDispatcher).apply { isEnabled = true }

        val calls = mutableListOf<String>()
        val coveredHandler = SubpageBackRegistry.Registration(
            dispatcher = coveredEntryDispatcher,
            enabled = true,
            onBack = { calls += "covered" },
        )
        val topHandler = SubpageBackRegistry.Registration(
            dispatcher = topEntryDispatcher,
            enabled = false,
            onBack = { calls += "top" },
        )

        registry.register(coveredHandler)
        registry.register(topHandler)

        assertFalse(registry.hasActiveHandler())
        assertFalse(registry.dispatchTopBack())
        assertTrue(calls.isEmpty())

        topHandler.enabled = true
        registry.notifyStateChanged()
        assertTrue(registry.hasActiveHandler())
        assertTrue(registry.dispatchTopBack())
        assertEquals(listOf("top"), calls)

        coveredEntryDispatcher.dispose()
        topEntryDispatcher.dispose()
        rootDispatcher.dispose()
    }
}
