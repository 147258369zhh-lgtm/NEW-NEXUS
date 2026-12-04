package io.github.mangi.nexo.agent.memory

import io.github.zhh_lgtm.nexo.memory.MemoryRetrievalMode
import io.github.zhh_lgtm.nexo.memory.MemoryRetrievalResult
import io.github.zhh_lgtm.nexo.memory.MemorySemanticScorer
import android.content.Context
import io.github.mangi.nexo.agent.model.AgentModelClient
import io.github.mangi.nexo.data.repository.AgentMemoryRepository
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScope
import io.github.mangi.nexo.data.repository.AgentMemoryReadResult
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.safeLogType
import io.github.mangi.nexo.fork.learning.LearningDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

internal class MemorySearchTool(
    private val context: Context,
    private val scopes: List<AgentMemoryScope>,
    private val semanticScorer: MemorySemanticScorer<MemoryEntry>? = null,
    private val searchReviewed: suspend (List<AgentMemoryScope>, String, Int) -> MemoryRetrievalResult<MemoryEntry> = { allowed, query, limit ->
        MemoryReviewRepository(LearningDatabase.get(context)).searchExplained(
            allowed,
            query,
            limit,
            semanticScorer ?: SqliteEmbeddingSemanticScorer.ifAvailable(context),
        )
    },
    private val readDocument: suspend (AgentMemoryScope, String, Int) -> AgentMemoryReadResult = { scope, query, maxChars ->
        AgentMemoryRepository.read(scope, query = query, maxChars = maxChars)
    },
    private val isEnabled: suspend () -> Boolean = { AgentMemoryRepository.isEnabled() },
    private val includeArchivedDocuments: Boolean = false,
) {
    fun execute(call: AgentModelClient.ToolCall): AgentModelClient.ToolResult = try {
        val args = JSONObject(call.argumentsJson)
        val query = args.getString("query").trim().take(500)
        val includeHistory = args.optBoolean("include_history", false)
        val includeCrossProject = args.optBoolean("include_cross_project", true)
        require(query.isNotEmpty()) { "query 不能为空" }
        if (!runBlocking { isEnabled() }) error("记忆已关闭")
        val allowed = scopes.distinctBy { it.key }
        val allowedKeys = allowed.map { it.key }.toSet()
        val failures = JSONArray()
        var successfulSources = 0
        fun <T> source(name: String, block: () -> T): T? = try { block() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            AndroidAgentLogger.warn("Memory search $name unavailable: type=${failure.safeLogType()}")
            failures.put(name)
            null
        }
        val retrieval = source("reviewed") { runBlocking { searchReviewed(allowed, query, args.optInt("limit", 12).coerceIn(1, 30)) } }
        if (retrieval != null) successfulSources++
        val db by lazy { LearningDatabase.get(context) }
        val repository by lazy { MemoryReviewRepository(db) }
        val crossNeighbors = if (includeCrossProject && allowed.any { it.type == io.github.zhh_lgtm.nexo.memory.AgentMemoryScopeType.PROJECT }) {
            source("graph") {
                runBlocking {
                    MemoryGraphRepository(db).findCrossProjectNeighbors(query = query, primaryScopes = allowedKeys, limit = 4)
                }
            }.orEmpty().filter { it.entry.scope.startsWith("project:") }
        } else emptyList()
        var remaining = 8000
        var budgetLimited = false
        val result = JSONObject().put("ok", true).put("retrieval", if (retrieval == null) JSONObject().put("status", "unavailable") else JSONObject()
            .put("mode", retrieval.mode.wire)
            .put("degraded", retrieval.mode == MemoryRetrievalMode.KEYWORD_ONLY)
            .put("semantic", JSONObject().put("status", retrieval.semanticStatus.wire)
                .put("reason", retrieval.semanticReason))
            .put("signals", JSONArray(retrieval.weights.keys.toList()))
            .put("weights", JSONObject(retrieval.weights)))
            .put("entries", JSONArray().also { array -> retrieval?.entries?.forEach { ranked ->
                val entry = ranked.entry
                if (entry.scope !in allowedKeys) return@forEach
                val size = entry.content.length + entry.evidence.length + entry.topic.length + entry.source.length + entry.supersedes.length
                if (size > remaining) { budgetLimited = true; return@forEach }
                remaining -= size
                val match = JSONObject()
                    .put("keyword", rounded(ranked.explanation.keyword))
                    .put("source", rounded(ranked.explanation.source))
                    .put("time", rounded(ranked.explanation.freshness))
                    .put("scope", rounded(ranked.explanation.scope))
                    .put("matched_terms", JSONArray(ranked.explanation.matchedTerms))
                    .put("matched_fields", JSONArray(ranked.explanation.matchedFields))
                    .put("reason", ranked.explanation.reasons.joinToString("；"))
                ranked.explanation.semantic?.let { match.put("semantic", rounded(it)) }
                val itemJson = JSONObject().put("id", entry.id).put("scope", entry.scope).put("layer", entry.layer)
                    .put("tier", entry.resolvedTier().wire).put("domain", entry.resolvedDomain().wire)
                    .put("topic", entry.topic).put("content", entry.content)
                    .put("source", entry.source).put("source_ref", entry.effectiveSourceRef())
                    .put("evidence", entry.evidence)
                    .put("supersedes", JSONArray(entry.supersedes.split(',').filter { it.isNotBlank() }))
                    .put("confidence", rounded(entry.confidence)).put("importance", rounded(entry.importance))
                    .put("access_count", entry.accessCount)
                    .put("created_at", entry.createdAt).put("confirmed_at", entry.updatedAt)
                    .put("valid_from", entry.effectiveValidFrom())
                    .put("valid_to", entry.validTo ?: JSONObject.NULL)
                    .put("expires_at", entry.expiresAt ?: JSONObject.NULL)
                    .put("score", rounded(ranked.explanation.score)).put("match", match)
                if (includeHistory && entry.supersedes.isNotBlank()) {
                    val historyChain = runCatching { runBlocking { repository.versions(entry.id) } }.getOrDefault(emptyList())
                    itemJson.put("history_versions", JSONArray().apply {
                        historyChain.take(6).forEach { old ->
                            put(JSONObject().put("id", old.id).put("content", old.content)
                                .put("status", old.status).put("valid_to", old.validTo ?: old.updatedAt)
                                .put("source_ref", old.effectiveSourceRef()))
                        }
                    })
                }
                array.put(itemJson)
            } })
            .put("cross_project_relations", JSONArray().also { array ->
                crossNeighbors.forEach { neighbor ->
                    val entry = neighbor.entry
                    val size = entry.topic.length + entry.content.length + 32
                    if (size > remaining) { budgetLimited = true; return@forEach }
                    remaining -= size
                    array.put(
                        JSONObject()
                            .put("id", entry.id)
                            .put("scope", entry.scope)
                            .put("tier", entry.resolvedTier().wire)
                            .put("domain", entry.resolvedDomain().wire)
                            .put("topic", entry.topic)
                            .put("content", entry.content)
                            .put("source_ref", entry.effectiveSourceRef())
                            .put("bridge_entities", JSONArray(neighbor.bridgeEntities)),
                    )
                }
            })
            .put("documents", JSONArray().also { array -> allowed.takeIf { includeArchivedDocuments }.orEmpty().forEach {
                if (remaining <= 0) { budgetLimited = true; return@forEach }
                val read = source("document:${it.key}") { runBlocking { readDocument(it, query, minOf(2000, remaining)) } } ?: return@forEach
                successfulSources++
                val content = read.content.take(remaining)
                if (content.length < read.content.length || read.hasMore) budgetLimited = true
                if (read.matchedLines > 0) array.put(JSONObject().put("scope", it.key).put("revision", read.snapshot.revision)
                    .put("matched_lines", read.matchedLines).put("content", content)
                    .put("match", JSONObject().put("kind", "line_keyword").put("keyword", true)))
                remaining -= content.length
            } })
        result.put("ok", successfulSources > 0).put("partial", failures.length() > 0)
            .put("unavailable_sources", failures).put("budget_limited", budgetLimited)
        AgentModelClient.ToolResult(result.toString(), sensitive = true)
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (e: Exception) { AgentModelClient.ToolResult(JSONObject().put("ok", false).put("message", e.message.orEmpty()).toString(), sensitive = true) }

    companion object {
        private fun rounded(value: Double): Double = kotlin.math.round(value * 1000.0) / 1000.0

        fun schema(): JSONObject = JSONObject().put("type", "function").put("function", JSONObject()
            .put("name", "memory_search").put("description", "检索当前允许作用域内的有效分层记忆，按关键词、来源、时间、作用域及（可用时）语义与实体关系排序；支持按需回溯历史版本(include_history)和跨项目1跳关联(include_cross_project)。")
            .put("parameters", JSONObject().put("type", "object").put("properties", JSONObject()
                .put("query", JSONObject().put("type", "string").put("maxLength", 500))
                .put("limit", JSONObject().put("type", "integer").put("minimum", 1).put("maximum", 30))
                .put("include_history", JSONObject().put("type", "boolean"))
                .put("include_cross_project", JSONObject().put("type", "boolean")))
                .put("required", JSONArray().put("query"))))
    }
}
