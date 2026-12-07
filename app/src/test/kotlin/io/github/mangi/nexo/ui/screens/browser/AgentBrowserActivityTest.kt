package io.github.mangi.nexo.ui.screens.browser

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class AgentBrowserActivityTest {
    @Test
    fun browserWindowIsPrivateAndSharesTheSessionProcess() {
        val context = RuntimeEnvironment.getApplication()
        val component = ComponentName(context, io.github.mangi.nexo.ui.screens.browser.AgentBrowserActivity::class.java)
        val info = context.packageManager.getActivityInfo(component, 0)
        assertFalse(info.exported)
        assertEquals(context.applicationInfo.processName ?: context.packageName, info.processName ?: context.packageName)
        val requiredChanges = ActivityInfo.CONFIG_ORIENTATION or
            ActivityInfo.CONFIG_SCREEN_SIZE or
            ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or
            ActivityInfo.CONFIG_KEYBOARD_HIDDEN
        assertEquals(requiredChanges, info.configChanges and requiredChanges)
    }

    @Test
    fun explicitLaunchKeepsConversationIdentity() {
        val context = RuntimeEnvironment.getApplication()
        val intent = AgentBrowserActivity.createIntent(context, "conversation-a")
        assertEquals(ComponentName(context, io.github.mangi.nexo.ui.screens.browser.AgentBrowserActivity::class.java), intent.component)
        assertEquals("conversation-a", intent.getStringExtra("io.github.mangi.nexo.extra.BROWSER_SESSION_KEY"))
    }

    @Test
    fun artworkLinksAcceptOnlyWebAddresses() {
        val context = RuntimeEnvironment.getApplication()
        val safe = AgentBrowserActivity.createIntent(context, "artwork-links", "https://example.com/page")
        assertEquals("https://example.com/page", safe.getStringExtra("io.github.mangi.nexo.extra.BROWSER_INITIAL_URL"))
        val blocked = AgentBrowserActivity.createIntent(context, "artwork-links", "javascript:alert(1)")
        assertFalse(blocked.hasExtra("io.github.mangi.nexo.extra.BROWSER_INITIAL_URL"))
    }

    @Test
    fun missingSessionDoesNotOpenAnUnrelatedPage() {
        val controller = Robolectric.buildActivity(AgentBrowserActivity::class.java, Intent()).create()
        try {
            assertTrue(controller.get().isFinishing)
        } finally {
            controller.destroy()
        }
    }
}
