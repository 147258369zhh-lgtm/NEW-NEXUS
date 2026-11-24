@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.mangi.nexo.ui.components

import android.graphics.ImageDecoder
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.agent.workflow.*
import io.github.mangi.nexo.ui.voice.ComposerVoiceOrb
import io.github.mangi.nexo.ui.markdown.MarkdownTone
import io.github.mangi.nexo.ui.markdown.StaticMarkdown
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val NotebookHeaderHeight = 60.dp
internal val NotebookHeaderIconSize = 38.dp
internal val NotebookFilterChipHeight = 34.dp
internal val NotebookActionPillHeight = 38.dp
internal val NotebookPrimaryButtonHeight = 44.dp
internal val NotebookFloatingFabSize = 52.dp

/** 笔记本纸张与筛选胶囊：玻璃皮肤下启用柔和光学半透卡面，经典皮肤保留原有纯净底色。 */
@Composable internal fun Modifier.notebookPaper(selected: Boolean = false, radius: Int = 20): Modifier {
    val tokens = io.github.mangi.nexo.ui.app.LocalNexoDesignTokens.current
    if (tokens.skin.isGlass) {
        return nexoGlassSurface(
            cornerRadius = radius.dp,
            selected = selected,
            elevated = false,
            shadowElevation = if (selected) 3.dp else 1.5.dp,
        )
    }
    val colors = MiuixTheme.colorScheme
    val shape = smoothShape(radius.dp)
    return clip(shape).background(if (selected) colors.primary.copy(alpha = .10f) else colors.surfaceContainerHigh)
        .border(if (selected) 1.5.dp else .5.dp, if (selected) colors.primary else colors.outline.copy(alpha = .45f), shape)
}

/** 统一顶部工具栏图标按钮（38dp 正圆玻璃按钮），替代原先大小不一的裸图标。 */
@Composable internal fun NotebookIcon(icon: ImageVector, label: String, onClick: () -> Unit, enabled: Boolean = true) {
    NexoGlassIconButton(
        onClick = onClick,
        enabled = enabled,
        size = NotebookHeaderIconSize,
        elevated = false,
        modifier = Modifier.semantics { contentDescription = label },
    ) {
        NexoSculptedIcon(
            icon = icon,
            contentDescription = label,
            size = 19.dp,
            tint = MiuixTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
        )
    }
}

/** 统一轻量胶囊次级按钮（34dp 高度），用于多选批操作、附件操作、来源跳转等场景。 */
@Composable internal fun NotebookTextAction(
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val accent = if (destructive) StatusError else colors.primary
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        modifier = modifier
            .heightIn(min = NotebookFilterChipHeight)
            .nexoPressScale(interaction, enabled = true, pressedScale = 0.96f, label = "nb-act-$label")
            .nexoControlSurface(
                cornerRadius = 17.dp,
                accent = accent,
                elevated = false,
                selected = false,
                pressed = pressed,
                shadowElevation = 0.dp,
            )
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        icon?.let {
            NexoSculptedIcon(icon = it, contentDescription = null, size = 15.dp, tint = accent)
        }
        Text(
            text = label,
            color = accent,
            style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.Medium),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 统一弹窗选项列表行：与设置页列表视觉对齐，支持可选前导图标与危险项着色。 */
@Composable internal fun NotebookOption(
    label: String,
    icon: ImageVector? = null,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val tint = if (destructive) StatusError else colors.onSurface
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .nexoPressScale(interaction, enabled = true, pressedScale = 0.98f, label = "nb-opt-$label")
            .nexoControlSurface(
                cornerRadius = 14.dp,
                accent = if (destructive) StatusError else colors.primary,
                elevated = false,
                selected = false,
                pressed = pressed,
                shadowElevation = 0.dp,
            )
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        icon?.let {
            NexoSculptedIcon(
                icon = it,
                contentDescription = null,
                size = 18.dp,
                tint = if (destructive) StatusError else colors.primary,
            )
        }
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.Medium),
            color = tint,
        )
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = colors.onSurfaceVariantSummary.copy(alpha = 0.55f),
        )
    }
}

/** 统一标准玻璃胶囊按钮，默认 38dp（与顶栏 38dp 圆形按钮完全齐平），可传入 44dp 与主按钮配对。 */
@Composable internal fun NotebookPill(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    height: androidx.compose.ui.unit.Dp = NotebookActionPillHeight,
) {
    val colors = MiuixTheme.colorScheme
    val glass = io.github.mangi.nexo.ui.app.LocalNexoDesignTokens.current.skin.isGlass
    val accent = if (primary) colors.primary else colors.onSurfaceVariantSummary
    val contentTint = (if (primary) colors.primary else colors.onSurface).copy(alpha = if (enabled) 1f else 0.42f)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner = height / 2
    Row(
        modifier = modifier
            .heightIn(min = height)
            .nexoPressScale(interaction, enabled = enabled, pressedScale = 0.96f, label = "nb-pill-$label")
            .then(
                if (glass) {
                    Modifier.nexoControlSurface(
                        cornerRadius = corner,
                        accent = accent,
                        elevated = primary,
                        selected = primary,
                        pressed = pressed && enabled,
                        shadowElevation = 0.dp,
                    )
                } else {
                    Modifier
                        .clip(smoothShape(corner))
                        .background(if (primary) colors.primary.copy(alpha = 0.14f) else colors.surfaceContainerHigh)
                },
            )
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        NexoSculptedIcon(icon = icon, contentDescription = null, size = 16.dp, tint = contentTint)
        Text(
            text = label,
            style = MiuixTheme.textStyles.body2.copy(fontWeight = FontWeight.SemiBold),
            color = contentTint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 统一实心强调主行动胶囊按钮（44dp 高度），与配对次级按钮共用同一胶囊比例与按压反馈。 */
@Composable internal fun NotebookPrimaryAction(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = NotebookPrimaryButtonHeight,
) {
    val colors = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val shape = smoothShape(height / 2)
    val fillBrush = if (enabled) {
        Brush.verticalGradient(listOf(colors.primary, colors.primary.copy(alpha = 0.88f)))
    } else {
        Brush.verticalGradient(listOf(colors.primary.copy(alpha = 0.38f), colors.primary.copy(alpha = 0.34f)))
    }
    Row(
        modifier = modifier
            .heightIn(min = height)
            .nexoPressScale(interaction, enabled = enabled, pressedScale = 0.96f, label = "nb-primary-$label")
            .then(
                if (enabled) {
                    Modifier.shadow(
                        elevation = 5.dp,
                        shape = shape,
                        ambientColor = colors.primary.copy(alpha = 0.24f),
                        spotColor = colors.primary.copy(alpha = 0.28f),
                    )
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .background(fillBrush)
            .border(
                width = 0.75.dp,
                color = Color.White.copy(alpha = if (enabled) 0.34f else 0.14f),
                shape = shape,
            )
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = colors.onPrimary.copy(alpha = if (enabled) 1f else 0.72f))
        Text(
            text = label,
            style = MiuixTheme.textStyles.body2.copy(fontWeight = FontWeight.SemiBold),
            color = colors.onPrimary.copy(alpha = if (enabled) 1f else 0.72f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 底部新建笔记悬浮按钮：与左侧录音按钮严格统一为 52dp 正圆玻璃球形态。 */
@Composable internal fun NotebookComposeButton(onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(NotebookFloatingFabSize)
            .nexoPressScale(interaction, enabled = true, pressedScale = 0.91f, label = "nb-compose-fab")
            .shadow(
                elevation = 8.dp,
                shape = CircleShape,
                ambientColor = colors.primary.copy(alpha = 0.26f),
                spotColor = colors.primary.copy(alpha = 0.32f),
            )
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(colors.primary, colors.primary.copy(alpha = 0.88f))))
            .border(0.85.dp, Color.White.copy(alpha = 0.38f), CircleShape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "手动新建笔记" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.EditNote, "手动新建笔记", Modifier.size(24.dp), tint = colors.onPrimary)
    }
}

/** 统一筛选胶囊（34dp 高度）：告别原先笨重的 48dp 高条形。 */
@Composable internal fun NotebookFilter(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val glass = io.github.mangi.nexo.ui.app.LocalNexoDesignTokens.current.skin.isGlass
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier = Modifier
            .heightIn(min = NotebookFilterChipHeight)
            .nexoPressScale(interaction, enabled = true, pressedScale = 0.95f, label = "nb-filter-$label")
            .then(
                when {
                    glass -> Modifier.nexoControlSurface(
                        cornerRadius = 17.dp,
                        accent = colors.primary,
                        elevated = selected,
                        selected = selected,
                        pressed = pressed,
                        shadowElevation = 0.dp,
                    )
                    selected -> Modifier.clip(CircleShape).background(colors.primary)
                    else -> Modifier.clip(CircleShape).background(colors.surfaceContainerHigh)
                },
            )
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote1.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
            color = when {
                glass && selected -> colors.primary
                glass -> colors.onSurfaceVariantSummary
                selected -> colors.onPrimary
                else -> colors.onSurfaceVariantSummary
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable internal fun NotebookSearch(query: String, onChange: (String) -> Unit) {
    val glass = io.github.mangi.nexo.ui.app.LocalNexoDesignTokens.current.skin.isGlass
    val colors = MiuixTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .then(
                if (glass) Modifier.nexoFieldSurface(cornerRadius = 22.dp)
                else Modifier.clip(smoothShape(22.dp)).background(colors.surfaceContainerHigh),
            )
            .heightIn(min = 44.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Search, null, Modifier.size(18.dp), tint = colors.onSurfaceVariantSummary)
        BasicTextField(query, onValueChange = onChange, singleLine = true, modifier = Modifier.weight(1f).semantics { contentDescription = "搜索笔记" },
            textStyle = MiuixTheme.textStyles.body2.copy(color = colors.onSurface), cursorBrush = SolidColor(colors.primary),
            decorationBox = { inner -> Box {
                if (query.isBlank()) Text("搜索笔记、录音文字", style = MiuixTheme.textStyles.body2, color = colors.onSurfaceVariantSummary)
                inner()
            } })
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = "清空搜索") { onChange("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, "清空搜索", Modifier.size(15.dp), tint = colors.onSurfaceVariantSummary)
            }
        }
    }
}

@Composable internal fun NotebookEmptyState(query: String, folder: String, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    Column(modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        NexoIconTile(
            icon = if (folder == "trash") Icons.Rounded.DeleteOutline else Icons.Rounded.EditNote,
            tone = NexoIconTone.MODEL,
            accentColor = colors.primary,
            size = 52.dp,
            glyphSize = 26.dp,
        )
        Text(if (query.isNotBlank()) "没有找到相关笔记" else if (folder == "trash") "最近删除为空" else "把想法留在这里", style = MiuixTheme.textStyles.title4)
        if (query.isBlank() && folder != "trash") Text("轻点左下角录音或右下角新建，随时记录灵感。", style = MiuixTheme.textStyles.body2, color = colors.onSurfaceVariantSummary)
    }
}

/** 底部语音速记悬浮按钮：与右侧新建按钮严格统一为 52dp 正圆高光玻璃球形态。 */
@Composable internal fun NotebookRecordButton(active: Boolean, level: () -> Float, onClick: () -> Unit) {
    val label = if (active) "返回录音" else "录音记笔记"
    val colors = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val glass = io.github.mangi.nexo.ui.app.LocalNexoDesignTokens.current.skin.isGlass
    Box(
        modifier = Modifier
            .size(NotebookFloatingFabSize)
            .nexoPressScale(interaction, enabled = true, pressedScale = 0.91f, label = "nb-record-fab")
            .then(
                if (glass) {
                    Modifier.nexoControlSurface(
                        cornerRadius = NotebookFloatingFabSize / 2,
                        accent = colors.primary,
                        elevated = true,
                        selected = active,
                        pressed = pressed,
                        shadowElevation = 6.dp,
                    )
                } else {
                    Modifier
                        .shadow(6.dp, CircleShape)
                        .clip(CircleShape)
                        .background(colors.surfaceContainerHigh)
                },
            )
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        ComposerVoiceOrb(active = active, level = level, modifier = Modifier.size(44.dp))
        Icon(Icons.Rounded.Mic, null, Modifier.size(21.dp), tint = if (active) colors.primary else colors.onSurface)
    }
}

private val LegacyRecordingTitle = Regex("^\\d{1,2} 月 \\d{1,2} 日 .*的语音记录$")

@Composable internal fun NotebookCard(note: NotebookSummary, selected: Boolean, repository: NotebookRepository,
    onClick: () -> Unit, onLongClick: () -> Unit, allowPlayback: Boolean, playing: String?, onPlay: (String) -> Unit) {
    val preview = note.preview.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && it != "〔附件〕" }.joinToString("\n")
    val first = preview.lineSequence().firstOrNull().orEmpty()
    val explicitTitle = note.title.takeUnless { note.recording != null && (it == "语音笔记" || LegacyRecordingTitle.matches(it)) }.orEmpty()
    val title = explicitTitle.ifBlank { first.take(72) }.ifBlank { if (note.recording != null) "语音笔记" else "附件笔记" }
    val excerpt = if (explicitTitle.isBlank() && first.isNotBlank()) preview.removePrefix(title).trimStart() else preview
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Column(Modifier.fillMaxWidth().notebookPaper(selected, radius = 20)
        .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, Modifier.weight(1f), style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (note.pinned) Icon(Icons.Rounded.PushPin, "已置顶", Modifier.size(14.dp), tint = MiuixTheme.colorScheme.primary)
            if (selected) Icon(Icons.Rounded.CheckCircle, "已选择", Modifier.size(17.dp), tint = MiuixTheme.colorScheme.primary)
        }
        if (excerpt.isNotBlank()) Text(excerpt, style = MiuixTheme.textStyles.body2, maxLines = 3,
            overflow = TextOverflow.Ellipsis, color = muted)
        note.thumbnail?.let { NotebookThumbnail(repository, it, Modifier.fillMaxWidth().height(88.dp).clip(smoothShape(12.dp))) }
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            note.recording?.let { audio ->
                val label = if (playing == audio) "停止语音笔记" else "播放语音笔记"
                if (allowPlayback) Box(
                    Modifier
                        .size(28.dp)
                        .nexoControlSurface(cornerRadius = 14.dp, accent = MiuixTheme.colorScheme.primary, selected = playing == audio, elevated = false, shadowElevation = 0.dp)
                        .clickable(role = Role.Button, onClickLabel = label) { onPlay(audio) }
                        .semantics { contentDescription = label },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (playing == audio) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, null,
                        Modifier.size(16.dp), tint = MiuixTheme.colorScheme.primary)
                } else Icon(Icons.Rounded.Mic, null, Modifier.size(14.dp), tint = muted)
            }
            Text(notebookCardDate(note.updatedAt), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.5.sp), color = muted)
            if (note.attachmentCount > (if (note.recording != null) 1 else 0)) {
                Icon(Icons.Rounded.AttachFile, "有附件", Modifier.size(14.dp), tint = muted)
            }
        }
    }
}

private fun notebookCardDate(time: Long): String {
    val day = java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    val today = java.time.LocalDate.now()
    return when (day) {
        today -> DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(time))
        today.minusDays(1) -> "昨天"
        else -> DateFormat.getDateInstance(DateFormat.SHORT).format(Date(time))
    }
}

@Composable internal fun NotebookEditor(entry: NotepadEntry, model: NotebookEditorState, preview: Boolean, folder: String,
    onOpenAttachment: (String) -> Unit, onRemoveAttachment: (String) -> Unit, playing: String?, audioBusy: Boolean,
    onTranscribe: (String) -> Unit, modifier: Modifier, onOpenNote: (String) -> Unit = {}) {
    val scroll = key(entry.id) { rememberScrollState() }
    Column(modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 24.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Text("$folder · ${notebookDate(entry.updatedAt)}", style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        BasicTextField(entry.title, onValueChange = model::changeTitle, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "笔记标题" }, enabled = !model.closing,
            textStyle = MiuixTheme.textStyles.title2.copy(color = MiuixTheme.colorScheme.onSurface, fontSize = 25.sp, fontWeight = FontWeight.Medium),
            cursorBrush = SolidColor(MiuixTheme.colorScheme.primary), decorationBox = { inner -> Box {
                if (entry.title.isBlank()) Text("标题", style = MiuixTheme.textStyles.title2.copy(fontSize = 25.sp), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                inner()
            } })
        if (preview) {
            val content = entry.text.replace(Regex("!?\\[[^]]*]\\(notepad:[^)]+\\)"), "")
                .replace(Regex("(?m)^- \\[[^]\\n]+]\\(notepad-note:[^)]+\\)\\n?"), "")
            if (entry.source == "notebook-ai") Text(content, style = MiuixTheme.textStyles.body1)
            else StaticMarkdown(content, MarkdownTone.Answer)
            val tasks = Regex("(?m)^- \\[([ xX])] (.*)$").findAll(entry.text).toList()
            tasks.forEach { task -> Row(Modifier.fillMaxWidth().clickable {
                val at = task.range.first + 3
                model.change(entry.copy(text = entry.text.replaceRange(at, at + 1, if (task.groupValues[1] == " ") "x" else " ")))
            }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (task.groupValues[1] == " ") Icons.Rounded.CheckBoxOutlineBlank else Icons.Rounded.CheckBox, null, tint = MiuixTheme.colorScheme.primary)
                Text(task.groupValues[2], Modifier.padding(start = 10.dp))
            } }
        } else BasicTextField(model.body, onValueChange = model::changeBody, enabled = !model.closing,
            modifier = Modifier.fillMaxWidth().heightIn(min = if (entry.attachments.isEmpty()) 240.dp else 48.dp).semantics { contentDescription = "笔记正文" },
            visualTransformation = NotebookTextStyle, textStyle = MiuixTheme.textStyles.body1.copy(color = MiuixTheme.colorScheme.onSurface, fontSize = 16.sp, lineHeight = 28.sp),
            cursorBrush = SolidColor(MiuixTheme.colorScheme.primary), decorationBox = { inner -> Box {
                if (entry.text.isEmpty()) Text("开始记录…", color = MiuixTheme.colorScheme.onSurfaceVariantSummary); inner()
            } })
        val organized by remember(entry.id, entry.revision) { model.repository.autoResult(entry.id, entry.revision) }.collectAsState(initial = null)
        organized?.let { NotebookAutoResultCard(it) }
        notebookSourceLinks(entry.text).forEach { source -> NotebookTextAction("来源 · ${source.title}") { onOpenNote(source.id) } }
        entry.attachments.forEachIndexed { index, name ->
            val isAudio = name.endsWith(".wav")
            val isImage = name.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif")
            Column(Modifier.fillMaxWidth().notebookPaper(radius = 16).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isImage) NotebookThumbnail(model.repository, name, Modifier.fillMaxWidth().height(210.dp).clickable { onOpenAttachment(name) }, maxEdge = 768)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(if (isAudio) Icons.Rounded.GraphicEq else if (isImage) Icons.Rounded.Image else Icons.Rounded.AttachFile,
                        null, Modifier.size(19.dp), tint = MiuixTheme.colorScheme.primary)
                    Text(if (isAudio) "原始录音" else if (isImage) "图片 ${index + 1}" else "${name.substringAfterLast('.').uppercase()} 附件", style = MiuixTheme.textStyles.body2)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NotebookTextAction(
                        label = if (playing == name) "停止播放" else if (isAudio) "播放" else "打开",
                        icon = if (playing == name) Icons.Rounded.Stop else if (isAudio) Icons.Rounded.PlayArrow else Icons.AutoMirrored.Rounded.OpenInNew,
                    ) { onOpenAttachment(name) }
                    if (isAudio) NotebookTextAction(
                        label = if (audioBusy) "正在转写…" else "转文字",
                        icon = Icons.Rounded.AutoAwesome,
                    ) { if (!audioBusy) onTranscribe(name) }
                    NotebookTextAction(
                        label = "移除",
                        icon = Icons.Rounded.DeleteOutline,
                        destructive = true,
                    ) { onRemoveAttachment(name) }
                }
                entry.transcripts[name]?.let { Text(it, style = MiuixTheme.textStyles.body2) }
            }
        }
        Spacer(Modifier.height(36.dp))
    }
}

/** 底部编辑悬浮玻璃胶囊工具栏，统一图标尺寸、均分列宽与按压回弹手感。 */
@Composable internal fun NotebookEditorToolbar(onFormat: () -> Unit, onTodo: () -> Unit, onImage: () -> Unit,
    onCamera: () -> Unit, onAttachment: () -> Unit) {
    val glass = io.github.mangi.nexo.ui.app.LocalNexoDesignTokens.current.skin.isGlass
    val colors = MiuixTheme.colorScheme
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (glass) Modifier.nexoGlassSurface(cornerRadius = 24.dp, elevated = true, shadowElevation = 4.dp)
                    else Modifier.clip(smoothShape(24.dp)).background(colors.surfaceContainerHigh),
                )
                .padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(
                Triple("格式", Icons.Rounded.TextFormat, onFormat),
                Triple("待办", Icons.Rounded.Checklist, onTodo),
                Triple("图片", Icons.Rounded.Image, onImage),
                Triple("拍照", Icons.Rounded.PhotoCamera, onCamera),
                Triple("附件", Icons.Rounded.AttachFile, onAttachment),
            ).forEach { (label, icon, callback) ->
                val interaction = remember { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .nexoPressScale(interaction, enabled = true, pressedScale = 0.94f, label = "nb-tb-$label")
                        .clip(smoothShape(16.dp))
                        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = callback)
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(icon, null, Modifier.size(20.dp), tint = colors.onSurface)
                    Text(label, style = MiuixTheme.textStyles.footnote2.copy(fontWeight = FontWeight.Medium), color = colors.onSurfaceVariantSummary)
                }
            }
        }
    }
}

@Composable internal fun NotebookThumbnail(repository: NotebookRepository, name: String, modifier: Modifier, maxEdge: Int = 400) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, name, maxEdge) {
        value = withContext(Dispatchers.IO) { runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(repository.attachment(name))) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val width = info.size.width
                val height = info.size.height
                require(width in 1..100_000 && height in 1..100_000)
                val scale = (maxEdge.toFloat() / maxOf(width, height)).coerceAtMost(1f)
                decoder.setTargetSize((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1))
            }
        }.getOrNull() }
    }
    bitmap?.let { Image(it.asImageBitmap(), "笔记图片", modifier.clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop) }
}

internal fun notebookDate(time: Long): String = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(time))

internal fun notebookSourceLinks(text: String): List<NotebookAiSource> =
    Regex("\\[([^]\\n]{1,300})]\\(notepad-note:([^()\\s]{1,512})\\)")
        .findAll(text).map { NotebookAiSource(android.net.Uri.decode(it.groupValues[2]), it.groupValues[1]) }.distinctBy { it.id }.toList()
