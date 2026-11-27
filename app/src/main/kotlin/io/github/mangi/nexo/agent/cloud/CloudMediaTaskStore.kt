package io.github.mangi.nexo.agent.cloud

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import org.json.JSONArray
import org.json.JSONObject

/** Persisted before returning task IDs, scoped to the trusted subject and project, never model claims. */
internal class CloudMediaTaskStore(private val context: CloudToolContext) {
    private val identity = context.controller.executionIdentity ?: throw CloudApiException("run_context_required")
    val scope = recordScope(context.scopeKey, identity.projectId)
    private val directory = directory(context.androidContext, scope)

    init { check(directory.isDirectory || directory.mkdirs()) { "媒体任务记录无法保存" } }

    fun create(taskId: String, kind: String, endpoint: String, account: String, model: String, response: JSONObject,
        providerId: String? = null, maxResults: Int? = null): JSONObject {
        require(kind in setOf("image", "video"))
        check(directory.isDirectory || directory.mkdirs()) { "媒体任务记录无法保存" }
        if ((directory.listFiles { _, name -> name.endsWith(".json") }?.size ?: 0) >= 2000) throw CloudApiException("media_task_store_full")
        val now = System.currentTimeMillis()
        val record = JSONObject().put("task_id", taskId).put("kind", kind).put("model", model)
            .put("scope", scope).put("run_id", identity.runId.value).put("endpoint", endpoint)
            .put("account", account)
            .put("created_at", now).put("expires_at", now + 24L * 60 * 60 * 1000)
            .put("task_status", response.optJSONObject("output")?.optString("task_status", "PENDING") ?: "PENDING")
        providerId?.let { record.put("provider_id", it) }
        maxResults?.let { record.put("max_results", it) }
        save(record)
        return record
    }

    fun load(taskId: String): JSONObject {
        val file = file(taskId)
        if (!file.baseFile.exists()) throw CloudApiException("media_task_not_found_in_current_subject")
        val record = try { JSONObject(file.readFully().toString(Charsets.UTF_8)) }
        catch (_: Exception) { throw CloudApiException("media_task_record_unreadable") }
        if (record.optString("scope") != scope || record.optString("task_id") != taskId) throw CloudApiException("media_task_scope_mismatch")
        return record
    }

    fun save(record: JSONObject) {
        if (record.optString("scope") != scope) throw CloudApiException("media_task_scope_mismatch")
        val bytes = record.toString().toByteArray(Charsets.UTF_8)
        if (bytes.size > 256 * 1024) throw CloudApiException("media_task_record_too_large")
        val target = file(record.getString("task_id"))
        val stream = target.startWrite()
        try { stream.write(bytes); target.finishWrite(stream) }
        catch (failure: Exception) { target.failWrite(stream); throw failure }
    }

    fun list(): JSONArray = JSONArray(readSummaries(context.androidContext, scope))

    suspend fun <T> locked(taskId: String, block: suspend () -> T): T {
        val mutex = locks.getOrPut("$scope\u0000$taskId") { Mutex() }
        mutex.lock()
        try { return block() } finally { mutex.unlock() }
    }

    private fun file(taskId: String): AtomicFile {
        require(validTaskId(taskId)) { "task_id 无效" }
        return AtomicFile(File(directory, "${digest(taskId)}.json"))
    }

    companion object {
        private val taskIdPattern = Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,127}")
        private val locks = ConcurrentHashMap<String, Mutex>()

        fun validTaskId(value: String): Boolean = taskIdPattern.matches(value)

        fun subjectScopeKey(subjectType: String, subjectId: String, projectId: String?): String =
            "$subjectType:$subjectId:project:${projectId.orEmpty()}"

        fun subjectSummaries(context: Context, subjectType: String, subjectId: String, projectId: String?): List<JSONObject> =
            readSummaries(context, recordScope(subjectScopeKey(subjectType, subjectId, projectId), projectId))

        private fun recordScope(scopeKey: String, projectId: String?): String = "$scopeKey\u0000${projectId.orEmpty()}"

        private fun directory(context: Context, scope: String): File =
            File(context.noBackupFilesDir, "cloud-media-tasks-v1/${digest(scope)}")

        private fun readSummaries(context: Context, scope: String): List<JSONObject> =
            directory(context, scope).listFiles { _, name -> name.endsWith(".json") }.orEmpty()
                .sortedByDescending(File::lastModified).asSequence().take(200).mapNotNull { file ->
                    // An incomplete or corrupt record must not hide other tasks or expose its raw content.
                    runCatching {
                        if (file.length() !in 1L..256L * 1024L) return@runCatching null
                        val item = JSONObject(AtomicFile(file).readFully().toString(Charsets.UTF_8))
                        val id = item.getString("task_id")
                        if (item.optString("scope") != scope || !validTaskId(id) ||
                            file.name != "${digest(id)}.json" || item.optString("kind") !in setOf("image", "video")) null
                        else summary(item)
                    }.getOrNull()
                }.toList()

        fun summary(record: JSONObject): JSONObject = JSONObject().put("task_id", record.getString("task_id"))
            .put("kind", record.getString("kind")).put("model", record.getString("model"))
            .put("task_status", record.optString("task_status", "PENDING"))
            .put("created_at", record.getLong("created_at")).put("expires_at", record.getLong("expires_at"))
            .put("files_saved", record.optJSONArray("files")?.length() ?: 0)
            .put("all_outputs_saved", record.optJSONArray("files")?.length()?.let { it > 0 &&
                it == record.optJSONArray("result_urls")?.length() } == true)

        private fun digest(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}
