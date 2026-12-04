package io.github.mangi.nexo.agent.terminal

import android.content.Context
import io.github.mangi.nexo.data.datastore.SettingsDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class LinuxExecutionSelection(val distribution: LinuxDistribution, val backend: LinuxExecutionBackend)

/** Linux 发行版选择的单一持久化入口。 */
internal object LinuxEnvironmentSettingsRepository {
    private val selectionMutex = Mutex()
    @Volatile
    private var cachedSelection: LinuxDistribution? = null
    private val cachedBackends = java.util.concurrent.ConcurrentHashMap<LinuxDistribution, LinuxExecutionBackend>()

    fun backend(context: Context, distribution: LinuxDistribution): LinuxExecutionBackend =
        cachedBackends[distribution] ?: defaultBackend(context, distribution)

    fun backendFlow(context: Context, distribution: LinuxDistribution): Flow<LinuxExecutionBackend> =
        SettingsDataStore.linuxBackendFlow(distribution.wireName).map { value ->
            LinuxExecutionBackend.entries.firstOrNull { it.wireName == value }
                ?.also { cachedBackends[distribution] = it }
                ?: defaultBackend(context, distribution)
        }

    suspend fun selectBackend(distribution: LinuxDistribution, backend: LinuxExecutionBackend) = selectionMutex.withLock {
        SettingsDataStore.setLinuxBackend(distribution.wireName, backend.wireName)
        cachedBackends[distribution] = backend
    }

    private fun defaultBackend(context: Context, distribution: LinuxDistribution): LinuxExecutionBackend = resolveBackend(
        legacyReady = LinuxEnvironmentPaths.rootfsReady(LinuxEnvironmentPaths.legacyRootfsDir(context, distribution).absolutePath),
        prootReady = LinuxEnvironmentPaths.rootfsReady(LinuxEnvironmentPaths.rootfsDir(context, distribution, LinuxExecutionBackend.PROOT).absolutePath),
        rootAvailable = TerminalRuntime.rootAvailable,
    )

    internal fun resolveBackend(legacyReady: Boolean, prootReady: Boolean, rootAvailable: Boolean): LinuxExecutionBackend = when {
        legacyReady -> LinuxExecutionBackend.CHROOT
        prootReady -> LinuxExecutionBackend.PROOT
        rootAvailable -> LinuxExecutionBackend.CHROOT
        else -> LinuxExecutionBackend.PROOT
    }

    fun selectedFlow(context: Context): Flow<LinuxDistribution> =
        SettingsDataStore.linuxDistributionFlow()
            .map { persisted ->
                decode(persisted) ?: defaultSelection(context.applicationContext)
            }
            .onEach { cachedSelection = it }

    fun current(context: Context): LinuxDistribution =
        cachedSelection ?: defaultSelection(context.applicationContext)

    suspend fun initialize(context: Context) = selectionMutex.withLock {
        LinuxDistribution.entries.forEach { distribution ->
            val value = SettingsDataStore.linuxBackendFlow(distribution.wireName).first()
            val selected = LinuxExecutionBackend.entries.firstOrNull { it.wireName == value }
            if (selected != null) cachedBackends[distribution] = selected else cachedBackends.remove(distribution)
        }
        cachedSelection = selectedFlow(context.applicationContext).first()
    }

    /** First runs must read persisted settings rather than freeze the startup fallback. */
    suspend fun executionSelection(context: Context): LinuxExecutionSelection = selectionMutex.withLock {
        val distribution = decode(SettingsDataStore.linuxDistributionFlow().first()) ?: defaultSelection(context.applicationContext)
        val value = SettingsDataStore.linuxBackendFlow(distribution.wireName).first()
        val selected = LinuxExecutionBackend.entries.firstOrNull { it.wireName == value } ?: defaultBackend(context, distribution)
        val prootReady = LinuxEnvironmentPaths.rootfsReady(
            LinuxEnvironmentPaths.rootfsDir(context.applicationContext, distribution, LinuxExecutionBackend.PROOT).absolutePath,
        )
        val backend = if (selected == LinuxExecutionBackend.CHROOT && !TerminalRuntime.rootAvailable && prootReady) {
            LinuxExecutionBackend.PROOT
        } else {
            selected
        }
        cachedBackends[distribution] = backend
        cachedSelection = distribution
        LinuxExecutionSelection(distribution, backend)
    }

    suspend fun select(distribution: LinuxDistribution) = selectionMutex.withLock {
        SettingsDataStore.setLinuxDistribution(distribution.wireName)
        cachedSelection = distribution
    }

    private fun decode(value: String?): LinuxDistribution? =
        LinuxDistribution.entries.firstOrNull { distribution -> distribution.wireName == value }

    private fun defaultSelection(context: Context): LinuxDistribution {
        val alpineReady = LinuxEnvironmentPaths.rootfsReady(
            LinuxEnvironmentPaths.rootfsDir(context, LinuxDistribution.ALPINE).absolutePath,
        )
        val debianReady = LinuxEnvironmentPaths.rootfsReady(
            LinuxEnvironmentPaths.rootfsDir(context, LinuxDistribution.DEBIAN).absolutePath,
        )
        return if (alpineReady && !debianReady) LinuxDistribution.ALPINE else LinuxDistribution.DEBIAN
    }
}
