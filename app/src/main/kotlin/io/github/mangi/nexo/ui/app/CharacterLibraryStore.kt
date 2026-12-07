package io.github.mangi.nexo.ui.app

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.mangi.nexo.agent.roleplay.CharacterBookDraft
import io.github.mangi.nexo.agent.roleplay.CharacterCard
import io.github.mangi.nexo.agent.roleplay.CharacterCardCodec
import io.github.mangi.nexo.agent.roleplay.CharacterCardCompatibility
import io.github.mangi.nexo.agent.roleplay.CharacterCardException
import io.github.mangi.nexo.agent.roleplay.CharacterCardFormat
import io.github.mangi.nexo.agent.roleplay.CharacterProfile
import io.github.mangi.nexo.agent.roleplay.CharacterWorldbookDraftCodec
import io.github.mangi.nexo.agent.roleplay.RoleplayBinding
import io.github.mangi.nexo.agent.roleplay.UserPersona
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.data.model.CharacterMemoryIsolationMode
import io.github.mangi.nexo.data.model.CharacterPreferences
import io.github.mangi.nexo.data.model.UserPersonaProfile
import io.github.mangi.nexo.data.repository.AgentMemorySnapshot
import io.github.mangi.nexo.data.repository.AgentMemoryWriteResult
import io.github.mangi.nexo.data.repository.CharacterMemoryRepository
import io.github.mangi.nexo.data.repository.CharacterPreferencesStore
import io.github.mangi.nexo.data.repository.CharacterRepository
import java.io.ByteArrayOutputStream
import java.text.Collator
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class CharacterSortMode(val label: String) {
    FAVORITE_FIRST("收藏优先"),
    RECENT_USED("最近使用"),
    NAME("名称"),
}

internal class CharacterLibraryViewModel(application: Application) : AndroidViewModel(application) {
    val store = CharacterLibraryStore(application, viewModelScope)
}

/** 角色页面才加载资料；配置变更保留编辑草稿，文件操作均在后台完成。 */
internal class CharacterLibraryStore(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    var characters by mutableStateOf<List<CharacterProfile>>(emptyList())
        private set
    var stories by mutableStateOf<List<CharacterRepository.Story>>(emptyList())
        private set
    var query by mutableStateOf("")
    var favoritesOnly by mutableStateOf(false)
    var selectedTagFilter by mutableStateOf<String?>(null)
    var sortMode by mutableStateOf(CharacterSortMode.FAVORITE_FIRST)
    var selected by mutableStateOf<CharacterProfile?>(null)
        private set
    var selectedPreferences by mutableStateOf(CharacterPreferences())
        private set
    var compatibilityWarnings by mutableStateOf<List<String>>(emptyList())
        private set
    var draft by mutableStateOf<CharacterCard?>(null)
        private set
    var draftName by mutableStateOf("")
        private set
    var draftAvatarBytes by mutableStateOf<ByteArray?>(null)
        private set
    var persona by mutableStateOf(UserPersona())
        private set
    var personaDraft by mutableStateOf(UserPersona())
        private set
    var personas by mutableStateOf<List<UserPersonaProfile>>(emptyList())
        private set
    var activePersonaId by mutableStateOf(CharacterPreferencesStore.DEFAULT_PERSONA_ID)
        private set
    var editingPersonaId by mutableStateOf(CharacterPreferencesStore.DEFAULT_PERSONA_ID)
        private set
    var usePersona by mutableStateOf(true)
    var greetingIndex by mutableStateOf(0)
    var memoryDraft by mutableStateOf("")
        private set
    var memoryIsCrossStory by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null)
        private set

    private var lastUsedById by mutableStateOf<Map<String, Long>>(emptyMap())
    private var operation: Job? = null
    private var pendingLoad: (() -> Unit)? = null
    private var editorKey: String? = null
    private var editorLoaded = false
    private var personaLoaded = false
    private var memoryCharacterId: String? = null
    private var memorySnapshot: AgentMemorySnapshot? = null

    val availableTags: List<String>
        get() = characters
            .flatMap { it.card.tags }
            .map(String::trim)
            .filter(String::isNotBlank)
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.lowercase(Locale.ROOT) })
            .map { it.key }
            .take(16)

    /** 支持搜索、收藏/标签筛选及排序（收藏优先 / 最近使用 / 名称）。 */
    val filteredCharacters: List<CharacterProfile>
        get() {
            val term = query.trim()
            val tagFilter = selectedTagFilter?.trim()?.takeIf { it.isNotEmpty() }
            val filtered = characters.filter { profile ->
                val matchesQuery = term.isEmpty() ||
                    profile.card.name.contains(term, ignoreCase = true) ||
                    profile.card.rawNickname.contains(term, ignoreCase = true) ||
                    profile.card.tags.any { tag -> tag.contains(term, ignoreCase = true) }
                val matchesFav = !favoritesOnly || profile.card.favorite
                val matchesTag = tagFilter == null || profile.card.tags.any { it.trim().equals(tagFilter, ignoreCase = true) }
                matchesQuery && matchesFav && matchesTag
            }
            return when (sortMode) {
                CharacterSortMode.FAVORITE_FIRST -> filtered.sortedWith(
                    compareByDescending<CharacterProfile> { it.card.favorite }
                        .thenByDescending { lastUsedById[it.id] ?: it.updatedAt }
                        .thenByDescending { it.updatedAt },
                )
                CharacterSortMode.RECENT_USED -> filtered.sortedWith(
                    compareByDescending<CharacterProfile> { maxOf(lastUsedById[it.id] ?: 0L, it.updatedAt) }
                        .thenByDescending { it.card.favorite },
                )
                CharacterSortMode.NAME -> {
                    val collator = Collator.getInstance(Locale.CHINA)
                    filtered.sortedWith { a, b -> collator.compare(a.card.name, b.card.name) }
                }
            }
        }

    fun loadLibrary() = runOperation("角色库读取失败，请重试", queueIfBusy = true) {
        io { CharacterRepository.ensureDefaultCharacter() }
        characters = io { CharacterRepository.list() }
        lastUsedById = io { CharacterPreferencesStore.allLastUsedAt(context) }
        if (selectedTagFilter != null && selectedTagFilter !in availableTags) {
            selectedTagFilter = null
        }
    }

    fun dismissNotice() { notice = null }

    fun loadDetail(id: String) = runOperation("角色读取失败，请返回角色库重试", queueIfBusy = true) {
        val profile = io { CharacterRepository.get(id) } ?: error("CHARACTER_NOT_FOUND")
        val warnings = io { CharacterCardCompatibility.warnings(profile.card) }
        if (selected?.id != id) { greetingIndex = 0; stories = emptyList() }
        selected = profile
        compatibilityWarnings = warnings
        val storedPersona = io { CharacterRepository.persona() }
        personas = io { CharacterPreferencesStore.listPersonas(context, storedPersona) }
        activePersonaId = io { CharacterPreferencesStore.activePersonaId(context, storedPersona) }
        val prefs = io { CharacterPreferencesStore.get(context, id) }
        selectedPreferences = prefs
        persona = io { CharacterPreferencesStore.resolvePersonaForCharacter(context, id, storedPersona) }
        stories = io { CharacterRepository.recentStories(id) }
    }

    fun updateCharacterPreferences(id: String, transform: (CharacterPreferences) -> CharacterPreferences) {
        runOperation("角色配置保存失败，请重试") {
            val updated = io { CharacterPreferencesStore.update(context, id, transform) }
            selectedPreferences = updated
            val storedPersona = io { CharacterRepository.persona() }
            persona = io { CharacterPreferencesStore.resolvePersonaForCharacter(context, id, storedPersona) }
        }
    }

    fun markCharacterUsed(id: String) {
        val now = System.currentTimeMillis()
        lastUsedById = lastUsedById + (id to now)
        scope.launch(Dispatchers.IO) {
            CharacterPreferencesStore.markUsed(context, id, now)
        }
    }

    fun loadEditor(id: String?) {
        if (editorLoaded && editorKey == id) return
        runOperation("角色读取失败，请重试", queueIfBusy = true) {
            val profile = id?.let { io { CharacterRepository.get(it) } ?: error("CHARACTER_NOT_FOUND") }
            selected = profile
            draft = profile?.card ?: CharacterCardCodec.create("新角色")
            draftName = profile?.card?.name.orEmpty()
            draftAvatarBytes = null
            editorKey = id
            editorLoaded = true
        }
    }

    fun discardEditor() {
        editorLoaded = false
        editorKey = null
        draft = null
        draftAvatarBytes = null
    }

    fun updateDraft(update: (CharacterCard) -> CharacterCard) {
        if (!busy) draft = draft?.let(update)
    }

    fun updateName(name: String) { if (!busy) draftName = name }

    fun stageEditorAvatar(uri: Uri) = runOperation("头像读取失败，请换一张图片重试") {
        val bytes = io {
            context.contentResolver.openInputStream(uri)?.use(::readBoundedBytes)
                ?: error("AVATAR_INPUT_UNAVAILABLE")
        }
        draftAvatarBytes = bytes
    }

    fun updateWorldbook(update: (CharacterBookDraft) -> CharacterBookDraft) {
        if (busy) return
        try {
            draft = draft?.let { it.withWorldbook(update(it.worldbookDraft())) }
        } catch (_: IllegalArgumentException) {
            notice = "世界书设置无效，请检查扫描深度、预算与条目位置"
        }
    }

    fun importWorldbookIntoDraft(uri: Uri) = runOperation("世界书导入失败，请确认文件是有效的 JSON 世界书") {
        val imported = io {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                CharacterWorldbookDraftCodec.decodeLorebookBytes(readBoundedBytes(stream))
            } ?: error("LOREBOOK_INPUT_UNAVAILABLE")
        }
        draft = draft?.withMergedWorldbook(imported)
        notice = "已导入 ${imported.entries.size} 条世界书条目"
    }

    fun importWorldbookIntoCharacter(id: String, uri: Uri) = runOperation("世界书导入失败，请确认文件是有效的 JSON 世界书") {
        val (saved, count) = io {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                CharacterRepository.importLorebook(id, stream)
            } ?: error("LOREBOOK_INPUT_UNAVAILABLE")
        }
        if (selected?.id == id) {
            selected = saved
            compatibilityWarnings = io { CharacterCardCompatibility.warnings(saved.card) }
        }
        characters = io { CharacterRepository.list() }
        notice = "已导入 $count 条世界书条目"
    }

    fun importCard(uri: Uri, onImported: (String) -> Unit) = runOperation(
        "导入失败，请确认文件是完整的 PNG、JSON 或 CHARX 角色卡，且未超过大小限制",
        diagnoseCardImport = true,
    ) {
        val profile = io {
            context.contentResolver.openInputStream(uri)?.use { CharacterRepository.import(it) }
                ?: error("CHARACTER_INPUT_UNAVAILABLE")
        }
        selected = profile
        compatibilityWarnings = emptyList()
        characters = io { CharacterRepository.list() }
        onImported(profile.id)
    }

    fun saveEditor(onSaved: (String) -> Unit) {
        val originalDraft = draft ?: return
        if (draftName.isBlank()) {
            notice = "请填写角色名称"
            return
        }
        val cleanTags = originalDraft.tags.map(String::trim).filter(String::isNotBlank)
        val card = originalDraft.withEdits(name = draftName, tags = cleanTags)
        val original = selected
        val stagedAvatar = draftAvatarBytes
        runOperation("角色保存失败，请重试") {
            val profile = io {
                if (original == null) CharacterRepository.create(card, stagedAvatar)
                else CharacterRepository.save(original.copy(card = card), stagedAvatar)
            }
            selected = profile
            compatibilityWarnings = emptyList()
            discardEditor()
            characters = io { CharacterRepository.list() }
            onSaved(profile.id)
        }
    }

    fun duplicate(id: String, onDuplicated: (String) -> Unit) = runOperation("角色复制失败，请重试") {
        val profile = io { CharacterRepository.duplicate(id) }
        characters = io { CharacterRepository.list() }
        onDuplicated(profile.id)
    }

    fun toggleFavorite(id: String) = runOperation("收藏状态保存失败，请重试") {
        val profile = io { CharacterRepository.get(id) } ?: error("CHARACTER_NOT_FOUND")
        val saved = io { CharacterRepository.save(profile.copy(card = profile.card.withFavorite(!profile.card.favorite))) }
        if (selected?.id == id) selected = saved
        characters = io { CharacterRepository.list() }
    }

    /** 更换头像：图片统一转为 PNG 存入角色目录，导出 PNG 角色卡时即使用新头像。 */
    fun changeAvatar(id: String, uri: Uri) = runOperation("头像更换失败，请换一张图片重试") {
        val saved = io {
            context.contentResolver.openInputStream(uri)?.use { CharacterRepository.replaceAvatar(id, it) }
                ?: error("AVATAR_INPUT_UNAVAILABLE")
        }
        if (selected?.id == id) selected = saved
        characters = io { CharacterRepository.list() }
    }

    fun restoreDefaultCharacter() = runOperation("默认角色恢复失败，请重试") {
        io { CharacterRepository.createDefaultCharacter() }
        characters = io { CharacterRepository.list() }
    }

    fun delete(id: String, onDeleted: () -> Unit) = runOperation("角色删除失败，请重试") {
        io { CharacterRepository.delete(id) }
        if (selected?.id == id) selected = null
        characters = io { CharacterRepository.list() }
        onDeleted()
    }

    fun export(id: String, format: CharacterCardFormat, uri: Uri) = runOperation("角色卡导出失败，请重试") {
        io {
            context.contentResolver.openOutputStream(uri, "wt")?.use {
                CharacterRepository.export(id, format, it)
            } ?: error("CHARACTER_OUTPUT_UNAVAILABLE")
        }
        notice = "角色卡已导出"
    }

    fun startConversation(id: String, onReady: (RoleplayBinding, String) -> Unit) = runOperation(
        "新对话创建失败，请重试",
    ) {
        val profile = io { CharacterRepository.get(id) } ?: error("CHARACTER_NOT_FOUND")
        val storedBinding = io { CharacterRepository.binding(id) }
        val binding = if (usePersona) storedBinding else storedBinding.copy(userName = "用户", userDescription = "")
        io { CharacterPreferencesStore.markUsed(context, id) }
        lastUsedById = lastUsedById + (id to System.currentTimeMillis())
        val greetings = listOf(profile.card.firstMessage) + profile.card.alternateGreetings
        onReady(binding, greetings.getOrElse(greetingIndex) { profile.card.firstMessage })
    }

    fun loadPersona() {
        if (personaLoaded && personaDraft != persona) return
        runOperation("用户人设读取失败，请重试", queueIfBusy = true) {
            val stored = io { CharacterRepository.persona() }
            val list = io { CharacterPreferencesStore.listPersonas(context, stored) }
            val activeId = io { CharacterPreferencesStore.activePersonaId(context, stored) }
            personas = list
            activePersonaId = activeId
            val current = list.firstOrNull { it.id == activeId } ?: list.first()
            editingPersonaId = current.id
            persona = UserPersona(current.name, current.description)
            personaDraft = persona
            personaLoaded = true
        }
    }

    fun selectPersonaProfile(profileId: String) = runOperation("人设切换失败，请重试") {
        val stored = io { CharacterRepository.persona() }
        val list = io { CharacterPreferencesStore.listPersonas(context, stored) }
        val target = list.firstOrNull { it.id == profileId } ?: return@runOperation
        io {
            CharacterPreferencesStore.setActivePersonaId(context, target.id)
            CharacterRepository.savePersona(UserPersona(target.name, target.description))
        }
        personas = list
        activePersonaId = target.id
        editingPersonaId = target.id
        persona = UserPersona(target.name, target.description)
        personaDraft = persona
    }

    fun startNewPersonaDraft() {
        if (busy) return
        editingPersonaId = ""
        personaDraft = UserPersona("", "")
    }

    fun editPersonaProfile(profile: UserPersonaProfile) {
        if (busy) return
        editingPersonaId = profile.id
        personaDraft = UserPersona(profile.name, profile.description)
    }

    fun deletePersonaProfile(profileId: String) = runOperation("删除人设失败，请重试") {
        val stored = io { CharacterRepository.persona() }
        val remaining = io { CharacterPreferencesStore.deletePersona(context, profileId, stored) }
        val nextActiveId = io { CharacterPreferencesStore.activePersonaId(context, stored) }
        val nextActive = remaining.firstOrNull { it.id == nextActiveId } ?: remaining.first()
        io { CharacterRepository.savePersona(UserPersona(nextActive.name, nextActive.description)) }
        personas = remaining
        activePersonaId = nextActive.id
        if (editingPersonaId == profileId) {
            editingPersonaId = nextActive.id
            personaDraft = UserPersona(nextActive.name, nextActive.description)
        }
        persona = UserPersona(nextActive.name, nextActive.description)
        notice = "已删除人设"
    }

    fun updatePersona(name: String = personaDraft.name, description: String = personaDraft.description) {
        if (!busy) personaDraft = UserPersona(name, description)
    }

    fun savePersona(onSaved: () -> Unit) = runOperation("用户人设保存失败，请重试") {
        val normalized = personaDraft.copy(name = personaDraft.name.trim().ifBlank { "用户" })
        val stored = io { CharacterRepository.persona() }
        val targetId = editingPersonaId.ifBlank { UUID.randomUUID().toString() }
        val updatedList = io {
            CharacterPreferencesStore.upsertPersona(
                context,
                UserPersonaProfile(id = targetId, name = normalized.name, description = normalized.description),
                stored,
            )
        }
        io {
            CharacterPreferencesStore.setActivePersonaId(context, targetId)
            CharacterRepository.savePersona(normalized)
        }
        personas = updatedList
        activePersonaId = targetId
        editingPersonaId = targetId
        persona = normalized
        personaDraft = normalized
        onSaved()
    }

    fun loadMemory(id: String, force: Boolean = false) {
        if (!force && memoryCharacterId == id && memorySnapshot != null && memoryDraft != memorySnapshot?.content) return
        runOperation("剧情记忆读取失败，请重试", queueIfBusy = true) {
            val snapshot = io { CharacterMemoryRepository.snapshot(context, id) }
            val crossStory = !id.startsWith("story_") && io {
                CharacterPreferencesStore.memoryMode(context, id) == CharacterMemoryIsolationMode.CROSS_STORY_COMPANION
            }
            memoryCharacterId = id
            memorySnapshot = snapshot
            memoryIsCrossStory = crossStory
            memoryDraft = snapshot.content.ifBlank { CharacterMemoryRepository.DEFAULT_MEMORY_TEMPLATE }
        }
    }

    fun updateMemory(content: String) { if (!busy) memoryDraft = content }

    fun saveMemory(id: String) {
        val original = memorySnapshot ?: return
        val content = if (memoryDraft.trim() == CharacterMemoryRepository.DEFAULT_MEMORY_TEMPLATE.trim() && original.content.isBlank()) {
            ""
        } else {
            memoryDraft
        }
        runOperation("剧情记忆保存失败，请检查内容长度后重试") {
            when (val result = io {
                CharacterMemoryRepository.replaceAllIfRevision(context, id, original.revision, content)
            }) {
                is AgentMemoryWriteResult.Success -> {
                    memorySnapshot = result.snapshot
                    notice = "剧情记忆已保存"
                }
                is AgentMemoryWriteResult.Conflict -> {
                    notice = "剧情记忆已被对话更新。当前草稿仍保留，请复制需要的内容后重新载入，再合并保存。"
                }
            }
        }
    }

    private fun readBoundedBytes(stream: java.io.InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            if (output.size().toLong() + count > CharacterRepository.MAX_FILE_BYTES) {
                throw CharacterCardException("CARD_TOO_LARGE", "文件超过 32 MiB 限制")
            }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun runOperation(
        failure: String,
        queueIfBusy: Boolean = false,
        diagnoseCardImport: Boolean = false,
        block: suspend () -> Unit,
    ) {
        if (operation?.isActive == true) {
            if (queueIfBusy) pendingLoad = { runOperation(failure, queueIfBusy = true, block = block) }
            return
        }
        operation = scope.launch {
            busy = true
            try {
                io { CharacterRepository.initialize(context) }
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AndroidAgentLogger.warn("CharacterLibrary operation_failed type=${error.javaClass.simpleName}")
                notice = if (diagnoseCardImport) {
                    characterCardImportMessage((error as? CharacterCardException)?.code) ?: failure
                } else failure
            } finally {
                busy = false
                operation = null
                val next = pendingLoad
                pendingLoad = null
                next?.invoke()
            }
        }
    }

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }
}
