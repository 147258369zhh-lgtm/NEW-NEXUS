package io.github.mangi.nexo.agent.plugin2

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import io.github.mangi.nexo.agent.memory.AppForegroundState
import io.github.mangi.nexo.agent.memory.MaintenanceEligibility
import io.github.mangi.nexo.agent.memory.MemoryAutomationCapture
import io.github.mangi.nexo.agent.memory.MemoryAutomationSettings
import io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope
import io.github.mangi.nexo.agent.voice.LocalSpeechRuntime
import io.github.mangi.nexo.agent.workflow.NotebookRecording
import io.github.zhh_lgtm.nexo.kernel.api.PluginInvocationPath
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

/**
 * Decoupled hook bridging Plugin 2.0 `watchers` (`emitProposal = true`) to Proactive Muse's
 * `ProactiveProposalRepository` during Wave F2 serialized integration.
 */
internal fun interface Plugin2ProactiveProposalEmitter {
    fun emit(
        pluginId: String,
        watcherId: String,
        title: String,
        summary: String,
        urgency: String,
        actionPayloadJson: String,
        dedupKey: String,
    )
}

internal data class Plugin2WatcherSnapshot(
    val pluginId: String,
    val watcherId: String,
    val title: String,
    val lastRunAt: Long,
    val lastSuccessAt: Long = 0L,
    val lastSummary: String = "",
    val lastError: String? = null,
    val lastPayloadJson: String = "",
    val emittedProposal: Boolean = false,
) {
    val key: String get() = snapshotKey(pluginId, watcherId)
    companion object {
        fun snapshotKey(pluginId: String, watcherId: String): String = "$pluginId::$watcherId"
    }
}

internal data class Plugin2WatcherRunOutcome(
    val pluginId: String,
    val watcherId: String,
    val ok: Boolean,
    val skippedReason: String? = null,
    val summary: String = "",
    val error: String? = null,
    val proposalEmitted: Boolean = false,
    val durationMs: Long = 0L,
)

/**
 * Executes enabled Plugin 2.0 `watchers` with [MaintenanceEligibility] gating, per-watcher cooldown
 * (>= 15 min), hard timeout cap, atomic JSON snapshot persistence, and [Plugin2ProactiveProposalEmitter].
 */
internal class Plugin2WatcherEngine(
    private val appContext: Context,
    private val store: Plugin2Store,
    private val snapshotFile: File = File(store.rootDir, SNAPSHOT_FILE_NAME),
    private val handlerInvoker: suspend (record: Plugin2Record, handler: String, args: JSONObject) -> JSONObject,
    private val appendLog: (pluginId: String, level: String, message: String) -> Unit = { _, _, _ -> },
    private val eligibilityCheck: (manual: Boolean) -> String? = { manual -> defaultWatcherEligibility(appContext, manual) },
    private val watcherTimeoutMs: Long = DEFAULT_WATCHER_TIMEOUT_MS,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    @Volatile
    var proposalEmitter: Plugin2ProactiveProposalEmitter? = null

    private val fileLock = Any()
    private val snapshots = ConcurrentHashMap<String, Plugin2WatcherSnapshot>()
    private val _snapshotsFlow = MutableStateFlow<Map<String, Plugin2WatcherSnapshot>>(emptyMap())
    val snapshotsFlow: StateFlow<Map<String, Plugin2WatcherSnapshot>> = _snapshotsFlow.asStateFlow()

    init { loadSnapshotsFromDisk() }

    fun snapshotFor(pluginId: String, watcherId: String): Plugin2WatcherSnapshot? =
        snapshots[Plugin2WatcherSnapshot.snapshotKey(pluginId, watcherId)]

    fun snapshotsForPlugin(pluginId: String): List<Plugin2WatcherSnapshot> =
        snapshots.values.filter { it.pluginId == pluginId }.sortedByDescending { it.lastRunAt }

    fun latestSnapshotForPlugin(pluginId: String): Plugin2WatcherSnapshot? =
        snapshotsForPlugin(pluginId).firstOrNull()

    fun clearSnapshots(pluginId: String) {
        val removed = snapshots.keys.filter { it.startsWith("$pluginId::") }
        if (removed.isEmpty()) return
        removed.forEach(snapshots::remove)
        persistAndPublish()
    }

    suspend fun runDueWatchers(
        eventFilter: String? = null,
        force: Boolean = false,
        pluginIdFilter: String? = null,
    ): List<Plugin2WatcherRunOutcome> = withContext(Dispatchers.IO) {
        if (store.isSafeMode() || RuntimeInvocationScope.controller?.isOnDeviceOnly == true) return@withContext emptyList()
        eligibilityCheck(force)?.let { reason ->
            return@withContext listOf(Plugin2WatcherRunOutcome(pluginIdFilter ?: "*", "*", true, skippedReason = reason))
        }
        val candidates = if (!pluginIdFilter.isNullOrBlank()) {
            listOfNotNull(store.findRecord(pluginIdFilter)?.takeIf { it.isOperational(false) })
        } else {
            store.listOperational()
        }
        buildList {
            for (record in candidates) {
                if (record.manifest.runtime == null || record.manifest.watchers.isEmpty()) continue
                record.manifest.watchers
                    .filter { eventFilter == null || matchesEvent(it, eventFilter) }
                    .forEach { watcher ->
                        add(executeWatcher(record, watcher, eventFilter ?: watcher.event ?: "schedule", JSONObject(), force))
                    }
            }
        }
    }

    suspend fun runWatcher(
        pluginId: String,
        watcherId: String,
        triggerEvent: String = "manual",
        force: Boolean = true,
    ): Plugin2WatcherRunOutcome = withContext(Dispatchers.IO) {
        if (store.isSafeMode()) return@withContext Plugin2WatcherRunOutcome(pluginId, watcherId, false, error = "PLUGIN2_SAFE_MODE")
        val record = store.findRecord(pluginId)?.takeIf { it.isOperational(false) }
            ?: return@withContext Plugin2WatcherRunOutcome(pluginId, watcherId, false, error = "PLUGIN2_NOT_OPERATIONAL")
        val watcher = record.manifest.watchers.firstOrNull { it.id == watcherId }
            ?: return@withContext Plugin2WatcherRunOutcome(pluginId, watcherId, false, error = "WATCHER_NOT_FOUND")
        eligibilityCheck(force)?.let { reason ->
            return@withContext Plugin2WatcherRunOutcome(pluginId, watcherId, true, skippedReason = reason)
        }
        executeWatcher(record, watcher, triggerEvent, JSONObject(), force)
    }

    suspend fun dispatchEventWatchers(
        event: String,
        payload: JSONObject = JSONObject(),
        recipientPluginId: String? = null,
    ): List<Plugin2WatcherRunOutcome> = withContext(Dispatchers.IO) {
        if (store.isSafeMode() || RuntimeInvocationScope.controller?.isOnDeviceOnly == true) return@withContext emptyList()
        if (eligibilityCheck(false) != null) return@withContext emptyList()
        val candidates = if (!recipientPluginId.isNullOrBlank()) {
            listOfNotNull(store.findRecord(recipientPluginId)?.takeIf { it.isOperational(false) })
        } else {
            store.listOperational()
        }
        buildList {
            for (record in candidates) {
                if (record.manifest.runtime == null || record.manifest.watchers.isEmpty()) continue
                record.manifest.watchers.filter { matchesEvent(it, event) }.forEach { watcher ->
                    add(executeWatcher(record, watcher, event, payload, force = false))
                }
            }
        }
    }

    private suspend fun executeWatcher(
        record: Plugin2Record,
        watcher: Plugin2WatcherRef,
        triggerEvent: String,
        extraPayload: JSONObject,
        force: Boolean,
    ): Plugin2WatcherRunOutcome {
        val startedAt = clockMs()
        val key = Plugin2WatcherSnapshot.snapshotKey(record.id, watcher.id)
        val previous = snapshots[key]
        val cooldownMs = watcher.intervalMinutes.coerceAtLeast(Plugin2WatcherRef.MIN_INTERVAL_MINUTES) * 60_000L
        if (!force && previous != null && previous.lastRunAt > 0L && (startedAt - previous.lastRunAt) < cooldownMs) {
            return Plugin2WatcherRunOutcome(record.id, watcher.id, true, skippedReason = "COOLDOWN", summary = previous.lastSummary)
        }
        val args = JSONObject(extraPayload.toString())
            .put("_event", triggerEvent)
            .put("_watcherId", watcher.id)
            .put("_watcherTitle", watcher.title)
            .put("_triggeredAt", startedAt)
            .put("_lastRunAt", previous?.lastRunAt ?: 0L)
            .put("_invocationPath", PluginInvocationPath.SYSTEM_EVENT_OR_SCHEDULE.wireValue)

        return try {
            val result = withTimeout(watcherTimeoutMs.coerceIn(MIN_WATCHER_TIMEOUT_MS, MAX_WATCHER_TIMEOUT_MS)) {
                handlerInvoker(record, watcher.handler, args)
            }
            val finishedAt = clockMs()
            val summary = extractSummary(result)
            val emitted = maybeEmitProposal(record, watcher, result, summary)
            val snapshot = Plugin2WatcherSnapshot(
                pluginId = record.id,
                watcherId = watcher.id,
                title = watcher.title.ifBlank { watcher.id },
                lastRunAt = finishedAt,
                lastSuccessAt = finishedAt,
                lastSummary = summary.take(MAX_SUMMARY_CHARS),
                lastError = null,
                lastPayloadJson = result.toString().take(MAX_PAYLOAD_CHARS),
                emittedProposal = emitted,
            )
            snapshots[key] = snapshot
            persistAndPublish()
            Plugin2WatcherRunOutcome(record.id, watcher.id, true, summary = snapshot.lastSummary,
                proposalEmitted = emitted, durationMs = (finishedAt - startedAt).coerceAtLeast(0L))
        } catch (cancelled: CancellationException) {
            if (cancelled is TimeoutCancellationException) recordFailure(record, watcher, previous, startedAt, "WATCHER_TIMEOUT")
            else throw cancelled
        } catch (failure: Throwable) {
            recordFailure(record, watcher, previous, startedAt, failure.message ?: failure.javaClass.simpleName)
        }
    }

    private fun recordFailure(
        record: Plugin2Record,
        watcher: Plugin2WatcherRef,
        previous: Plugin2WatcherSnapshot?,
        startedAt: Long,
        errorMessage: String,
    ): Plugin2WatcherRunOutcome {
        val finishedAt = clockMs()
        val cleanErr = errorMessage.take(160)
        appendLog(record.id, "WARN", "watcher[${watcher.id}] failed: $cleanErr")
        snapshots[Plugin2WatcherSnapshot.snapshotKey(record.id, watcher.id)] = Plugin2WatcherSnapshot(
            pluginId = record.id,
            watcherId = watcher.id,
            title = watcher.title.ifBlank { watcher.id },
            lastRunAt = finishedAt,
            lastSuccessAt = previous?.lastSuccessAt ?: 0L,
            lastSummary = previous?.lastSummary.orEmpty(),
            lastError = cleanErr,
            lastPayloadJson = previous?.lastPayloadJson.orEmpty(),
            emittedProposal = false,
        )
        persistAndPublish()
        return Plugin2WatcherRunOutcome(record.id, watcher.id, false, error = cleanErr, durationMs = (finishedAt - startedAt).coerceAtLeast(0L))
    }

    private fun maybeEmitProposal(
        record: Plugin2Record,
        watcher: Plugin2WatcherRef,
        result: JSONObject,
        defaultSummary: String,
    ): Boolean {
        if (!watcher.emitProposal) return false
        val emitter = proposalEmitter ?: globalProposalEmitter ?: return false
        if (result.has("emitProposal") && !result.optBoolean("emitProposal", true)) return false
        val prop = result.optJSONObject("proposal")
        if (prop == null && result.has("changed") && !result.optBoolean("changed", true)) return false

        val title = prop?.optString("title")?.trim()?.takeIf(String::isNotEmpty)
            ?: result.optString("title").trim().takeIf(String::isNotEmpty)
            ?: watcher.title.ifBlank { record.manifest.name.resolve() }
        val summary = prop?.optString("summary")?.trim()?.takeIf(String::isNotEmpty) ?: defaultSummary
        if (summary.isBlank()) return false

        val urgency = (prop?.optString("urgency") ?: result.optString("urgency")).trim().lowercase()
            .takeIf { it in ALLOWED_URGENCIES } ?: "normal"
        val actionPayload = (prop?.optJSONObject("actionPayload") ?: result.optJSONObject("actionPayload")
            ?: JSONObject().put("pluginId", record.id).put("watcherId", watcher.id).apply {
                record.manifest.primaryEntryPage()?.let { put("page", it) }
            }).toString()
        val dedupKey = (prop?.optString("dedupKey") ?: result.optString("dedupKey")).trim()
            .ifBlank { "plugin2:${record.id}:${watcher.id}:${summary.hashCode().toUInt().toString(16)}" }

        return runCatching {
            emitter.emit(record.id, watcher.id, title.take(80), summary.take(MAX_SUMMARY_CHARS),
                urgency, actionPayload.take(MAX_PAYLOAD_CHARS), dedupKey.take(128))
            true
        }.getOrDefault(false)
    }

    private fun extractSummary(result: JSONObject): String =
        listOf("summary", "headline", "status", "text", "message")
            .firstNotNullOfOrNull { key -> result.optString(key).trim().takeIf(String::isNotEmpty) }
            ?: result.optJSONObject("proposal")?.optString("summary")?.trim().orEmpty()

    private fun matchesEvent(watcher: Plugin2WatcherRef, event: String): Boolean {
        val target = watcher.event?.trim()?.lowercase()
        val incoming = event.trim().lowercase()
        if (target == null) return incoming == "schedule" || incoming == Plugin2HookEvents.SCHEDULE_FIRED
        return target == incoming || (target == "schedule" && incoming == Plugin2HookEvents.SCHEDULE_FIRED)
    }

    private fun loadSnapshotsFromDisk() = synchronized(fileLock) {
        if (!snapshotFile.isFile) return
        runCatching {
            val arr = JSONObject(snapshotFile.readText(Charsets.UTF_8)).optJSONArray("snapshots") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val pid = o.optString("pluginId").trim()
                val wid = o.optString("watcherId").trim()
                if (pid.isEmpty() || wid.isEmpty()) continue
                val s = Plugin2WatcherSnapshot(
                    pluginId = pid, watcherId = wid, title = o.optString("title", wid),
                    lastRunAt = o.optLong("lastRunAt", 0L), lastSuccessAt = o.optLong("lastSuccessAt", 0L),
                    lastSummary = o.optString("lastSummary", ""), lastError = o.optString("lastError").takeIf(String::isNotBlank),
                    lastPayloadJson = o.optString("lastPayloadJson", ""), emittedProposal = o.optBoolean("emittedProposal", false),
                )
                snapshots[s.key] = s
            }
        }
        _snapshotsFlow.value = snapshots.toMap()
    }

    private fun persistAndPublish() = synchronized(fileLock) {
        val current = snapshots.toMap()
        _snapshotsFlow.value = current
        runCatching {
            snapshotFile.parentFile?.mkdirs()
            val arr = JSONArray()
            current.values.sortedByDescending { it.lastRunAt }.take(MAX_PERSISTED_SNAPSHOTS).forEach { s ->
                arr.put(JSONObject().put("pluginId", s.pluginId).put("watcherId", s.watcherId).put("title", s.title)
                    .put("lastRunAt", s.lastRunAt).put("lastSuccessAt", s.lastSuccessAt).put("lastSummary", s.lastSummary)
                    .put("lastError", s.lastError ?: "").put("lastPayloadJson", s.lastPayloadJson)
                    .put("emittedProposal", s.emittedProposal))
            }
            val tmp = File.createTempFile("watchers-", ".tmp", snapshotFile.parentFile)
            try {
                tmp.writeText(JSONObject().put("snapshots", arr).toString(), Charsets.UTF_8)
                try {
                    Files.move(tmp.toPath(), snapshotFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (_: Throwable) {
                    Files.move(tmp.toPath(), snapshotFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } finally { tmp.delete() }
        }
    }

    companion object {
        private const val SNAPSHOT_FILE_NAME = "watcher_snapshots.json"
        private const val DEFAULT_WATCHER_TIMEOUT_MS = 20_000L
        private const val MIN_WATCHER_TIMEOUT_MS = 2_000L
        private const val MAX_WATCHER_TIMEOUT_MS = 60_000L
        private const val MAX_SUMMARY_CHARS = 240
        private const val MAX_PAYLOAD_CHARS = 8_192
        private const val MAX_PERSISTED_SNAPSHOTS = 128
        private const val MIN_BATTERY_PCT = 15
        private val ALLOWED_URGENCIES = setOf("low", "normal", "high", "critical")

        @Volatile
        var globalProposalEmitter: Plugin2ProactiveProposalEmitter? = null

        internal fun defaultWatcherEligibility(context: Context, manual: Boolean): String? {
            if (MemoryAutomationCapture.activeRuns.get() > 0) return "等待 Agent 任务完成"
            if (runCatching { NotebookRecording.state.value.active }.getOrDefault(false) ||
                runCatching { LocalSpeechRuntime.hasActiveAudio() }.getOrDefault(false)
            ) return "等待录音或语音处理结束"
            val power = runCatching { context.getSystemService(PowerManager::class.java) }.getOrNull()
            val thermalSevere = (power?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_SEVERE
            if (thermalSevere) return "等待设备降温"
            if (manual) return null

            val mem = ActivityManager.MemoryInfo()
            runCatching { context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(mem) }
            val bat = runCatching { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
            val status = bat?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            val level = bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = bat?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.takeIf { it > 0 } ?: 100
            if (!charging && level >= 0 && (level * 100) / scale < MIN_BATTERY_PCT) return "低电量暂停刷新"

            return MaintenanceEligibility.evaluate(
                settings = MemoryAutomationSettings(idleEnabled = true, chargingOnly = false, screenOffOnly = false, unmeteredOnly = false, quietMinutes = 0),
                embeddedLocal = true, manual = false, screenOn = power?.isInteractive == true, charging = charging,
                connected = true, unmetered = true, idleMs = 60_000L, foreground = AppForegroundState.isVisible,
                budgetExhausted = false, resourcesLimited = mem.lowMemory || power?.isPowerSaveMode == true || thermalSevere,
            )
        }
    }
}
