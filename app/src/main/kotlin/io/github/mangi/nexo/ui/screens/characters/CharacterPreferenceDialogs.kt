package io.github.mangi.nexo.ui.screens.characters

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.data.model.CharacterMemoryIsolationMode
import io.github.mangi.nexo.data.model.CharacterPreferences
import io.github.mangi.nexo.data.model.TtsProvider
import io.github.mangi.nexo.data.model.UserPersonaProfile
import io.github.mangi.nexo.ui.app.CharacterSortMode
import io.github.mangi.nexo.ui.components.DialogChoicePreference
import io.github.mangi.nexo.ui.components.NexoChoiceChip
import io.github.mangi.nexo.ui.components.NexoDialogActionSpec
import io.github.mangi.nexo.ui.components.NexoEqualButtonRow
import io.github.mangi.nexo.ui.components.NexoTextField as TextField
import io.github.mangi.nexo.ui.components.NexoWindowDialog as WindowDialog
import io.github.mangi.nexo.ui.voice.SpeechVoicePresets
import java.util.Locale
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val VoiceRatePresets = listOf(0.8f, 0.9f, 1.0f, 1.15f, 1.25f, 1.5f)

internal data class CharacterVoiceOption(val id: String?, val label: String)

@Composable
internal fun rememberCharacterVoiceOptions(): List<CharacterVoiceOption> {
    val followGlobal = CharacterVoiceOption(null, "跟随全局朗读音色")
    val providers = listOf(
        TtsProvider.LOCAL to "本地",
        TtsProvider.QWEN to "千问",
        TtsProvider.DOUBAO to "豆包",
        TtsProvider.MINIMAX to "MiniMax",
        TtsProvider.GEMINI to "Gemini",
    )
    val items = mutableListOf(followGlobal)
    providers.forEach { (provider, tag) ->
        SpeechVoicePresets.forProvider(provider).take(6).forEach { preset ->
            items += CharacterVoiceOption(
                id = preset.id,
                label = "${stringResource(preset.name)}（$tag）",
            )
        }
    }
    return items
}

internal fun formatVoiceSummary(prefs: CharacterPreferences, options: List<CharacterVoiceOption>): String {
    val voiceLabel = prefs.voicePresetId?.let { id ->
        options.firstOrNull { it.id == id }?.label ?: "自定义音色：$id"
    } ?: "跟随全局设置"
    val rateNum = String.format(Locale.US, "%.2f", prefs.voiceRate).trimEnd('0').trimEnd('.')
    val rateLabel = if (rateNum.contains('.')) "${rateNum}x" else "${rateNum}.0x"
    return "$voiceLabel · $rateLabel"
}

internal fun formatMemoryScopeLabel(mode: CharacterMemoryIsolationMode): String = when (mode) {
    CharacterMemoryIsolationMode.PER_STORY -> "单剧情隔离"
    CharacterMemoryIsolationMode.CROSS_STORY_COMPANION -> "跨剧情延续"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CharacterVoiceBindingDialog(
    preferences: CharacterPreferences,
    options: List<CharacterVoiceOption>,
    onDismiss: () -> Unit,
    onSave: (voicePresetId: String?, voiceRate: Float) -> Unit,
) {
    var selectedPresetId by remember(preferences) { mutableStateOf(preferences.voicePresetId) }
    var customVoiceId by remember(preferences) {
        val isKnown = preferences.voicePresetId == null || options.any { it.id == preferences.voicePresetId }
        mutableStateOf(if (isKnown) "" else preferences.voicePresetId.orEmpty())
    }
    var selectedRate by remember(preferences) { mutableFloatStateOf(preferences.voiceRate) }
    val allOptionLabels = remember(options) { options.map { it.label } + "自定义音色 ID" }
    val currentIndex = remember(selectedPresetId, customVoiceId, options) {
        if (customVoiceId.isNotBlank()) options.size
        else options.indexOfFirst { it.id == selectedPresetId }.takeIf { it >= 0 } ?: 0
    }

    WindowDialog(
        show = true,
        title = "专属朗读音色",
        summary = "仅作用于该角色的语音播报；留空则使用系统默认音色。",
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            DialogChoicePreference(
                title = "朗读音色",
                value = allOptionLabels.getOrElse(currentIndex) { "跟随全局朗读音色" },
                options = allOptionLabels,
                selectedIndex = currentIndex,
                onSelectedIndexChange = { idx ->
                    if (idx < options.size) {
                        selectedPresetId = options[idx].id
                        customVoiceId = ""
                    } else {
                        if (customVoiceId.isBlank()) customVoiceId = selectedPresetId.orEmpty()
                    }
                },
            )
            if (currentIndex == options.size) {
                Spacer(Modifier.height(8.dp))
                TextField(
                    value = customVoiceId,
                    onValueChange = { customVoiceId = it },
                    label = "音色 ID（如 Cherry / zf_xiaoyi）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = "朗读语速",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                VoiceRatePresets.forEach { rate ->
                    val label = if (rate == 1.0f) "1.0x" else "${rate}x"
                    NexoChoiceChip(
                        text = label,
                        selected = kotlin.math.abs(selectedRate - rate) < 0.02f,
                        onClick = { selectedRate = rate },
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            NexoEqualButtonRow(
                actions = listOf(
                    NexoDialogActionSpec(text = "取消", onClick = onDismiss),
                    NexoDialogActionSpec(
                        text = "保存",
                        primary = true,
                        onClick = {
                            val finalVoice = if (currentIndex == options.size) {
                                customVoiceId.trim().takeIf { it.isNotEmpty() }
                            } else {
                                selectedPresetId
                            }
                            onSave(finalVoice, selectedRate)
                        },
                    ),
                ),
            )
        }
    }
}

@Composable
internal fun CharacterMemoryScopeDialog(
    current: CharacterMemoryIsolationMode,
    onDismiss: () -> Unit,
    onSelect: (CharacterMemoryIsolationMode) -> Unit,
) {
    var chosen by remember(current) { mutableStateOf(current) }
    val options = listOf(
        CharacterMemoryIsolationMode.PER_STORY to "每个剧情会话拥有独立记忆，互不干扰（默认）",
        CharacterMemoryIsolationMode.CROSS_STORY_COMPANION to "该角色在所有新旧剧情中延续同一份陪伴记忆",
    )
    WindowDialog(
        show = true,
        title = "记忆范围",
        summary = "决定该角色在开启多个剧情会话时是否共享长期剧情记忆。",
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            DialogChoicePreference(
                title = "记忆隔离模式",
                value = formatMemoryScopeLabel(chosen),
                options = options.map { (mode, desc) -> "${formatMemoryScopeLabel(mode)} · $desc" },
                selectedIndex = options.indexOfFirst { it.first == chosen }.coerceAtLeast(0),
                onSelectedIndexChange = { idx -> chosen = options[idx].first },
            )
            Spacer(Modifier.height(16.dp))
            NexoEqualButtonRow(
                actions = listOf(
                    NexoDialogActionSpec(text = "取消", onClick = onDismiss),
                    NexoDialogActionSpec(text = "确定", primary = true, onClick = { onSelect(chosen) }),
                ),
            )
        }
    }
}

@Composable
internal fun CharacterBoundPersonaDialog(
    boundPersonaId: String?,
    personas: List<UserPersonaProfile>,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit,
) {
    var chosen by remember(boundPersonaId) { mutableStateOf(boundPersonaId) }
    val labels = remember(personas) { listOf("跟随当前默认人设") + personas.map { it.name.ifBlank { "未命名人设" } } }
    val selectedIndex = remember(chosen, personas) {
        if (chosen == null) 0 else (personas.indexOfFirst { it.id == chosen }.takeIf { it >= 0 }?.plus(1) ?: 0)
    }
    WindowDialog(
        show = true,
        title = "绑定专属用户人设",
        summary = "为此角色指定专属身份；未指定时自动跟随当前启用的默认人设。",
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            DialogChoicePreference(
                title = "使用的人设",
                value = labels.getOrElse(selectedIndex) { "跟随当前默认人设" },
                options = labels,
                selectedIndex = selectedIndex,
                onSelectedIndexChange = { idx ->
                    chosen = if (idx == 0) null else personas.getOrNull(idx - 1)?.id
                },
            )
            Spacer(Modifier.height(16.dp))
            NexoEqualButtonRow(
                actions = listOf(
                    NexoDialogActionSpec(text = "取消", onClick = onDismiss),
                    NexoDialogActionSpec(text = "确定", primary = true, onClick = { onSelect(chosen) }),
                ),
            )
        }
    }
}

@Composable
internal fun CharacterSortDialog(
    current: CharacterSortMode,
    onDismiss: () -> Unit,
    onSelect: (CharacterSortMode) -> Unit,
) {
    var chosen by remember(current) { mutableStateOf(current) }
    val modes = CharacterSortMode.entries
    WindowDialog(
        show = true,
        title = "角色排序方式",
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            DialogChoicePreference(
                title = "排序依据",
                value = chosen.label,
                options = modes.map { it.label },
                selectedIndex = modes.indexOf(chosen).coerceAtLeast(0),
                onSelectedIndexChange = { idx -> chosen = modes[idx] },
            )
            Spacer(Modifier.height(16.dp))
            NexoEqualButtonRow(
                actions = listOf(
                    NexoDialogActionSpec(text = "取消", onClick = onDismiss),
                    NexoDialogActionSpec(text = "应用", primary = true, onClick = { onSelect(chosen) }),
                ),
            )
        }
    }
}
