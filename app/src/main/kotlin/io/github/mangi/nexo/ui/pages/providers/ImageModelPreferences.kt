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
import io.github.mangi.nexo.agent.cloud.OnlineImageGeneration
import io.github.mangi.nexo.data.model.ImageModelBinding
import io.github.mangi.nexo.data.model.ProviderSetting
import io.github.mangi.nexo.data.repository.CloudToolsSettingsRepository
import io.github.mangi.nexo.ui.components.NexoSettingsDropdownPreference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ImageModelPreferences(providers: List<ProviderSetting>) {
    val settings by remember { CloudToolsSettingsRepository.settingsFlow() }.collectAsState(initial = null)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    val generation = remember(providers) {
        OnlineImageGeneration.candidates(providers).filter(OnlineImageGeneration::candidateValid)
    }
    val editing = remember(providers) {
        OnlineImageGeneration.candidates(providers, edit = true).filter(OnlineImageGeneration::candidateValid)
    }
    ProviderSection(title = "图片模型") {
        for (edit in listOf(false, true)) {
            val entries = if (edit) editing else generation
            val selected = if (edit) settings?.defaultImageEditing else settings?.defaultImageGeneration
            val disabledByPolicy = settings?.routes?.get(if (edit) "image_edit" else "image_generate")?.enabled == false
            val bindings = entries.map { (provider, model) -> ImageModelBinding(provider.id, model.id) }
            val missing = selected != null && selected !in bindings
            val labels = listOf("未指定默认") + entries.map { (provider, model) -> "${model.displayName} · ${provider.name}" } +
                if (missing) listOf("已选模型不可用") else emptyList()
            key(bindings, labels) {
                NexoSettingsDropdownPreference(
                    items = labels, selectedIndex = if (missing) labels.lastIndex else bindings.indexOf(selected) + 1,
                    title = if (edit) "默认改图" else "默认生图",
                    summary = when {
                        disabledByPolicy -> "此能力已关闭；选择模型不会开启它"
                        entries.isEmpty() -> "先到对应提供商启用支持此用途的图片模型"
                        else -> "复用所选提供商的连接与 API Key"
                    },
                    modifier = Modifier.fillMaxWidth(), enabled = settings != null && !saving && (entries.isNotEmpty() || missing),
                    maxHeight = 320.dp,
                    onSelectedIndexChange = { index ->
                        if (index in 0..bindings.size && !saving) {
                            saving = true
                            scope.launch {
                                try { CloudToolsSettingsRepository.setDefaultImageModel(edit, bindings.getOrNull(index - 1)) }
                                catch (error: CancellationException) { throw error }
                                catch (_: Exception) { Toast.makeText(context, "未能保存图片模型，请重试", Toast.LENGTH_SHORT).show() }
                                finally { saving = false }
                            }
                        }
                    },
                )
            }
        }
    }
}
