package io.github.mangi.nexo.agent.model

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.annotation.VisibleForTesting
import io.github.mangi.nexo.BuildConfig
import io.github.mangi.nexo.data.repository.LocalModelFormat
import io.github.mangi.nexo.data.repository.LocalModelRecord
import io.github.mangi.nexo.data.repository.LocalModelRuntimeSettings
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject

internal enum class NativeModelEngine(val runtimeId: String) {
    LITERT_LM("litert-lm@0.19.1"),
    LLAMA_CPP("llama.cpp@iris-2.4.5"),
    MNN("mnn@iris-2.4.5"),
}

internal enum class NativeLaunchKind {
    USER,
    AUTOMATIC,
}

internal data class NativeMemoryPlan(
    val settings: LocalModelRuntimeSettings,
    val estimatedWorkingSetBytes: Long,
    val availableRamBytes: Long,
    val reserveBytes: Long,
    val reducedContextWindow: Boolean,
)

internal data class NativeCrashGuardStatus(
    val recordId: String,
    val activeFailureCount: Int,
    val gpuForcedCpuFallback: Boolean,
    val automaticStartBlocked: Boolean,
    val remainingCooldownMs: Long,
    val lastBackend: String,
    val lastPhase: String,
    val lastDescription: String,
) {
    val hasActiveProtection: Boolean
        get() = activeFailureCount > 0 || gpuForcedCpuFallback || automaticStartBlocked
}

/**
 * Persists the narrow window in which a native model load can terminate the process. Java
 * exceptions cannot contain a native signal or a GPU driver's SIGKILL, so the next process start reconciles this journal
 * with ApplicationExitInfo before another automatic launch can repeat the same dangerous path.
 *
 * A successful real conversation warm-up clears the active journal. A GPU native crash leaves the
 * same model on CPU for subsequent attempts, while two crashes of the exact model/backend/runtime
 * combination disable unattended automatic retries until the user chooses a different model.
 */
internal object LocalModelNativeCrashGuard {
    private const val PREFS = "nexo_local_model_native_crash_guard"
    private const val KEY_ATTEMPT = "active_attempt"
    private const val KEY_FAILURES = "native_failures"
    private const val KEY_DISCONNECTS = "host_disconnects"
    private const val MAX_FAILURE_RECORDS = 16
    private const val DEFAULT_RESERVE_BYTES = 512L * 1024 * 1024
    private const val MIN_CONTEXT_WINDOW = 2_048
    internal const val FAILURE_COOLDOWN_MS = 24L * 60L * 60L * 1_000L

    @VisibleForTesting
    internal var nowMs: () -> Long = System::currentTimeMillis

    @Volatile private var appContext: Context? = null
    private val reconciled = AtomicBoolean(false)
    private val hotVerifiedTurns = mutableMapOf<String, Pair<Int, String?>>()

    @Synchronized
    fun initialize(context: Context) {
        appContext = context.applicationContext
        if (reconciled.compareAndSet(false, true)) reconcilePendingCrash(context.applicationContext)
        else reconcileHostDisconnects(context.applicationContext)
    }

    /**
     * Records a native phase before entering JNI. The write is committed synchronously because a
     * native crash can occur on the very next instruction and an async SharedPreferences write is
     * not guaranteed to reach disk.
     */
    @Synchronized
    fun beginAttempt(
        record: LocalModelRecord,
        engine: NativeModelEngine,
        backend: String,
        phase: String,
        launchKind: NativeLaunchKind = NativeLaunchKind.USER,
        processId: Int = android.os.Process.myPid(),
        processName: String = Application.getProcessName(),
    ): NativeAttemptLease {
        val context = requireNotNull(appContext) { "本地模型崩溃保护尚未初始化" }
        if (reconciled.compareAndSet(false, true)) reconcilePendingCrash(context)
        val normalizedBackend = normalizeBackend(backend)
        val attempt = NativeAttempt(
            recordId = record.id,
            modelSha256 = record.sha256,
            engine = engine,
            backend = normalizedBackend,
            phase = phase.take(80),
            startedAt = nowMs(),
            processId = processId,
            processName = processName,
            attemptId = UUID.randomUUID().toString(),
        )
        if (launchKind == NativeLaunchKind.AUTOMATIC) {
            val now = nowMs()
            val failures = consecutiveFailures()
            val repeated = failures.firstOrNull {
                it.matches(attempt, includeBackend = true) && it.isWithinCooldown(now) && it.consecutiveCount >= 2
            }
            check(repeated == null) {
                "上次自动启动在此模型、${attempt.backendLabel()}和当前运行库版本上连续崩溃两次；请手动选择 CPU、缩短上下文或更换模型后再试"
            }
        }
        preferences(context).edit().putString(KEY_ATTEMPT, attempt.toJson().toString()).commit()
        return NativeAttemptLease(attempt, persistent = true)
    }

    /**
     * Lightweight per-turn guard: avoids blocking SharedPreferences.commit() fsync calls on every
     * hot generation turn once this model+engine+backend already passed cold startup & first turn.
     */
    @Synchronized
    fun beginTurnAttempt(
        record: LocalModelRecord,
        engine: NativeModelEngine,
        backend: String,
        phase: String,
        processId: Int = android.os.Process.myPid(),
        processName: String = Application.getProcessName(),
    ): NativeAttemptLease {
        val context = requireNotNull(appContext) { "本地模型崩溃保护尚未初始化" }
        val normalizedBackend = normalizeBackend(backend)
        val attempt = NativeAttempt(
            recordId = record.id,
            modelSha256 = record.sha256,
            engine = engine,
            backend = normalizedBackend,
            phase = phase.take(80),
            startedAt = nowMs(),
            processId = processId,
            processName = processName,
            attemptId = UUID.randomUUID().toString(),
        )
        if (hotVerifiedTurns[attempt.signature()] == attempt.host) {
            return NativeAttemptLease(attempt, persistent = false)
        }
        preferences(context).edit().putString(KEY_ATTEMPT, attempt.toJson().toString()).commit()
        return NativeAttemptLease(attempt, persistent = true)
    }

    @Synchronized
    fun phase(attempt: NativeAttemptLease, phase: String) {
        if (attempt.state != NativeAttemptLease.State.ACTIVE) return
        attempt.snapshot = attempt.snapshot.copy(phase = phase.take(80))
        if (!attempt.persistent) return
        val prefs = appContext?.let(::preferences) ?: return
        if (readAttempt(prefs)?.attemptId == attempt.snapshot.attemptId) {
            prefs.edit().putString(KEY_ATTEMPT, attempt.snapshot.toJson().toString()).commit()
        }
    }

    /** Disarm only when the whole native turn completed. */
    @Synchronized
    fun healthy(attempt: NativeAttemptLease) {
        if (attempt.state != NativeAttemptLease.State.ACTIVE) return
        attempt.state = NativeAttemptLease.State.COMPLETED
        if (!attempt.persistent) return
        val context = appContext ?: return
        val prefs = preferences(context)
        if (readAttempt(prefs)?.attemptId != attempt.snapshot.attemptId) return
        hotVerifiedTurns[attempt.snapshot.signature()] = attempt.snapshot.host
        prefs.edit().remove(KEY_ATTEMPT).commit()
        reconcileHostDisconnects(context, healthy = attempt.snapshot)
        clearConsecutiveFailure(context, attempt.snapshot)
    }

    /**
     * Completes a load attempt whose token warm-up was skipped: clears the in-flight breadcrumb
     * without marking the host hot-verified, without superseding unresolved disconnects, and
     * without resetting prior failure history.
     */
    @Synchronized
    fun finishWarmupSkipped(attempt: NativeAttemptLease) {
        if (attempt.state != NativeAttemptLease.State.ACTIVE) return
        attempt.state = NativeAttemptLease.State.COMPLETED
        if (!attempt.persistent) return
        val context = appContext ?: return
        val prefs = preferences(context)
        if (readAttempt(prefs)?.attemptId == attempt.snapshot.attemptId) {
            prefs.edit().remove(KEY_ATTEMPT).commit()
        }
    }

    /**
     * Returns true when a prior native crash (within cooldown) or an unresolved remote-host
     * disconnect exists for this model, engine, and backend.
     */
    @Synchronized
    fun hasUnresolvedCrashOrDisconnect(
        record: LocalModelRecord,
        engine: NativeModelEngine,
        backend: String,
    ): Boolean {
        val context = appContext ?: return false
        reconcileHostDisconnects(context)
        val probe = NativeAttempt(
            recordId = record.id,
            modelSha256 = record.sha256,
            engine = engine,
            backend = normalizeBackend(backend),
            phase = "probe",
            startedAt = 0L,
        )
        val now = nowMs()
        val hasRecentFailure = readFailures(preferences(context)).any {
            it.matches(probe, includeBackend = true) && it.isWithinCooldown(now)
        }
        if (hasRecentFailure) return true
        val raw = preferences(context).getString(KEY_DISCONNECTS, null) ?: return false
        val rows = runCatching { JSONArray(raw) }.getOrNull() ?: return false
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            if (row.optBoolean("resolved") || row.optBoolean("superseded")) continue
            val attempt = decodeAttempt(row) ?: continue
            if (attempt.modelSha256 == probe.modelSha256 &&
                attempt.engine == probe.engine &&
                attempt.backend == probe.backend
            ) {
                return true
            }
        }
        return false
    }

    /** A managed Kotlin failure is not a native process crash and must not permanently quarantine. */
    @Synchronized
    fun failed(attempt: NativeAttemptLease) {
        if (attempt.state != NativeAttemptLease.State.ACTIVE) return
        attempt.state = NativeAttemptLease.State.FAILED
        if (!attempt.persistent) return
        val context = appContext ?: return
        val active = readAttempt(preferences(context))
        if (active?.attemptId == attempt.snapshot.attemptId) {
            preferences(context).edit().remove(KEY_ATTEMPT).commit()
        }
    }

    @Synchronized
    fun hostDisconnected(attempt: NativeAttemptLease) {
        val context = appContext ?: return
        // A managed catch may already have disarmed this lease before the outer IPC catch.
        if (attempt.state == NativeAttemptLease.State.DISCONNECTED) {
            reconcileHostDisconnects(context)
            return
        }
        hotVerifiedTurns.entries.removeAll { it.value == attempt.snapshot.host }
        if (attempt.state == NativeAttemptLease.State.COMPLETED) return
        attempt.state = NativeAttemptLease.State.DISCONNECTED
        reconcileHostDisconnects(context, attempt.snapshot)
    }

    fun gpuRequiresCpuFallback(record: LocalModelRecord, engine: NativeModelEngine): Boolean {
        val attempt = NativeAttempt(
            recordId = record.id,
            modelSha256 = record.sha256,
            engine = engine,
            backend = "gpu",
            phase = "probe",
            startedAt = 0L,
        )
        val now = nowMs()
        return consecutiveFailures().any {
            // A UI/app update does not replace the native engine or repair a GPU driver.
            // Keep this fallback until the native runtime changes or the 24h cooldown decays.
            it.matches(attempt, includeBackend = true, sameNativeRuntime = true) && it.isWithinCooldown(now)
        }
    }

    fun recentAutomaticBlockReason(record: LocalModelRecord, engine: NativeModelEngine): String? {
        val prefix = NativeAttempt(
            recordId = record.id,
            modelSha256 = record.sha256,
            engine = engine,
            backend = "",
            phase = "probe",
            startedAt = 0L,
        )
        val now = nowMs()
        return consecutiveFailures()
            .filter { it.matches(prefix, includeBackend = false) && it.isWithinCooldown(now) && it.consecutiveCount >= 2 }
            .maxByOrNull { it.lastCrashAt }
            ?.let {
                "上次自动启动在${it.backendLabel()}上连续发生原生崩溃；已停止自动重试，请改为手动启动或更换模型"
            }
    }

    fun automaticStartBlocked(
        record: LocalModelRecord,
        engine: NativeModelEngine,
        backend: String,
    ): Boolean {
        val probe = NativeAttempt(
            recordId = record.id,
            modelSha256 = record.sha256,
            engine = engine,
            backend = normalizeBackend(backend),
            phase = "probe",
            startedAt = 0L,
        )
        val now = nowMs()
        return consecutiveFailures().any {
            it.matches(probe, includeBackend = true) && it.isWithinCooldown(now) && it.consecutiveCount >= 2
        }
    }

    /**
     * Reads active crash-guard protection status (within 24h decay cooldown) for a single model.
     */
    @Synchronized
    fun statusForModel(context: Context, record: LocalModelRecord): NativeCrashGuardStatus? {
        initialize(context)
        val now = nowMs()
        val failures = readFailures(preferences(context))
        return buildModelGuardStatus(record, failures, now)
    }

    /**
     * Reads active crash-guard protection statuses for all provided models in one preferences read.
     */
    @Synchronized
    fun activeStatuses(context: Context, models: List<LocalModelRecord>): Map<String, NativeCrashGuardStatus> {
        if (models.isEmpty()) return emptyMap()
        initialize(context)
        val now = nowMs()
        val failures = readFailures(preferences(context))
        if (failures.isEmpty()) return emptyMap()
        return buildMap {
            models.forEach { record ->
                buildModelGuardStatus(record, failures, now)?.let { status ->
                    put(record.id, status)
                }
            }
        }
    }

    /**
     * Manually clears crash-guard quarantine, GPU->CPU fallback markers, and unresolved disconnect
     * entries for [modelId] (matching by recordId or modelSha256) so the user can retry immediately.
     */
    @Synchronized
    fun resetCrashGuard(context: Context, modelId: String, modelSha256: String? = null): Boolean {
        val appCtx = context.applicationContext
        appContext = appCtx
        val prefs = preferences(appCtx)
        val edit = prefs.edit()
        var cleared = false

        val failures = readFailures(prefs)
        val remainingFailures = failures.filterNot { failure ->
            failure.recordId == modelId || (!modelSha256.isNullOrBlank() && failure.modelSha256 == modelSha256)
        }
        if (remainingFailures.size != failures.size) {
            writeFailures(edit, remainingFailures)
            cleared = true
        }

        val activeAttempt = readAttempt(prefs)
        if (activeAttempt != null && (activeAttempt.recordId == modelId ||
                (!modelSha256.isNullOrBlank() && activeAttempt.modelSha256 == modelSha256))
        ) {
            edit.remove(KEY_ATTEMPT)
            cleared = true
        }

        val rawDisconnects = prefs.getString(KEY_DISCONNECTS, null)
        if (rawDisconnects != null) {
            val rows = runCatching { JSONArray(rawDisconnects) }.getOrNull()
            if (rows != null) {
                val kept = JSONArray()
                var dropped = false
                for (index in 0 until rows.length()) {
                    val row = rows.optJSONObject(index) ?: continue
                    val matchesId = row.optString("recordId") == modelId
                    val matchesSha = !modelSha256.isNullOrBlank() && row.optString("modelSha256") == modelSha256
                    if (matchesId || matchesSha) {
                        dropped = true
                    } else {
                        kept.put(row)
                    }
                }
                if (dropped) {
                    if (kept.length() == 0) edit.remove(KEY_DISCONNECTS)
                    else edit.putString(KEY_DISCONNECTS, kept.toString())
                    cleared = true
                }
            }
        }

        if (!modelSha256.isNullOrBlank()) {
            hotVerifiedTurns.keys.removeAll { it.startsWith("$modelSha256|") }
        }
        if (cleared) edit.commit()
        return cleared
    }

    private fun buildModelGuardStatus(
        record: LocalModelRecord,
        failures: List<NativeFailure>,
        now: Long,
    ): NativeCrashGuardStatus? {
        val matching = failures.filter { failure ->
            val matchesModel = failure.recordId == record.id ||
                (record.sha256.isNotBlank() && failure.modelSha256 == record.sha256)
            matchesModel && failure.isWithinCooldown(now)
        }
        if (matching.isEmpty()) return null
        val latest = matching.maxByOrNull { it.lastCrashAt } ?: matching.first()
        val maxCount = matching.maxOf { it.consecutiveCount }
        val gpuFallback = matching.any { it.backend == "gpu" }
        val autoBlocked = matching.any { it.consecutiveCount >= 2 }
        val remainingMs = matching.maxOf { failure ->
            val ref = failure.recordedAt.takeIf { it > 0L } ?: failure.lastCrashAt
            if (ref <= 0L) FAILURE_COOLDOWN_MS else (FAILURE_COOLDOWN_MS - (now - ref)).coerceAtLeast(0L)
        }
        return NativeCrashGuardStatus(
            recordId = record.id,
            activeFailureCount = maxCount,
            gpuForcedCpuFallback = gpuFallback,
            automaticStartBlocked = autoBlocked,
            remainingCooldownMs = remainingMs,
            lastBackend = latest.backend,
            lastPhase = latest.lastPhase,
            lastDescription = latest.lastDescription,
        )
    }

    /**
     * Keeps large native allocations below the system pressure point. When a long context no
     * longer fits, the context is lowered to a safe floor before the native runtime is entered.
     */
    fun memoryPlan(
        context: Context,
        record: LocalModelRecord,
        settings: LocalModelRuntimeSettings,
        engine: NativeModelEngine,
    ): NativeMemoryPlan {
        val activity = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo().also(activity::getMemoryInfo)
        val available = memory.availMem.coerceAtLeast(0L)
        val reserve = DEFAULT_RESERVE_BYTES
        val weights = weightedRuntimeBytes(record.sizeBytes.coerceAtLeast(1L), engine)
        val fixed = fixedRuntimeOverheadBytes(engine)
        val perTokenKvBytes = perTokenKvBytes(engine)
        val maxContext = supportedContext(record.format, settings.contextWindow)
        var effective = settings.copy(contextWindow = maxContext)
        var estimate = weights + fixed + effective.contextWindow.coerceAtLeast(1) * perTokenKvBytes
        // Unpopulated test shadows leave totalMem == 0 && availMem == 0 && !lowMemory; real devices always report totalMem > 0.
        if (memory.totalMem <= 0L && available <= 0L && !memory.lowMemory) {
            return NativeMemoryPlan(
                settings = effective,
                estimatedWorkingSetBytes = estimate,
                availableRamBytes = available,
                reserveBytes = reserve,
                reducedContextWindow = effective.contextWindow < settings.contextWindow,
            )
        }
        val fits = { current: LocalModelRuntimeSettings ->
            weights + fixed + current.contextWindow.coerceAtLeast(1) * perTokenKvBytes + reserve <= available
        }
        if (!fits(effective)) {
            val budgetForContext = (available - reserve - weights - fixed).coerceAtLeast(0L)
            val safe = (budgetForContext / perTokenKvBytes).toInt().coerceAtLeast(MIN_CONTEXT_WINDOW)
            effective = effective.copy(contextWindow = minOf(maxContext, safe))
            estimate = weights + fixed + effective.contextWindow * perTokenKvBytes
        }
        check(fits(effective)) {
            "当前可用内存不足：预计还需 ${formatMiB(weights + fixed + MIN_CONTEXT_WINDOW * perTokenKvBytes + reserve)}，" +
                "当前可用 ${formatMiB(available)}。请关闭大型应用、缩短上下文或更换更小模型"
        }
        return NativeMemoryPlan(
            settings = effective,
            estimatedWorkingSetBytes = estimate,
            availableRamBytes = available,
            reserveBytes = reserve,
            reducedContextWindow = effective.contextWindow < settings.contextWindow,
        )
    }

    fun exitReasonLabel(exit: ApplicationExitInfo?): String = when (exit?.reason) {
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "native-crash"
        ApplicationExitInfo.REASON_CRASH -> "process-crash"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "low-memory"
        ApplicationExitInfo.REASON_SIGNALED -> "signal-${exit.status}"
        null -> "unobserved"
        else -> "reason-${exit.reason}"
    }

    @Synchronized
    @VisibleForTesting
    internal fun reconcilePendingCrash(context: Context) {
        reconcileHostDisconnects(context)
        val prefs = preferences(context)
        val active = readAttempt(prefs) ?: return
        val isRemoteHost = active.processName != null && active.processName != Application.getProcessName()
        val exit = findExit(context, active)
        if (isRemoteHost) {
            // The app can restart between journalling the remote call and observing Binder death,
            // or before Android flushes ApplicationExitInfo. Always migrate remote attempts into
            // KEY_DISCONNECTS so delayed exit evidence is preserved even when findExit() is null.
            reconcileHostDisconnects(context, lost = active, observedAt = exit?.timestamp ?: nowMs())
            return
        }
        val edit = prefs.edit().remove(KEY_ATTEMPT)
        if (exit != null && isNativeAttemptExit(active, exit, context.packageName)) {
            val failures = readFailures(prefs).toMutableList()
            recordNativeFailure(failures, active, exit)
            writeFailures(edit, failures)
        }
        edit.commit()
    }

    // Exit history can appear after Binder death. Bound its event timestamp, not the time of lookup.
    private fun reconcileHostDisconnects(context: Context, lost: NativeAttempt? = null,
        healthy: NativeAttempt? = null, observedAt: Long = nowMs()) {
        val prefs = preferences(context)
        val raw = prefs.getString(KEY_DISCONNECTS, null)
        if (raw == null && lost == null) return
        val rows = raw?.let { runCatching { JSONArray(it) }.getOrNull() } ?: JSONArray()
        val edit = prefs.edit()
        var changed = false
        if (lost != null) {
            if (readAttempt(prefs)?.attemptId == lost.attemptId) {
                edit.remove(KEY_ATTEMPT)
                changed = true
            }
            val alreadyObserved = (0 until rows.length()).any { index ->
                val row = rows.getJSONObject(index)
                row.optString("attemptId") == lost.attemptId || (row.optInt("processId") == lost.processId &&
                    row.optString("processName") == lost.processName && lost.startedAt <= row.getLong("disconnectedAt"))
            }
            if (!alreadyObserved) {
                if (rows.length() >= MAX_FAILURE_RECORDS) rows.remove(0)
                rows.put(lost.toJson().put("disconnectedAt", observedAt).put("exitReason", "unobserved")
                    .put("description", "宿主 Binder 已断开，系统退出原因尚未确认"))
                changed = true
            }
        }
        var failures: MutableList<NativeFailure>? = null
        for (index in 0 until rows.length()) {
            val row = rows.getJSONObject(index)
            if (row.optBoolean("resolved")) continue
            val attempt = decodeAttempt(row) ?: continue
            val observed = row.getLong("disconnectedAt")
            if (healthy != null && healthy.startedAt >= observed && healthy.signature() == attempt.signature() &&
                !row.optBoolean("superseded")) {
                row.put("superseded", true)
                changed = true
            }
            val exit = findExit(context, attempt, observed + 2_000L)
            if (exit != null && exit.reason != ApplicationExitInfo.REASON_UNKNOWN) {
                row.put("resolved", true).put("exitReason", exitReasonLabel(exit))
                    .put("description", exit.description?.take(180).orEmpty()).put("exitAt", exit.timestamp)
                if (!row.optBoolean("superseded") && isNativeAttemptExit(attempt, exit, context.packageName)) {
                    val records = failures ?: readFailures(prefs).toMutableList().also { failures = it }
                    recordNativeFailure(records, attempt, exit)
                }
                changed = true
            }
        }
        if (changed) {
            failures?.let { writeFailures(edit, it) }
            edit.putString(KEY_DISCONNECTS, rows.toString()).commit()
        }
    }

    private fun findExit(context: Context, attempt: NativeAttempt, latest: Long = Long.MAX_VALUE): ApplicationExitInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return runCatching {
            val activity = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            activity.getHistoricalProcessExitReasons(context.packageName, attempt.processId, 20)
                .asSequence()
                .filter { matchesHost(attempt, it, context.packageName) && it.timestamp <= latest }
                .maxWithOrNull(compareBy<ApplicationExitInfo>(
                    { isNativeAttemptExit(attempt, it, context.packageName) }, { it.reason != ApplicationExitInfo.REASON_UNKNOWN }, { it.timestamp }))
        }.getOrNull()
    }

    @VisibleForTesting
    internal fun isNativeAttemptExit(
        attempt: NativeAttempt,
        exit: ApplicationExitInfo,
        defaultProcessName: String,
    ): Boolean {
        if (!matchesHost(attempt, exit, defaultProcessName)) return false
        if (exit.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) return true
        // Qualcomm OpenCL can terminate the host with SIGKILL from os_exit(), without a
        // tombstone or REASON_CRASH_NATIVE. An armed GPU journal is the scoped evidence:
        // force-stop, package updates and low-memory exits retain their distinct reasons.
        return exit.reason == ApplicationExitInfo.REASON_SIGNALED &&
            exit.status == 9 && attempt.backend == "gpu" &&
            (attempt.processName == null || attempt.processName == defaultProcessName || attempt.processName == Application.getProcessName() ||
                exit.description.orEmpty().contains("exit_self_${exit.pid}_"))
    }

    private fun matchesHost(attempt: NativeAttempt, exit: ApplicationExitInfo, defaultProcessName: String) =
        exit.timestamp >= attempt.startedAt && (attempt.processId <= 0 || exit.pid == attempt.processId) &&
            exit.processName == (attempt.processName ?: defaultProcessName)

    private fun recordNativeFailure(
        records: MutableList<NativeFailure>,
        attempt: NativeAttempt,
        exit: ApplicationExitInfo,
    ) {
        val now = nowMs()
        val index = records.indexOfFirst { it.matches(attempt, includeBackend = true) }
        val previous = records.getOrNull(index)
        val previousCount = if (previous != null && previous.isWithinCooldown(now)) previous.consecutiveCount else 0
        val updated = NativeFailure(
            recordId = attempt.recordId,
            modelSha256 = attempt.modelSha256,
            engine = attempt.engine,
            backend = attempt.backend,
            runtimeId = attempt.runtimeId,
            consecutiveCount = (previousCount + 1).coerceAtMost(99),
            lastPhase = attempt.phase,
            lastCrashAt = exit.timestamp,
            lastDescription = exit.description?.take(180) ?: exitReasonLabel(exit),
            recordedAt = now,
        )
        if (index >= 0) records[index] = updated else records += updated
    }

    private fun writeFailures(edit: SharedPreferences.Editor, records: List<NativeFailure>) {
        val encoded = JSONArray()
        records.sortedByDescending { it.lastCrashAt }
            .take(MAX_FAILURE_RECORDS)
            .forEach { encoded.put(it.toJson()) }
        edit.putString(KEY_FAILURES, encoded.toString())
    }

    @Synchronized
    private fun clearConsecutiveFailure(context: Context, attempt: NativeAttempt) {
        val records = readFailures(preferences(context))
        val index = records.indexOfFirst { it.matches(attempt, includeBackend = true) }
        if (index < 0 || records[index].consecutiveCount == 0) return
        val encoded = JSONArray()
        records.forEachIndexed { current, record ->
            encoded.put(if (current == index) record.copy(consecutiveCount = 0).toJson() else record.toJson())
        }
        preferences(context).edit().putString(KEY_FAILURES, encoded.toString()).commit()
    }

    @Synchronized
    private fun consecutiveFailures(): List<NativeFailure> {
        val context = appContext ?: return emptyList()
        reconcileHostDisconnects(context)
        return readFailures(preferences(context))
    }

    private fun readFailures(prefs: SharedPreferences): List<NativeFailure> {
        val raw = prefs.getString(KEY_FAILURES, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    array.optJSONObject(index)?.let(::decodeFailure)?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun readAttempt(prefs: android.content.SharedPreferences): NativeAttempt? =
        prefs.getString(KEY_ATTEMPT, null)?.let { raw ->
            runCatching { JSONObject(raw) }.getOrNull()?.let(::decodeAttempt)
        }

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun supportedContext(format: LocalModelFormat, requested: Int): Int = when (format) {
        LocalModelFormat.LITERT_LM -> requested.coerceIn(MIN_CONTEXT_WINDOW, 32_768)
        LocalModelFormat.GGUF -> requested.coerceIn(MIN_CONTEXT_WINDOW, 131_072)
        else -> requested.coerceIn(MIN_CONTEXT_WINDOW, 32_768)
    }

    private fun normalizeBackend(backend: String): String {
        val lower = backend.trim().lowercase()
        return when {
            "npu" in lower || "hexagon" in lower || "qnn" in lower -> "npu"
            "gpu" in lower || "opencl" in lower -> "gpu"
            lower.startsWith("cpu") -> lower
            else -> lower.ifBlank { "unknown" }
        }
    }

    private fun formatMiB(bytes: Long): String =
        String.format(java.util.Locale.US, "%.0f MiB", bytes / 1024.0 / 1024.0)

    @VisibleForTesting
    internal fun estimateWorkingSetBytes(
        recordSize: Long,
        contextWindow: Int,
        engine: NativeModelEngine,
    ): Long = weightedRuntimeBytes(recordSize, engine) +
        fixedRuntimeOverheadBytes(engine) +
        contextWindow * perTokenKvBytes(engine)

    private fun weightedRuntimeBytes(recordSize: Long, engine: NativeModelEngine): Long {
        val multiplier = when (engine) {
            // LiteRT and llama.cpp map most weights directly from the model file. The previous
            // 2.2x LiteRT multiplier counted mapped pages several times and rejected working
            // models before the native loader ever saw them.
            NativeModelEngine.LITERT_LM -> 1.18
            NativeModelEngine.LLAMA_CPP -> 1.05
            NativeModelEngine.MNN -> 1.35
        }
        return (recordSize * multiplier).toLong()
    }

    private fun fixedRuntimeOverheadBytes(engine: NativeModelEngine): Long = when (engine) {
        NativeModelEngine.LITERT_LM -> 128L * 1024 * 1024
        NativeModelEngine.LLAMA_CPP -> 256L * 1024 * 1024
        NativeModelEngine.MNN -> 256L * 1024 * 1024
    }

    private fun perTokenKvBytes(engine: NativeModelEngine): Long = when (engine) {
        NativeModelEngine.LITERT_LM -> 64L * 1024
        NativeModelEngine.LLAMA_CPP -> 80L * 1024
        NativeModelEngine.MNN -> 72L * 1024
    }
}

internal class NativeAttemptLease internal constructor(
    internal var snapshot: NativeAttempt,
    internal val persistent: Boolean = true,
) {
    internal enum class State { ACTIVE, FAILED, COMPLETED, DISCONNECTED }
    internal var state = State.ACTIVE

    /** Marks that native generation produced text. The breadcrumb intentionally stays armed. */
    fun firstTokenReceived() = Unit

    /** Disarms the crash breadcrumb only after the whole native turn completed successfully. */
    fun completed() = LocalModelNativeCrashGuard.healthy(this)

    internal fun markPhase(phase: String) = LocalModelNativeCrashGuard.phase(this, phase)
}

internal data class NativeAttempt(
    val recordId: String,
    val modelSha256: String,
    val engine: NativeModelEngine,
    val backend: String,
    val phase: String,
    val startedAt: Long,
    val runtimeId: String = "${BuildConfig.VERSION_NAME}/${BuildConfig.VERSION_CODE}/${engine.runtimeId}",
    val processId: Int = 0,
    val processName: String? = null,
    val attemptId: String? = null,
) {
    val host get() = processId to processName
    fun signature(): String = "$modelSha256|${engine.runtimeId}|$runtimeId|$backend"

    fun backendLabel(): String = when {
        backend.startsWith("npu") -> "NPU"
        backend.startsWith("gpu") -> "GPU"
        else -> "CPU"
    }

    fun toJson(): JSONObject = JSONObject()
        .put("recordId", recordId)
        .put("modelSha256", modelSha256)
        .put("engine", engine.name)
        .put("backend", backend)
        .put("phase", phase)
        .put("startedAt", startedAt)
        .put("runtimeId", runtimeId)
        .put("processId", processId)
        .put("processName", processName)
        .put("attemptId", attemptId)
}

private data class NativeFailure(
    val recordId: String,
    val modelSha256: String,
    val engine: NativeModelEngine,
    val backend: String,
    val runtimeId: String,
    val consecutiveCount: Int,
    val lastPhase: String,
    val lastCrashAt: Long,
    val lastDescription: String,
    val recordedAt: Long = lastCrashAt,
) {
    fun isWithinCooldown(now: Long): Boolean {
        if (consecutiveCount <= 0) return false
        val referenceAt = recordedAt.takeIf { it > 0L } ?: lastCrashAt
        if (referenceAt <= 0L) return true
        return (now - referenceAt) < LocalModelNativeCrashGuard.FAILURE_COOLDOWN_MS
    }

    fun matches(attempt: NativeAttempt, includeBackend: Boolean, sameNativeRuntime: Boolean = false): Boolean =
        modelSha256 == attempt.modelSha256 &&
            engine == attempt.engine &&
            (if (sameNativeRuntime) runtimeId.substringAfterLast('/') == attempt.engine.runtimeId
            else runtimeId == attempt.runtimeId) &&
            (!includeBackend || backend == attempt.backend)

    fun backendLabel(): String = when {
        backend.startsWith("npu") -> " NPU "
        backend.startsWith("gpu") -> " GPU "
        else -> " CPU "
    }

    fun toJson(): JSONObject = JSONObject()
        .put("recordId", recordId)
        .put("modelSha256", modelSha256)
        .put("engine", engine.name)
        .put("backend", backend)
        .put("runtimeId", runtimeId)
        .put("consecutiveCount", consecutiveCount)
        .put("lastPhase", lastPhase)
        .put("lastCrashAt", lastCrashAt)
        .put("lastDescription", lastDescription)
        .put("recordedAt", recordedAt)
}

private fun decodeAttempt(json: JSONObject): NativeAttempt? = runCatching {
    NativeAttempt(
        recordId = json.getString("recordId"),
        modelSha256 = json.getString("modelSha256"),
        engine = NativeModelEngine.valueOf(json.getString("engine")),
        backend = json.getString("backend"),
        phase = json.optString("phase"),
        startedAt = json.getLong("startedAt"),
        runtimeId = json.getString("runtimeId"),
        processId = json.optInt("processId", 0),
        processName = json.optString("processName").takeIf { it.isNotBlank() },
        attemptId = json.optString("attemptId").takeIf { it.isNotBlank() },
    )
}.getOrNull()

private fun decodeFailure(json: JSONObject): NativeFailure? = runCatching {
    val lastCrashAt = json.optLong("lastCrashAt")
    NativeFailure(
        recordId = json.getString("recordId"),
        modelSha256 = json.getString("modelSha256"),
        engine = NativeModelEngine.valueOf(json.getString("engine")),
        backend = json.getString("backend"),
        runtimeId = json.getString("runtimeId"),
        consecutiveCount = json.optInt("consecutiveCount"),
        lastPhase = json.optString("lastPhase"),
        lastCrashAt = lastCrashAt,
        lastDescription = json.optString("lastDescription"),
        recordedAt = if (json.has("recordedAt")) json.optLong("recordedAt") else lastCrashAt,
    )
}.getOrNull()
