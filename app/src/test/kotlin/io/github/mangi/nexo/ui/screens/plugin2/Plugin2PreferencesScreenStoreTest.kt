package io.github.mangi.nexo.ui.screens.plugin2

import android.app.Application
import android.content.Context
import io.github.mangi.nexo.agent.plugin2.Plugin2Store
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class Plugin2PreferencesScreenStoreTest {
    @Test
    fun passwordWritesAndClearsOnlyTheSelectedPluginsSecretStorage() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = app.getSharedPreferences("nexo_plugin2_prefs", Context.MODE_PRIVATE)
        val secrets = app.getSharedPreferences("nexo_plugin2_secrets", Context.MODE_PRIVATE)
        val store = Plugin2Store(app)
        val plugin = "fixture.settings"
        val other = "fixture.other"
        val password = Plugin2PreferenceField("password", Plugin2PreferenceKind.PASSWORD, "Password")
        val name = Plugin2PreferenceField("name", Plugin2PreferenceKind.TEXT, "Name")
        store.writePlugin2Preference(other, password, "other secret")
        store.writePlugin2Preference(plugin, name, "display name")
        store.writePlugin2Preference(plugin, password, "example secret")

        assertFalse(prefs.contains("$plugin::password"))
        assertFalse(secrets.contains("$plugin::name"))
        assertEquals("display name", prefs.getString("$plugin::name", null))
        assertNotEquals("example secret", secrets.getString("$plugin::password", null))
        assertEquals("example secret", store.secrets().get(plugin, "password"))

        store.writePlugin2Preference(plugin, password, "")
        assertFalse(secrets.contains("$plugin::password"))
        assertEquals("other secret", store.secrets().get(other, "password"))
        assertEquals("display name", prefs.getString("$plugin::name", null))
    }
}
