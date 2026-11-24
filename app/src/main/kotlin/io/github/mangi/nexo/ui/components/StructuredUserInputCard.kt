package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import io.github.mangi.nexo.agent.runtime.RunInputForms
import io.github.zhh_lgtm.nexo.kernel.api.UserInputPart
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import io.github.mangi.nexo.ui.components.NexoTextButton as TextButton
import io.github.mangi.nexo.ui.components.NexoTextField as TextField
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Answers are kept under stable IDs; labels are never used as identifiers or approval evidence. */
@Composable
internal fun StructuredUserInputCard(part: UserInputPart, onSubmit: (String) -> Unit, enabled: Boolean = true,
    onLater: (() -> Unit)? = null,
) {
    var selected by rememberSaveable(part.requestId) { mutableStateOf<Map<String, Set<String>>>(emptyMap()) }
    var texts by rememberSaveable(part.requestId) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var others by rememberSaveable(part.requestId) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var custom by rememberSaveable(part.requestId) { mutableStateOf<Set<String>>(emptySet()) }
    var error by remember(part.requestId) { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        part.questions.forEachIndexed { index, question ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = if (part.questions.size > 1) "${index + 1}. ${question.title}" else question.title,
                    style = MiuixTheme.textStyles.body1)
                if (question.kind == "multiple") Text(text = "可多选",
                    style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                question.options.forEach { option ->
                    val checked = option.id in selected[question.id].orEmpty()
                    DecisionOption(option.label, option.description, checked, enabled, multiple = question.kind == "multiple") {
                        val current = selected[question.id].orEmpty()
                        val next = if (checked) current - option.id else if (question.kind == "single") setOf(option.id)
                            else if (current.size < question.maxSelections) current + option.id else current
                        selected = selected + (question.id to next)
                        if (question.kind == "single") custom = custom - question.id
                        error = null
                    }
                }
                if (question.kind == "text") TextField(value = texts[question.id].orEmpty(),
                    onValueChange = { texts = texts + (question.id to it.take(question.maxLength)) },
                    enabled = enabled, label = "填写回答", modifier = Modifier.fillMaxWidth())
                else if (question.allowOther) {
                    val expanded = question.id in custom
                    DecisionOption("我自己填写", selected = expanded, enabled = enabled, multiple = question.kind == "multiple") {
                        custom = if (expanded) custom - question.id else custom + question.id
                        if (!expanded && question.kind == "single") selected = selected - question.id
                        error = null
                    }
                    if (expanded) TextField(value = others[question.id].orEmpty(),
                        onValueChange = { others = others + (question.id to it.take(question.maxLength)) },
                        enabled = enabled, label = "填写你的决定", maxLines = 4, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        error?.let { Text(it, style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.error) }
        DecisionFooter(onLater = onLater, enableSubmit = enabled, enabled = enabled, onSubmit = {
            val answers = JSONArray()
            part.questions.forEach { question ->
                answers.put(JSONObject().put("id", question.id)
                    .put("selected_ids", JSONArray(question.options.filter { it.id in selected[question.id].orEmpty() }.map { it.id }))
                    .put("text", texts[question.id].orEmpty())
                    .put("other_text", others[question.id].orEmpty().takeIf { question.id in custom }.orEmpty()))
            }
            val raw = JSONObject().put("answers", answers).toString()
            if (runCatching { RunInputForms.answer(part.questions, raw) }.isSuccess) onSubmit(raw)
            else error = "请完成必填项，并核对选择数量"
        })
    }
}


@Composable
internal fun DecisionOption(
    label: String,
    description: String = "",
    selected: Boolean,
    enabled: Boolean,
    multiple: Boolean = false,
    onSelect: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp).defaultMinSize(minHeight = 48.dp)
        .semantics { this.selected = selected; role = if (multiple) Role.Checkbox else Role.RadioButton }
        .squircleSurface(if (selected) scheme.primary.copy(alpha = .13f) else scheme.surfaceContainerHigh, 15.dp)
        .clickable(enabled = enabled, onClick = onSelect).padding(horizontal = 13.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val icon = if (multiple) {
            if (selected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank
        } else if (selected) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked
        Icon(icon, null, Modifier.size(19.dp), tint = if (selected) scheme.primary else scheme.onSurfaceVariantSummary)
        Column(Modifier.weight(1f)) {
            Text(label, style = MiuixTheme.textStyles.body2)
            if (description.isNotBlank()) Text(description, style = MiuixTheme.textStyles.footnote2,
                color = scheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
internal fun DecisionFooter(onLater: (() -> Unit)?, enableSubmit: Boolean, enabled: Boolean, onSubmit: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
        onLater?.let { TextButton(text = "稍后回答", onClick = it, enabled = enabled, cornerRadius = 20.dp) }
        TextButton(text = "确认并继续", onClick = onSubmit, enabled = enableSubmit, cornerRadius = 20.dp,
            colors = ButtonDefaults.textButtonColorsPrimary())
    }
}
