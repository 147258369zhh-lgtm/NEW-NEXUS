package io.github.mangi.nexo.ui.screens.characters

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.ui.app.CharacterLibraryStore
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import io.github.mangi.nexo.ui.components.NexoChoiceChip
import io.github.mangi.nexo.ui.components.NexoDialogActionSpec
import io.github.mangi.nexo.ui.components.NexoEqualButtonRow
import io.github.mangi.nexo.ui.components.NexoSettingsCard as Card
import io.github.mangi.nexo.ui.components.NexoSettingsSmallTitle as SmallTitle
import io.github.mangi.nexo.ui.components.NexoWindowDialog as WindowDialog

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CharacterPersonaScreen(store: CharacterLibraryStore, onBack: () -> Unit) {
    var pendingDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    val isCreating = store.editingPersonaId.isBlank()
    MiuixScaffoldPage(title = "我的人设", onBack = onBack, modifier = Modifier.imePadding()) {
        item {
            CharacterPageMessage("可创建多套故事身份并随时切换；已开始的故事保留当时的人设，也可在角色详情页绑定专属人设。")
        }
        if (store.personas.isNotEmpty()) {
            item(key = "persona-list-title") { SmallTitle("已保存人设") }
            item(key = "persona-list") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 12.dp),
                ) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        store.personas.forEach { item ->
                            val isActive = item.id == store.activePersonaId
                            val isEditing = item.id == store.editingPersonaId
                            NexoChoiceChip(
                                text = if (isActive) "${item.name} · 默认" else item.name,
                                selected = isEditing,
                                enabled = !store.busy,
                                onClick = { store.selectPersonaProfile(item.id) },
                            )
                        }
                        NexoChoiceChip(
                            text = "+ 新建人设",
                            selected = isCreating,
                            enabled = !store.busy,
                            onClick = { store.startNewPersonaDraft() },
                        )
                    }
                }
            }
        }
        item(key = "persona-edit-title") {
            SmallTitle(if (isCreating) "新建人设" else "编辑当前人设")
        }
        item(key = "name") {
            CharacterTextField(
                "称呼",
                store.personaDraft.name,
                { store.updatePersona(name = it) },
                !store.busy,
                singleLine = true,
            )
        }
        item(key = "persona") {
            CharacterTextField(
                "身份与关系（会注入 {{persona}} 宏）",
                store.personaDraft.description,
                { store.updatePersona(description = it) },
                !store.busy,
                minLines = 6,
            )
        }
        item(key = "save") {
            val actions = buildList {
                if (!isCreating && store.personas.size > 1) {
                    add(
                        NexoDialogActionSpec(
                            text = "删除此人设",
                            destructive = true,
                            enabled = !store.busy,
                            onClick = { pendingDeleteId = store.editingPersonaId },
                        ),
                    )
                }
                add(
                    NexoDialogActionSpec(
                        text = if (isCreating) "保存并启用" else "保存人设",
                        primary = true,
                        enabled = !store.busy,
                        onClick = { store.savePersona(onBack) },
                    ),
                )
            }
            NexoEqualButtonRow(
                actions = actions,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }

    pendingDeleteId?.let { targetId ->
        val targetName = store.personas.firstOrNull { it.id == targetId }?.name.orEmpty()
        WindowDialog(
            show = true,
            title = "删除人设",
            summary = "确定删除「$targetName」吗？已开始的剧情不受影响。",
            onDismissRequest = { pendingDeleteId = null },
        ) {
            NexoEqualButtonRow(
                actions = listOf(
                    NexoDialogActionSpec(text = "取消", onClick = { pendingDeleteId = null }),
                    NexoDialogActionSpec(
                        text = "删除",
                        destructive = true,
                        enabled = !store.busy,
                        onClick = {
                            pendingDeleteId = null
                            store.deletePersonaProfile(targetId)
                        },
                    ),
                ),
            )
        }
    }
}

@Composable
internal fun CharacterMemoryScreen(id: String, store: CharacterLibraryStore, onBack: () -> Unit) {
    MiuixScaffoldPage(title = "剧情记忆", onBack = onBack, modifier = Modifier.imePadding()) {
        item {
            CharacterPageMessage(
                when {
                    id.startsWith("story_") -> "只属于本次剧情会话，不影响同一角色的其他剧情。直接记录即可，无需特殊格式。"
                    store.memoryIsCrossStory -> "当前角色已启用跨剧情延续，此处记忆会在该角色的所有剧情中持续生效。"
                    else -> "旧版共享剧情记录，供回看或手动提取；单剧情隔离模式下新剧情不会读取。"
                },
            )
        }
        item(key = "memory") {
            CharacterTextField("剧情与关系", store.memoryDraft, store::updateMemory, !store.busy, minLines = 10)
        }
        item(key = "actions") {
            NexoEqualButtonRow(
                actions = listOf(
                    NexoDialogActionSpec(
                        text = "重新载入",
                        enabled = !store.busy,
                        onClick = { store.loadMemory(id, force = true) },
                    ),
                    NexoDialogActionSpec(
                        text = "保存记忆",
                        primary = true,
                        enabled = !store.busy,
                        onClick = { store.saveMemory(id) },
                    ),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}
