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
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.agent.cloud.OnlineVideoGeneration
import io.github.mangi.nexo.data.model.ProviderSetting
import io.github.mangi.nexo.data.model.VideoModelBinding
import io.github.mangi.nexo.data.repository.CloudToolsSettingsRepository
import io.github.mangi.nexo.ui.components.NexoSettingsDropdownPreference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Defaults are optional. Account connection/model discovery are never done here. */
@Composable
internal fun VideoModelPreferences(providers: List<ProviderSetting>) {
    val settings by remember { CloudToolsSettingsRepository.settingsFlow() }.collectAsState(initial = null)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    val text = remember(providers) { OnlineVideoGeneration.candidates(providers, fromImage = false) }
    val image = remember(providers) { OnlineVideoGeneration.candidates(providers, fromImage = true) }
    ProviderSection(title = "视频模型") {
        for (fromImage in listOf(false, true)) {
            val entries = if (fromImage) image else text
            val selected = if (fromImage) settings?.defaultImageToVideo else settings?.defaultVideoGeneration
            val bindings = entries.map { (provider, model) -> VideoModelBinding(provider.id, model.id) }
            val missing = selected != null && selected !in bindings
            val labels = listOf("不指定默认") + entries.map { (provider, model) -> "${model.displayName} · ${provider.name}" } +
                if (missing) listOf("已选模型不可用") else emptyList()
            key(bindings, labels) {
                NexoSettingsDropdownPreference(
                    items = labels,
                    selectedIndex = if (missing) labels.lastIndex else bindings.indexOf(selected) + 1,
                    title = if (fromImage) "默认图生视频" else "默认文生视频",
                    summary = when {
                        settings != null && (settings?.enabled == false || settings?.routes?.get("video_generate")?.enabled == false) ->
                            "视频能力未开启"
                        entries.isEmpty() -> "先在对应提供商启用支持此用途的视频模型"
                        else -> "可在会话或会议为本次另选模型"
                    },
                    enabled = settings != null && !saving && (entries.isNotEmpty() || missing),
                    modifier = Modifier.fillMaxWidth(), maxHeight = 320.dp,
                    onSelectedIndexChange = { index ->
                        if (index in 0..bindings.size && !saving) {
                            saving = true
                            scope.launch {
                                try { CloudToolsSettingsRepository.setDefaultVideoModel(fromImage, bindings.getOrNull(index - 1)) }
                                catch (cancelled: CancellationException) { throw cancelled }
                                catch (_: Exception) { Toast.makeText(context, "未能保存视频模型，请重试", Toast.LENGTH_SHORT).show() }
                                finally { saving = false }
                            }
                        }
                    },
                )
            }
        }
    }
}
