package io.github.mangi.nexo.ui.voice

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.agent.voice.SpeechCredentialPolicy
import io.github.mangi.nexo.data.model.GeminiTtsModel
import io.github.mangi.nexo.data.model.SpeechConnectionSource
import io.github.mangi.nexo.data.repository.ProviderRepository
import io.github.mangi.nexo.ui.components.NexoSettingsCard
import io.github.mangi.nexo.ui.components.NexoSettingsDropdownPreference

internal data class SpeechProviderAccountSelection(
    val hidesDedicatedKey: Boolean = false,
    val geminiCatalogModels: List<GeminiTtsModel>? = null,
)

/** The account chooser and model picker share the same credential-eligible account snapshot. */
@Composable
internal fun SpeechProviderAccountFields(
    store: SpeechSettingsStore,
    synthesis: Boolean,
): SpeechProviderAccountSelection {
    val settings = store.settings
    val source = if (synthesis) settings.ttsConnectionSource else settings.asrConnectionSource
    val scopes = buildList {
        add(SpeechConnectionSource.DEFAULT)
        if (synthesis && SpeechCredentialPolicy.canReuseRecognition(settings) || source == SpeechConnectionSource.RECOGNITION) {
            add(SpeechConnectionSource.RECOGNITION)
        }
        if (SpeechCredentialPolicy.cloudConnection(settings, synthesis) != null || source == SpeechConnectionSource.CLOUD) {
            add(SpeechConnectionSource.CLOUD)
        }
    }
    if (scopes.size > 1) NexoSettingsCard(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
        NexoSettingsDropdownPreference(title = "凭据来源", items = scopes.map { option -> when (option) {
            SpeechConnectionSource.DEFAULT -> "为此用途选择账户"
            SpeechConnectionSource.RECOGNITION -> "与语音识别共用"
            SpeechConnectionSource.CLOUD -> "与已授权的云能力连接共用"
        } }, selectedIndex = scopes.indexOf(source).coerceAtLeast(0), enabled = !store.saving,
            summary = "仅在同一账号授权了两个用途时选择共用；失效时不会换用其他账号",
            onSelectedIndexChange = { index ->
                val selected = scopes.getOrNull(index) ?: return@NexoSettingsDropdownPreference
                store.edit(if (synthesis) settings.copy(ttsConnectionSource = selected) else settings.copy(asrConnectionSource = selected))
            })
    }
    if (source != SpeechConnectionSource.DEFAULT) return SpeechProviderAccountSelection(hidesDedicatedKey = true)
    if (!SpeechCredentialPolicy.supportsProviderAccount(settings, synthesis)) return SpeechProviderAccountSelection()
    val providers by remember { ProviderRepository.providersFlow() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val choices = remember(providers, settings, synthesis) { SpeechCredentialPolicy.accounts(settings, synthesis, providers) }
    val bound = if (synthesis) settings.ttsAccountId else settings.asrAccountId
    val dedicated = SpeechCredentialPolicy.hasDedicatedKey(settings, store.credentials, synthesis)
    val missing = bound != null && choices.none { it.id == bound }
    val autoSource = choices.singleOrNull()?.takeUnless { dedicated }
    val options = listOf(if (dedicated) "使用独立语音凭据" else "自动使用唯一账户") + choices.map { it.name } +
        if (missing) listOf("已选账户不可用") else emptyList()
    NexoSettingsCard(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
        NexoSettingsDropdownPreference(title = "语音账户", items = options,
            selectedIndex = if (missing) options.lastIndex else choices.indexOfFirst { it.id == bound } + 1,
            summary = when {
                bound != null && !missing -> "沿用模型提供商的 API Key"
                autoSource != null -> "复用 ${autoSource.name} 的 API Key"
                choices.size > 1 -> "可选择一个已配置的模型提供商账户"
                else -> "兼容的 API Key 在模型提供商中集中维护"
            }, enabled = !store.saving && (choices.isNotEmpty() || missing),
            onSelectedIndexChange = { index ->
                if (index <= choices.size) {
                    val id = choices.getOrNull(index - 1)?.id
                    store.edit(if (synthesis) settings.copy(ttsAccountId = id) else settings.copy(asrAccountId = id))
                }
            })
    }
    return SpeechProviderAccountSelection(
        hidesDedicatedKey = bound != null || autoSource != null,
        geminiCatalogModels = if (synthesis) geminiCatalogTtsModels(settings, choices) else null,
    )
}
