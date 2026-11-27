package io.github.mangi.nexo.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.agent.runtime.RunInputForms
import io.github.mangi.nexo.ui.app.LocalAppearanceSettings
import io.github.mangi.nexo.ui.components.NexoTextButton as TextButton
import io.github.mangi.nexo.ui.components.NexoTextField as TextField
import io.github.zhh_lgtm.nexo.kernel.api.UserInputPart
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Answers are kept under stable IDs; labels are never used as identifiers or approval evidence. */
@Composable
internal fun StructuredUserInputCard(
    part: UserInputPart,
    onSubmit: (String) -> Unit,
    enabled: Boolean = true,
    onLater: (() -> Unit)? = null,
) {
    var selected by rememberSaveable(part.requestId) { mutableStateOf<Map<String, Set<String>>>(emptyMap()) }
    var texts by rememberSaveable(part.requestId) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var others by rememberSaveable(part.requestId) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var custom by rememberSaveable(part.requestId) { mutableStateOf<Set<String>>(emptySet()) }
    var error by remember(part.requestId) { mutableStateOf<String?>(null) }
    val colors = MiuixTheme.colorScheme
    val accent = colors.primary

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        part.questions.forEachIndexed { index, question ->
            val kindLabel = when (question.kind) {
                "multiple" -> if (question.maxSelections in 2..10) "可多选（最多 ${question.maxSelections} 项）" else "可多选"
                "text" -> "自由回答"
                else -> "单选"
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nexoGlassSurface(cornerRadius = 20.dp, elevated = false, shadowElevation = 1.dp)
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 问题编号胶囊 + 题型标签
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(accent.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 2.5.dp),
                        ) {
                            Text(
                                text = if (part.questions.size > 1) "Q${index + 1}" else "提问",
                                style = MiuixTheme.textStyles.footnote2.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = accent,
                            )
                        }
                        Text(
                            text = kindLabel,
                            style = MiuixTheme.textStyles.footnote2.copy(fontWeight = FontWeight.Medium),
                            color = colors.onSurfaceVariantSummary,
                        )
                    }
                    val answeredCount = selected[question.id].orEmpty().size +
                        (if (question.id in custom && others[question.id]?.isNotBlank() == true) 1 else 0) +
                        (if (question.kind == "text" && texts[question.id]?.isNotBlank() == true) 1 else 0)
                    if (answeredCount > 0) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(accent.copy(alpha = 0.12f))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "已选",
                                style = MiuixTheme.textStyles.footnote2.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = accent,
                            )
                        }
                    }
                }

                // 问题正文标题
                Text(
                    text = question.title,
                    style = MiuixTheme.textStyles.body1.copy(
                        fontSize = 15.5.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.onSurface,
                )

                // 选项列表
                if (question.options.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        question.options.forEachIndexed { optIdx, option ->
                            val checked = option.id in selected[question.id].orEmpty()
                            DecisionOption(
                                label = option.label,
                                description = option.description,
                                selected = checked,
                                enabled = enabled,
                                multiple = question.kind == "multiple",
                                badgeIndex = optIdx,
                            ) {
                                val current = selected[question.id].orEmpty()
                                val next = if (checked) {
                                    current - option.id
                                } else if (question.kind == "single") {
                                    setOf(option.id)
                                } else if (current.size < question.maxSelections) {
                                    current + option.id
                                } else {
                                    current
                                }
                                selected = selected + (question.id to next)
                                if (question.kind == "single") custom = custom - question.id
                                error = null
                            }
                        }

                        if (question.allowOther && question.kind != "text") {
                            val expanded = question.id in custom
                            DecisionOption(
                                label = "我自己填写",
                                description = "输入自定义方案或补充要求",
                                selected = expanded,
                                enabled = enabled,
                                multiple = question.kind == "multiple",
                                isCustomOption = true,
                            ) {
                                custom = if (expanded) custom - question.id else custom + question.id
                                if (!expanded && question.kind == "single") selected = selected - question.id
                                error = null
                            }
                        }
                    }
                }

                if (question.kind == "text") {
                    TextField(
                        value = texts[question.id].orEmpty(),
                        onValueChange = {
                            texts = texts + (question.id to it.take(question.maxLength))
                            error = null
                        },
                        enabled = enabled,
                        label = "请输入你的回答…",
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else if (question.allowOther) {
                    val expanded = question.id in custom
                    AnimatedVisibility(
                        visible = expanded,
                        enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                        exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                    ) {
                        TextField(
                            value = others[question.id].orEmpty(),
                            onValueChange = {
                                others = others + (question.id to it.take(question.maxLength))
                                error = null
                            },
                            enabled = enabled,
                            label = "填写你的具体决定或补充说明…",
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        )
                    }
                }
            }
        }

        error?.let { errText ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.error.copy(alpha = 0.12f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    text = errText,
                    style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.Medium),
                    color = colors.error,
                )
            }
        }

        DecisionFooter(
            onLater = onLater,
            enableSubmit = enabled,
            enabled = enabled,
            onSubmit = {
                val answers = JSONArray()
                part.questions.forEach { question ->
                    answers.put(
                        JSONObject()
                            .put("id", question.id)
                            .put(
                                "selected_ids",
                                JSONArray(
                                    question.options
                                        .filter { it.id in selected[question.id].orEmpty() }
                                        .map { it.id },
                                ),
                            )
                            .put("text", texts[question.id].orEmpty())
                            .put(
                                "other_text",
                                others[question.id].orEmpty().takeIf { question.id in custom }.orEmpty(),
                            ),
                    )
                }
                val raw = JSONObject().put("answers", answers).toString()
                if (runCatching { RunInputForms.answer(part.questions, raw) }.isSuccess) {
                    onSubmit(raw)
                } else {
                    error = "请完成必填项，并核对选择数量"
                }
            },
        )
    }
}

@Composable
internal fun DecisionOption(
    label: String,
    description: String = "",
    selected: Boolean,
    enabled: Boolean,
    multiple: Boolean = false,
    badgeIndex: Int = -1,
    isCustomOption: Boolean = false,
    onSelect: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    val accent = scheme.primary
    val appearance = LocalAppearanceSettings.current
    val cornerScale = appearance.buttonCornerScale.coerceIn(0.4f, 1.6f)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val badgeShape = if (multiple) RoundedCornerShape(8.dp) else CircleShape
    val badgeBg by animateColorAsState(
        targetValue = if (selected) accent else scheme.onSurface.copy(alpha = 0.08f),
        animationSpec = tween(160),
        label = "decision-badge-bg",
    )
    val letter = if (badgeIndex in 0..25) ('A' + badgeIndex).toString() else "•"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .semantics {
                this.selected = selected
                role = if (multiple) Role.Checkbox else Role.RadioButton
            }
            .nexoPressScale(interaction, enabled = enabled, pressedScale = 0.965f, label = "decision-opt-$label")
            .nexoControlSurface(
                cornerRadius = (15f * cornerScale).coerceIn(8f, 24f).dp,
                accent = accent,
                elevated = selected,
                selected = selected,
                pressed = pressed && enabled,
                shadowElevation = if (selected) 1.5.dp else 0.dp,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onSelect,
            )
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 左侧灵动序号/勾选徽章
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(badgeShape)
                .background(
                    if (selected) {
                        Brush.verticalGradient(listOf(accent.copy(alpha = 0.92f), accent))
                    } else {
                        Brush.verticalGradient(listOf(badgeBg, badgeBg))
                    },
                )
                .border(
                    width = if (selected) 0.8.dp else 0.6.dp,
                    color = if (selected) Color.White.copy(alpha = 0.45f) else scheme.onSurface.copy(alpha = 0.14f),
                    shape = badgeShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = Color.White,
                )
            } else if (isCustomOption) {
                Icon(
                    imageVector = Icons.Rounded.EditNote,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = scheme.onSurfaceVariantSummary,
                )
            } else {
                Text(
                    text = letter,
                    style = MiuixTheme.textStyles.footnote2.copy(
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = scheme.onSurfaceVariantSummary,
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MiuixTheme.textStyles.body2.copy(
                    fontSize = 14.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (selected) accent else scheme.onSurface,
            )
            if (description.isNotBlank()) {
                Text(
                    text = description,
                    style = MiuixTheme.textStyles.footnote2.copy(
                        fontSize = 12.sp,
                        lineHeight = 16.5.sp,
                    ),
                    color = scheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

@Composable
internal fun DecisionFooter(
    onLater: (() -> Unit)?,
    enableSubmit: Boolean,
    enabled: Boolean,
    onSubmit: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        onLater?.let {
            TextButton(
                text = "稍后决定",
                onClick = it,
                enabled = enabled,
                minHeight = 46.dp,
                cornerRadius = 15.dp,
                modifier = Modifier.weight(1f),
            )
        }
        TextButton(
            text = "确认并继续",
            onClick = onSubmit,
            enabled = enableSubmit,
            minHeight = 46.dp,
            cornerRadius = 15.dp,
            colors = ButtonDefaults.textButtonColorsPrimary(),
            modifier = Modifier.weight(if (onLater != null) 1.38f else 1f),
        )
    }
}

