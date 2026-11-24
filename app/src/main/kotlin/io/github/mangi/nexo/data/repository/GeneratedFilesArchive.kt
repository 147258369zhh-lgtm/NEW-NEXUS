package io.github.mangi.nexo.data.repository

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope
import io.github.mangi.nexo.fork.projects.SafProjectTree
import io.github.mangi.nexo.fork.projects.SafProjectTree.Companion.validateName
import io.github.zhh_lgtm.nexo.application.api.ArtifactRecord
import io.github.zhh_lgtm.nexo.application.api.ArtifactStatus
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.runBlocking

internal data class GeneratedFilesArchiveSettings(
    val tree: String = "",
    val displayName: String = "",
    val enabled: Boolean = false,
) {
    val configured: Boolean get() = tree.isNotBlank()
}

internal object GeneratedFilesArchiveSettingsStore {
    private const val PREFERENCES = "generated_files_archive"
    private const val KEY_TREE = "tree"
    private const val KEY_NAME = "display_name"
    private const val KEY_ENABLED = "enabled"

    fun read(context: Context): GeneratedFilesArchiveSettings {
        val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        return GeneratedFilesArchiveSettings(
            tree = preferences.getString(KEY_TREE, "").orEmpty(),
            displayName = preferences.getString(KEY_NAME, "").orEmpty(),
            enabled = preferences.getBoolean(KEY_ENABLED, false),
        )
    }

    fun observe(context: Context): Flow<GeneratedFilesArchiveSettings> = callbackFlow {
        val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(read(context)) }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        trySend(read(context))
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate().distinctUntilChanged()

    fun hasWriteAccess(context: Context, settings: GeneratedFilesArchiveSettings): Boolean =
        settings.configured && context.applicationContext.contentResolver.persistedUriPermissions.any {
            it.uri == settings.tree.toUri() && it.isReadPermission && it.isWritePermission
        }

    @Synchronized
    fun selectTree(context: Context, uri: Uri, displayName: String): GeneratedFilesArchiveSettings {
        require(uri.scheme == "content" && DocumentsContract.isTreeUri(uri)) { "GENERATED_FILES_ROOT_INVALID" }
        val resolver = context.applicationContext.contentResolver
        resolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        check(resolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission && it.isWritePermission
        }) { "GENERATED_FILES_ROOT_WRITE_PERMISSION_REQUIRED" }
        val value = GeneratedFilesArchiveSettings(
            tree = uri.toString(),
            displayName = displayName.trim().take(160),
            enabled = true,
        )
        write(context, value)
        return value
    }

    @Synchronized
    fun setEnabled(context: Context, enabled: Boolean): GeneratedFilesArchiveSettings {
        val current = read(context)
        if (enabled) {
            check(current.configured) { "GENERATED_FILES_ROOT_REQUIRED" }
            check(hasWriteAccess(context, current)) { "GENERATED_FILES_ROOT_WRITE_PERMISSION_REQUIRED" }
        }
        return current.copy(enabled = enabled).also { write(context, it) }
    }

    private fun write(context: Context, value: GeneratedFilesArchiveSettings) {
        check(context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
            .putString(KEY_TREE, value.tree)
            .putString(KEY_NAME, value.displayName)
            .putBoolean(KEY_ENABLED, value.enabled)
            .commit()) { "GENERATED_FILES_SETTINGS_UNAVAILABLE" }
    }
}

internal object GeneratedFilesArchive {
    data class Published(val uri: String, val relativePath: String)

    fun publish(
        context: Context,
        source: File,
        runId: String,
        subjectType: String?,
        subjectId: String?,
        label: String,
    ): Published? {
        val settings = GeneratedFilesArchiveSettingsStore.read(context)
        if (!settings.enabled || !settings.configured || !source.isFile) return null
        require(source.length() in 1..MAX_FILE_BYTES) { "GENERATED_FILE_SIZE_INVALID" }
        RuntimeInvocationScope.controller?.throwIfCancelled()
        val tree = SafProjectTree(context.applicationContext, settings.tree.toUri())
        tree.ensureAccess(write = true)
        val directories = archiveDirectories(subjectType, subjectId)
        var parent = tree.rootId
        directories.forEach { requested ->
            RuntimeInvocationScope.controller?.throwIfCancelled()
            parent = ensureDirectory(tree, parent, requested)
        }
        val desiredName = GeneratedFilesArchivePlan.safeName(label, "nexo-${runId.takeLast(8)}.bin")
        val finalName = GeneratedFilesArchivePlan.uniqueFileName(desiredName, tree.children(parent))
        val temporaryName = ".nexo-${UUID.randomUUID()}.part"
        val temporary = tree.create(parent, temporaryName, directory = false)
        var published = false
        try {
            tree.write(temporary.id).use { output ->
                source.inputStream().use { input ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        RuntimeInvocationScope.controller?.throwIfCancelled()
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        require(total <= MAX_FILE_BYTES) { "GENERATED_FILE_SIZE_INVALID" }
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            val document = tree.rename(temporary.id, finalName)
            published = true
            return Published(
                uri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree.uri, document.id).toString(),
                relativePath = (directories + finalName).joinToString("/"),
            )
        } finally {
            if (!published) runCatching { tree.delete(temporary.id) }
        }
    }

    fun publishArtifact(context: Context, artifact: ArtifactRecord): Published? {
        if (artifact.status != ArtifactStatus.VERIFIED) return null
        val source = when (artifact.location) {
            "workspace" -> {
                val root = io.github.mangi.nexo.agent.terminal.TerminalPrivateStorage.workspace(context.filesDir).canonicalFile
                root.resolve(artifact.path).canonicalFile.takeIf { it.toPath().startsWith(root.toPath()) } ?: return null
            }
            "device" -> File(artifact.path)
            else -> return null
        }
        if (!source.isFile) return null
        return publish(
            context = context,
            source = source,
            runId = artifact.runId,
            subjectType = artifact.subjectType,
            subjectId = artifact.subjectId,
            label = artifact.label.ifBlank { source.name },
        )
    }

    private fun archiveDirectories(subjectType: String?, subjectId: String?): List<String> {
        val category = when (subjectType) {
            "conversation" -> "绘画会话"
            "meeting" -> "会议室"
            "task" -> "定时任务"
            else -> "应用功能"
        }
        // Stable IDs avoid merging different subjects with the same name, or scattering one
        // subject across directories when its title changes.
        return listOfNotNull(category, subjectId?.let { GeneratedFilesArchivePlan.safeName(it, "未命名") })
    }

    private fun ensureDirectory(tree: SafProjectTree, parentId: String, requestedName: String): String {
        val children = tree.children(parentId)
        val existing = children.firstOrNull { it.directory && it.name == requestedName }
        if (existing != null) return existing.id
        val names = children.mapTo(HashSet()) { it.name }
        var candidate = requestedName
        var sequence = 2
        while (candidate in names) {
            candidate = GeneratedFilesArchivePlan.withSequence(requestedName, sequence++)
        }
        return tree.create(parentId, candidate, directory = true).id
    }

    private const val MAX_FILE_BYTES = 32L * 1024 * 1024
}

internal object GeneratedFilesPublicationStore {
    private const val PREFERENCES = "generated_files_publications"
    private const val MAX_ENTRIES = 2048

    fun read(context: Context, artifactId: String): GeneratedFilesArchive.Published? {
        val value = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getString(artifactId, null) ?: return null
        val parts = value.split('\n', limit = 3)
        if (parts.size != 3) return null
        return GeneratedFilesArchive.Published(uri = parts[1], relativePath = parts[2])
    }

    /** A saved workspace file and an external archive copy are separate outcomes. */
    fun attachReceipt(context: Context, artifactId: String, result: org.json.JSONObject): org.json.JSONObject {
        val published = read(context, artifactId)
        if (published != null) {
            return result.put("publication", "published")
                .put("visible_uri", published.uri).put("visible_path", published.relativePath)
        }
        val settings = GeneratedFilesArchiveSettingsStore.read(context)
        val (status, message) = when {
            !settings.configured -> "not_configured" to "文件已保存在 Nexo；尚未选择生成文件归档总目录。"
            !settings.enabled -> "paused" to "文件已保存在 Nexo；自动归档已暂停。"
            else -> "failed" to "文件已保存在 Nexo，但没有复制到归档目录；请检查归档目录的授权和可用性。"
        }
        return result.put("publication", status).put("message", message)
    }

    fun write(context: Context, artifactId: String, published: GeneratedFilesArchive.Published) {
        val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        synchronized(preferences) {
            val existing = preferences.all.entries
                .mapNotNull { (key, value) -> (value as? String)?.let { key to it } }
                .sortedBy { it.second.substringBefore('\n').toLongOrNull() ?: 0L }
            val editor = preferences.edit().putString(
                artifactId,
                "${System.currentTimeMillis()}\n${published.uri}\n${published.relativePath}",
            )
            existing.take((existing.size - MAX_ENTRIES + 1).coerceAtLeast(0)).forEach { (key, _) ->
                editor.remove(key)
            }
            check(editor.commit()) { "GENERATED_FILE_PUBLICATION_UNAVAILABLE" }
        }
    }
}

internal object GeneratedFilesArchivePlan {
    private val unsafe = Regex("[\\u0000-\\u001f\\u007f\\\\/:*?\"<>|]")

    fun safeName(value: String?, fallback: String): String {
        val normalized = value.orEmpty().trim()
            .replace(unsafe, "_")
            .replace(Regex("_+"), "_")
            .trim(' ', '.')
            .take(96)
            .ifBlank { fallback }
        validateName(normalized)
        return normalized
    }

    fun uniqueFileName(desired: String, existing: List<io.github.mangi.nexo.fork.projects.ProjectDocument>): String {
        validateName(desired)
        val names = existing.mapTo(hashSetOf()) { it.name.lowercase() }
        if (desired.lowercase() !in names) return desired
        val dot = desired.lastIndexOf('.').takeIf { it > 0 }
        val base = if (dot == null) desired else desired.substring(0, dot)
        val extension = if (dot == null) "" else desired.substring(dot)
        var sequence = 2
        while (true) {
            val candidate = withSequence(base, sequence++) + extension
            if (candidate.lowercase() !in names) return candidate
        }
    }

    fun withSequence(base: String, sequence: Int): String = "$base-$sequence".take(96).trimEnd(' ', '.')
}
