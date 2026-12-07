package io.github.mangi.nexo.ui.screens.characters

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.roleplay.CharacterCardFormat
import io.github.mangi.nexo.agent.roleplay.CharacterMacros
import io.github.mangi.nexo.agent.roleplay.RoleplayBinding
import io.github.mangi.nexo.data.model.CharacterMemoryIsolationMode
import io.github.mangi.nexo.data.repository.CharacterMemoryRepository
import io.github.mangi.nexo.ui.app.CharacterLibraryStore
import io.github.mangi.nexo.ui.components.ItemDescriptionDialog
import io.github.mangi.nexo.ui.components.MiuixDialogActions
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import io.github.mangi.nexo.ui.components.NexoSettingsArrowPreference as ArrowPreference
import io.github.mangi.nexo.ui.components.NexoSettingsCard as Card
import io.github.mangi.nexo.ui.components.NexoSettingsSmallTitle as SmallTitle
import io.github.mangi.nexo.ui.components.NexoSettingsSwitchPreference as SwitchPreference
import io.github.mangi.nexo.ui.components.NexoSettingsTabs
import io.github.mangi.nexo.ui.components.NexoWindowDialog as WindowDialog
import io.github.mangi.nexo.ui.navigation.AppRoute
import io.github.zhh_lgtm.nexo.ui.foundation.NexoHairlineDivider
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal fun greetingTitle(index: Int) = if (index == 0) "默认开场白" else "开场白 ${index + 1}"

private data class CharacterTextPreview(val title: String, val text: String)

@Composable
internal fun CharacterDetailScreen(
    id: String,
    store: CharacterLibraryStore,
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
    onContinue: (String) -> Unit,
    onStart: (RoleplayBinding, String) -> Unit,
) {
    var showCompatibility by rememberSaveable(id) { mutableStateOf(false) }
    var showDeleteConfirm by rememberSaveable(id) { mutableStateOf(false) }
    var showVoiceDialog by rememberSaveable(id) { mutableStateOf(false) }
    var showMemoryScopeDialog by rememberSaveable(id) { mutableStateOf(false) }
    var showBoundPersonaDialog by rememberSaveable(id) { mutableStateOf(false) }
    var preview by remember(id) { mutableStateOf<CharacterTextPreview?>(null) }
    var selectedTab by rememberSaveable(id) { mutableIntStateOf(0) }
    val overviewListState = rememberLazyListState()
    val storiesListState = rememberLazyListState()
    val managementListState = rememberLazyListState()
    val voiceOptions = rememberCharacterVoiceOptions()

    val pngExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) {
        if (it != null) store.export(id, CharacterCardFormat.PNG, it)
    }
    val jsonExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        if (it != null) store.export(id, CharacterCardFormat.JSON, it)
    }
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) store.changeAvatar(id, uri)
    }
    val lorebookImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) store.importWorldbookIntoCharacter(id, uri)
    }
    val profile = store.selected?.takeIf { it.id == id }
    val prefs = store.selectedPreferences
    val isCrossStory = prefs.memoryIsolationMode == CharacterMemoryIsolationMode.CROSS_STORY_COMPANION

    MiuixScaffoldPage(
        title = profile?.card?.name.orEmpty(),
        onBack = onBack,
        compactTitle = true,
        listState = when (selectedTab) {
            0 -> overviewListState
            1 -> storiesListState
            else -> managementListState
        },
        aboveContent = {
            NexoSettingsTabs(
                tabs = listOf(
                    "开场",
                    "剧情记录",
                    stringResource(R.string.settings_tab_management),
                ),
                selectedTab = selectedTab,
                onTabSelected = { selectedTab = it },
            )
        },
    ) {
        if (profile == null) {
            item { CharacterPageMessage(if (store.busy) "正在读取角色…" else "无法读取角色，请返回后重试") }
            return@MiuixScaffoldPage
        }
        val userName = if (store.usePersona) store.persona.name.ifBlank { "用户" } else "用户"
        val userDescription = if (store.usePersona) store.persona.description else ""
        if (selectedTab == 0) {
            item(key = "hero") {
                CharacterHero(
                    profile = profile,
                    busy = store.busy,
                    onChangeAvatar = { avatarPicker.launch("image/*") },
                    onToggleFavorite = { store.toggleFavorite(id) },
                    onStart = { store.startConversation(id, onStart) },
                    onReadDescription = {
                        preview = CharacterTextPreview(
                            "角色设定",
                            CharacterMacros.expand(profile.card.description, profile.card, userName, userDescription),
                        )
                    },
                    userName = userName,
                    userDescription = userDescription,
                )
            }
            item(key = "persona") {
                val boundName = prefs.boundPersonaId?.let { boundId ->
                    store.personas.firstOrNull { it.id == boundId }?.name
                }
                Card(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 12.dp),
                ) {
                    SwitchPreference(
                        title = "使用我的人设",
                        summary = store.persona.name.ifBlank { "未设置称呼" },
                        checked = store.usePersona,
                        onCheckedChange = { store.usePersona = it },
                    )
                    if (store.personas.size > 1) {
                        NexoHairlineDivider(startInset = 16.dp, endInset = 16.dp)
                        ArrowPreference(
                            title = "角色专属人设",
                            summary = boundName ?: "跟随当前默认人设",
                            enabled = !store.busy && store.usePersona,
                            onClick = { showBoundPersonaDialog = true },
                        )
                    }
                    NexoHairlineDivider(startInset = 16.dp, endInset = 16.dp)
                    ArrowPreference(title = "管理我的人设", onClick = { onNavigate(AppRoute.CharacterPersona) })
                }
            }
            item(key = "greetings") {
                SmallTitle("开场白")
                // 预览与开始对话后看到的文本一致：宏按当前是否使用人设展开（含 {{persona}}）。
                val greetings = remember(profile.card, userName, userDescription) {
                    (listOf(profile.card.firstMessage) + profile.card.alternateGreetings)
                        .map { CharacterMacros.expand(it, profile.card, userName, userDescription) }
                }
                GreetingPager(
                    greetings = greetings,
                    selected = store.greetingIndex,
                    onSelect = { store.greetingIndex = it },
                    onRead = { index -> preview = CharacterTextPreview(greetingTitle(index), greetings[index]) },
                )
            }
        }
        if (selectedTab == 1) {
            if (isCrossStory) {
                item(key = "cross-story-memory") {
                    Card(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        ArrowPreference(
                            title = "角色共享记忆",
                            summary = "当前已启用跨剧情延续，所有剧情共用此记忆",
                            onClick = { onNavigate(AppRoute.CharacterMemory(id)) },
                        )
                    }
                }
            }
            if (store.stories.isEmpty()) item { CharacterPageMessage("还没有剧情。可以在开场页开始新剧情。") }
            items(store.stories, key = { it.id }) { story ->
                Card(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    ArrowPreference(
                        title = story.title.ifBlank { "未命名剧情" },
                        summary = "继续剧情",
                        onClick = {
                            store.markCharacterUsed(id)
                            onContinue(story.id)
                        },
                    )
                    if (!isCrossStory) {
                        NexoHairlineDivider(startInset = 16.dp, endInset = 16.dp)
                        ArrowPreference(
                            title = "剧情记忆",
                            onClick = {
                                onNavigate(AppRoute.CharacterMemory(CharacterMemoryRepository.storyKey(story.id)))
                            },
                        )
                    }
                }
            }
        }
        if (selectedTab == 2) {
            item(key = "character-preferences") {
                SmallTitle("角色专属配置")
                Card(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 12.dp),
                ) {
                    ArrowPreference(
                        title = "专属朗读音色",
                        summary = formatVoiceSummary(prefs, voiceOptions),
                        enabled = !store.busy,
                        onClick = { showVoiceDialog = true },
                    )
                    NexoHairlineDivider(startInset = 16.dp, endInset = 16.dp)
                    ArrowPreference(
                        title = "记忆范围",
                        summary = if (isCrossStory) {
                            "跨剧情延续 · 同一角色多剧情共享长期记忆"
                        } else {
                            "单剧情隔离 · 每个剧情会话独立记录"
                        },
                        enabled = !store.busy,
                        onClick = { showMemoryScopeDialog = true },
                    )
                }
            }
            item(key = "management") {
                SmallTitle("管理")
                Card(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 12.dp),
                ) {
                    ArrowPreference(
                        title = "人物、开场白与世界设定",
                        enabled = !store.busy,
                        onClick = {
                            store.discardEditor()
                            onNavigate(AppRoute.CharacterEditor(id))
                        },
                    )
                    NexoHairlineDivider(startInset = 16.dp, endInset = 16.dp)
                    ArrowPreference(
                        title = "导入独立世界书 (JSON)",
                        summary = "支持 SillyTavern / CCv3 世界书格式并追加到当前角色",
                        enabled = !store.busy,
                        onClick = { lorebookImporter.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) },
                    )
                    NexoHairlineDivider(startInset = 16.dp, endInset = 16.dp)
                    ArrowPreference(
                        title = if (isCrossStory) "角色共享记忆" else "旧版共享记录",
                        summary = if (isCrossStory) {
                            "跨剧情延续模式下由该角色的所有剧情读写"
                        } else {
                            "供回看；单剧情隔离模式下新剧情不会读取"
                        },
                        onClick = { onNavigate(AppRoute.CharacterMemory(id)) },
                    )
                    NexoHairlineDivider(startInset = 16.dp, endInset = 16.dp)
                    ArrowPreference(
                        title = "复制角色",
                        enabled = !store.busy,
                        onClick = { store.duplicate(id) { onNavigate(AppRoute.CharacterDetail(it)) } },
                    )
                    NexoHairlineDivider(startInset = 16.dp, endInset = 16.dp)
                    ArrowPreference(
                        title = "导出 PNG 角色卡",
                        enabled = !store.busy,
                        onClick = { pngExporter.launch(characterExportName(profile.card.name, "png")) },
                    )
                    NexoHairlineDivider(startInset = 16.dp, endInset = 16.dp)
                    ArrowPreference(
                        title = "导出 JSON 角色卡",
                        enabled = !store.busy,
                        onClick = { jsonExporter.launch(characterExportName(profile.card.name, "json")) },
                    )
                }
            }
            if (store.compatibilityWarnings.isNotEmpty()) {
                item(key = "compatibility") {
                    Card(
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 12.dp),
                    ) {
                        ArrowPreference(
                            title = "兼容说明",
                            summary = "${store.compatibilityWarnings.size} 项内容按兼容范围处理",
                            onClick = { showCompatibility = !showCompatibility },
                        )
                        if (showCompatibility) {
                            store.compatibilityWarnings.forEach { warning ->
                                Text(
                                    text = warning,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }
                }
            }
            // 破坏性操作单独成组并放在页面末尾，与日常管理操作拉开距离。
            item(key = "danger") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 12.dp),
                ) {
                    ArrowPreference(
                        title = "删除角色",
                        titleColor = BasicComponentDefaults.titleColor(color = MiuixTheme.colorScheme.error),
                        enabled = !store.busy,
                        onClick = { showDeleteConfirm = true },
                    )
                }
            }
        }
    }

    if (showVoiceDialog) {
        CharacterVoiceBindingDialog(
            preferences = prefs,
            options = voiceOptions,
            onDismiss = { showVoiceDialog = false },
            onSave = { voiceId, rate ->
                showVoiceDialog = false
                store.updateCharacterPreferences(id) { it.copy(voicePresetId = voiceId, voiceRate = rate) }
            },
        )
    }

    if (showMemoryScopeDialog) {
        CharacterMemoryScopeDialog(
            current = prefs.memoryIsolationMode,
            onDismiss = { showMemoryScopeDialog = false },
            onSelect = { mode ->
                showMemoryScopeDialog = false
                store.updateCharacterPreferences(id) { it.copy(memoryIsolationMode = mode) }
            },
        )
    }

    if (showBoundPersonaDialog) {
        CharacterBoundPersonaDialog(
            boundPersonaId = prefs.boundPersonaId,
            personas = store.personas,
            onDismiss = { showBoundPersonaDialog = false },
            onSelect = { personaId ->
                showBoundPersonaDialog = false
                store.updateCharacterPreferences(id) { it.copy(boundPersonaId = personaId) }
            },
        )
    }

    if (showDeleteConfirm && profile != null) {
        WindowDialog(
            show = true,
            title = "删除角色",
            summary = "「${profile.card.name}」将从角色库移除，角色图片与角色共享记忆一并删除；已有剧情会话及独立记忆保留。此操作无法撤销。",
            onDismissRequest = { showDeleteConfirm = false },
        ) {
            MiuixDialogActions(
                confirmText = "删除",
                destructive = true,
                confirmEnabled = !store.busy,
                onCancel = { showDeleteConfirm = false },
                onConfirm = {
                    showDeleteConfirm = false
                    store.delete(id) { onBack() }
                },
            )
        }
    }

    preview?.let { current ->
        ItemDescriptionDialog(
            title = current.title,
            description = current.text,
            onDismiss = { preview = null },
        )
    }
}

private fun characterExportName(name: String, extension: String): String {
    val basename = name.map { if (it.isISOControl() || it in "\\/:*?\"<>|") '_' else it }
        .joinToString("").trim().trimEnd('.').take(64).ifBlank { "角色" }
    return "$basename.$extension"
}
