package io.github.mangi.nexo.ui.screens.prompt

import io.github.mangi.nexo.ui.navigation.EntryBackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.prompt.PromptBlock
import io.github.mangi.nexo.agent.prompt.PromptBlockPosition
import io.github.mangi.nexo.agent.prompt.PromptInjectionStore
import io.github.mangi.nexo.agent.prompt.PromptIssueLevel
import io.github.mangi.nexo.agent.prompt.PromptAnalysisReport
import io.github.mangi.nexo.agent.prompt.PromptTemplate
import io.github.mangi.nexo.agent.prompt.PromptStage
import io.github.mangi.nexo.ui.components.NexoChoiceChip
import io.github.mangi.nexo.ui.components.MiuixDialogActions
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import io.github.mangi.nexo.ui.components.NexoSettingsTabs
import io.github.zhh_lgtm.nexo.ui.foundation.LocalNexoThemeTokens
import io.github.zhh_lgtm.nexo.ui.foundation.NexoHairlineDivider
import kotlinx.coroutines.launch
import org.json.JSONArray
import io.github.mangi.nexo.ui.components.NexoSettingsCard as Card
import top.yukonga.miuix.kmp.basic.Icon
import io.github.mangi.nexo.ui.components.NexoIconButton as IconButton
import io.github.mangi.nexo.ui.components.NexoSettingsSmallTitle as SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import io.github.mangi.nexo.ui.components.NexoTextButton as TextButton
import io.github.mangi.nexo.ui.components.NexoTextField as TextField
import io.github.mangi.nexo.ui.components.NexoSettingsSwitchPreference as SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.mangi.nexo.ui.components.NexoWindowDialog as WindowDialog
import java.util.UUID

private val PromptBlocksSaver = Saver<MutableState<List<PromptBlock>>, String>(
    save = { state -> JSONArray(state.value.map(PromptBlock::toJson)).toString() },
    restore = { raw ->
        val restored = runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                array.optJSONObject(index)?.let(PromptBlock::fromJson)
            }
        }.getOrDefault(emptyList())
        mutableStateOf(restored)
    },
)

@Composable
internal fun PromptTemplateEditorScreen(
    template: PromptTemplate,
    store: PromptInjectionUiStore,
    onBack: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val pageHorizontal = LocalNexoThemeTokens.current.spacing.pageHorizontal
    val baselineBlocks = remember(template.id, template.blocks) {
        template.blocks.sortedWith(PromptTemplate.BLOCK_ORDER)
    }
    var name by rememberSaveable(template.id) { mutableStateOf(template.name) }
    var description by rememberSaveable(template.id) { mutableStateOf(template.description) }
    var enabled by rememberSaveable(template.id) { mutableStateOf(template.enabled) }
    var rawMode by rememberSaveable(template.id) { mutableStateOf(template.rawMode) }
    var blocks by rememberSaveable(template.id, saver = PromptBlocksSaver) { mutableStateOf(baselineBlocks) }
    var error by rememberSaveable(template.id) { mutableStateOf<String?>(null) }
    var saving by remember(template.id) { mutableStateOf(false) }
    var showDiscard by rememberSaveable(template.id) { mutableStateOf(false) }
    var selectedTab by rememberSaveable(template.id) { mutableIntStateOf(0) }
    val metadataListState = rememberLazyListState()
    val blocksListState = rememberLazyListState()
    val setBlocks: (List<PromptBlock>) -> Unit = { next -> blocks = next }

    val dirty = name != template.name || description != template.description ||
        enabled != template.enabled || rawMode != template.rawMode || blocks != baselineBlocks
    val analysis: PromptAnalysisReport = remember(name, description, enabled, rawMode, blocks) {
        store.analyzeTemplate(
            template.copy(
                name = name.trim(),
                description = description.trim(),
                enabled = enabled,
                rawMode = rawMode,
                blocks = blocks.mapIndexed { index, block -> block.copy(order = index * 10) },
            ),
        )
    }
    val nameRequired = stringResource(R.string.prompt_injection_name_required)
    val saveFailed = stringResource(R.string.prompt_injection_save_failed)
    val saveSuccess = stringResource(R.string.prompt_injection_save_success)
    val requestBack: () -> Unit = {
        if (dirty && !saving) showDiscard = true else if (!saving) onBack()
    }
    val save: () -> Unit = {
        if (!saving) {
            if (name.isBlank()) {
                error = nameRequired
            } else {
                error = null
                saving = true
                val normalized = blocks.mapIndexed { index, block ->
                    block.copy(
                        title = block.title.trim().take(PromptInjectionStore.MAX_BLOCK_TITLE_CHARS),
                        content = block.content.trim().take(PromptInjectionStore.MAX_BLOCK_CHARS),
                        order = index * 10,
                    )
                }
                val next = template.copy(
                    name = name.trim().take(PromptInjectionStore.MAX_TEMPLATE_NAME_CHARS),
                    description = description.trim().take(PromptInjectionStore.MAX_DESCRIPTION_CHARS),
                    enabled = enabled,
                    rawMode = rawMode,
                    blocks = normalized,
                )
                scope.launch {
                    val succeeded = store.saveTemplate(next)
                    saving = false
                    if (succeeded) {
                        val warning = store.status?.takeIf(String::isNotBlank)
                        store.report(if (warning != null) "$saveSuccess（注意：$warning）" else saveSuccess)
                        onSaved()
                    } else {
                        error = store.validationError ?: saveFailed
                    }
                }
            }
        }
    }

    EntryBackHandler { requestBack() }
    MiuixScaffoldPage(
        title = if (template.name.isBlank()) {
            stringResource(R.string.prompt_injection_new)
        } else {
            stringResource(R.string.prompt_injection_edit_template)
        },
        onBack = requestBack,
        listState = if (selectedTab == 0) metadataListState else blocksListState,
        aboveContent = {
            NexoSettingsTabs(
                tabs = listOf(
                    stringResource(R.string.prompt_injection_template_info),
                    stringResource(R.string.prompt_injection_blocks),
                ),
                selectedTab = selectedTab,
                onTabSelected = { selectedTab = it },
            )
        },
        actions = {
            TextButton(
                text = if (saving) stringResource(R.string.prompt_injection_saving) else stringResource(R.string.prompt_injection_save),
                enabled = !saving && name.isNotBlank(),
                onClick = save,
            )
        },
    ) {
        error?.let { message ->
            item(key = "editor_error") {
                PromptInlineStatus(
                    text = message,
                    isError = true,
                    modifier = Modifier.padding(horizontal = pageHorizontal, vertical = 8.dp),
                )
            }
        }
        if (selectedTab == 0) {
            item(key = "editor_meta") {
                Column {
                    SmallTitle(stringResource(R.string.prompt_injection_template_info))
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = pageHorizontal, vertical = 4.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                TextField(
                                    value = name,
                                    onValueChange = {
                                        name = it.take(PromptInjectionStore.MAX_TEMPLATE_NAME_CHARS)
                                        error = null
                                    },
                                    label = stringResource(R.string.prompt_injection_name),
                                    useLabelAsPlaceholder = true,
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                TextField(
                                    value = description,
                                    onValueChange = { description = it.take(PromptInjectionStore.MAX_DESCRIPTION_CHARS) },
                                    label = stringResource(R.string.prompt_injection_description),
                                    useLabelAsPlaceholder = true,
                                    minLines = 2,
                                    maxLines = 5,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            NexoHairlineDivider(startInset = 16.dp, endInset = 16.dp)
                            SwitchPreference(
                                title = stringResource(R.string.prompt_injection_template_enabled),
                                summary = stringResource(R.string.prompt_injection_template_enabled_summary),
                                checked = enabled,
                                onCheckedChange = { enabled = it },
                            )
                            NexoHairlineDivider(startInset = 16.dp, endInset = 16.dp)
                            SwitchPreference(
                                title = "原生直注模式（去除包装标签）",
                                summary = "直接发送原始指令文本，不包裹 <nexo_prompt_template> 或免责声明，并保留未展开宏文本（适合自定义人设/高级预设）",
                                checked = rawMode,
                                onCheckedChange = { rawMode = it },
                            )
                            NexoHairlineDivider(startInset = 16.dp, endInset = 16.dp)
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.prompt_injection_editor_stats,
                                        blocks.size,
                                        promptCount(blocks.filter(PromptBlock::enabled).sumOf { it.content.length }),
                                    ),
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                                PromptEditorAnalysis(analysis)
                            }
                        }
                    }
                }
            }
        }
        if (selectedTab == 1) {
            item(key = "editor_blocks_header") {
                Column {
                    SmallTitle(stringResource(R.string.prompt_injection_blocks))
                    PromptSectionNote(stringResource(R.string.prompt_injection_blocks_note))
                }
            }
            blocks.forEachIndexed { index, block ->
                item(key = "editor_block_${block.id}") {
                    PromptBlockEditor(
                        index = index,
                        block = block,
                        canMoveUp = index > 0,
                        canMoveDown = index < blocks.lastIndex,
                        onChange = { updated ->
                            setBlocks(blocks.toMutableList().also { it[index] = updated })
                        },
                        onMoveUp = {
                            if (index > 0) {
                                setBlocks(blocks.toMutableList().also {
                                    val previous = it[index - 1]
                                    it[index - 1] = it[index]
                                    it[index] = previous
                                })
                            }
                        },
                        onMoveDown = {
                            if (index < blocks.lastIndex) {
                                setBlocks(blocks.toMutableList().also {
                                    val next = it[index + 1]
                                    it[index + 1] = it[index]
                                    it[index] = next
                                })
                            }
                        },
                        onDelete = { setBlocks(blocks.filterNot { it.id == block.id }) },
                    )
                }
            }
            item(key = "editor_add_block") {
                TextButton(
                    text = stringResource(R.string.prompt_injection_add_block),
                    onClick = {
                        setBlocks(
                            blocks + PromptBlock(
                                id = UUID.randomUUID().toString(),
                                title = "",
                                content = "",
                                order = blocks.size * 10,
                            ),
                        )
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = pageHorizontal, vertical = 6.dp),
                )
            }
        }
    }

    if (showDiscard) {
        WindowDialog(
            show = true,
            title = stringResource(R.string.prompt_injection_discard_title),
            summary = stringResource(R.string.prompt_injection_discard_body),
            onDismissRequest = { showDiscard = false },
        ) {
            MiuixDialogActions(
                confirmText = stringResource(R.string.prompt_injection_discard),
                destructive = true,
                onCancel = { showDiscard = false },
                onConfirm = {
                    showDiscard = false
                    onBack()
                },
            )
        }
    }
}

@Composable
private fun PromptEditorAnalysis(report: PromptAnalysisReport) {
    val visible = (report.errors + report.warnings + report.issues.filter { it.level == PromptIssueLevel.INFO })
        .distinctBy { it.code to it.message }
        .take(4)
    if (visible.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        visible.forEach { issue ->
            val color = when (issue.level) {
                PromptIssueLevel.ERROR -> MiuixTheme.colorScheme.error
                PromptIssueLevel.WARNING -> MiuixTheme.colorScheme.primary
                PromptIssueLevel.INFO -> MiuixTheme.colorScheme.onSurfaceVariantSummary
            }
            Text(
                text = issue.message,
                style = MiuixTheme.textStyles.footnote2,
                color = color,
            )
        }
    }
}

@Composable
private fun PromptBlockEditor(
    index: Int,
    block: PromptBlock,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onChange: (PromptBlock) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    val pageHorizontal = LocalNexoThemeTokens.current.spacing.pageHorizontal
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = pageHorizontal, vertical = 4.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PromptPill(
                    text = stringResource(R.string.prompt_injection_block_number, index + 1),
                    tone = if (block.enabled) PromptPillTone.Accent else PromptPillTone.Neutral,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (block.enabled) {
                        stringResource(R.string.prompt_injection_enabled)
                    } else {
                        stringResource(R.string.prompt_injection_disabled)
                    },
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = block.enabled,
                    onCheckedChange = { onChange(block.copy(enabled = it)) },
                )
            }
            TextField(
                value = block.title,
                onValueChange = { onChange(block.copy(title = it.take(PromptInjectionStore.MAX_BLOCK_TITLE_CHARS))) },
                label = stringResource(R.string.prompt_injection_block_title),
                useLabelAsPlaceholder = true,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.prompt_injection_position),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PromptBlockPosition.entries.forEach { pos ->
                        NexoChoiceChip(
                            text = pos.label,
                            selected = block.position == pos,
                            onClick = { onChange(block.copy(position = pos)) },
                        )
                    }
                }
                if (block.position == PromptBlockPosition.HISTORY_DEPTH) {
                    Text(
                        text = "注入深度 @${block.depth}（距对话末尾 ${block.depth} 条消息；0 为末尾，越大越靠前）",
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(0, 1, 2, 4, 6, 8).forEach { preset ->
                            NexoChoiceChip(
                                text = "@$preset",
                                selected = block.depth == preset,
                                onClick = { onChange(block.copy(depth = preset)) },
                            )
                        }
                        TextButton(
                            text = "-1",
                            enabled = block.depth > 0,
                            onClick = { onChange(block.copy(depth = (block.depth - 1).coerceAtLeast(0))) },
                        )
                        TextButton(
                            text = "+1",
                            enabled = block.depth < PromptBlock.MAX_DEPTH,
                            onClick = { onChange(block.copy(depth = (block.depth + 1).coerceAtMost(PromptBlock.MAX_DEPTH))) },
                        )
                    }
                } else if (block.position == PromptBlockPosition.ASSISTANT_PREFILL) {
                    Text(
                        text = "以纯助手前缀发送（不附加包装标签），原生支持 Anthropic、Gemini/Vertex 及 DeepSeek 等兼容协议；多轮工具调用时会自动剥离瞬时预填。",
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
            TextField(
                value = block.content,
                onValueChange = { onChange(block.copy(content = it.take(PromptInjectionStore.MAX_BLOCK_CHARS))) },
                label = stringResource(R.string.prompt_injection_block_content),
                useLabelAsPlaceholder = true,
                minLines = 4,
                maxLines = 14,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("生效阶段（空选为全部阶段）", style = MiuixTheme.textStyles.footnote1)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NexoChoiceChip(text = "全部阶段", selected = block.stages.isEmpty(),
                    onClick = { onChange(block.copy(stages = emptySet())) })
                PromptStage.entries.filter { it != PromptStage.AUTO && it != PromptStage.UNSUPPORTED }.forEach { stage ->
                    NexoChoiceChip(text = stage.title, selected = stage in block.stages,
                        onClick = { onChange(block.copy(stages = if (stage in block.stages) block.stages - stage else block.stages + stage)) })
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.prompt_injection_char_count, promptCount(block.content.length)),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                    Icon(Icons.Rounded.ArrowUpward, contentDescription = stringResource(R.string.prompt_injection_move_up))
                }
                IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                    Icon(Icons.Rounded.ArrowDownward, contentDescription = stringResource(R.string.prompt_injection_move_down))
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.prompt_injection_remove_block),
                        tint = MiuixTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}
