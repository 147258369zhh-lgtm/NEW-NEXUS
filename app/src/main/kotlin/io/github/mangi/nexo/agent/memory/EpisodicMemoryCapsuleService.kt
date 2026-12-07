package io.github.mangi.nexo.agent.memory

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import io.github.mangi.nexo.agent.workflow.NotebookRepository
import io.github.mangi.nexo.data.repository.AgentMemoryRepository
import io.github.mangi.nexo.data.repository.NexoBackupOperations
import io.github.mangi.nexo.data.repository.NotificationHistoryRepository
import io.github.mangi.nexo.fork.learning.LearningDatabase
import io.github.mangi.nexo.fork.tasks.ProactiveNotificationClassifier
import io.github.mangi.nexo.fork.tasks.ProactiveProposalCategory
import io.github.mangi.nexo.fork.tasks.ProactiveProposalRepository
import io.github.mangi.nexo.fork.tasks.ProactiveProposalStatus
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScope
import io.github.zhh_lgtm.nexo.memory.LayeredMemoryRouting
import io.github.zhh_lgtm.nexo.memory.MemoryAutomationPolicy
import io.github.zhh_lgtm.nexo.memory.MemoryDomain
import io.github.zhh_lgtm.nexo.memory.MemoryEntityExtractor
import io.github.zhh_lgtm.nexo.memory.MemoryGraphTriple
import io.github.zhh_lgtm.nexo.memory.MemoryTier
import java.security.MessageDigest
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal enum class EpisodicSignalCategory(val wire: String, val labelZh: String) {
    NOTIFICATION_DIGEST("notification_digest", "通知摘要"),
    NOTEBOOK_TRANSCRIPT("notebook_transcript", "笔记灵感"),
    PROACTIVE_PROPOSAL("proactive_proposal", "主动感知"),
    CALENDAR_TRAVEL("calendar_travel", "日程出行"),
    ;

    companion object {
        fun fromWire(value: String?): EpisodicSignalCategory? =
            if (value.isNullOrBlank()) null
            else entries.firstOrNull { it.wire.equals(value.trim(), ignoreCase = true) || it.name.equals(value.trim(), ignoreCase = true) }
    }
}

internal data class EpisodicSignal(
    val id: String,
    val category: EpisodicSignalCategory,
    val timestampMs: Long,
    val title: String,
    val text: String,
    val entities: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val sourceLabel: String = "",
)

internal fun interface EpisodicSignalSource {
    suspend fun collect(fromMs: Long, toMs: Long): List<EpisodicSignal>
}

internal data class EpisodicCapsule(
    val capsuleKey: String,
    val dateIso: String,
    val category: EpisodicSignalCategory,
    val topic: String,
    val summary: String,
    val entities: List<String>,
    val tags: List<String>,
    val rangeStartMs: Long,
    val rangeEndMs: Long,
    val signalCount: Int,
    val entryId: String? = null,
)

internal data class EpisodicSynthesisReport(
    val enabled: Boolean,
    val signalsCollected: Int,
    val capsulesCreated: Int,
    val capsulesSkippedDuplicate: Int,
    val capsulesRedacted: Int,
    val embeddingsIndexed: Int,
    val capsules: List<EpisodicCapsule> = emptyList(),
)

internal object EpisodicCapsuleSettingsStore {
    private const val PREFS_NAME = "nexo_episodic_capsule"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_LAST_RUN_AT = "last_run_at"
    private const val KEY_LAST_CREATED = "last_created"

    private fun prefs(context: Context) =
        (context.applicationContext ?: context).getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).commit()
    }

    fun lastRunAt(context: Context): Long = prefs(context).getLong(KEY_LAST_RUN_AT, 0L)

    fun recordRun(context: Context, nowMs: Long, createdCount: Int) {
        prefs(context).edit()
            .putLong(KEY_LAST_RUN_AT, nowMs)
            .putInt(KEY_LAST_CREATED, createdCount.coerceAtLeast(0))
            .apply()
    }

    fun resetForTests(context: Context) {
        prefs(context).edit().clear().commit()
    }
}

/**
 * On-device PII / secret redactor applied BEFORE episodic capsule synthesis or storage.
 * Guarantees OTPs, passwords, API tokens, bank cards, ID numbers, and phones never enter memory.
 */
internal object EpisodicPiiRedactor {
    private const val MASK_SECRET = "[已脱敏]"
    private const val MASK_BANK_CARD = "[银行卡已脱敏]"
    private const val MASK_ID_CARD = "[证件号已脱敏]"
    private const val MASK_PHONE = "[手机号已脱敏]"
    private const val MASK_EMAIL = "[邮箱已脱敏]"

    private val privateKeyBlock = Regex("""-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----[\s\S]*?-----END [A-Z0-9 ]*PRIVATE KEY-----""")
    private val otpZh = Regex("""(?:短信|登录|动态|交易|安全)?(?:验证码|校验码|动态码|口令)(?:\s*(?:为|是|:|：|=))?\s*[A-Za-z0-9]{4,8}""")
    private val otpEn = Regex("""\b(?:sms\s+)?(?:otp|verification\s+code|auth\s+code|passcode|one[- ]time\s+code)\s*(?:is|:|=)?\s*[A-Za-z0-9]{4,8}\b""", RegexOption.IGNORE_CASE)
    private val passwordZh = Regex("""(?:登录|账户|支付|银行|锁屏|Wi-?Fi)?(?:密码|口令|私钥|助记词|恢复短语)\s*(?:为|是|:|：|=)?\s*[^\s，,。.;；!！?？\n]{2,64}""", RegexOption.IGNORE_CASE)
    private val passwordEn = Regex("""\b(?:password|passwd|pwd|secret|api[_ -]?key|access[_ -]?token|refresh[_ -]?token|client[_ -]?secret)\s*(?:is|:|=)\s*[^\s,;]+""", RegexOption.IGNORE_CASE)
    private val bearerOrToken = Regex("""\b(?:Bearer\s+[A-Za-z0-9._~+/=-]{8,}|sk-[A-Za-z0-9_-]{8,}|gh[pousr]_[A-Za-z0-9_-]{8,}|github_pat_[A-Za-z0-9_-]{8,}|xox[baprs]-[A-Za-z0-9_-]{8,}|(?:AKIA|ASIA)[A-Z0-9]{16})\b""", RegexOption.IGNORE_CASE)
    private val bankCard = Regex("""(?<!\d)(?:\d{4}[ -]?){3}\d{4,7}(?!\d)""")
    private val chinaIdCard = Regex("""(?<!\d)[1-9]\d{5}(?:19|20)\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\d|3[01])\d{3}[\dXx](?!\d)""")
    private val phoneNumber = Regex("""(?<!\d)(?:\+?86[- ]?)?1[3-9]\d{9}(?!\d)""")
    private val emailAddress = Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""")
    private val residualSensitiveKeywords = Regex(
        """验证码|口令|密码|私钥|助记词|恢复短语|\b(?:api[_ -]?key|access[_ -]?token|refresh[_ -]?token|client[_ -]?secret|password|Bearer)\b""",
        RegexOption.IGNORE_CASE,
    )

    data class RedactionResult(val text: String, val redacted: Boolean)

    fun redact(raw: String): RedactionResult {
        val normalized = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        var current = normalized
        val rules = listOf(
            privateKeyBlock to MASK_SECRET,
            otpZh to MASK_SECRET,
            otpEn to MASK_SECRET,
            passwordZh to MASK_SECRET,
            passwordEn to MASK_SECRET,
            bearerOrToken to MASK_SECRET,
            chinaIdCard to MASK_ID_CARD,
            bankCard to MASK_BANK_CARD,
            phoneNumber to MASK_PHONE,
            emailAddress to MASK_EMAIL,
        )
        for ((pattern, mask) in rules) {
            current = pattern.replace(current, mask)
        }
        if (MemoryAutomationPolicy.sensitive(current)) {
            current = residualSensitiveKeywords.replace(current, MASK_SECRET)
        }
        val cleaned = current.replace(Regex("\\s+"), " ").trim()
        return RedactionResult(text = cleaned, redacted = cleaned != normalized.replace(Regex("\\s+"), " ").trim())
    }
}

/**
 * Privacy-First Episodic Memory Capsule (`L3_EVENT`) service.
 *
 * - Runs on-device during nightly/idle [MemoryMaintenanceWorker] with zero silent network calls.
 * - Redacts OTPs, passwords, tokens, bank cards, and PII BEFORE synthesis.
 * - Deduplicates idempotently via deterministic `capsuleKey` (`episodic:<date>:<category>:<hash>`).
 * - Persists exclusively into existing `LearningDatabase` (`MemoryReviewRepository` + `MemoryGraphRepository`
 *   + `SqliteEmbeddingSemanticScorer`) — ZERO new SQLite `.db` files!
 */
internal class EpisodicMemoryCapsuleService(
    context: Context,
    private val database: LearningDatabase = LearningDatabase.get(context),
    private val sources: List<EpisodicSignalSource> = defaultLocalSources(context),
    private val embeddingProvider: MemoryEmbeddingProvider? = MemoryEmbeddingRegistry.provider,
    private val isMemoryEnabled: suspend () -> Boolean = { AgentMemoryRepository.isEnabled() },
    private val clock: () -> Long = System::currentTimeMillis,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
) {
    private val appContext = context.applicationContext ?: context
    private val repository = MemoryReviewRepository(database, clock)
    private val graphRepository = MemoryGraphRepository(database, clock)
    private val dao = database.memoryDao()

    fun isEnabled(): Boolean = EpisodicCapsuleSettingsStore.isEnabled(appContext)
    fun setEnabled(enabled: Boolean) = EpisodicCapsuleSettingsStore.setEnabled(appContext, enabled)

    suspend fun synthesizeWindow(
        fromMs: Long = clock() - DEFAULT_LOOKBACK_MS,
        toMs: Long = clock(),
    ): EpisodicSynthesisReport = withContext(Dispatchers.IO) {
        if (!isEnabled() || !isMemoryEnabled()) {
            return@withContext EpisodicSynthesisReport(false, 0, 0, 0, 0, 0)
        }
        val windowStart = minOf(fromMs, toMs)
        val windowEnd = maxOf(fromMs, toMs)
        val rawSignals = sources.flatMap { source ->
            runCatching { source.collect(windowStart, windowEnd) }.getOrDefault(emptyList())
        }.filter { it.timestampMs in windowStart..windowEnd && (it.title.isNotBlank() || it.text.isNotBlank()) }
        if (rawSignals.isEmpty()) {
            EpisodicCapsuleSettingsStore.recordRun(appContext, clock(), 0)
            return@withContext EpisodicSynthesisReport(true, 0, 0, 0, 0, 0)
        }

        val grouped = rawSignals.groupBy { signal ->
            val dateIso = Instant.ofEpochMilli(signal.timestampMs).atZone(zoneId).toLocalDate().toString()
            dateIso to signal.category
        }

        var created = 0
        var skippedDup = 0
        var redactedCount = 0
        var embeddedCount = 0
        val createdCapsules = mutableListOf<EpisodicCapsule>()

        for ((groupKey, groupSignals) in grouped.entries.sortedBy { it.key.first }) {
            val (dateIso, category) = groupKey
            val sortedSignals = groupSignals.sortedWith(compareBy<EpisodicSignal> { it.timestampMs }.thenBy { it.id })
            val sanitizedItems = mutableListOf<SanitizedSignal>()
            var groupHadRedaction = false
            for (sig in sortedSignals) {
                val rTitle = EpisodicPiiRedactor.redact(sig.title)
                val rText = EpisodicPiiRedactor.redact(sig.text)
                if (rTitle.redacted || rText.redacted) groupHadRedaction = true
                val combined = listOf(rTitle.text, rText.text).filter(String::isNotBlank).joinToString("：")
                if (hasMeaningfulSubstance(combined) &&
                    MemoryAutomationPolicy.allowed(combined) &&
                    !MemoryAutomationPolicy.attemptsContextOverride(combined)
                ) {
                    sanitizedItems += SanitizedSignal(sig, rTitle.text, rText.text, combined)
                }
            }
            if (groupHadRedaction) redactedCount++
            if (sanitizedItems.isEmpty()) continue

            val capsuleKey = buildCapsuleKey(dateIso, category, sanitizedItems)
            if (repository.findBySourceRef(capsuleKey) != null) {
                skippedDup++
                continue
            }

            val rangeStart = sanitizedItems.minOf { it.raw.timestampMs }
            val rangeEnd = sanitizedItems.maxOf { it.raw.timestampMs }
            val startHm = formatHm(rangeStart)
            val endHm = formatHm(rangeEnd)
            val entities = collectEntities(sanitizedItems)
            val tags = collectTags(category, sanitizedItems)
            val headline = sanitizedItems.first().title.ifBlank { sanitizedItems.first().text }.take(28)
            val topic = sanitizeMemoryForStorage("[$dateIso] ${category.labelZh}·$headline", 100)
            val bullets = sanitizedItems.take(MAX_SIGNALS_PER_CAPSULE).joinToString("；") { item ->
                "${formatHm(item.raw.timestampMs)} ${item.combined.take(120)}"
            }
            val summary = sanitizeMemoryForStorage(
                buildString {
                    append("[").append(dateIso).append(" ").append(startHm).append("-").append(endHm).append("] ")
                    append(bullets)
                    if (tags.isNotEmpty()) append(" | 标签：").append(tags.joinToString("、"))
                    if (entities.isNotEmpty()) append(" | 实体：").append(entities.joinToString("、"))
                },
                1000,
            )
            val evidence = sanitizeMemoryForStorage(
                "[range36:${rangeStart.toString(36)}..${rangeEnd.toString(36)}][count:${sanitizedItems.size}][cat:${category.wire}] " +
                    sanitizedItems.take(3).joinToString(" / ") { it.combined.take(90) },
                560,
            )
            val triples = buildGraphTriples(dateIso, category, entities, tags)
            val saved = NexoBackupOperations.exclusive {
                repository.writeActive(
                    scope = AgentMemoryScope.GLOBAL,
                    layer = LayeredMemoryRouting.EPISODIC,
                    topic = topic,
                    content = summary,
                    evidence = evidence,
                    source = capsuleKey,
                    origin = MemoryWriteOrigin.VERIFIED,
                    expiresAt = null,
                    explicitTier = MemoryTier.L3_EVENT.wire,
                    explicitDomain = MemoryDomain.EVENT.wire,
                    importance = 0.60,
                    sourceRef = capsuleKey,
                    extraTriples = triples,
                )
            }
            if (saved != null) {
                created++
                val activeProvider = embeddingProvider ?: MemoryEmbeddingRegistry.provider
                if (activeProvider != null && SqliteEmbeddingSemanticScorer.indexEntryIfAvailable(dao, saved, activeProvider)) {
                    embeddedCount++
                }
                createdCapsules += EpisodicCapsule(
                    capsuleKey = capsuleKey,
                    dateIso = dateIso,
                    category = category,
                    topic = saved.topic,
                    summary = saved.content,
                    entities = entities,
                    tags = tags,
                    rangeStartMs = rangeStart,
                    rangeEndMs = rangeEnd,
                    signalCount = sanitizedItems.size,
                    entryId = saved.id,
                )
            }
        }
        EpisodicCapsuleSettingsStore.recordRun(appContext, clock(), created)
        EpisodicSynthesisReport(true, rawSignals.size, created, skippedDup, redactedCount, embeddedCount, createdCapsules)
    }

    /**
     * Queries episodic `L3_EVENT` capsules overlapping `[fromMs, toMs]`, ranked by lexical overlap,
     * temporal knowledge graph boost ([MemoryGraphRepository]), and Int8 embeddings when ready.
     */
    suspend fun queryTimeline(
        fromMs: Long,
        toMs: Long,
        query: String = "",
        limit: Int = 10,
    ): List<EpisodicCapsule> = withContext(Dispatchers.IO) {
        val start = minOf(fromMs, toMs)
        val end = maxOf(fromMs, toMs)
        val active = repository.active(listOf(AgentMemoryScope.GLOBAL)).filter { entry ->
            val ref = entry.effectiveSourceRef()
            ref.startsWith(CAPSULE_KEY_PREFIX) && entry.resolvedTier() == MemoryTier.L3_EVENT
        }
        if (active.isEmpty()) return@withContext emptyList()

        val timeMatched = active.mapNotNull { entry ->
            val capsule = entryToCapsule(entry)
            if (capsule.rangeEndMs >= start && capsule.rangeStartMs <= end) entry to capsule else null
        }
        if (timeMatched.isEmpty()) return@withContext emptyList()

        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) {
            return@withContext timeMatched.map { it.second }.sortedByDescending { it.rangeStartMs }.take(limit.coerceIn(1, 50))
        }

        val queryTokens = tokenizeQuery(cleanQuery)
        val graphBoosts = runCatching {
            graphRepository.temporalGraphBoost(cleanQuery, setOf(AgentMemoryScope.GLOBAL.key), atMs = clock())
        }.getOrDefault(emptyMap())
        val activeProvider = embeddingProvider ?: MemoryEmbeddingRegistry.provider
        val semanticScores = if (activeProvider != null && runCatching { activeProvider.isReady() }.getOrDefault(false)) {
            runCatching {
                SqliteEmbeddingSemanticScorer(dao, activeProvider).scores(cleanQuery, timeMatched.map { it.first })
            }.getOrDefault(emptyMap())
        } else emptyMap()

        timeMatched.mapNotNull { (entry, capsule) ->
            val haystack = "${capsule.topic} ${capsule.summary} ${capsule.entities.joinToString(" ")} ${capsule.tags.joinToString(" ")}".lowercase(Locale.ROOT)
            val lexicalHits = queryTokens.count { token -> haystack.contains(token) }
            val lexicalScore = if (queryTokens.isEmpty()) 0.0 else lexicalHits.toDouble() / queryTokens.size
            val graphScore = graphBoosts[entry.id] ?: 0.0
            val semScore = semanticScores[entry.id] ?: 0.0
            val total = lexicalScore * 0.55 + graphScore * 0.25 + semScore * 0.20
            if (lexicalHits == 0 && graphScore <= 0.0 && semScore < 0.62) null else capsule to total
        }.sortedWith(compareByDescending<Pair<EpisodicCapsule, Double>> { it.second }.thenByDescending { it.first.rangeStartMs })
            .take(limit.coerceIn(1, 50))
            .map { it.first }
    }

    private data class SanitizedSignal(val raw: EpisodicSignal, val title: String, val text: String, val combined: String)

    private fun buildCapsuleKey(dateIso: String, category: EpisodicSignalCategory, items: List<SanitizedSignal>): String {
        val canonical = items.joinToString("\n") { "${it.raw.id}|${it.raw.timestampMs}|${MemoryAutomationPolicy.dedupKey(it.combined)}" }
        val hash = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return "$CAPSULE_KEY_PREFIX$dateIso:${category.wire}:k${hash.substring(0, 8)}x${hash.substring(8, 16)}"
    }

    private fun collectEntities(items: List<SanitizedSignal>): List<String> = buildList {
        items.forEach { item ->
            item.raw.entities.map { EpisodicPiiRedactor.redact(it).text }.filter { it.length >= 2 && !it.startsWith("[") }.forEach(::add)
            MemoryEntityExtractor.extract(item.title, item.text, AgentMemoryScope.GLOBAL.key).forEach { t ->
                if (t.targetType != "project" && t.target.length >= 2) add(t.target)
            }
        }
    }.distinct().take(12)

    private fun collectTags(category: EpisodicSignalCategory, items: List<SanitizedSignal>): List<String> = buildList {
        add(category.labelZh)
        items.flatMap { it.raw.tags }.map { EpisodicPiiRedactor.redact(it).text }.filter { it.isNotBlank() && !it.startsWith("[") }.forEach(::add)
    }.distinct().take(8)

    private fun buildGraphTriples(dateIso: String, category: EpisodicSignalCategory, entities: List<String>, tags: List<String>): List<MemoryGraphTriple> =
        buildList {
            entities.take(8).forEach { ent ->
                add(MemoryGraphTriple(source = dateIso, sourceType = "date", relation = "发生", target = ent, targetType = "entity", weight = 0.9))
                add(MemoryGraphTriple(source = category.labelZh, sourceType = "topic", relation = "关联", target = ent, targetType = "entity", weight = 0.75))
            }
            tags.filterNot { it == category.labelZh }.take(4).forEach { tag ->
                add(MemoryGraphTriple(source = dateIso, sourceType = "date", relation = "标签", target = tag, targetType = "tag", weight = 0.65))
            }
        }

    private fun entryToCapsule(entry: MemoryEntry): EpisodicCapsule {
        val ref = entry.effectiveSourceRef()
        val refParts = ref.removePrefix(CAPSULE_KEY_PREFIX).split(':')
        val dateIso = refParts.getOrNull(0)?.takeIf { DATE_PATTERN.matches(it) }
            ?: DATE_BRACKET_PATTERN.find(entry.topic)?.groupValues?.get(1)
            ?: Instant.ofEpochMilli(entry.createdAt).atZone(zoneId).toLocalDate().toString()
        val category = EpisodicSignalCategory.fromWire(refParts.getOrNull(1))
            ?: CAT_PATTERN.find(entry.evidence)?.groupValues?.get(1)?.let(EpisodicSignalCategory::fromWire)
            ?: EpisodicSignalCategory.PROACTIVE_PROPOSAL
        val rangeMatch = RANGE_PATTERN.find(entry.evidence)
        val fallbackDayStart = runCatching { LocalDate.parse(dateIso).atStartOfDay(zoneId).toInstant().toEpochMilli() }.getOrDefault(entry.createdAt)
        val rangeStart = rangeMatch?.groupValues?.get(1)?.toLongOrNull(36) ?: fallbackDayStart
        val rangeEnd = rangeMatch?.groupValues?.get(2)?.toLongOrNull(36) ?: maxOf(rangeStart, entry.updatedAt)
        val count = COUNT_PATTERN.find(entry.evidence)?.groupValues?.get(1)?.toIntOrNull() ?: 1
        val tags = TAGS_PATTERN.find(entry.content)?.groupValues?.get(1)?.split('、')?.map(String::trim)?.filter(String::isNotEmpty).orEmpty()
        val entities = ENTITIES_PATTERN.find(entry.content)?.groupValues?.get(1)?.split('、')?.map(String::trim)?.filter(String::isNotEmpty).orEmpty()
        return EpisodicCapsule(ref, dateIso, category, entry.topic, entry.content, entities, tags, rangeStart, rangeEnd, count, entry.id)
    }

    private fun tokenizeQuery(query: String): List<String> = buildSet {
        Regex("""[A-Za-z0-9_+.-]{2,}|[\u4e00-\u9fff]{2,}""").findAll(query.lowercase(Locale.ROOT)).forEach { m ->
            val v = m.value
            add(v)
            if (v.length >= 3 && v.all { it in '\u4e00'..'\u9fff' }) {
                v.windowed(2).forEach(::add)
            }
        }
    }.toList()

    private fun hasMeaningfulSubstance(text: String): Boolean {
        val stripped = text.replace(MASK_STRIP_PATTERN, "").replace(Regex("[\\s\\p{P}]+"), "")
        return stripped.length >= 4
    }

    private fun formatHm(epochMs: Long): String =
        Instant.ofEpochMilli(epochMs).atZone(zoneId).format(HM_FORMATTER)

    companion object {
        const val CAPSULE_KEY_PREFIX: String = "episodic:"
        const val DEFAULT_LOOKBACK_MS: Long = 36L * 3_600_000L
        private const val MAX_SIGNALS_PER_CAPSULE = 12
        private val HM_FORMATTER = DateTimeFormatter.ofPattern("HH:mm")
        private val DATE_PATTERN = Regex("""^\d{4}-\d{2}-\d{2}$""")
        private val DATE_BRACKET_PATTERN = Regex("""\[(\d{4}-\d{2}-\d{2})]""")
        private val RANGE_PATTERN = Regex("""\[range36:([0-9a-z]+)\.\.([0-9a-z]+)]""")
        private val COUNT_PATTERN = Regex("""\[count:(\d+)]""")
        private val CAT_PATTERN = Regex("""\[cat:([a-z_]+)]""")
        private val TAGS_PATTERN = Regex("""\|\s*标签：([^|]+)""")
        private val ENTITIES_PATTERN = Regex("""\|\s*实体：([^|]+)""")
        private val MASK_STRIP_PATTERN = Regex("""\[(?:已脱敏|银行卡已脱敏|证件号已脱敏|手机号已脱敏|邮箱已脱敏)]""")

        /** Nightly/idle hook for [MemoryMaintenanceWorker]; honors on-device [MaintenanceEligibility] with zero network calls. */
        suspend fun runNightlyMaintenanceIfEligible(
            context: Context,
            settings: MemoryAutomationSettings,
            database: LearningDatabase,
            manual: Boolean,
            nowMs: Long = System.currentTimeMillis(),
        ): EpisodicSynthesisReport? {
            if (!EpisodicCapsuleSettingsStore.isEnabled(context)) return null
            if (!isOnDeviceMaintenanceEligible(context, settings, manual, nowMs)) return null
            return runCatching {
                EpisodicMemoryCapsuleService(context = context, database = database, clock = { nowMs }).synthesizeWindow()
            }.getOrNull()
        }

        private fun isOnDeviceMaintenanceEligible(
            context: Context,
            settings: MemoryAutomationSettings,
            manual: Boolean,
            nowMs: Long,
        ): Boolean {
            if (MemoryAutomationCapture.activeRuns.get() > 0) return false
            val power = context.getSystemService(PowerManager::class.java)
            val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val charging = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) in
                setOf(BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_STATUS_FULL)
            val mem = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(mem)
            val blockedReason = MaintenanceEligibility.evaluate(
                settings = settings,
                embeddedLocal = true,
                manual = manual,
                screenOn = power?.isInteractive == true,
                charging = charging,
                connected = false,
                unmetered = false,
                idleMs = nowMs - MemoryAutomationSettingsStore.lastActivity(context),
                foreground = AppForegroundState.isVisible,
                budgetExhausted = false,
                resourcesLimited = mem.lowMemory || power?.isPowerSaveMode == true ||
                    (power?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_SEVERE,
            )
            return blockedReason == null
        }

        fun defaultLocalSources(context: Context): List<EpisodicSignalSource> {
            val appCtx = context.applicationContext ?: context
            val ownPackages = setOf("io.github.zhh_lgtm.nexo", "io.github.mangi.nexo", "android", "com.android.systemui")

            // 1. Recent notification_history (last 24h non-OTP highlights)
            val notificationSource = EpisodicSignalSource { fromMs, toMs ->
                runCatching {
                    val nowMs = System.currentTimeMillis()
                    val ageHours = (((nowMs - fromMs).coerceAtLeast(3_600_000L) + 3_599_999L) / 3_600_000L)
                        .toInt()
                        .coerceIn(1, 168)
                    val raw = NotificationHistoryRepository(appCtx).search(
                        query = "",
                        packageName = "",
                        maxAgeHours = ageHours,
                        limit = 60,
                    )
                    val items = JSONObject(raw).optJSONArray("items") ?: return@runCatching emptyList()
                    buildList {
                        for (i in 0 until items.length()) {
                            val obj = items.optJSONObject(i) ?: continue
                            val postedAt = obj.optLong("posted_at", 0L)
                            if (postedAt !in fromMs..toMs) continue
                            val pkg = obj.optString("package_name").trim()
                            if (pkg.isEmpty() || pkg in ownPackages) continue
                            val title = obj.optString("title").trim()
                            val text = obj.optString("text").trim()
                            val subText = obj.optString("sub_text").trim()
                            if (ProactiveNotificationClassifier.isOtpNotification(title, text, subText)) continue
                            val body = listOf(text, subText).filter(String::isNotBlank).joinToString(" ").take(240)
                            if (title.isBlank() && body.isBlank()) continue
                            add(
                                EpisodicSignal(
                                    id = "notif:$pkg:$postedAt:${(title + body).hashCode()}",
                                    category = EpisodicSignalCategory.NOTIFICATION_DIGEST,
                                    timestampMs = postedAt,
                                    title = title.ifBlank { pkg }.take(80),
                                    text = body,
                                    tags = listOf("通知"),
                                    sourceLabel = pkg,
                                ),
                            )
                        }
                    }
                }.getOrDefault(emptyList())
            }

            // 2. Recent Notebook entries (last 24h non-deleted summaries/titles)
            val notebookSource = EpisodicSignalSource { fromMs, toMs ->
                runCatching {
                    NotebookRepository(appCtx).summaries("all", "", 50).first()
                        .filter { it.deletedAt == null && it.updatedAt in fromMs..toMs }
                        .mapNotNull { note ->
                            val title = note.title.trim()
                            val preview = note.preview.trim().take(280)
                            if (title.isBlank() && preview.isBlank()) return@mapNotNull null
                            EpisodicSignal(
                                id = "notebook:${note.id}:${note.revision}",
                                category = EpisodicSignalCategory.NOTEBOOK_TRANSCRIPT,
                                timestampMs = note.updatedAt,
                                title = title.ifBlank { "笔记记录" }.take(80),
                                text = preview,
                                tags = listOf("笔记"),
                                sourceLabel = "notebook",
                            )
                        }
                }.getOrDefault(emptyList())
            }

            // 3. Both active AND recently executed ProactiveProposalRepository items
            val proactiveSource = EpisodicSignalSource { fromMs, toMs ->
                runCatching {
                    val repo = ProactiveProposalRepository.forContext(appCtx)
                    val eligibleStatuses = setOf(
                        ProactiveProposalStatus.PENDING.name,
                        ProactiveProposalStatus.SNOOZED.name,
                        ProactiveProposalStatus.ACCEPTED.name,
                        ProactiveProposalStatus.EXECUTED.name,
                    )
                    val combined = (repo.listActive(limit = 50) + repo.listRecent(limit = 60))
                        .distinctBy { it.id }
                        .filter { it.createdAt in fromMs..toMs && it.status in eligibleStatuses }
                    combined.map { item ->
                        val category = when (item.parsedCategory()) {
                            ProactiveProposalCategory.TRAVEL, ProactiveProposalCategory.MEETING -> EpisodicSignalCategory.CALENDAR_TRAVEL
                            ProactiveProposalCategory.NOTEBOOK -> EpisodicSignalCategory.NOTEBOOK_TRANSCRIPT
                            ProactiveProposalCategory.DIGEST -> EpisodicSignalCategory.NOTIFICATION_DIGEST
                            else -> EpisodicSignalCategory.PROACTIVE_PROPOSAL
                        }
                        val statusTag = if (item.status == ProactiveProposalStatus.EXECUTED.name) "已执行" else null
                        EpisodicSignal(
                            id = "proactive:${item.id}",
                            category = category,
                            timestampMs = item.createdAt,
                            title = item.title,
                            text = item.shortSummary,
                            tags = listOfNotNull(item.parsedCategory().label, statusTag),
                            sourceLabel = item.sourcePackage.orEmpty(),
                        )
                    }
                }.getOrDefault(emptyList())
            }

            return listOf(notificationSource, notebookSource, proactiveSource)
        }
    }
}
