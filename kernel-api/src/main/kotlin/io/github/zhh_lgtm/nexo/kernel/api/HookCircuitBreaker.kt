package io.github.zhh_lgtm.nexo.kernel.api

import java.util.EnumMap

enum class HookFailureDecision {
    RECORDED,
    TRIPPED_NOW,
    ALREADY_OPEN,
}

data class HookBreakerSnapshot(
    val moduleId: HookModuleId,
    val isOpen: Boolean = false,
    val consecutiveFailures: Int = 0,
    val totalFailures: Int = 0,
    val lastErrorType: String = "",
    val trippedAtMs: Long = 0L,
    val resetGeneration: Long = 0L,
)

/**
 * Pure-Kotlin per-module 2-strike consecutive error circuit breaker.
 *
 * - First hook exception records consecutiveFailures=1 and keeps module closed.
 * - Clean hook completion resets consecutiveFailures to 0.
 * - Second consecutive hook exception opens the circuit (`CIRCUIT_OPEN`), causing
 *   all subsequent invocations to passthrough immediately without crashing target processes.
 * - Incrementing `resetGeneration` from the UI automatically closes the circuit and
 *   resets the consecutive failure streak without requiring any reboot.
 */
class HookCircuitBreaker(
    private val maxConsecutiveFailures: Int = DEFAULT_MAX_CONSECUTIVE_FAILURES,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    init {
        require(maxConsecutiveFailures > 0) { "maxConsecutiveFailures must be positive" }
    }

    private data class Entry(
        var isOpen: Boolean = false,
        var consecutiveFailures: Int = 0,
        var totalFailures: Int = 0,
        var lastErrorType: String = "",
        var trippedAtMs: Long = 0L,
        var resetGeneration: Long = 0L,
    )

    private val lock = Any()
    private val entries = EnumMap<HookModuleId, Entry>(HookModuleId::class.java)

    fun isBypassed(moduleId: HookModuleId, currentResetGeneration: Long = 0L): Boolean = synchronized(lock) {
        val entry = entryLocked(moduleId)
        reconcileGenerationLocked(entry, currentResetGeneration)
        entry.isOpen
    }

    fun recordSuccess(moduleId: HookModuleId, currentResetGeneration: Long = 0L) {
        synchronized(lock) {
            val entry = entryLocked(moduleId)
            reconcileGenerationLocked(entry, currentResetGeneration)
            if (!entry.isOpen) {
                entry.consecutiveFailures = 0
            }
        }
    }

    fun recordFailure(
        moduleId: HookModuleId,
        errorType: String,
        currentResetGeneration: Long = 0L,
    ): HookFailureDecision = synchronized(lock) {
        val entry = entryLocked(moduleId)
        reconcileGenerationLocked(entry, currentResetGeneration)
        if (entry.isOpen) {
            return@synchronized HookFailureDecision.ALREADY_OPEN
        }
        entry.consecutiveFailures += 1
        entry.totalFailures += 1
        entry.lastErrorType = sanitizeErrorType(errorType)
        if (entry.consecutiveFailures >= maxConsecutiveFailures) {
            entry.isOpen = true
            entry.trippedAtMs = clockMs()
            HookFailureDecision.TRIPPED_NOW
        } else {
            HookFailureDecision.RECORDED
        }
    }

    fun snapshot(moduleId: HookModuleId, currentResetGeneration: Long = 0L): HookBreakerSnapshot = synchronized(lock) {
        val entry = entryLocked(moduleId)
        reconcileGenerationLocked(entry, currentResetGeneration)
        HookBreakerSnapshot(
            moduleId = moduleId,
            isOpen = entry.isOpen,
            consecutiveFailures = entry.consecutiveFailures,
            totalFailures = entry.totalFailures,
            lastErrorType = entry.lastErrorType,
            trippedAtMs = entry.trippedAtMs,
            resetGeneration = entry.resetGeneration,
        )
    }

    fun reset(moduleId: HookModuleId, newResetGeneration: Long = 0L) {
        synchronized(lock) {
            val entry = entryLocked(moduleId)
            entry.isOpen = false
            entry.consecutiveFailures = 0
            entry.lastErrorType = ""
            entry.trippedAtMs = 0L
            if (newResetGeneration >= entry.resetGeneration) {
                entry.resetGeneration = newResetGeneration
            }
        }
    }

    fun resetAll() {
        synchronized(lock) {
            entries.clear()
        }
    }

    private fun entryLocked(moduleId: HookModuleId): Entry =
        entries.getOrPut(moduleId) { Entry() }

    private fun reconcileGenerationLocked(entry: Entry, currentResetGeneration: Long) {
        if (currentResetGeneration > entry.resetGeneration) {
            entry.isOpen = false
            entry.consecutiveFailures = 0
            entry.lastErrorType = ""
            entry.trippedAtMs = 0L
            entry.resetGeneration = currentResetGeneration
        }
    }

    companion object {
        const val DEFAULT_MAX_CONSECUTIVE_FAILURES = 2
        const val MAX_ERROR_TYPE_LENGTH = 64

        fun sanitizeErrorType(raw: String?): String {
            val cleaned = raw.orEmpty()
                .trim()
                .replace(Regex("""[^A-Za-z0-9._$-]"""), "_")
            return cleaned.take(MAX_ERROR_TYPE_LENGTH).ifEmpty { "UnknownError" }
        }
    }
}
