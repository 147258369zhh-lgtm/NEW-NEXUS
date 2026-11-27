package io.github.mangi.nexo.ui.pages.providers

import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.cloud.OnlineMusicGeneration
import io.github.mangi.nexo.data.model.ImageModelBinding
import io.github.mangi.nexo.data.model.ProviderSetting
import io.github.mangi.nexo.data.repository.CloudToolsSettingsRepository
import io.github.mangi.nexo.ui.components.NexoSettingsDropdownPreference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun MusicModelPreferences(providers: List<ProviderSetting>) {
    val settings by remember { CloudToolsSettingsRepository.settingsFlow() }.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var saving by remember { mutableStateOf(false) }
    val entries = remember(providers) { OnlineMusicGeneration.candidates(providers) }
    val bindings = entries.map { ImageModelBinding(it.provider.id, it.model.id) }
    val selected = settings?.defaultMusicGeneration
    val missing = selected != null && selected !in bindings
    val labels = listOf(stringResource(R.string.provider_music_unset)) +
        entries.map { "${it.model.displayName} · ${it.provider.name}" } +
        if (missing) listOf(stringResource(R.string.provider_music_missing)) else emptyList()
    ProviderSection(title = stringResource(R.string.provider_music_models)) {
        key(bindings, labels) {
            NexoSettingsDropdownPreference(
                items = labels,
                selectedIndex = if (missing) labels.lastIndex else bindings.indexOf(selected) + 1,
                title = stringResource(R.string.provider_music_default),
                summary = stringResource(when {
                    entries.isEmpty() -> R.string.provider_music_add
                    settings?.enabled != true || settings?.routes?.get(OnlineMusicGeneration.OPERATION)?.enabled == false ->
                        R.string.provider_music_policy_disabled
                    else -> R.string.provider_music_selected_summary
                }),
                enabled = settings != null && !saving && (entries.isNotEmpty() || missing),
                modifier = Modifier.fillMaxWidth(),
                maxHeight = 320.dp,
                onSelectedIndexChange = { index ->
                    if (index in 0..bindings.size && !saving) {
                        saving = true
                        scope.launch {
                            try { CloudToolsSettingsRepository.setDefaultMusicModel(bindings.getOrNull(index - 1)) }
                            catch (error: CancellationException) { throw error }
                            catch (_: Exception) { Toast.makeText(context, R.string.provider_music_save_failed, Toast.LENGTH_SHORT).show() }
                            finally { saving = false }
                        }
                    }
                },
            )
        }
    }
}
