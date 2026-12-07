package io.github.mangi.nexo.agent.connector

import android.app.Application
import io.github.mangi.nexo.data.repository.NexoPortableSecrets
import io.github.mangi.nexo.fork.a2a.A2ASecretStore
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ConnectorCredentialAndSecretStoreTest {
    @Test fun connectionIdentityChangesClearOldSecretsAndCookieRefreshKeepsTheSameEpoch() {
        val app = RuntimeEnvironment.getApplication()
        val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
        val store = ConnectorConfigStore(app, A2ASecretStore(app) { key })
        val first = store.save(SavedConnectorConfig("", "Fixture", "rest", "https://example.com"), "private-key")
        assertEquals(1L, first.credentialRevision)
        store.updateToken(first.id, "refreshed-cookie", identityChanged = false, expectedRevision = 1)
        assertEquals(1L, store.load().single().credentialRevision)
        assertEquals("refreshed-cookie", store.tokenOrThrow(first))
        assertTrue(NexoPortableSecrets(connectorCredentials = store.exportCredentials()).hasCredentials())
        val moved = store.save(first.copy(endpoint = "https://other.example.com"))
        assertNull(store.tokenOrThrow(moved)); assertEquals(2L, moved.credentialRevision)
        assertThrows(IllegalArgumentException::class.java) { store.updateToken(moved.id, "stale-cookie", false, expectedRevision = 1) }
        val prefs = app.getSharedPreferences("nexo_a2a_secrets", 0).all.toString()
        assertFalse(prefs.contains("private-key")); assertFalse(prefs.contains("refreshed-cookie"))
    }

    @Test fun readingAnUnrecoverableSecretNeverCreatesAReplacementKey() {
        val app = RuntimeEnvironment.getApplication()
        val key = SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES")
        A2ASecretStore(app) { key }.save("fixture", "original")
        var creating = false
        val broken = A2ASecretStore(app) { create -> creating = create; error("key unavailable") }
        assertTrue(runCatching { broken.load("fixture") }.isFailure)
        assertFalse(creating)
        assertEquals("original", A2ASecretStore(app) { key }.load("fixture"))
    }

    @Test fun loadSkipsUnsupportedRetiredProtocolsWithoutCrashingAndKeepsValidConnectors() {
        val app = RuntimeEnvironment.getApplication()
        val key = SecretKeySpec(ByteArray(32) { (it + 2).toByte() }, "AES")
        val prefs = app.getSharedPreferences("nexo_connector_configs", 0)
        val raw = org.json.JSONArray()
            .put(
                org.json.JSONObject()
                    .put("id", "retired-dsh-1")
                    .put("name", "Retired Host")
                    .put("protocol", "dsh")
                    .put("endpoint", "https://retired.example.invalid"),
            )
            .put(
                org.json.JSONObject()
                    .put("id", "valid-rest-1")
                    .put("name", "Valid REST")
                    .put("protocol", "rest")
                    .put("endpoint", "https://api.example.com"),
            )
            .toString()
        prefs.edit().putString("connections", raw).commit()
        val store = ConnectorConfigStore(app, A2ASecretStore(app) { key })
        val loaded = store.load()
        assertEquals(1, loaded.size)
        assertEquals("valid-rest-1", loaded.single().id)
        assertEquals("rest", loaded.single().protocol)
        assertEquals("https://api.example.com", loaded.single().endpoint)
    }
}
