package io.github.mangi.nexo

import io.github.mangi.nexo.agent.voice.SpeechOssUpload
import io.github.mangi.nexo.agent.voice.LocalSpeechRuntime
import android.app.Application
import androidx.core.os.trace
import android.content.ComponentCallbacks2
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import io.github.mangi.nexo.appBrowserSessions
import io.github.mangi.nexo.agent.packages.PackageWidgetActivityHost
import io.github.mangi.nexo.agent.device.RootAccess
import io.github.mangi.nexo.agent.accessibility.RootAccessibilityRecovery
import io.github.mangi.nexo.agent.terminal.TerminalRuntime
import io.github.mangi.nexo.config.Prefs
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.StartupFirstFrame
import io.github.mangi.nexo.core.safeLogType
import io.github.mangi.nexo.data.datastore.SettingsDataStore
import io.github.mangi.nexo.fork.conversations.ConversationArchiveScheduler
import io.github.mangi.nexo.fork.conversations.ConversationExtensionRepository
import io.github.mangi.nexo.fork.meeting.MeetingRepository
import io.github.mangi.nexo.fork.tasks.AgentTaskWorkScheduler
import io.github.mangi.nexo.data.repository.AgentMemoryRepository
import io.github.mangi.nexo.data.repository.AppearanceSettingsRepository
import io.github.mangi.nexo.data.repository.NexoFullBackupArchive
import io.github.mangi.nexo.data.repository.McpServerRepository
import io.github.mangi.nexo.agent.terminal.LinuxEnvironmentSettingsRepository
import io.github.mangi.nexo.data.repository.ProviderRepository
import io.github.mangi.nexo.data.repository.RuntimeConfigRepository
import io.github.mangi.nexo.agent.runtime.AgentRunMetricsStore
import io.github.mangi.nexo.agent.model.LiteRtLmRuntimeManager
import io.github.mangi.nexo.agent.model.LlamaCppRuntimeManager
import io.github.mangi.nexo.agent.model.MnnRuntimeManager
import io.github.mangi.nexo.agent.model.LocalModelStartupCoordinator
import io.github.mangi.nexo.ui.app.PredictiveBackController
import io.github.mangi.nexo.ui.app.EnhancementSettingsHistory
import io.github.mangi.nexo.ui.widget.PackageWidgetActivity
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 模块 UI 进程的 Application。
 *
 * 在进程启动时注册 [XposedServiceHelper] 监听器，框架会通过 XposedProvider 推送 binder，
 * 随后 UI 即可拿到 [XposedService] 写入 RemotePreferences，跨进程同步到各 hook 进程。
 *
 * UI 侧通过 [XposedService] 写入 RemotePreferences。
 */
class NexoApp : Application(), XposedServiceHelper.OnServiceListener, androidx.work.Configuration.Provider, PackageWidgetActivityHost {

    override fun packageWidgetActivityIntent(): Intent = Intent(this, PackageWidgetActivity::class.java)

    override val workManagerConfiguration: androidx.work.Configuration
        get() = androidx.work.Configuration.Builder()
            .build()

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val servicePreferencesMutex = Mutex()

    interface ServiceStateListener {
        fun onServiceStateChanged(service: XposedService?)
    }

    override fun onCreate() {
        super.onCreate()
        trace("Nexo/application initialization") { initializeProcess() }
    }

    private fun initializeProcess() {
        if (!android.os.Process.isApplicationUid(android.os.Process.myUid())) return
        if (AppProcessPolicy.isPluginLoginProcess(Application.getProcessName(), packageName)) {
            // Must precede CookieManager, WebStorage, or any WebView initialization.
            android.webkit.WebView.setDataDirectorySuffix("nexo_plugin_login")
            return
        }
        io.github.mangi.nexo.agent.accessibility.AgentAccessibilityBridge.initHostContext(this)
        if (AppProcessPolicy.isLightweightIsolatedProcess(Application.getProcessName(), packageName)) return
        io.github.mangi.nexo.core.RuntimeThemeHost.install { appearance, content ->
            io.github.mangi.nexo.ui.app.AgentAppTheme(appearance, applyInterfaceScale = false, content = content)
        }
        io.github.mangi.nexo.agent.runtime.RuntimeOverlayViewFactory.install(
            io.github.mangi.nexo.ui.app.ComposeRuntimeOverlayViewFactory,
        )
        io.github.mangi.nexo.agent.voice.AssistantOverlayViewFactory.install(
            io.github.mangi.nexo.ui.voice.assistant.ComposeAssistantOverlayViewFactory,
        )
        val fullRuntime = AppProcessPolicy.shouldInitializeFullRuntime(
            Application.getProcessName(),
            packageName,
        )
        // Full archive restores replace Room/DataStore files and therefore must happen before any
        // database handle or preference store is opened. A failed apply rolls back synchronously.
        if (fullRuntime) {
            runCatching {
                if (NexoFullBackupArchive.applyPendingRestore(this@NexoApp)) {
                    runCatching {
                        val settings = io.github.mangi.nexo.data.repository.AutoBackupStore.read(this@NexoApp)
                        io.github.mangi.nexo.data.repository.AutoBackupStore.save(this@NexoApp, settings.copy(enabled = false, tree = ""))
                        // The backup password is wrapped by this installation's Keystore and cannot migrate.
                        io.github.mangi.nexo.data.repository.AutoBackupPassword.save(this@NexoApp, "")
                        io.github.mangi.nexo.data.repository.AutoBackupStore.status(this@NexoApp, "恢复后请重新选择备份目录")
                    }.onFailure { error ->
                        AndroidAgentLogger.warn(
                            "Automatic backup settings could not be reset after restore: type=${error.safeLogType()}",
                        )
                    }
                }
            }
                .onFailure { error ->
                    AndroidAgentLogger.error(
                        "Nexo full backup startup restore failed: type=${error.safeLogType()}",
                    )
                }
        }
        Prefs.initLocal(this)
        io.github.mangi.nexo.agent.model.AgentHttpClient.initialize(this)
        if (!fullRuntime) return
        // Voice/recognition processes are system bridges; native speech is owned by the main
        // overlay, input and playback services. Do not open another catalog/crash journal there.
        RootAccess.initialize(this)
        SettingsDataStore.init(this)
        io.github.mangi.nexo.agent.runtime.LocalInferenceScheduling.initialize(this)
        AgentRunMetricsStore.init(this)
        applicationScope.launch {
            runCatching {
                StartupFirstFrame.optional("Nexo/maintenance checkpoint dedupe") {
                    io.github.mangi.nexo.data.db.NexoDatabase.get(this@NexoApp)
                        .conversationDao().dedupeIdenticalContextCheckpoints()
                }
            }.onSuccess { count ->
                if (count > 0) AndroidAgentLogger.info("Conversation checkpoint duplicate journals removed: count=$count")
            }.onFailure { error ->
                AndroidAgentLogger.warn("Conversation checkpoint dedupe unavailable: type=${error.safeLogType()}")
            }
        }
        applicationScope.launch {
            try { io.github.mangi.nexo.data.repository.ConversationBranchSetupCoordinator.recoverPending(this@NexoApp) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (failure: Exception) { AndroidAgentLogger.warn("Branch settings recovery unavailable: type=${failure.safeLogType()}") }
        }
        applicationScope.launch {
            try {
                ConversationArchiveScheduler.sync(
                    context = this@NexoApp,
                    settings = ConversationExtensionRepository.archiveSettings(this@NexoApp),
                )
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                AndroidAgentLogger.warn(
                    "Nexo conversation archive scheduler unavailable: type=${error.safeLogType()}"
                )
            }
        }
        applicationScope.launch {
            val predictiveBackEnabled = runCatching {
                AppearanceSettingsRepository.settings().predictiveBackEnabled
            }.getOrElse { error ->
                AndroidAgentLogger.warn("Startup appearance read unavailable: type=${error.safeLogType()}")
                true
            }
            PredictiveBackController.apply(applicationInfo, predictiveBackEnabled)
        }
        AgentMemoryRepository.init(this)
        ProviderRepository.init(this)
        io.github.mangi.nexo.agent.packages.PackageDesktopWidgetService.initialize(this, applicationScope)
        // Bind only the context on the first frame. Reading the local-model catalog is deferred
        // below because it parses JSON and may repair/write index metadata.
        io.github.mangi.nexo.data.repository.LocalModelRepository.bind(this)
        val runtimeInitialization = applicationScope.launch {
            runCatching {
                LocalSpeechRuntime.initialize(this@NexoApp)
                TerminalRuntime.initialize(this@NexoApp)
                RootAccessibilityRecovery.initialize(this@NexoApp)
                LiteRtLmRuntimeManager.initialize(this@NexoApp)
                LlamaCppRuntimeManager.initialize(this@NexoApp)
                MnnRuntimeManager.initialize(this@NexoApp)
            }.onFailure { error ->
                    AndroidAgentLogger.warn(
                        "Nexo deferred runtime initialization unavailable: type=${error.safeLogType()}",
                    )
            }
        }
        applicationScope.launch {
            runtimeInitialization.join()
            try {
                StartupFirstFrame.optional("Nexo/warm selected model", foregroundOnly = true) {
                    LocalModelStartupCoordinator.resumeSelectedModel(this@NexoApp)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AndroidAgentLogger.warn("Nexo optional local warmup unavailable: type=${error.safeLogType()}")
            }
        }
        applicationScope.launch {
            // Reattach to existing jobs; never wait for UI idleness to recover a deadline.
            runtimeInitialization.join()
            runCatching { TerminalRuntime.backgroundJobs(this@NexoApp).resume() }
                .onFailure { error -> AndroidAgentLogger.warn("Terminal job recovery unavailable: type=${error.safeLogType()}") }
            runCatching {
                StartupFirstFrame.optional("Nexo/reconcile local catalog") {
                    io.github.mangi.nexo.data.repository.LocalModelRepository.refresh()
                }
            }
                .onFailure { error -> AndroidAgentLogger.warn("Local catalog reconciliation unavailable: type=${error.safeLogType()}") }
        }
        McpServerRepository.init(this)
        applicationScope.launch {
            try {
                io.github.mangi.nexo.agent.mcp.McpOAuthAndroidFlow.restore(this@NexoApp)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AndroidAgentLogger.warn("MCP authorization recovery unavailable: type=${failure.safeLogType()}")
            }
        }
        applicationScope.launch {
            runCatching { NexoFullBackupArchive.restorePortableSecretsAfterStartup(this@NexoApp) }
                .onFailure { error ->
                    AndroidAgentLogger.error(
                        "Nexo portable backup credential restore failed: type=${error.safeLogType()}",
                    )
                }
            runCatching { AgentTaskWorkScheduler.ensureScheduled(this@NexoApp) }
                .onFailure { error ->
                    AndroidAgentLogger.warn(
                        "Nexo task scheduler unavailable: type=${error.safeLogType()}",
                    )
                }
            runCatching {
                io.github.mangi.nexo.agent.skill.SkillEvolution.enqueue(this@NexoApp)
                io.github.mangi.nexo.fork.tasks.AutomationTriggers.signal(
                    this@NexoApp,
                    io.github.mangi.nexo.fork.tasks.AutomationTrigger.APP_START,
                    java.util.UUID.randomUUID().toString(),
                )
                io.github.mangi.nexo.fork.tasks.AutomationMonitorService.restoreIfEnabled(this@NexoApp)
            }.onFailure {
                AndroidAgentLogger.warn("Core automation startup unavailable: type=${it.safeLogType()}")
            }
            runCatching { LinuxEnvironmentSettingsRepository.initialize(this@NexoApp) }
                .onFailure { AndroidAgentLogger.warn("Linux environment initialization unavailable: type=${it.safeLogType()}") }
        }
        applicationScope.launch {
            runCatching { AgentTaskWorkScheduler.refreshNextDeadline(this@NexoApp) }
                .onFailure { error ->
                    AndroidAgentLogger.warn(
                        "Nexo task deadline refresh unavailable: type=${error.safeLogType()}",
                    )
                }
        }
        applicationScope.launch {
            runCatching { MeetingRepository.recoverInterruptedRuns(this@NexoApp) }
                .onFailure { error ->
                    AndroidAgentLogger.warn(
                        "Meeting interrupted-run recovery failed: type=${error.safeLogType()}",
                    )
                }
        }
        XposedServiceHelper.registerListener(this)
        io.github.mangi.nexo.agent.packages.PackageAppLifecycle(this).install()
        io.github.mangi.nexo.agent.memory.AppForegroundState.install(this)
        // Non-interactive maintenance must not compete with restoring the first conversation.
        // Existing scheduled work is left intact; automation deadlines and credential restore stay eager.
        applicationScope.launch {
            runCatching {
                StartupFirstFrame.optional("Nexo/price refresh schedule") {
                    io.github.mangi.nexo.agent.runtime.AgentOfficialPriceRefresh.schedule(this@NexoApp)
                }
            }
                .onFailure { AndroidAgentLogger.warn("Official price refresh scheduler unavailable: type=${it.safeLogType()}") }
            runCatching {
                StartupFirstFrame.optional("Nexo/backup schedule") {
                    io.github.mangi.nexo.data.repository.AutoBackupScheduler.sync(this@NexoApp)
                }
            }
                .onFailure { AndroidAgentLogger.warn("Backup scheduler unavailable: type=${it.safeLogType()}") }
            runCatching {
                StartupFirstFrame.optional("Nexo/memory schedule") {
                    io.github.mangi.nexo.agent.memory.MemoryMaintenanceScheduler.sync(this@NexoApp)
                }
            }
                .onFailure { AndroidAgentLogger.warn("Memory scheduler unavailable: type=${it.safeLogType()}") }
            runCatching {
                StartupFirstFrame.optional("Nexo/skill schedule") {
                    io.github.mangi.nexo.agent.capability.SkillUpdateScheduler.sync(this@NexoApp)
                }
            }
                .onFailure { AndroidAgentLogger.warn("Skill update scheduler unavailable: type=${it.safeLogType()}") }
            try {
                // Network cleanup must not monopolize the disk/model maintenance lane.
                SpeechOssUpload(this@NexoApp).retryPending(this@NexoApp)
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                AndroidAgentLogger.warn("Nexo speech cleanup unavailable: type=${error.javaClass.simpleName}")
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!AppProcessPolicy.shouldInitializeFullRuntime(Application.getProcessName(), packageName)) return
        io.github.mangi.nexo.agent.packages.PackageApplicationEvents.emit(this, "AppLifecycleHook", "application_on_trim_memory",
            org.json.JSONObject().put("extras", org.json.JSONObject().put("level", level)))
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            appBrowserSessions.releaseIdlePages()
            io.github.mangi.nexo.agent.runtime.LocalInferenceScheduling.pressureChanged()
            io.github.mangi.nexo.agent.model.LocalModelResourceOwner.memoryPressure(this, level)
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (!AppProcessPolicy.shouldInitializeFullRuntime(Application.getProcessName(), packageName)) return
        io.github.mangi.nexo.agent.packages.PackageApplicationEvents.emit(this, "AppLifecycleHook", "application_on_low_memory", org.json.JSONObject())
        appBrowserSessions.releaseIdlePages()
        io.github.mangi.nexo.agent.runtime.LocalInferenceScheduling.pressureChanged()
        io.github.mangi.nexo.agent.model.LocalModelResourceOwner.memoryPressure(this, ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
    }

    override fun onServiceBind(service: XposedService) {
        synchronized(serviceStateLock) {
            if (serviceInstance !== service) mutableSettingsPreferences.value = null
            serviceInstance = service
        }
        applicationScope.launch {
            prepareServicePreferences(service)
            if (serviceInstance !== service) return@launch
            dispatch(service)
            RuntimeConfigRepository.ensureDefaults(service)
        }
    }

    internal fun prepareSettingsPreferences() {
        val service = serviceInstance ?: return
        if (settingsPreferences.value != null) return
        applicationScope.launch {
            prepareServicePreferences(service)
            if (serviceInstance === service && settingsPreferences.value != null) {
                RuntimeConfigRepository.ensureDefaults(service)
            }
        }
    }

    private suspend fun prepareServicePreferences(service: XposedService) {
        servicePreferencesMutex.withLock {
            if (serviceInstance !== service || settingsPreferences.value != null) return@withLock
            val remotePreferences = Prefs.remotePreferencesForUi(service)
            if (serviceInstance !== service) return@withLock
            if (remotePreferences != null && !RuntimeConfigRepository.scrubLegacyHookSnapshot(remotePreferences)) {
                AndroidAgentLogger.warnThrottled("runtime_hook_snapshot_scrub") {
                    "Unable to update the legacy hook configuration snapshot"
                }
            }
            Prefs.reconcileAgentPreferences(remotePreferences)
            if (remotePreferences != null) {
                runCatching { EnhancementSettingsHistory(this@NexoApp).captureConnected(remotePreferences) }
                    .onFailure { error -> AndroidAgentLogger.warn("Enhancement preferences snapshot unavailable: type=${error.safeLogType()}") }
            }
            synchronized(serviceStateLock) {
                if (serviceInstance === service) mutableSettingsPreferences.value = remotePreferences
            }
        }
    }

    override fun onServiceDied(service: XposedService) {
        // 只有当前持有的 service 死亡时才清空并派发 null；
        // 多 framework 场景下死掉的可能是已被替换的旧实例，无需影响 UI。
        Prefs.clearRemotePreferencesCache(service)
        val disconnected = synchronized(serviceStateLock) {
            if (serviceInstance !== service) {
                false
            } else {
                serviceInstance = null
                mutableSettingsPreferences.value = null
                true
            }
        }
        if (disconnected) dispatch(null)
    }

    companion object {
        @Volatile
        var serviceInstance: XposedService? = null
            private set
        private val serviceStateLock = Any()
        private val mutableSettingsPreferences = MutableStateFlow<SharedPreferences?>(null)
        internal val settingsPreferences = mutableSettingsPreferences.asStateFlow()

        private val listeners = CopyOnWriteArraySet<ServiceStateListener>()
        private val mainHandler = Handler(Looper.getMainLooper())

        fun addServiceStateListener(listener: ServiceStateListener, notifyImmediately: Boolean) {
            listeners.add(listener)
            if (notifyImmediately) {
                dispatchTo(listener, serviceInstance)
            }
        }

        fun removeServiceStateListener(listener: ServiceStateListener) {
            listeners.remove(listener)
        }

        private fun dispatch(service: XposedService?) {
            listeners.forEach { dispatchTo(it, service) }
        }

        private fun dispatchTo(listener: ServiceStateListener, service: XposedService?) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                listener.onServiceStateChanged(service)
            } else {
                mainHandler.post {
                    if (listeners.contains(listener)) {
                        listener.onServiceStateChanged(service)
                    }
                }
            }
        }
    }
}
