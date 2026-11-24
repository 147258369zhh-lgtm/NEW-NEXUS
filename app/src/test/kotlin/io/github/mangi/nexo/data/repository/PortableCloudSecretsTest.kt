package io.github.mangi.nexo.data.repository

import io.github.mangi.nexo.data.model.CloudToolsCredentials
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PortableCloudSecretsTest {
    @Test fun everySingleCloudCredentialFieldRequiresEncryption() {
        val fixtures = listOf(
            "deepSeekApiKey" to CloudToolsCredentials(deepSeekApiKey = "test-key"),
            "bailianApiKey" to CloudToolsCredentials(bailianApiKey = "test-key"),
            "baiduApiKey" to CloudToolsCredentials(baiduApiKey = "test-key"),
            "baiduSecretKey" to CloudToolsCredentials(baiduSecretKey = "test-key"),
            "tencentSecretId" to CloudToolsCredentials(tencentSecretId = "test-id"),
            "tencentSecretKey" to CloudToolsCredentials(tencentSecretKey = "test-key"),
        )
        fixtures.forEach { (field, credentials) ->
            assertTrue("Missing sensitive backup field: $field",
                NexoPortableSecrets(cloudToolsCredentials = credentials).hasCredentials())
        }
    }

    @Test fun incompleteProviderCredentialsAreSensitiveEvenWhenNotConfigured() {
        val fixtures = listOf(
            "baidu" to CloudToolsCredentials(baiduApiKey = "test-key"),
            "baidu" to CloudToolsCredentials(baiduSecretKey = "test-key"),
            "tencent" to CloudToolsCredentials(tencentSecretId = "test-id"),
            "tencent" to CloudToolsCredentials(tencentSecretKey = "test-key"),
        )
        fixtures.forEach { (provider, credentials) ->
            assertFalse(credentials.configured(provider))
            assertTrue(NexoPortableSecrets(cloudToolsCredentials = credentials).hasCredentials())
        }
        assertFalse(NexoPortableSecrets().hasCredentials())
        assertFalse(NexoPortableSecrets(cloudToolsCredentials = CloudToolsCredentials()).hasCredentials())
        assertFalse(NexoPortableSecrets(cloudToolsCredentials = CloudToolsCredentials(
            deepSeekApiKey = " ", bailianApiKey = "\t", baiduApiKey = "\n",
            baiduSecretKey = " ", tencentSecretId = "\t", tencentSecretKey = "\n",
        )).hasCredentials())
    }

    @Test fun portableSerializationPreservesPartialCredentialsAndLegacyDefaults() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val credentials = CloudToolsCredentials(baiduSecretKey = "test-secret")
        val portable = NexoPortableSecrets(cloudToolsCredentials = credentials)
        val restored = json.decodeFromString<NexoPortableSecrets>(json.encodeToString(portable))
        assertEquals(credentials, restored.cloudToolsCredentials)
        assertTrue(restored.hasCredentials())
        assertFalse(requireNotNull(restored.cloudToolsCredentials).configured("baidu"))

        val legacy = json.decodeFromString<NexoPortableSecrets>("{}")
        assertNull(legacy.cloudToolsCredentials)
        assertFalse(legacy.hasCredentials())
    }
}
