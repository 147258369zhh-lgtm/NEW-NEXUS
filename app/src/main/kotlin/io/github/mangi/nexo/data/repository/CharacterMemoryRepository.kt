package io.github.mangi.nexo.data.repository

import android.content.Context
import io.github.mangi.nexo.data.model.CharacterMemoryIsolationMode
import io.github.zhh_lgtm.nexo.memory.MemoryLayer
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** 角色剧情记忆存储：默认按会话隔离，支持在角色设置中切换为跨剧情延续。 */
internal object CharacterMemoryRepository {
    const val DEFAULT_MEMORY_TEMPLATE = "# 核心记忆\n"

    fun storyKey(conversationId: String): String = "story_" + java.security.MessageDigest.getInstance("SHA-256")
        .digest(conversationId.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }

    fun resolveMemoryKey(context: Context, characterId: String, conversationId: String): String =
        when (CharacterPreferencesStore.memoryMode(context, characterId)) {
            CharacterMemoryIsolationMode.CROSS_STORY_COMPANION -> characterId
            CharacterMemoryIsolationMode.PER_STORY -> storyKey(conversationId)
        }

    /**
     * 规范化角色记忆文本用于 prompt 注入：
     * 用户在剧情记忆页面手写无 `# 核心记忆` 标题的纯文本笔记时，自动归入 `# 核心记忆`，避免静默零注入。
     */
    fun normalizeForInjection(content: String): String {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return ""
        val lines = content.lines()
        val hasCoreHeading = lines.any { it.trim() == "# ${MemoryLayer.CORE.heading}" }
        if (hasCoreHeading) return content
        val firstRecognizedLayerIndex = lines.indexOfFirst { line ->
            val heading = line.trim().removePrefix("# ").trim()
            line.trim().startsWith("# ") && MemoryLayer.entries.any { it.heading.equals(heading, ignoreCase = true) }
        }
        if (firstRecognizedLayerIndex < 0) {
            return "# ${MemoryLayer.CORE.heading}\n$trimmed"
        }
        val preamble = lines.subList(0, firstRecognizedLayerIndex).joinToString("\n").trim()
        if (preamble.isEmpty()) return content
        val rest = lines.subList(firstRecognizedLayerIndex, lines.size).joinToString("\n").trimStart()
        return "# ${MemoryLayer.CORE.heading}\n$preamble\n\n$rest"
    }

    private val stores = ConcurrentHashMap<String, AgentMemoryStore>()

    fun listCharacterIds(context: Context): List<String> = File(context.applicationContext.filesDir, "roleplay")
        .listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith("story_") && it.name.matches(Regex("[A-Za-z0-9_-]{1,128}")) && File(it, "memory/MEMORY.md").isFile }
        .map { it.name }

    fun snapshot(context: Context, characterId: String): AgentMemorySnapshot =
        store(context, characterId).snapshot()

    fun read(
        context: Context,
        characterId: String,
        query: String? = null,
        startLine: Int = 1,
        maxChars: Int = 12_000,
    ): AgentMemoryReadResult = store(context, characterId).read(query, startLine, maxChars)

    fun mutate(
        context: Context,
        characterId: String,
        mutation: AgentMemoryMutation,
    ): AgentMemoryWriteResult = store(context, characterId).mutate(mutation)

    fun replaceAll(context: Context, characterId: String, content: String): AgentMemorySnapshot =
        store(context, characterId).replaceAll(content)

    fun replaceAllIfRevision(
        context: Context,
        characterId: String,
        revision: String,
        content: String,
    ): AgentMemoryWriteResult = store(context, characterId).replaceAllIfRevision(content, revision)

    fun discard(context: Context, characterId: String) {
        require(characterId.matches(Regex("[A-Za-z0-9_-]{1,128}"))) { "角色记忆标识无效" }
        val root = File(context.applicationContext.filesDir, "roleplay/$characterId").canonicalFile
        stores.remove(root.path)
        root.deleteRecursively()
    }

    private fun store(context: Context, characterId: String): AgentMemoryStore {
        require(characterId.matches(Regex("[A-Za-z0-9_-]{1,128}"))) { "角色记忆标识无效" }
        val root = File(context.applicationContext.filesDir, "roleplay/$characterId").canonicalFile
        return stores.getOrPut(root.path) { AgentMemoryStore(root) }
    }
}
