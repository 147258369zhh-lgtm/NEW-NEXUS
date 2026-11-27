package io.github.mangi.nexo.ui.screens.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.ui.components.MiuixDialogActions
import io.github.mangi.nexo.ui.components.NexoSettingsCard
import io.github.mangi.nexo.ui.components.NexoSettingsDropdownPreference
import io.github.mangi.nexo.ui.components.NexoTextButton
import io.github.mangi.nexo.ui.components.NexoTextField
import io.github.mangi.nexo.ui.components.NexoWindowDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

// The stored value is the expression preference itself, not a localized label or a list index.
private enum class MemoryPersonaPreset(val label: String, val style: String) {
    Default("默认", ""),
    Concise("简洁", "表达简明直接，先给结论，只补充必要信息。"),
    Analytical("分析", "区分事实、推断和建议，先给结论，有取舍时列出核心依据。"),
    Professional("专业", "表达准确、条理清晰，采用专业而克制的语气。"),
    Friendly("亲和", "表达自然友善，用平易近人的语言说明要点。"),
}

private val personaOptions = MemoryPersonaPreset.entries.map { it.label } + "自定义"
private const val MAX_PERSONA_LENGTH = 320

/** [save] persists the preference and the caller supplies the freshly read [persona] on success. */
@Composable
internal fun MemoryPersonaPage(
    persona: Result<String>?,
    retry: () -> Unit,
    save: suspend (String) -> Result<Boolean>,
) {
    val scope = rememberCoroutineScope()
    val current = persona?.getOrNull()
    val presetIndex = MemoryPersonaPreset.entries.indexOfFirst { it.style == current }
    val isCustom = current != null && presetIndex < 0
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    val cleanDraft = draft.trim()
    val tooLong = cleanDraft.length > MAX_PERSONA_LENGTH
    val canSave = !saving && current != null && cleanDraft.isNotEmpty() && cleanDraft != current && !tooLong

    fun openEditor() {
        if (saving || current == null) return
        draft = if (isCustom) current else ""
        saveFailed = false
        editing = true
    }

    fun persist(style: String) {
        if (saving || current == null || current == style) return
        saving = true
        saveFailed = false
        scope.launch {
            try {
                if (save(style).getOrDefault(false)) editing = false else saveFailed = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                saveFailed = true
            } finally {
                saving = false
            }
        }
    }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        NexoSettingsCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
            NexoSettingsDropdownPreference(
                title = "表达风格",
                items = personaOptions,
                selectedIndex = if (isCustom) personaOptions.lastIndex else presetIndex.coerceAtLeast(0),
                showValue = current != null,
                enabled = current != null && !saving,
                onSelectedIndexChange = { index ->
                    if (index == personaOptions.lastIndex) openEditor()
                    else MemoryPersonaPreset.entries.getOrNull(index)?.let { persist(it.style) }
                },
            )
        }
        if (current != null) {
            NexoSettingsCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("当前表达偏好", style = MiuixTheme.textStyles.title4)
                    Text(current.ifBlank { "使用模型默认表达，不额外添加人格指令。" },
                        style = MiuixTheme.textStyles.body1)
                }
            }
        }
        if (isCustom) {
            NexoTextButton(
                text = "编辑自定义风格",
                modifier = Modifier.fillMaxWidth(),
                enabled = !saving,
                onClick = ::openEditor,
            )
        }
        if (persona == null) {
            Text("正在读取…", style = MiuixTheme.textStyles.footnote1)
        } else if (persona.isFailure) {
            Text("人格设定读取失败。", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.error)
            NexoTextButton("重试", onClick = retry, colors = ButtonDefaults.textButtonColorsPrimary())
        }
        if (saveFailed && !editing) {
            Text("风格未保存，请重试。", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.error)
        }
    }

    NexoWindowDialog(
        show = editing,
        title = "自定义表达风格",
        onDismissRequest = { if (!saving) { editing = false; saveFailed = false } },
    ) {
        Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
            NexoTextField(
                value = draft,
                onValueChange = { draft = it; saveFailed = false },
                label = "表达偏好",
                enabled = !saving,
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
            val error = when {
                tooLong -> "最多 $MAX_PERSONA_LENGTH 字符。"
                saveFailed -> "风格未保存，请检查内容后重试。"
                else -> null
            }
            if (error != null) Text(
                error,
                modifier = Modifier.padding(top = 8.dp),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.error,
            )
        }
        MiuixDialogActions(
            confirmText = if (saving) "正在保存…" else "保存",
            cancelText = "取消",
            confirmEnabled = canSave,
            cancelEnabled = !saving,
            onCancel = { editing = false; saveFailed = false },
            onConfirm = { if (canSave) persist(cleanDraft) },
        )
    }
}
