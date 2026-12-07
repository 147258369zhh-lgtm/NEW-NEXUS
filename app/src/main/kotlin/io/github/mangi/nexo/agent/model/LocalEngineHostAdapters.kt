package io.github.mangi.nexo.agent.model

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Process
import androidx.annotation.VisibleForTesting
import io.github.mangi.nexo.agent.voice.LocalSpeechRuntime
import io.github.mangi.nexo.data.datastore.SettingsDataStore
import io.github.mangi.nexo.data.repository.LocalModelFormat
import io.github.mangi.nexo.data.repository.LocalModelRepository
import io.github.mangi.nexo.data.repository.LocalModelRuntimeSnapshot
import io.github.mangi.nexo.data.repository.LocalModelRuntimeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Guarded same-UID worker process reaper. Refuses to kill the current process (`myPid`) or
 * invalid PIDs (`<= 0`).
 */
internal object LocalHostProcessReaper {
    fun shouldReap(pid: Int, myPid: Int): Boolean = pid > 0 && pid != myPid

    fun reap(
        pid: Int,
        myPid: Int = Process.myPid(),
        kill: (Int) -> Unit = Process::killProcess,
    ): Boolean {
        if (!shouldReap(pid, myPid)) return false
        runCatching { kill(pid) }
        return true
    }
}

internal data class LocalEngineHostDescriptor(
    val kind: LocalEngineKind,
    val processName: String,
    val slotClass: LocalEngineSlotClass,
    val providerId: String?,
    val clientId: String?,
)

private fun estimateModelRamBytes(recordId: String?): Long {
    val sizeBytes = recordId?.let(LocalModelRepository::record)?.sizeBytes ?: return 0L
    return (sizeBytes.coerceAtLeast(0L) * 13L) / 10L
}

private fun LocalModelRuntimeSnapshot.toEngineStatus(
    kind: LocalEngineKind,
    hostPid: Int?,
    idleTimeoutMs: Long,
): LocalEngineStatus = LocalEngineStatus(
    kind = kind,
    phase = when (state) {
        LocalModelRuntimeState.STOPPED -> LocalEnginePhase.STOPPED
        LocalModelRuntimeState.STARTING -> LocalEnginePhase.STARTING
        LocalModelRuntimeState.READY -> LocalEnginePhase.READY
        LocalModelRuntimeState.GENERATING -> LocalEnginePhase.BUSY
        LocalModelRuntimeState.FAILED -> LocalEnginePhase.FAILED
    },
    recordId = recordId,
    hostPid = hostPid,
    estimatedRamBytes = if (state == LocalModelRuntimeState.STOPPED) 0L else estimateModelRamBytes(recordId),
    lastActivityAtMs = System.currentTimeMillis(),
    idleTimeoutMs = idleTimeoutMs,
    message = message.takeIf(String::isNotBlank),
)

internal class LiteRtLocalEngineHost : LocalEngineHost {
    override val kind: LocalEngineKind = LocalEngineKind.LITERT_TEXT
    private val mutableStatus = MutableStateFlow(LocalEngineStatus(kind))
    override val status: StateFlow<LocalEngineStatus> = mutableStatus.asStateFlow()

    override fun activeRecordId(): String? = LiteRtLmRuntimeManager.activeRecordId()
    override fun activeHostPid(): Int? = LiteRtLmRuntimeManager.activeHostPid()
    override fun isBusy(): Boolean = LiteRtLmRuntimeManager.isBusy()
    override fun idleTimeoutMs(): Long = LiteRtLmRuntimeManager.idleTimeoutMs()
    override fun estimatedRamBytes(recordId: String?): Long = estimateModelRamBytes(recordId)

    override suspend fun warmUp(recordId: String, launchKind: NativeLaunchKind): LocalEngineStatus {
        val snapshot = LiteRtLmRuntimeManager.warmUp(recordId, launchKind)
        return snapshot.toEngineStatus(kind, activeHostPid(), idleTimeoutMs()).also {
            mutableStatus.value = it
        }
    }

    override suspend fun stop(recordId: String?) {
        LiteRtLmRuntimeManager.stop(recordId)
        if (activeRecordId() == null) {
            mutableStatus.value = LocalEngineStatus(kind, phase = LocalEnginePhase.STOPPED)
        }
    }

    override suspend fun releaseForMemory(critical: Boolean) {
        if (critical || !isBusy()) {
            LiteRtLmRuntimeManager.stop(null)
            if (activeRecordId() == null) {
                mutableStatus.value = LocalEngineStatus(
                    kind = kind,
                    phase = LocalEnginePhase.STOPPED,
                    message = "系统内存不足，已释放本地模型",
                )
            }
        }
    }
}

internal class GgufLocalEngineHost : LocalEngineHost {
    override val kind: LocalEngineKind = LocalEngineKind.GGUF_TEXT
    private val mutableStatus = MutableStateFlow(LocalEngineStatus(kind))
    override val status: StateFlow<LocalEngineStatus> = mutableStatus.asStateFlow()

    override fun activeRecordId(): String? = LlamaCppRuntimeManager.activeRecordId()
    override fun activeHostPid(): Int? = LlamaCppRuntimeManager.activeHostPid()
    override fun isBusy(): Boolean = LlamaCppRuntimeManager.isBusy()
    override fun idleTimeoutMs(): Long = LlamaCppRuntimeManager.idleTimeoutMs()
    override fun estimatedRamBytes(recordId: String?): Long = estimateModelRamBytes(recordId)

    override suspend fun warmUp(recordId: String, launchKind: NativeLaunchKind): LocalEngineStatus {
        val snapshot = LlamaCppRuntimeManager.warmUp(recordId, launchKind)
        return snapshot.toEngineStatus(kind, activeHostPid(), idleTimeoutMs()).also {
            mutableStatus.value = it
        }
    }

    override suspend fun stop(recordId: String?) {
        LlamaCppRuntimeManager.stop(recordId)
        if (activeRecordId() == null) {
            mutableStatus.value = LocalEngineStatus(kind, phase = LocalEnginePhase.STOPPED)
        }
    }

    override suspend fun releaseForMemory(critical: Boolean) {
        if (critical || !isBusy()) {
            LlamaCppRuntimeManager.stop(null)
            if (activeRecordId() == null) {
                mutableStatus.value = LocalEngineStatus(
                    kind = kind,
                    phase = LocalEnginePhase.STOPPED,
                    message = "系统内存不足，已释放本地模型",
                )
            }
        }
    }
}

internal class MnnLocalEngineHost : LocalEngineHost {
    override val kind: LocalEngineKind = LocalEngineKind.MNN_TEXT
    private val mutableStatus = MutableStateFlow(LocalEngineStatus(kind))
    override val status: StateFlow<LocalEngineStatus> = mutableStatus.asStateFlow()

    override fun activeRecordId(): String? = MnnRuntimeManager.activeRecordId()
    override fun activeHostPid(): Int? = MnnRuntimeManager.activeHostPid()
    override fun isBusy(): Boolean = MnnRuntimeManager.isBusy()
    override fun idleTimeoutMs(): Long = MnnRuntimeManager.idleTimeoutMs()
    override fun estimatedRamBytes(recordId: String?): Long = estimateModelRamBytes(recordId)

    override suspend fun warmUp(recordId: String, launchKind: NativeLaunchKind): LocalEngineStatus {
        val snapshot = MnnRuntimeManager.warmUp(recordId, launchKind)
        return snapshot.toEngineStatus(kind, activeHostPid(), idleTimeoutMs()).also {
            mutableStatus.value = it
        }
    }

    override suspend fun stop(recordId: String?) {
        MnnRuntimeManager.stop(recordId)
        if (activeRecordId() == null) {
            mutableStatus.value = LocalEngineStatus(kind, phase = LocalEnginePhase.STOPPED)
        }
    }

    override suspend fun releaseForMemory(critical: Boolean) {
        if (critical || !isBusy()) {
            MnnRuntimeManager.stop(null)
            if (activeRecordId() == null) {
                mutableStatus.value = LocalEngineStatus(
                    kind = kind,
                    phase = LocalEnginePhase.STOPPED,
                    message = "系统内存不足，已释放 MNN 本地模型",
                )
            }
        }
    }
}

internal class EmbeddingLocalEngineHost : LocalEngineHost {
    override val kind: LocalEngineKind = LocalEngineKind.EMBEDDING
    private val mutableStatus = MutableStateFlow(LocalEngineStatus(kind))
    override val status: StateFlow<LocalEngineStatus> = mutableStatus.asStateFlow()

    override fun activeRecordId(): String? = LocalEmbeddingRuntime.activeRecordId()
    override fun activeHostPid(): Int? = LocalEmbeddingRuntime.activeHostPid()
    override fun isBusy(): Boolean = LocalEmbeddingRuntime.isBusy()
    override fun idleTimeoutMs(): Long = LocalEmbeddingRuntime.idleTimeoutMs()
    override fun estimatedRamBytes(recordId: String?): Long = estimateModelRamBytes(recordId)

    override suspend fun warmUp(recordId: String, launchKind: NativeLaunchKind): LocalEngineStatus {
        val context = NexoLocalEngines.boundContext()
            ?: runCatching { SettingsDataStore.applicationContext() }.getOrNull()
            ?: throw IllegalStateException("本地向量运行时尚未绑定上下文")
        val record = LocalEmbeddingRuntime.resolveRecord(recordId)
            ?: LocalModelRepository.record(recordId)
            ?: throw IllegalArgumentException("本地向量模型记录不存在")
        LocalEmbeddingRuntime.warmUpDirect(context, record, launchKind)
        val snap = LocalEmbeddingRuntime.state.value
        return LocalEngineStatus(
            kind = kind,
            phase = when (snap.phase) {
                LocalEmbeddingRuntimePhase.STOPPED -> LocalEnginePhase.STOPPED
                LocalEmbeddingRuntimePhase.STARTING -> LocalEnginePhase.STARTING
                LocalEmbeddingRuntimePhase.READY -> LocalEnginePhase.READY
                LocalEmbeddingRuntimePhase.GENERATING -> LocalEnginePhase.BUSY
                LocalEmbeddingRuntimePhase.STOPPING -> LocalEnginePhase.STOPPING
                LocalEmbeddingRuntimePhase.FAILED -> LocalEnginePhase.FAILED
            },
            recordId = snap.recordId ?: recordId,
            hostPid = activeHostPid(),
            estimatedRamBytes = estimateModelRamBytes(recordId),
            lastActivityAtMs = System.currentTimeMillis(),
            idleTimeoutMs = idleTimeoutMs(),
            message = snap.message,
        ).also { mutableStatus.value = it }
    }

    override suspend fun stop(recordId: String?) {
        val target = recordId ?: activeRecordId()
        if (target != null) {
            LocalEmbeddingRuntime.stopDirect(target)
        } else {
            LocalEmbeddingRuntime.releaseCached()
        }
        if (activeRecordId() == null) {
            mutableStatus.value = LocalEngineStatus(kind, phase = LocalEnginePhase.STOPPED)
        }
    }

    override suspend fun releaseForMemory(critical: Boolean) {
        stop(activeRecordId())
    }
}

/**
 * Android host singleton wiring the 4 isolated engine adapters (`:litert`, `:gguf`, `:mnn`, `:embedding`)
 * into a single [LocalEngineSlotArbiter]. Lazy: instantiating the arbiter spawns 0 processes.
 */
internal object NexoLocalEngines {
    private const val LOW_MEMORY_MIN_AVAIL_BYTES = 1_024L * 1024L * 1024L
    private const val LOW_MEMORY_RATIO_PERCENT = 12L
    private const val TIGHT_MEMORY_THRESHOLD_BYTES = 1_500L * 1024L * 1024L
    private const val TIGHT_MEMORY_RATIO_PERCENT = 15L

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var testOverride: LocalEngineSlotArbiter? = null

    private val defaultHosts: Map<LocalEngineKind, LocalEngineHost> by lazy {
        mapOf(
            LocalEngineKind.LITERT_TEXT to LiteRtLocalEngineHost(),
            LocalEngineKind.GGUF_TEXT to GgufLocalEngineHost(),
            LocalEngineKind.MNN_TEXT to MnnLocalEngineHost(),
            LocalEngineKind.EMBEDDING to EmbeddingLocalEngineHost(),
        )
    }

    private val defaultScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val defaultArbiter: LocalEngineSlotArbiter by lazy {
        LocalEngineSlotArbiter(
            hosts = defaultHosts,
            scope = defaultScope,
            isTightMemory = { isTightMemory(appContext) },
            isLowMemory = { isLowMemory(appContext) },
            processReaper = { pid -> LocalHostProcessReaper.reap(pid) },
            onVoiceEvict = { level, includeExclusive ->
                val speechLevel = mapVoiceReliefTrimLevel(level, includeExclusive)
                LocalSpeechRuntime.releaseForMemory(speechLevel)
            },
        )
    }

    internal fun mapVoiceReliefTrimLevel(level: Int, includeExclusive: Boolean): Int = when {
        includeExclusive -> ComponentCallbacks2.TRIM_MEMORY_COMPLETE
        level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
        else -> level
    }

    val arbiter: LocalEngineSlotArbiter
        get() = testOverride ?: defaultArbiter

    val state: StateFlow<LocalEngineArbiterState>
        get() = arbiter.state

    fun activeHostPid(kind: LocalEngineKind, recordId: String? = null): Int? =
        arbiter.activeHostPid(kind, recordId)
            ?: defaultHosts[kind]?.takeIf { recordId == null || it.activeRecordId() == recordId }?.activeHostPid()

    fun bindContext(context: Context) {
        appContext = context.applicationContext
    }

    internal fun boundContext(): Context? = appContext

    fun hostDescriptors(): Map<LocalEngineKind, LocalEngineHostDescriptor> =
        LocalEngineKind.entries.associateWith { kind ->
            LocalEngineHostDescriptor(
                kind = kind,
                processName = kind.processName,
                slotClass = kind.slotClass,
                providerId = kind.providerId,
                clientId = kind.clientId,
            )
        }

    fun textEngineKindFor(format: LocalModelFormat): LocalEngineKind? =
        LocalEngineKind.fromFormat(format, isEmbedding = false)

    internal fun isLowMemoryInfo(
        lowMemory: Boolean,
        availMem: Long,
        totalMem: Long,
        threshold: Long = 0L,
    ): Boolean {
        if (lowMemory) return true
        if (availMem <= 0L) return false
        if (threshold > 0L && availMem <= threshold * 2L) return true
        if (availMem < LOW_MEMORY_MIN_AVAIL_BYTES) return true
        if (totalMem > 0L && availMem * 100L < totalMem * LOW_MEMORY_RATIO_PERCENT) return true
        return false
    }

    internal fun isTightMemoryInfo(
        lowMemory: Boolean,
        availMem: Long,
        totalMem: Long,
        threshold: Long = 0L,
    ): Boolean {
        if (isLowMemoryInfo(lowMemory, availMem, totalMem, threshold)) return true
        if (availMem <= 0L) return false
        if (availMem < TIGHT_MEMORY_THRESHOLD_BYTES) return true
        if (totalMem > 0L && availMem * 100L < totalMem * TIGHT_MEMORY_RATIO_PERCENT) return true
        return false
    }

    fun isLowMemory(context: Context?): Boolean {
        val app = context ?: return false
        val info = ActivityManager.MemoryInfo()
        app.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info)
        return isLowMemoryInfo(info.lowMemory, info.availMem, info.totalMem, info.threshold)
    }

    fun isTightMemory(context: Context?): Boolean {
        val app = context ?: return false
        val info = ActivityManager.MemoryInfo()
        app.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info)
        return isTightMemoryInfo(info.lowMemory, info.availMem, info.totalMem, info.threshold)
    }

    @VisibleForTesting
    internal fun overrideForTesting(arbiter: LocalEngineSlotArbiter) {
        testOverride = arbiter
    }

    @VisibleForTesting
    internal fun resetForTesting() {
        testOverride = null
    }
}
