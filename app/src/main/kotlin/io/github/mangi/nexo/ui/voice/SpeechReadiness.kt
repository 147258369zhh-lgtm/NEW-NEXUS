package io.github.mangi.nexo.ui.voice

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import io.github.mangi.nexo.data.repository.ProviderRepository
import io.github.mangi.nexo.data.repository.ServiceConnectionsRepository
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import io.github.mangi.nexo.agent.voice.SpeechCredentialPolicy
import io.github.mangi.nexo.agent.voice.loadSpeechRecognitionProfile
import io.github.mangi.nexo.agent.voice.speechFailure
import io.github.mangi.nexo.agent.voice.validateSpeechSettings
import io.github.mangi.nexo.data.model.SpeechSettings
import io.github.mangi.nexo.data.model.TtsProvider
import io.github.mangi.nexo.data.repository.SpeechSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class SpeechReadiness(val ready: Boolean, val label: String)

@Composable
internal fun rememberSpeechReadiness(settings: SpeechSettings?, synthesis: Boolean = false): State<SpeechReadiness> {
    val context = LocalContext.current.applicationContext
    val pending = SpeechReadiness(false, "正在检查配置")
    val revision by ServiceConnectionsRepository.changes.collectAsStateWithLifecycle()
    val accountEligible = settings?.let { SpeechCredentialPolicy.supportsProviderAccount(it, synthesis) } == true
    val providers = if (accountEligible) {
        val flow = remember { ProviderRepository.providersFlow() }
        flow.collectAsStateWithLifecycle(initialValue = emptyList()).value
    } else emptyList()
    return produceState(pending, context, settings, synthesis, revision, providers) {
        value = pending
        if (settings == null) return@produceState
        if (synthesis && settings.tts == TtsProvider.NONE || !synthesis && !settings.recognitionEnabled) {
            value = SpeechReadiness(false, "未启用")
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            try {
                if (synthesis) {
                    val secrets = SpeechCredentialPolicy.resolve(context, settings, SpeechSettingsRepository.credentials(context), true)
                    validateSpeechSettings(settings, secrets, true)
                } else loadSpeechRecognitionProfile(context, settings)
                SpeechReadiness(true, "已配置 · 可试用")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                SpeechReadiness(false, error.speechFailure().userMessage)
            }
        }
    }
}
