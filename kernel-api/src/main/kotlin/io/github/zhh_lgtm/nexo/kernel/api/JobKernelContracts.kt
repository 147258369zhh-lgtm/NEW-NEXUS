package io.github.zhh_lgtm.nexo.kernel.api

/**
 * Execution domains backed by Nexo's shared durable [JobKernelStore].
 */
enum class JobDomain(val wireValue: String) {
    SCHEDULED_TASK("scheduled_task"),
    MEETING_TURN("meeting_turn"),
    MEETING_WORKFLOW_STAGE("meeting_workflow_stage"),
    SUBAGENT_TASK("subagent_task"),
    ;

    companion object {
        fun fromWireValue(value: String?): JobDomain? {
            val normalized = value?.trim()?.lowercase().orEmpty()
            if (normalized.isEmpty()) return null
            return entries.firstOrNull {
                it.wireValue == normalized || it.name.equals(normalized, ignoreCase = true)
            }
        }
    }
}

/**
 * Wakeup tier ladder used when scheduling screen-off background task execution.
 */
enum class JobWakeupTier(
    val wireValue: String,
    val priorityOrder: Int,
) {
    TIER_1_ROOT_PRIVILEGED("tier_1_root_privileged", 1),
    TIER_2_HOOK_KEEPALIVE("tier_2_hook_keepalive", 2),
    TIER_3_EXACT_ALARM("tier_3_exact_alarm", 3),
    TIER_4_WORKMANAGER_FALLBACK("tier_4_workmanager_fallback", 4),
    ;

    companion object {
        fun fromWireValue(value: String?): JobWakeupTier? {
            val normalized = value?.trim()?.lowercase().orEmpty()
            if (normalized.isEmpty()) return null
            return entries.firstOrNull {
                it.wireValue == normalized || it.name.equals(normalized, ignoreCase = true)
            }
        }
    }
}

/**
 * Durable CAS lifecycle states for jobs across Tasks, Meeting Room, and Specialist Subagents.
 *
 * Terminal states ([SUCCEEDED], [FAILED], [CANCELED], [INTERRUPTED]) never transition further:
 * power-loss recovery marks unconfirmed work [INTERRUPTED] rather than replaying side effects.
 */
enum class JobState(val wireValue: String) {
    QUEUED("queued"),
    LEASED("leased"),
    RUNNING("running"),
    WAITING("waiting"),
    SUCCEEDED("succeeded"),
    FAILED("failed"),
    CANCELED("canceled"),
    INTERRUPTED("interrupted"),
    ;

    val isTerminal: Boolean
        get() = this == SUCCEEDED || this == FAILED || this == CANCELED || this == INTERRUPTED

    val isActiveExecution: Boolean
        get() = this == LEASED || this == RUNNING

    fun canTransitionTo(target: JobState): Boolean = target in allowedTransitions(this)

    companion object {
        private fun allowedTransitions(state: JobState): Set<JobState> = when (state) {
            QUEUED -> setOf(LEASED, RUNNING, WAITING, CANCELED, FAILED)
            LEASED -> setOf(RUNNING, WAITING, QUEUED, SUCCEEDED, FAILED, CANCELED, INTERRUPTED)
            RUNNING -> setOf(WAITING, SUCCEEDED, FAILED, CANCELED, INTERRUPTED)
            WAITING -> setOf(QUEUED, LEASED, RUNNING, SUCCEEDED, FAILED, CANCELED, INTERRUPTED)
            SUCCEEDED, FAILED, CANCELED, INTERRUPTED -> emptySet()
        }

        fun fromWireValue(value: String?): JobState? {
            val normalized = value?.trim()?.lowercase().orEmpty()
            if (normalized.isEmpty()) return null
            return entries.firstOrNull {
                it.wireValue == normalized || it.name.equals(normalized, ignoreCase = true)
            }
        }
    }
}

data class JobRecord(
    val id: String,
    val domain: JobDomain,
    val subjectId: String,
    val parentJobId: String? = null,
    val idempotencyKey: String? = null,
    val state: JobState = JobState.QUEUED,
    val ownerId: String? = null,
    val attempt: Int = 1,
    val wakeupTier: JobWakeupTier? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val metadataJson: String = "{}",
    val createdAtMs: Long,
    val startedAtMs: Long? = null,
    val finishedAtMs: Long? = null,
    val updatedAtMs: Long = createdAtMs,
) {
    init {
        require(id.isNotBlank()) { "JobRecord id must not be blank" }
        require(subjectId.isNotBlank()) { "JobRecord subjectId must not be blank" }
        require(parentJobId != id) { "JobRecord cannot be its own parent: $id" }
        require(attempt >= 1) { "JobRecord attempt must be >= 1" }
        require(createdAtMs >= 0L) { "JobRecord createdAtMs must be non-negative" }
        require(updatedAtMs >= 0L) { "JobRecord updatedAtMs must be non-negative" }
    }
}

data class JobLease(
    val jobId: String,
    val ownerId: String,
    val acquiredAtMs: Long,
    val heartbeatAtMs: Long,
    val expiresAtMs: Long,
) {
    init {
        require(jobId.isNotBlank()) { "JobLease jobId must not be blank" }
        require(ownerId.isNotBlank()) { "JobLease ownerId must not be blank" }
        require(acquiredAtMs >= 0L) { "JobLease acquiredAtMs must be non-negative" }
        require(heartbeatAtMs >= 0L) { "JobLease heartbeatAtMs must be non-negative" }
        require(expiresAtMs >= acquiredAtMs) { "JobLease expiresAtMs must be >= acquiredAtMs" }
    }

    fun isExpiredAt(nowMs: Long): Boolean = nowMs >= expiresAtMs
}

data class JobEvent(
    val id: Long = 0L,
    val jobId: String,
    val eventType: String,
    val payloadJson: String = "{}",
    val createdAtMs: Long,
) {
    init {
        require(jobId.isNotBlank()) { "JobEvent jobId must not be blank" }
        require(eventType.isNotBlank()) { "JobEvent eventType must not be blank" }
        require(createdAtMs >= 0L) { "JobEvent createdAtMs must be non-negative" }
    }
}

data class JobRecoveryReport(
    val recoveredJobIds: List<String>,
    val recoveredByDomain: Map<JobDomain, Int> = emptyMap(),
    val checkedAtMs: Long,
) {
    val recoveredCount: Int get() = recoveredJobIds.size
}

data class JobCancelReport(
    val rootJobId: String,
    val canceledJobIds: List<String>,
    val alreadyTerminalIds: List<String> = emptyList(),
    val canceledAtMs: Long,
) {
    val totalCanceled: Int get() = canceledJobIds.size
}

/**
 * Pure-Kotlin storage contract for Nexo's shared JobKernel.
 */
interface JobKernelStore {
    suspend fun enqueue(record: JobRecord): Boolean

    suspend fun get(jobId: String): JobRecord?

    suspend fun childrenOf(parentJobId: String): List<JobRecord>

    suspend fun listByDomainAndSubject(
        domain: JobDomain,
        subjectId: String,
        activeOnly: Boolean = false,
    ): List<JobRecord>

    suspend fun acquireLease(
        jobId: String,
        ownerId: String,
        nowMs: Long,
        leaseDurationMs: Long,
    ): JobLease?

    suspend fun renewLease(
        jobId: String,
        ownerId: String,
        nowMs: Long,
        leaseDurationMs: Long,
    ): Boolean

    suspend fun releaseLease(jobId: String, ownerId: String): Boolean

    suspend fun getLease(jobId: String): JobLease?

    suspend fun transitionState(
        jobId: String,
        expectedState: JobState,
        nextState: JobState,
        ownerId: String? = null,
        nowMs: Long,
        errorCode: String? = null,
        errorMessage: String? = null,
    ): Boolean

    suspend fun cancelTree(
        rootJobId: String,
        reason: String = "canceled",
        nowMs: Long,
    ): JobCancelReport

    suspend fun recoverStaleLeases(
        nowMs: Long,
        domain: JobDomain? = null,
        activeOwnerId: String? = null,
    ): JobRecoveryReport

    suspend fun appendEvent(
        jobId: String,
        eventType: String,
        payloadJson: String = "{}",
        nowMs: Long,
    )

    suspend fun eventsFor(jobId: String): List<JobEvent>
}
