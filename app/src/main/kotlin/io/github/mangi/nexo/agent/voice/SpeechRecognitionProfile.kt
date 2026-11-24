package io.github.mangi.nexo.agent.voice

import android.content.Context
import io.github.mangi.nexo.data.model.SpeechCredentials
import io.github.mangi.nexo.data.model.SpeechSettings
import io.github.mangi.nexo.data.repository.SpeechSettingsRepository
import io.github.mangi.nexo.core.AndroidAgentLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class SpeechRecognitionProfile(val settings: SpeechSettings, val credentials: SpeechCredentials)

internal suspend fun loadSpeechRecognitionProfile(
    context: Context, settings: SpeechSettings, credentials: SpeechCredentials? = null,
    requireEnabled: Boolean = true,
): SpeechRecognitionProfile {
    if (requireEnabled && !settings.recognitionEnabled) throw SpeechFailure(SpeechErrorCode.CONFIGURATION, "说话转文字未启用")
    val resolved = SpeechCredentialPolicy.resolve(context, settings, credentials ?: SpeechSettingsRepository.credentials(context), synthesis = false)
    validateSpeechSettings(settings.copy(recognitionEnabled = true), resolved, synthesis = false)
    return SpeechRecognitionProfile(settings, resolved)
}

/** Keep the raw transcript on non-cancellation failure, for both composer inputs. */
internal suspend fun finishSpeechTranscript(
    text: String, enabled: Boolean, refine: suspend (String) -> String,
): String {
    currentCoroutineContext().ensureActive()
    if (!enabled) return text
    return try {
        refine(text).also { currentCoroutineContext().ensureActive() }.ifBlank { text }
    } catch (error: Exception) {
        // A locally timed-out refinement may fall back, but an expired/cancelled caller must not send.
        currentCoroutineContext().ensureActive()
        if (error is CancellationException && error !is TimeoutCancellationException) throw error
        AndroidAgentLogger.warn("Nexo speech refine skipped: code=${error.speechFailure().code} type=${error.javaClass.simpleName}")
        text
    }
}
