package io.github.mangi.nexo.data.repository

import io.github.mangi.nexo.data.model.SpeechCredentials
import io.github.mangi.nexo.data.model.SpeechCredentialField
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PortableSpeechSecretsTest {
    @Test fun everySpeechCredentialFieldRequiresEncryption() {
        SpeechCredentialField.entries.forEach { field ->
            assertTrue("Missing sensitive backup field: $field",
                NexoPortableSecrets(speechCredentials = SpeechCredentials().withValue(field, "test-key")).hasCredentials())
        }
    }
    @Test fun azureOnlyCredentialsRequireEncryptedBackup() {
        assertTrue(NexoPortableSecrets(speechCredentials = SpeechCredentials(azureAsr = "asr-key")).hasCredentials())
        assertTrue(NexoPortableSecrets(speechCredentials = SpeechCredentials(azureTts = "tts-key")).hasCredentials())
        assertFalse(NexoPortableSecrets(speechCredentials = SpeechCredentials()).hasCredentials())
    }
}
