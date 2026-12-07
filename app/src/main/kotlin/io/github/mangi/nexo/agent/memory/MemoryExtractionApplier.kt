package io.github.mangi.nexo.agent.memory

import android.content.Context
import io.github.mangi.nexo.fork.learning.LearningDatabase
import io.github.mangi.nexo.fork.learning.LearningKind
import io.github.mangi.nexo.fork.learning.LearningPolicy
import io.github.mangi.nexo.fork.learning.SedimentReviewPolicy
import io.github.mangi.nexo.fork.projects.ProjectRepository
import io.github.mangi.nexo.fork.projects.ProjectSubjectType
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScope
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScopeType
import io.github.zhh_lgtm.nexo.memory.LayeredMemoryRouting
import io.github.zhh_lgtm.nexo.memory.MemoryAutomationPolicy
import io.github.zhh_lgtm.nexo.memory.MemoryDomain
import io.github.zhh_lgtm.nexo.memory.MemoryEntityExtractor
import io.github.zhh_lgtm.nexo.memory.MemorySemanticScorer
import io.github.zhh_lgtm.nexo.memory.MemoryTaxonomy
import io.github.zhh_lgtm.nexo.memory.MemoryTier
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

internal data class ResolvedExtractionTarget(
    val scope: AgentMemoryScope,
    val layer: String,
    val tier: String,
    val domain: String,
    val isExperience: Boolean,
)

/**
 * Coordinates project-binding resolution, query-relevant top-K memory selection,
 * targeted UPDATE application (honoring `decision.targetId`), and CoALA/Mem0/Graphiti
 * extraction routing for [MemoryMaintenanceWorker], [TaskMemoryContextLoader], and [MemorySearchTool].
 */
internal object MemoryExtractionApplier {

    suspend fun resolveEffectiveScopes(
        context: Context,
        scopes: List<AgentMemoryScope>,
    ): List<AgentMemoryScope> {
        val distinct = scopes.distinctBy { it.key }
        if (distinct.any { it.type == AgentMemoryScopeType.PROJECT }) return distinct
        val subject = distinct.lastOrNull {
            it.type == AgentMemoryScopeType.CONVERSATION || it.type == AgentMemoryScopeType.MEETING
        } ?: return distinct
        val projectId = resolveRepoProjectId(context, subject) ?: return distinct
        val projectScope = AgentMemoryScope.fromPath("project", projectId) ?: return distinct
        return (distinct + projectScope).distinctBy { it.key }
    }

    suspend fun resolveEffectiveScopeKeys(
        context: Context,
        scopeKeys: List<String>,
    ): List<String> {
        val scopes = scopeKeys.mapNotNull { runCatching { MemoryAutomationPolicy.parseScope(it) }.getOrNull() }
        return resolveEffectiveScopes(context, scopes).map { it.key }
    }

    suspend fun resolveRepoProjectId(
        context: Context,
        subject: AgentMemoryScope,
    ): String? {
        val subjectType = when (subject.type) {
            AgentMemoryScopeType.CONVERSATION -> ProjectSubjectType.CONVERSATION
            AgentMemoryScopeType.MEETING -> ProjectSubjectType.MEETING
            else -> return null
        }
        val subjectId = subject.id?.takeIf(String::isNotBlank) ?: return null
        val repoProjectId = try {
            ProjectRepository.bindingForSubject(context, subjectType, subjectId)?.projectId?.takeIf(String::isNotBlank)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (repoProjectId != null) return repoProjectId
        return runCatching {
            NexoMemoryWorkspace.projectBinding(context, subject).projectId?.takeIf(String::isNotBlank)
        }.getOrNull()
    }

    /** Returns active `projectId -> projectName` from both UI [ProjectRepository] and legacy memory projects. */
    suspend fun loadKnownProjects(context: Context): Map<String, String> {
        val projects = linkedMapOf<String, String>()
        try {
            ProjectRepository.projects(context).first()
                .filter { it.archivedAt == null && it.name.isNotBlank() }
                .forEach { projects[it.id] = it.name.trim() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Best-effort when project database is unavailable in isolated unit tests.
        }
        runCatching { NexoMemoryWorkspace.memoryProjectNames(context) }.getOrDefault(emptyMap())
            .forEach { (scopeKey, name) ->
                val id = scopeKey.removePrefix("project:")
                if (id.isNotBlank() && name.isNotBlank()) projects.putIfAbsent(id, name.trim())
            }
        return projects
    }

    /**
     * Selects query-relevant top-K existing memories via hybrid/keyword retrieval merged with recent
     * core/active entries so Mem0 UPDATE/INVALIDATE decisions see actual related facts instead of `take(12)`.
     */
    suspend fun selectRelevantExisting(
        repo: MemoryReviewRepository,
        scopes: List<AgentMemoryScope>,
        queryText: String,
        semanticScorer: MemorySemanticScorer<MemoryEntry>? = null,
        limit: Int = 16,
    ): List<MemoryEntry> {
        if (scopes.isEmpty()) return emptyList()
        val query = queryText.trim().take(480)
        val relevant = if (query.isNotEmpty()) {
            runCatching {
                repo.searchExplained(scopes, query, limit = 10, semanticScorer = semanticScorer)
                    .entries.map { it.entry }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val recent = repo.active(scopes)
            .sortedWith(compareByDescending<MemoryEntry> { it.layer == "core" }.thenByDescending { it.updatedAt })
            .take(limit)
        return (relevant + recent).distinctBy { it.id }.take(limit)
    }

    /**
     * Resolves target scope/layer/tier/domain for an extraction decision.
     * Project-scoped memories resolve to bound project -> high-confidence name-inferred project ->
     * non-global `current` scope (or drop when only `global` is available) so they NEVER leak into `global`.
     */
    fun resolveDecisionTarget(
        decision: MemoryExtractionDecision,
        scopeKeys: List<String>,
        knownProjects: Map<String, String> = emptyMap(),
        contextText: String = "",
    ): ResolvedExtractionTarget? {
        val item = decision.item
        val kind = LearningKind.fromWire(item.kind) ?: LearningKind.FACT
        val isExp = MemoryAutomaticExtractor.isExperience(kind) ||
            item.layer == LayeredMemoryRouting.EXPERIENCE ||
            decision.domain.equals(MemoryDomain.EXPERIENCE.wire, ignoreCase = true)
        val wantsProject = item.scope == "project" ||
            item.scope.startsWith("project:") ||
            item.layer == "project" ||
            decision.domain.equals(MemoryDomain.PROJECT.wire, ignoreCase = true)

        if (wantsProject) {
            val boundKey = MemoryAutomaticExtractor.resolveScope("project", scopeKeys)
                ?: item.scope.takeIf { it.startsWith("project:") && it in scopeKeys }
            val inferredProjectId = if (boundKey == null) {
                inferProjectIdByName("${item.topic}\n${item.content}", knownProjects)
            } else {
                null
            }
            val currentScope = MemoryAutomaticExtractor.resolveScope("current", scopeKeys)
                ?.let { runCatching { MemoryAutomationPolicy.parseScope(it) }.getOrNull() }
                ?.takeIf { it != AgentMemoryScope.GLOBAL }
            val targetScope = when {
                boundKey != null -> runCatching { MemoryAutomationPolicy.parseScope(boundKey) }.getOrNull()
                inferredProjectId != null -> AgentMemoryScope.fromPath("project", inferredProjectId)
                else -> currentScope
            } ?: return null
            val resolvedLayer = if (isExp) LayeredMemoryRouting.EXPERIENCE else "project"
            val resolvedDomain = if (isExp) MemoryDomain.EXPERIENCE.wire else MemoryDomain.PROJECT.wire
            val resolvedTier = decision.tier.ifBlank { MemoryTier.L2_SPECIALIZED.wire }
            return ResolvedExtractionTarget(targetScope, resolvedLayer, resolvedTier, resolvedDomain, isExp)
        }

        val resolvedLayer = when {
            isExp -> LayeredMemoryRouting.EXPERIENCE
            item.layer == LayeredMemoryRouting.EPISODIC ||
                decision.domain.equals(MemoryDomain.EVENT.wire, ignoreCase = true) -> LayeredMemoryRouting.EPISODIC
            else -> item.layer
        }
        val resolvedDomain = when {
            isExp -> MemoryDomain.EXPERIENCE.wire
            decision.domain.isNotBlank() -> decision.domain.lowercase()
            resolvedLayer == LayeredMemoryRouting.EPISODIC -> MemoryDomain.EVENT.wire
            else -> ""
        }
        val alias = MemoryAutomaticExtractor.resolveAutomaticScope(
            value = item.scope,
            keys = scopeKeys,
            evidence = item.evidence,
            layer = resolvedLayer,
            domain = resolvedDomain,
        ) ?: return null
        val targetScope = runCatching { MemoryAutomationPolicy.parseScope(alias) }.getOrNull() ?: return null
        val resolvedTier = when {
            decision.tier.isNotBlank() -> decision.tier
            resolvedLayer == LayeredMemoryRouting.EPISODIC -> MemoryTier.L3_EVENT.wire
            isExp -> MemoryTier.L2_SPECIALIZED.wire
            else -> ""
        }
        return ResolvedExtractionTarget(targetScope, resolvedLayer, resolvedTier, resolvedDomain, isExp)
    }

    internal fun inferProjectIdByName(text: String, knownProjects: Map<String, String>): String? {
        if (text.isBlank() || knownProjects.isEmpty()) return null
        val lines = text.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
        return knownProjects.entries
            .asSequence()
            .map { it.key to it.value.trim() }
            .filter { (_, name) -> name.isNotEmpty() }
            .sortedByDescending { it.second.length }
            .firstOrNull { (_, name) -> matchesProjectNameSafely(text, lines, name) }
            ?.first
    }

    private fun matchesProjectNameSafely(text: String, lines: List<String>, name: String): Boolean {
        if (lines.any { it.equals(name, ignoreCase = true) }) return true
        if (name.length < 3) return false
        val prefixBoundary = if (name.first().isAsciiWordChar()) "(?<![A-Za-z0-9_])" else ""
        val suffixBoundary = if (name.last().isAsciiWordChar()) "(?![A-Za-z0-9_])" else ""
        return Regex("$prefixBoundary${Regex.escape(name)}$suffixBoundary", RegexOption.IGNORE_CASE)
            .containsMatchIn(text)
    }

    private fun Char.isAsciiWordChar(): Boolean =
        this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9' || this == '_'

    /** Applies a single extraction decision inside an active Room transaction, honoring `targetId` and procedures. */
    suspend fun applyDecisionInTx(
        db: LearningDatabase,
        repo: MemoryReviewRepository,
        decision: MemoryExtractionDecision,
        settings: MemoryAutomationSettings,
        scopeKeys: List<String>,
        knownProjects: Map<String, String>,
        jobSource: String,
        jobCreatedAt: Long,
        contextText: String,
        now: Long = System.currentTimeMillis(),
    ): MemoryEntry? {
        val dao = db.memoryDao()
        val item = decision.item
        val target = resolveDecisionTarget(decision, scopeKeys, knownProjects, contextText) ?: return null
        val allowedScopeSet = scopeKeys.toSet() + target.scope.key

        if (decision.action == MemoryExtractionAction.INVALIDATE && !decision.targetId.isNullOrBlank()) {
            val existing = dao.entry(decision.targetId)
            if (existing != null && existing.scope in allowedScopeSet && existing.confidence <= 0.75) {
                return repo.invalidate(existing.id, "auto_invalidate")
            }
            return null
        }

        val kind = LearningKind.fromWire(item.kind) ?: LearningKind.FACT
        if (target.isExperience) {
            if (!settings.captureProcedures) return null
            val expKind = if (MemoryAutomaticExtractor.isExperience(kind)) kind else LearningKind.PROCEDURE
            val review = SedimentReviewPolicy.reviewLearning(
                kind = expKind,
                title = item.topic,
                content = item.content,
                evidence = item.evidence,
                sourceRef = jobSource,
                confidence = 0.72,
                hasConflict = false,
            )
            if (!review.approved) return null
        } else {
            if (kind == LearningKind.PREFERENCE && !settings.capturePreferences) return null
            if (kind == LearningKind.FACT && !settings.captureDecisions) return null
        }

        if (item.target !in setOf("memory", "learning")) return null

        val expiry = MemoryAutomationPolicy.layerExpiry(target.layer, target.scope, settings.retentionDays, jobCreatedAt)
        val explicitCorrection = decision.action == MemoryExtractionAction.UPDATE && item.correction &&
            MemoryAutomationPolicy.looksLikeCorrection(item.evidence)

        if (decision.action == MemoryExtractionAction.UPDATE && !decision.targetId.isNullOrBlank()) {
            val targeted = applyTargetedUpdateInTx(
                db = db,
                decision = decision,
                target = target,
                allowedScopes = allowedScopeSet,
                jobSource = jobSource,
                expiry = expiry,
                explicitCorrection = explicitCorrection,
                now = now,
            )
            if (targeted != null) return targeted
        }

        return repo.propose(
            scope = target.scope,
            layer = target.layer,
            topic = item.topic,
            content = item.content,
            evidence = item.evidence,
            source = jobSource,
            expiresAt = expiry,
            correction = explicitCorrection,
            reaffirmedAt = jobCreatedAt.takeUnless { explicitCorrection },
            explicitTier = target.tier,
            explicitDomain = target.domain,
            importance = decision.importance,
            sourceRef = jobSource,
            extraTriples = decision.relations,
            autoActivateWhenUnconflicted = true,
        )
    }

    private suspend fun applyTargetedUpdateInTx(
        db: LearningDatabase,
        decision: MemoryExtractionDecision,
        target: ResolvedExtractionTarget,
        allowedScopes: Set<String>,
        jobSource: String,
        expiry: Long?,
        explicitCorrection: Boolean,
        now: Long,
    ): MemoryEntry? {
        val dao = db.memoryDao()
        val targetId = decision.targetId ?: return null
        val old = dao.entry(targetId) ?: return null
        if (old.status != "active" || old.scope !in allowedScopes) return null
        // Never overwrite a GLOBAL entry when target is project-scoped or non-global; insert into target.scope instead.
        val isProjectTarget = target.layer == "project" ||
            target.domain.equals(MemoryDomain.PROJECT.wire, ignoreCase = true) ||
            target.scope.key.startsWith("project:")
        if (old.scope == AgentMemoryScope.GLOBAL.key && (isProjectTarget || target.scope.key != old.scope)) {
            return null
        }
        val item = decision.item
        val combined = "${item.topic}\n${item.content}\n${item.evidence}"
        if (!MemoryAutomationPolicy.allowed(combined) || MemoryAutomationPolicy.sensitive(combined) ||
            MemoryAutomationPolicy.attemptsContextOverride(combined)
        ) return null
        val safeTopic = sanitizeMemoryForStorage(item.topic.ifBlank { old.topic }, 100)
        val safeContent = sanitizeMemoryForStorage(item.content, 1200)
        val safeEvidence = sanitizeMemoryForStorage(item.evidence, 600)
        if (safeTopic.isBlank() || safeContent.length < 4) return null
        if (MemoryAutomationPolicy.equivalent(old.content, safeContent)) return old

        val review = SedimentReviewPolicy.reviewMemory(
            topic = safeTopic,
            content = safeContent,
            evidence = safeEvidence,
            source = jobSource,
            confidence = 0.72,
            hasConflict = false,
        )
        if (!review.approved) return null

        val updateTime = now.coerceAtLeast(old.updatedAt + 1)
        val effectiveLayer = target.layer.takeIf { it in LayeredMemoryRouting.storageLayers } ?: old.layer
        val resolvedTier = MemoryTaxonomy.resolveTier(old.scope, effectiveLayer, target.tier)
        val resolvedDomain = MemoryTaxonomy.resolveDomain(old.scope, effectiveLayer, target.domain, safeTopic, safeContent)
        val safeSource = sanitizeMemoryForStorage(jobSource, 256)
        val fingerprint = LearningPolicy.evidenceHash(old.scope + MemoryAutomationPolicy.dedupKey(safeContent))

        // Updating a user-authored memory without explicit correction wording routes to Conflict Inbox.
        val canAutoSupersede = explicitCorrection || old.confidence < 0.95
        if (!canAutoSupersede) {
            val conflictEntry = MemoryEntry(
                id = UUID.randomUUID().toString(),
                scope = old.scope,
                layer = effectiveLayer,
                topic = safeTopic,
                content = safeContent,
                evidence = "${review.summary}\n$safeEvidence".take(800),
                source = safeSource,
                fingerprint = fingerprint,
                status = "conflict",
                confidence = review.score.coerceIn(0.0, 1.0),
                createdAt = updateTime,
                updatedAt = updateTime,
                expiresAt = old.expiresAt ?: expiry,
                conflictIds = "${old.id}@${old.updatedAt}",
                tier = resolvedTier.wire,
                domain = resolvedDomain.wire,
                importance = decision.importance.coerceIn(0.0, 1.0),
                stability = old.stability,
                validFrom = updateTime,
                sourceRef = safeSource,
            )
            dao.insert(conflictEntry)
            return conflictEntry
        }

        dao.update(old.copy(status = "superseded", validTo = old.validTo ?: updateTime, updatedAt = updateTime))
        dao.closeEdgesForEntry(old.id, updateTime)
        val successor = MemoryEntry(
            id = UUID.randomUUID().toString(),
            scope = old.scope,
            layer = effectiveLayer,
            topic = safeTopic,
            content = safeContent,
            evidence = safeEvidence,
            source = safeSource,
            fingerprint = fingerprint,
            status = "active",
            confidence = review.score.coerceIn(0.0, 1.0),
            createdAt = updateTime,
            updatedAt = updateTime,
            expiresAt = old.expiresAt ?: expiry,
            supersedes = old.id,
            tier = resolvedTier.wire,
            domain = resolvedDomain.wire,
            importance = maxOf(old.importance, decision.importance).coerceIn(0.0, 1.0),
            stability = maxOf(old.stability, 0.72),
            accessCount = old.accessCount,
            lastAccessedAt = old.lastAccessedAt,
            validFrom = updateTime,
            validTo = null,
            sourceRef = safeSource,
        )
        dao.insert(successor)
        val triples = (MemoryEntityExtractor.extract(successor.topic, successor.content, successor.scope) + decision.relations)
            .distinctBy { "${MemoryEntityExtractor.canonicalize(it.source)}|${it.relation}|${MemoryEntityExtractor.canonicalize(it.target)}" }
        if (triples.isNotEmpty()) {
            MemoryGraphRepository(db) { updateTime }.syncEntryInTransaction(successor, triples)
        }
        return successor
    }
}
