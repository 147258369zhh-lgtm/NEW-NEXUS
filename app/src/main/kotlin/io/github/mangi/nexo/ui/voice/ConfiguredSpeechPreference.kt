package io.github.mangi.nexo.ui.voice

import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.application.capability.ConfiguredCapabilities
import io.github.mangi.nexo.agent.voice.LocalSpeechKind
import io.github.mangi.nexo.data.model.SpeechSettings
import io.github.mangi.nexo.data.repository.*
import io.github.mangi.nexo.ui.components.NexoSettingsDropdownPreference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.mangi.nexo.agent.voice.localSpeechKind

@Composable
internal fun ConfiguredSpeechPreference(settings: SpeechSettings, synthesis: Boolean, title: String,
    summary: String? = null, enabled: Boolean = true, includeSetup: Boolean = false, onSelect: (ConfiguredCapabilities.SpeechChoice) -> Unit) {
    val context = LocalContext.current.applicationContext
    val providers by remember { ProviderRepository.providersFlow() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val cloud by remember { CloudToolsSettingsRepository.settingsFlow() }.collectAsStateWithLifecycle(initialValue = null)
    val revision by ServiceConnectionsRepository.changes.collectAsStateWithLifecycle()
    val models by rememberLocalModelRecords()
    val hasLocal = remember(models, synthesis) { models.any {
        localSpeechKind(it) == if (synthesis) LocalSpeechKind.TTS else LocalSpeechKind.ASR
    } }
    val choices by produceState<List<ConfiguredCapabilities.SpeechChoice>>(emptyList(), settings, synthesis, providers, cloud, revision, hasLocal, includeSetup) {
        value = emptyList()
        value = withContext(Dispatchers.IO) {
            try {
                val speech = try { SpeechSettingsRepository.credentials(context) }
                    catch (_: SpeechCredentialsUnavailable) { null }
                val cloudConnection = cloud?.let { config ->
                    try { config to CloudToolsSettingsRepository.credentials(context) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { null }
                }
                ConfiguredCapabilities.speechChoices(settings, speech, providers, cloudConnection, synthesis, hasLocal, includeSetup = includeSetup)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { emptyList() }
        }
    }
    val labels = choices.map { option ->
        val service = option.asr?.label() ?: option.tts?.label().orEmpty()
        listOfNotNull(service, option.accountName, "待配置".takeIf { !option.ready }).joinToString(" · ")
    }
    // A popup must never keep an index into an account list changed by key edit/disable.
    key(choices) {
        NexoSettingsDropdownPreference(title = title, items = labels.ifEmpty {
            listOf(if (synthesis) settings.tts.label() else settings.asr.label())
        }, selectedIndex = 0, summary = summary, maxHeight = 320.dp, enabled = enabled && choices.size > 1,
            onSelectedIndexChange = { index -> choices.getOrNull(index)?.takeUnless { it.current }?.let(onSelect) })
    }
}
