package io.github.mangi.nexo.ui.screens.characters

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.agent.roleplay.CharacterBookEntryDraft
import io.github.mangi.nexo.agent.roleplay.CharacterCard
import io.github.mangi.nexo.agent.roleplay.CharacterWorldbook
import io.github.mangi.nexo.ui.app.CharacterLibraryStore
import io.github.mangi.nexo.ui.components.NexoChoiceChip
import io.github.mangi.nexo.ui.components.NexoDialogActionSpec
import io.github.mangi.nexo.ui.components.NexoEqualButtonRow
import io.github.mangi.nexo.ui.components.NexoSettingsArrowPreference as ArrowPreference
import io.github.mangi.nexo.ui.components.NexoSettingsCard as Card
import io.github.mangi.nexo.ui.components.NexoSettingsSmallTitle as SmallTitle
import io.github.mangi.nexo.ui.components.NexoSettingsSwitchPreference as SwitchPreference
import io.github.mangi.nexo.ui.components.NexoTextButton as TextButton
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val SelectiveLogicLabels = listOf(
    0 to "任一满足",
    1 to "非全满足",
    2 to "全不满足",
    3 to "全部满足",
)

internal fun LazyListScope.characterWorldbookEditor(
    store: CharacterLibraryStore,
    expanded: Boolean,
    expandedEntry: Int?,
    onToggleExpanded: () -> Unit,
    onExpandEntry: (Int?) -> Unit,
    onImportLorebook: () -> Unit = {},
) {
    val card = store.draft ?: return
    val book = card.worldbookDraft()
    val enabled = !store.busy
    item(key = "worldbook-title") { SmallTitle("世界书") }
    item(key = "worldbook-header") {
        Card(
            modifier = Modifier
                .padding(horizontal = CharacterCardPadding)
                .padding(bottom = 12.dp),
        ) {
            ArrowPreference(
                title = "世界书高级设置",
                summary = "${book.entries.size} 个条目 · ${if (expanded) "收起" else "展开编辑"}",
                onClick = onToggleExpanded,
            )
        }
    }
    if (expanded) {
        item(key = "worldbook-name") {
            CharacterTextField("世界书名称", book.name, { value -> store.updateWorldbook { it.copy(name = value) } }, enabled, singleLine = true)
        }
        item(key = "worldbook-depth") {
            CharacterTextField("扫描最近消息数（留空使用默认值）", book.scanDepth?.toString().orEmpty(), { value ->
                optionalNonNegativeInt(value) { number -> store.updateWorldbook { it.copy(scanDepth = number) } }
            }, enabled, singleLine = true)
        }
        item(key = "worldbook-budget") {
            CharacterTextField("Token 预算（留空自动分配）", book.tokenBudget?.toString().orEmpty(), { value ->
                optionalNonNegativeInt(value) { number -> store.updateWorldbook { it.copy(tokenBudget = number) } }
            }, enabled, singleLine = true)
        }
        item(key = "worldbook-recursive") {
            Card(
                modifier = Modifier
                    .padding(horizontal = CharacterCardPadding, vertical = 6.dp),
            ) {
                SwitchPreference(
                    title = "递归匹配",
                    summary = "使用已匹配条目的内容继续寻找相关条目",
                    checked = book.recursiveScanning == true,
                    enabled = enabled,
                    onCheckedChange = { value -> store.updateWorldbook { it.copy(recursiveScanning = value) } },
                )
            }
        }
    }
    item(key = "worldbook-trigger-test") { WorldbookTest(card, enabled) }
    item(key = "worldbook-entries-title") { SmallTitle("条目") }
    val unsupported = CharacterWorldbook.unsupportedEntries(card).associate { it.index to it.reasons }
    itemsIndexed(book.entries, key = { index, _ -> "worldbook-entry-$index" }) { index, entry ->
        Card(
            modifier = Modifier
                .padding(horizontal = CharacterCardPadding, vertical = 6.dp),
        ) {
            ArrowPreference(
                title = entry.name.take(120).ifBlank { "条目 ${index + 1}" },
                summary = when {
                    !entry.enabled -> "已停用"
                    !unsupported[index].isNullOrEmpty() -> "含扩展标记（已忽略）：${unsupported[index].orEmpty().joinToString("；")}"
                    entry.constant -> if (entry.position == "at_depth") "常驻 · 深度 ${entry.depth}" else "始终参与上下文"
                    else -> entry.keys.take(4).joinToString("、").take(160).ifBlank { "尚未设置触发关键词" }
                },
                onClick = { onExpandEntry(if (expandedEntry == index) null else index) },
                endActions = {
                    Switch(
                        checked = entry.enabled,
                        enabled = enabled,
                        onCheckedChange = { value ->
                            store.updateWorldbook { current ->
                                current.copy(entries = current.entries.toMutableList().apply { this[index] = entry.copy(enabled = value) })
                            }
                        },
                    )
                },
            )
            if (expandedEntry == index) {
                CharacterWorldbookEntryEditor(
                    entryIndex = index,
                    entry = entry,
                    enabled = enabled,
                    unsupported = unsupported[index].orEmpty(),
                    onChange = { replacement ->
                        store.updateWorldbook { current ->
                            current.copy(entries = current.entries.toMutableList().apply { this[index] = replacement })
                        }
                    },
                    onDelete = {
                        onExpandEntry(null)
                        store.updateWorldbook { current -> current.copy(entries = current.entries.filterIndexed { i, _ -> i != index }) }
                    },
                )
            }
        }
    }
    item(key = "worldbook-actions") {
        NexoEqualButtonRow(
            actions = listOf(
                NexoDialogActionSpec(
                    text = "导入世界书 JSON",
                    enabled = enabled,
                    onClick = onImportLorebook,
                ),
                NexoDialogActionSpec(
                    text = "添加条目",
                    primary = true,
                    enabled = enabled,
                    onClick = {
                        onExpandEntry(book.entries.size)
                        store.updateWorldbook { it.copy(entries = it.entries + CharacterBookEntryDraft(insertionOrder = it.entries.size)) }
                    },
                ),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = CharacterCardPadding, vertical = 8.dp),
        )
    }
}

@Composable
private fun WorldbookTest(card: CharacterCard, enabled: Boolean) {
    var text by rememberSaveable { mutableStateOf("") }
    var testedText by remember(card) { mutableStateOf<String?>(null) }
    val tested = testedText
    val matched by produceState<String?>(null, card, tested) {
        value = null
        if (tested == null) return@produceState
        val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            CharacterWorldbook.resolve(card, tested.lines().takeLast(40), 4096, CharacterWorldbook::estimateEntryTokens)
        }
        val depthText = result.atDepth.joinToString("\n\n") { "[深度 ${it.depth}] ${it.content}" }
        value = listOf(result.beforeCharacter, result.afterCharacter, depthText)
            .filter(String::isNotBlank)
            .joinToString("\n\n")
    }
    Card(Modifier.padding(horizontal = CharacterCardPadding, vertical = 6.dp)) {
        CharacterTextField("试试触发（仅本机）", text, { text = it.take(4000); testedText = null }, enabled)
        TextButton(text = "检查匹配", enabled = enabled, onClick = { testedText = text }, modifier = Modifier.padding(8.dp))
        matched?.let { CharacterPageMessage(it.take(1200).ifBlank { "没有条目在测试预算内触发" }) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CharacterWorldbookEntryEditor(
    entryIndex: Int,
    entry: CharacterBookEntryDraft,
    enabled: Boolean,
    unsupported: List<String>,
    onChange: (CharacterBookEntryDraft) -> Unit,
    onDelete: () -> Unit,
) {
    var keysText by remember(entryIndex) { mutableStateOf(entry.keys.joinToString("\n")) }
    var secondaryText by remember(entryIndex) { mutableStateOf(entry.secondaryKeys.joinToString("\n")) }

    if (unsupported.isNotEmpty()) {
        Text(
            "此条目含未实现扩展标记（已忽略，仍参与匹配）：${unsupported.joinToString("；")}",
            style = MiuixTheme.textStyles.body2,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
    CharacterFieldGroupLabel("内容")
    CharacterTextField("条目标题", entry.name, { onChange(entry.copy(name = it)) }, enabled, singleLine = true)
    CharacterTextField("内容", entry.content, { onChange(entry.copy(content = it)) }, enabled, minLines = 4)
    CharacterFieldGroupLabel("触发（支持 /正则/i）")
    CharacterTextField(
        "主关键词（每行一个）",
        keysText,
        {
            keysText = it
            onChange(entry.copy(keys = it.lines().map(String::trim).filter(String::isNotBlank)))
        },
        enabled,
    )
    var advanced by rememberSaveable { mutableStateOf(false) }
    ArrowPreference(title = "高级触发与插入", onClick = { advanced = !advanced })
    if (advanced) {
        CharacterTextField(
            "次级关键词（每行一个）",
            secondaryText,
            {
                secondaryText = it
                onChange(entry.copy(secondaryKeys = it.lines().map(String::trim).filter(String::isNotBlank)))
            },
            enabled,
        )
        SwitchPreference(
            title = "启用次级关键词逻辑",
            checked = entry.selective,
            enabled = enabled,
            onCheckedChange = { onChange(entry.copy(selective = it)) },
        )
        if (entry.selective) {
            FlowRow(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SelectiveLogicLabels.forEach { (code, label) ->
                    NexoChoiceChip(
                        text = label,
                        selected = entry.selectiveLogic == code,
                        enabled = enabled,
                        onClick = { onChange(entry.copy(selectiveLogic = code)) },
                    )
                }
            }
        }
        SwitchPreference(
            title = "区分大小写",
            checked = entry.caseSensitive,
            enabled = enabled,
            onCheckedChange = { onChange(entry.copy(caseSensitive = it)) },
        )
        SwitchPreference(
            title = "全词匹配",
            summary = "英文关键词仅匹配完整单词，中文仍按子串匹配",
            checked = entry.matchWholeWords,
            enabled = enabled,
            onCheckedChange = { onChange(entry.copy(matchWholeWords = it)) },
        )
        CharacterTextField(
            "触发概率（0–100%）",
            entry.probability.toString(),
            { value ->
                value.toIntOrNull()?.coerceIn(0, 100)?.let { onChange(entry.copy(probability = it)) }
            },
            enabled,
            singleLine = true,
        )
        CharacterFieldGroupLabel("插入")
        SwitchPreference(
            title = "常驻上下文",
            checked = entry.constant,
            enabled = enabled,
            onCheckedChange = { onChange(entry.copy(constant = it)) },
        )
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("before_char" to "角色设定前", "after_char" to "角色设定后", "at_depth" to "按深度插入").forEach { (pos, label) ->
                    NexoChoiceChip(
                        text = label,
                        selected = entry.position == pos,
                        enabled = enabled,
                        onClick = { onChange(entry.copy(position = pos)) },
                    )
                }
            }
        }
        if (entry.position == "at_depth") {
            CharacterTextField(
                "插入深度（0 为末尾，默认 4）",
                entry.depth.toString(),
                { value -> value.toIntOrNull()?.takeIf { it >= 0 }?.let { onChange(entry.copy(depth = it)) } },
                enabled,
                singleLine = true,
            )
            FlowRow(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("system" to "系统", "user" to "用户", "assistant" to "角色").forEach { (roleKey, label) ->
                    NexoChoiceChip(
                        text = label,
                        selected = entry.role == roleKey,
                        enabled = enabled,
                        onClick = { onChange(entry.copy(role = roleKey)) },
                    )
                }
            }
        }
        CharacterTextField("插入顺序", entry.insertionOrder.toString(), { value ->
            value.toIntOrNull()?.takeIf { it >= 0 }?.let { onChange(entry.copy(insertionOrder = it)) }
        }, enabled, singleLine = true)
    }
    TextButton(
        text = "移除条目",
        enabled = enabled,
        onClick = onDelete,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

private fun optionalNonNegativeInt(value: String, onValue: (Int?) -> Unit) {
    if (value.isBlank()) onValue(null)
    else value.toIntOrNull()?.takeIf { it >= 0 }?.let(onValue)
}
