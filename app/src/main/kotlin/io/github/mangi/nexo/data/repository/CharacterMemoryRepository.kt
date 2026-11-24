package io.github.mangi.nexo.data.repository

import android.content.Context
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Legacy character notes are read explicitly; runtime story memory is isolated by conversation. */
internal object CharacterMemoryRepository {
    fun storyKey(conversationId: String): String = "story_" + java.security.MessageDigest.getInstance("SHA-256")
        .digest(conversationId.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }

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
