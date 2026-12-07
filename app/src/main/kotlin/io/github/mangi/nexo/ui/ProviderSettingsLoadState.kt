package io.github.mangi.nexo.ui

import io.github.mangi.nexo.data.model.ProviderSetting
import io.github.mangi.nexo.data.repository.ProviderRepository
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

internal sealed interface ProviderSettingsLoadState {
    data object Loading : ProviderSettingsLoadState
    data class Loaded(val providers: List<ProviderSetting>) : ProviderSettingsLoadState
    data object Failed : ProviderSettingsLoadState
}

internal fun providerSettingsLoadState(source: Flow<List<ProviderSetting>>): Flow<ProviderSettingsLoadState> =
    source.map<List<ProviderSetting>, ProviderSettingsLoadState> { ProviderSettingsLoadState.Loaded(it) }
        .catch { emit(ProviderSettingsLoadState.Failed) }

internal fun cachedProviderSettingsLoadState(): ProviderSettingsLoadState =
    ProviderRepository.cachedProviders()?.let(ProviderSettingsLoadState::Loaded) ?: ProviderSettingsLoadState.Loading

internal fun Result<ProviderRepository.SettingsCatalog>?.asProviderSettingsLoadState(): ProviderSettingsLoadState =
    when {
        this == null -> ProviderSettingsLoadState.Loading
        isFailure -> ProviderSettingsLoadState.Failed
        else -> ProviderSettingsLoadState.Loaded(getOrThrow().providers)
    }

@Composable
internal fun <T> rememberProviderConfiguration(
    initial: T,
    vararg inputs: Any?,
    project: suspend (List<ProviderSetting>) -> T,
): State<T> {
    val catalog by remember { ProviderRepository.settingsCatalog() }.collectAsStateWithLifecycle()
    val projection by rememberUpdatedState(project)
    return produceState(initial, catalog, *inputs) {
        val current = catalog?.getOrNull()
        value = if (current == null) initial else current.checkConfiguration(projection)
    }
}
