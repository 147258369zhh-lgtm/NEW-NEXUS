package io.github.mangi.nexo.fork.tasks

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import io.github.mangi.nexo.storage.NexoAutomationDatabase
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class RoutineObservation(
    val patternKey: String,
    val label: String,
    val timestampMs: Long,
)

internal data class DetectedRoutine(
    val patternKey: String,
    val label: String,
    val timeBucket: Int,
    val typicalHour: Int,
    val typicalMinute: Int,
    val occurrences: Int,
)

/**
 * Zero-LLM deterministic offline routine inference.
 * Scans recent manual task runs and app-open history, clustering events into 2-hour time buckets
 * across distinct calendar days. Patterns repeating >= [MIN_OCCURRENCES] times emit a concise
 * `ROUTINE` proposal ("发现高频习惯 · 建为自动任务").
 */
internal object ProactiveRoutineInference {
    const val MIN_OCCURRENCES = 3
    private const val BUCKET_HOURS = 2
    private const val SCAN_INTERVAL_MS = 6L * 60L * 60L * 1_000L
    private const val LOOKBACK_MS = 14L * 24L * 60L * 60L * 1_000L

    private val ignoredPackages = setOf(
        "android",
        "com.android.systemui",
        "com.android.launcher",
        "com.android.launcher3",
        "com.oppo.launcher",
        "com.miui.home",
        "com.huawei.android.launcher",
        "io.github.zhh_lgtm.nexo",
        "io.github.mangi.nexo",
    )

    fun detectRoutines(
        observations: List<RoutineObservation>,
        existingNormalizedLabels: Set<String> = emptySet(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        minOccurrences: Int = MIN_OCCURRENCES,
    ): List<DetectedRoutine> {
        if (observations.size < minOccurrences) return emptyList()
        data class BucketKey(val patternKey: String, val bucket: Int)
        data class DaySample(val day: LocalDate, val minuteOfDay: Int, val label: String)

        val grouped = linkedMapOf<BucketKey, MutableMap<LocalDate, DaySample>>()
        for (obs in observations) {
            val key = obs.patternKey.trim()
            val label = obs.label.trim()
            if (key.isEmpty() || label.isEmpty()) continue
            if (label.lowercase() in existingNormalizedLabels || key.lowercase() in existingNormalizedLabels) {
                continue
            }
            val zdt = Instant.ofEpochMilli(obs.timestampMs).atZone(zoneId)
            val bucket = zdt.hour / BUCKET_HOURS
            val day = zdt.toLocalDate()
            val minuteOfDay = zdt.hour * 60 + zdt.minute
            val bucketMap = grouped.getOrPut(BucketKey(key, bucket)) { linkedMapOf() }
            // Deduplicate multiple occurrences on the same day so only genuine multi-day habits match.
            if (day !in bucketMap) {
                bucketMap[day] = DaySample(day, minuteOfDay, label)
            }
        }

        return grouped.entries
            .filter { (_, daySamples) -> daySamples.size >= minOccurrences }
            .map { (bucketKey, daySamples) ->
                val samples = daySamples.values.toList()
                val avgMinute = samples.map { it.minuteOfDay }.sorted()[samples.size / 2]
                DetectedRoutine(
                    patternKey = bucketKey.patternKey,
                    label = samples.first().label,
                    timeBucket = bucketKey.bucket,
                    typicalHour = (avgMinute / 60).coerceIn(0, 23),
                    typicalMinute = (avgMinute % 60).coerceIn(0, 59),
                    occurrences = samples.size,
                )
            }
            .sortedByDescending { it.occurrences }
            .distinctBy { it.patternKey }
            .take(3)
    }

    fun toProposalDraft(routine: DetectedRoutine): ProactiveProposalDraft {
        val timeLabel = "%02d:%02d".format(routine.typicalHour, routine.typicalMinute)
        val payload = JSONObject()
            .put("patternKey", routine.patternKey)
            .put("label", routine.label)
            .put("hour", routine.typicalHour)
            .put("minute", routine.typicalMinute)
            .put("occurrences", routine.occurrences)
            .toString()
        return ProactiveProposalDraft(
            dedupKey = "routine:${routine.patternKey}:${routine.timeBucket}",
            category = ProactiveProposalCategory.ROUTINE,
            urgency = ProactiveProposalUrgency.LOW,
            title = "高频习惯 · ${routine.label.take(10)}",
            shortSummary = "$timeLabel · 可建任务".take(12),
            actionType = ProactiveProposalRepository.ACTION_CREATE_ROUTINE_TASK,
            actionPayloadJson = payload,
            ttlMs = 7L * 24L * 60L * 60L * 1_000L,
            cooldownMs = 7L * 24L * 60L * 60L * 1_000L,
        )
    }

    suspend fun analyzeAndSubmitIfDue(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
        minIntervalMs: Long = SCAN_INTERVAL_MS,
    ): List<ProactiveProposalEntity> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext ?: context
        val prefs = AttentionGovernancePrefs(appContext)
        val settings = prefs.readSettings()
        if (!settings.enabled || !settings.routineInferenceEnabled) return@withContext emptyList()
        if (nowMs - prefs.lastRoutineScanAt() in 0L until minIntervalMs) {
            return@withContext emptyList()
        }
        prefs.markRoutineScanAt(nowMs)

        val db = NexoAutomationDatabase.get(appContext)
        val definitions = db.agentTaskDao().definitionsNow()
        val defById = definitions.associateBy { it.id }
        val scheduledDefIds = db.agentTaskDao().schedulesNow()
            .filter { !it.paused }
            .mapTo(hashSetOf()) { it.definitionId }
        val existingLabels = definitions
            .filter { it.enabled && (it.id in scheduledDefIds || it.title.startsWith("习惯提醒")) }
            .flatMapTo(hashSetOf()) { normalizeExistingRoutineLabels(it.title) }

        val observations = mutableListOf<RoutineObservation>()
        // 1. Repeated manual task runs (same definition triggered manually at similar time across days)
        for (def in definitions) {
            val runs = db.agentTaskDao().runsForDefinition(def.id)
                .filter { it.createdAt >= nowMs - LOOKBACK_MS && it.scheduleId == null }
            for (run in runs) {
                observations += RoutineObservation(
                    patternKey = "task:${def.id}",
                    label = defById[run.definitionId]?.title ?: def.title,
                    timestampMs = run.createdAt,
                )
            }
        }

        // 2. Optional UsageStats app-open habits (graceful 0-crash skip if Usage Access not granted)
        if (AutomationTriggers.hasUsageAccess(appContext)) {
            runCatching {
                val usm = appContext.getSystemService(UsageStatsManager::class.java)
                val events = usm?.queryEvents(nowMs - LOOKBACK_MS, nowMs)
                if (events != null) {
                    val event = UsageEvents.Event()
                    while (events.hasNextEvent()) {
                        events.getNextEvent(event)
                        if (event.eventType != UsageEvents.Event.ACTIVITY_RESUMED) continue
                        val pkg = event.packageName ?: continue
                        if (pkg in ignoredPackages || pkg.contains("launcher", ignoreCase = true)) continue
                        observations += RoutineObservation(
                            patternKey = "app:$pkg",
                            label = resolveAppLabel(appContext, pkg),
                            timestampMs = event.timeStamp,
                        )
                    }
                }
            }
        }

        val detected = detectRoutines(observations, existingNormalizedLabels = existingLabels)
        if (detected.isEmpty()) return@withContext emptyList()

        val repo = ProactiveProposalRepository.forContext(appContext)
        detected.mapNotNull { routine ->
            repo.submit(toProposalDraft(routine), allowHeadsUpNotification = false).proposal
        }
    }

    internal fun normalizeExistingRoutineLabels(title: String): Set<String> {
        val raw = title.trim()
        if (raw.isEmpty()) return emptySet()
        val stripped = raw
            .removePrefix("习惯提醒 · ")
            .removePrefix("习惯提醒·")
            .removePrefix("习惯提醒 ")
            .trim()
        return buildSet {
            add(raw.lowercase())
            if (stripped.isNotEmpty()) add(stripped.lowercase())
        }
    }

    private fun resolveAppLabel(context: Context, packageName: String): String = runCatching {
        val info = context.packageManager.getApplicationInfo(
            packageName,
            PackageManager.ApplicationInfoFlags.of(0),
        )
        context.packageManager.getApplicationLabel(info).toString().trim().ifBlank { packageName }
    }.getOrDefault(packageName)
}
