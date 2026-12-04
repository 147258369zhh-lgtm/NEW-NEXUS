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
import io.github.mangi.nexo.data.model.VideoModelBinding
import io.github.mangi.nexo.data.repository.CloudToolsSettingsRepository
import io.github.mangi.nexo.ui.components.NexoSettingsDropdownPreference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Defaults are optional. Account connection/model discovery are never done here. */
@Composable
internal fun VideoModelPreferences(text: List<ModelSettingsOption>, image: List<ModelSettingsOption>) {
    val settings by remember { CloudToolsSettingsRepository.settingsFlow() }.collectAsState(initial = null)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    ProviderSection(title = "视频模型") {
        for (fromImage in listOf(false, true)) {
            val entries = if (fromImage) image else text
            val selected = if (fromImage) settings?.defaultImageToVideo else settings?.defaultVideoGeneration
            val bindings = entries.map { VideoModelBinding(it.providerId, it.modelId) }
            val missing = selected != null && selected !in bindings
            val labels = listOf("不指定默认") + entries.map { "${it.modelName} · ${it.providerName}" } +
                if (missing) listOf("已选模型不可用") else emptyList()
            key(bindings, labels) {
                NexoSettingsDropdownPreference(
                    items = labels,
                    selectedIndex = if (missing) labels.lastIndex else bindings.indexOf(selected) + 1,
                    title = if (fromImage) "默认图生视频" else "默认文生视频",
                    summary = when {
                        settings != null && settings?.routes?.get("video_generate")?.enabled == false ->
                            "视频能力路由已关闭"
                        entries.isEmpty() -> "先在对应提供商启用支持此用途的视频模型"
                        settings?.enabled == false -> "选择默认模型后将自动开启云端视频能力"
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
