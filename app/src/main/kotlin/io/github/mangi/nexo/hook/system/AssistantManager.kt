package io.github.mangi.nexo.hook.system

import io.github.mangi.nexo.core.HookSupport
import io.github.mangi.nexo.core.AssistantContextFlags
import io.github.mangi.nexo.core.HookInstallation
import io.github.mangi.nexo.core.HookRegistrar
import io.github.mangi.nexo.core.ModuleConfig
import io.github.mangi.nexo.core.ModuleLogger
import io.github.mangi.nexo.core.safeLogType

import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import io.github.mangi.nexo.config.PowerAssistantTarget
import io.github.mangi.nexo.config.Prefs
import io.github.mangi.nexo.hook.HookCircuitGuards
import io.github.libxposed.api.XposedModule
import io.github.zhh_lgtm.nexo.kernel.api.HookModuleId
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Consumer

internal object AssistantManager {
    const val SELECTION_REQUEST_KEY = "assistant_selection_request"
    private const val MANAGED_TARGET_SETTING = "nexo_managed_assistant_target"
    private const val CONSUMED_REQUEST_SETTING = "nexo_assistant_selection_consumed"
    private const val BOOT_COMPLETED_PHASE = 1_000
    private const val SHOW_SOURCE_PUSH_TO_TALK = 1 shl 5
    private const val DEFAULT_SHOW_FLAGS = SHOW_SOURCE_PUSH_TO_TALK
    private const val CONFIG_VERIFY_COOLDOWN_MS = 15_000L
    // Android 37 RoleControllerManager 自身超时为 15 秒；本地 watchdog 只能晚于它做最终状态核验。
    private const val ROLE_OPERATION_WATCHDOG_MS = 17_000L
    private const val REFRESH_COOLDOWN_MS = 5_000L

    private val systemHandler by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        Handler(Looper.getMainLooper())
    }

    private data class ConfigurationKey(
        val userId: Int,
        val target: PowerAssistantTarget,
    )

    private data class SelectionRequest(
        val target: PowerAssistantTarget,
        val requestId: String,
        val explicit: Boolean,
    )

    private val configurationLock = Any()
    private val configurationsInFlight = mutableSetOf<ConfigurationKey>()

    @Volatile
    private var lastForcedRefreshUptime = 0L

    @Volatile
    private var lastForcedRefreshTarget: PowerAssistantTarget? = null

    @Volatile
    private var lastForcedRefreshUserId = UserHandleHidden.USER_NULL

    @Volatile
    private var lastVerifiedUserId = UserHandleHidden.USER_NULL

    @Volatile
    private var lastVerifiedTarget: PowerAssistantTarget? = null

    @Volatile
    private var lastVerifiedUptime = 0L

    @Volatile
    private var voiceInteractionManagerStub: Any? = null

    @Volatile
    private var systemContext: Context? = null

    private var packageReceiverRegistered = false

    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != Prefs.Keys.POWER_KEY_ASSISTANT_TARGET &&
            key != Prefs.Keys.POWER_KEY_TAKEOVER &&
            key != Prefs.Keys.ASSISTANT_AUTO_CONFIG && key != SELECTION_REQUEST_KEY
        ) {
            return@OnSharedPreferenceChangeListener
        }
        val context = systemContext ?: return@OnSharedPreferenceChangeListener
        schedulePreferenceSelection(
            context = context,
            logger = preferenceLogger ?: return@OnSharedPreferenceChangeListener,
            explicitSelection = key != Prefs.Keys.ASSISTANT_AUTO_CONFIG,
        )
    }

    @Volatile
    private var preferenceLogger: ModuleLogger? = null

    fun install(
        module: XposedModule,
        rootLogger: ModuleLogger,
        classLoader: ClassLoader
    ): HookInstallation {
        val hooks = HookRegistrar(module, rootLogger, "AssistantManager")
        val logger = hooks.logger
        preferenceLogger = logger
        if (!Prefs.registerRemoteListener(preferenceListener)) {
            logger.warn("AssistantManager: RemotePreferences 不可用，无法监听助理选择变化")
        }
        return hooks.install {
            val serviceClass = HookSupport.findClassOrNull(
                classLoader,
                ModuleConfig.VOICE_INTERACTION_MANAGER_SERVICE_CLASS
            )
            val onBootPhaseMethod = serviceClass?.let {
                HookSupport.findMethod(it, "onBootPhase", Int::class.javaPrimitiveType!!)
            }
            if (serviceClass == null) {
                hooks.skipped(
                    id = "system.assistant-boot-phase",
                    description = "VoiceInteractionManagerService.onBootPhase",
                    detail = "未找到 VoiceInteractionManagerService，跳过 onBootPhase Hook"
                )
            } else if (onBootPhaseMethod == null) {
                hooks.missing(
                    id = "system.assistant-boot-phase",
                    description = "VoiceInteractionManagerService.onBootPhase",
                    detail = "未找到 VoiceInteractionManagerService.onBootPhase(int)"
                )
            } else {
                hooks.interceptGuarded(
                    HookModuleId.VIRTUAL_DISPLAY_UNLOCK, "system.assistant-boot-phase", onBootPhaseMethod,
                    "VoiceInteractionManagerService.onBootPhase", guard = HookCircuitGuards.assistantLifecycle,
                ) { chain ->
                    val phase = chain.getArg(0) as Int
                    val result = chain.proceed()
                    val service = chain.getThisObject()
                    captureVoiceInteractionManagerStub(service)
                    captureSystemContext(service)
                    if (phase == BOOT_COMPLETED_PHASE) {
                        val context = HookSupport.getFieldValue(service, "mContext") as? Context
                        if (context == null) {
                            logger.warnThrottled("assistant_boot_missing_context") {
                                "AssistantManager: boot completed 时无法取得 mContext"
                            }
                        } else {
                            schedulePreferenceSelection(
                                context = context,
                                logger = logger,
                                userId = null,
                                forceRefresh = false,
                                rebuildWhenVerified = false,
                            )
                        }
                    }
                    result
                }
            }

            hookUserLifecycleSelfHeal(hooks, serviceClass, "onUserUnlocking", 1)
            hookUserLifecycleSelfHeal(hooks, serviceClass, "onUserSwitching", 2)
        }
    }

    fun scheduleAssistantRecovery(
        context: Context,
        logger: ModuleLogger,
        handler: Handler,
        forceRefresh: Boolean,
    ): Boolean = scheduleAssistantConfiguration(
        context = context,
        userId = null,
        logger = logger,
        handler = handler,
        forceRefresh = forceRefresh,
        rebuildWhenVerified = true,
    )

    fun showAssistantSession(
        context: Context,
        target: PowerAssistantTarget,
        logger: ModuleLogger,
        source: String,
        logFailures: Boolean = false
    ): Boolean {
        val binding = assistantBindingFor(target) ?: return false
        val userId = resolveCurrentUserId()
        if (!hasAssistantSettings(context, userId, binding)) {
            logShowSessionFailure(
                logger,
                "${source}_${target.persistedValue}_not_active",
                logFailures,
            ) { "$source: ${binding.displayName} 尚未成为当前用户的默认助理" }
            return false
        }
        val service = resolveVoiceInteractionService(logger, source, logFailures) ?: return false

        // Secure settings can change before VoiceInteractionManager replaces its
        // active implementation. Never consume a Nexo trigger by showing the old assistant.
        val activeComponent = runCatching {
            service.javaClass.methods.firstOrNull {
                it.name == "getActiveServiceComponentName" && it.parameterTypes.isEmpty()
            }?.invoke(service) as? ComponentName
        }.getOrNull()
        if (activeComponent?.flattenToString() != binding.componentName) {
            logShowSessionFailure(logger, "${source}_assistant_switch_pending", logFailures) {
                "$source: 默认助理服务尚未完成切换，改用应用入口"
            }
            return false
        }

        if (isKeyguardLocked(context)) {
            val launchFromKeyguardMethod = service.javaClass.methods.firstOrNull {
                it.name == "launchVoiceAssistFromKeyguard" && it.parameterTypes.isEmpty()
            }
            val supportsLaunchMethod = service.javaClass.methods.firstOrNull {
                it.name == "activeServiceSupportsLaunchFromKeyguard" && it.parameterTypes.isEmpty()
            }
            val supportsLaunch = runCatching {
                supportsLaunchMethod?.invoke(service) as? Boolean ?: false
            }.getOrDefault(false)
            if (supportsLaunch && launchFromKeyguardMethod != null) {
                return runCatching {
                    launchFromKeyguardMethod.invoke(service)
                    logger.debug {
                        "$source: 已通过 voiceinteraction 从锁屏启动 ${binding.displayName}"
                    }
                    true
                }.getOrElse { throwable ->
                    logShowSessionFailure(
                        logger,
                        "${source}_launch_keyguard_failed",
                        logFailures
                    ) {
                        "$source: launchVoiceAssistFromKeyguard 失败，type=${throwable.safeLogType()}"
                    }
                    false
                }
            }
        }

        val showSessionMethod = service.javaClass.methods.firstOrNull {
            it.name == "showSessionForActiveService" && it.parameterTypes.size == 5
        }
        if (showSessionMethod == null) {
            logShowSessionFailure(
                logger,
                "${source}_voice_service_missing_show",
                logFailures
            ) { "$source: voiceinteraction 缺少 showSessionForActiveService" }
            return false
        }

        return runCatching {
            showSessionMethod.invoke(
                service,
                Bundle(),
                DEFAULT_SHOW_FLAGS or if (binding.target == PowerAssistantTarget.NEXO) {
                    AssistantContextFlags.forSdk(Build.VERSION.SDK_INT)
                } else 0,
                null,
                null,
                null
            ) as? Boolean ?: false
        }.onFailure { throwable ->
            logShowSessionFailure(
                logger,
                "${source}_voice_service_failed",
                logFailures
            ) {
                "$source: 调用 showSessionForActiveService 失败，type=${throwable.safeLogType()}"
            }
        }.getOrDefault(false).also { shown ->
            if (!shown) {
                logShowSessionFailure(
                    logger,
                    "${source}_voice_service_returned_false",
                    logFailures
                ) { "$source: showSessionForActiveService 返回 false" }
            }
        }
    }

    fun isAssistantConfigured(context: Context, target: PowerAssistantTarget): Boolean {
        val binding = assistantBindingFor(target) ?: return false
        return hasAssistantSettings(context, resolveCurrentUserId(), binding)
    }

    fun rebuildVoiceInteractionImplementation(
        logger: ModuleLogger,
        userId: Int = resolveCurrentUserId(),
        force: Boolean,
        logFailures: Boolean = false
    ): Boolean {
        val stub = voiceInteractionManagerStub ?: run {
            logShowSessionFailure(
                logger,
                "assistant_stub_missing",
                logFailures
            ) { "AssistantManager: mServiceStub 尚未就绪，无法重建 voice interaction 实现" }
            return false
        }
        val initForUserMethod = stub.javaClass.methods.firstOrNull {
            it.name == "initForUser" && it.parameterTypes.size == 1
        }
        val switchImplementationMethod = stub.javaClass.methods.firstOrNull {
            it.name == "switchImplementationIfNeeded" && it.parameterTypes.size == 1
        }
        if (initForUserMethod == null || switchImplementationMethod == null) {
            logShowSessionFailure(
                logger,
                "assistant_stub_methods_missing",
                logFailures
            ) { "AssistantManager: mServiceStub 缺少 initForUser/switchImplementationIfNeeded" }
            return false
        }

        return runCatching {
            initForUserMethod.invoke(stub, userId)
            switchImplementationMethod.invoke(stub, force)
            true
        }.getOrElse { throwable ->
            logShowSessionFailure(
                logger,
                "assistant_stub_rebuild_failed",
                logFailures
            ) {
                "AssistantManager: 重建 voice interaction 实现失败，type=${throwable.safeLogType()}"
            }
            false
        }
    }

    fun resumeSoftwareHotwordDetection(
        logger: ModuleLogger,
        source: String,
        logFailures: Boolean = false
    ): Boolean {
        val stub = voiceInteractionManagerStub ?: run {
            logShowSessionFailure(
                logger,
                "${source}_hotword_stub_missing",
                logFailures
            ) { "$source: mServiceStub 尚未就绪，无法恢复软件热词检测" }
            return false
        }

        return runCatching {
            synchronized(stub) {
                val impl = HookSupport.getFieldValue(stub, "mImpl") ?: return@synchronized false
                val component = HookSupport.getFieldValue(impl, "mComponent") as? ComponentName
                if (component?.packageName != ModuleConfig.GOOGLE_PACKAGE) {
                    return@synchronized false
                }

                val session = findSoftwareHotwordSession(impl) ?: return@synchronized false
                val running = HookSupport.getFieldValue(
                    session,
                    "mPerformingSoftwareHotwordDetection"
                ) as? Boolean ?: false
                if (running) {
                    return@synchronized false
                }

                val callback = HookSupport.getFieldValue(session, "mSoftwareCallback")
                    ?: return@synchronized false
                val startListeningMethod = impl.javaClass.declaredMethods.firstOrNull {
                    it.name == "startListeningFromMicLocked" && it.parameterTypes.size == 2
                }?.apply { isAccessible = true } ?: return@synchronized false

                startListeningMethod.invoke(impl, null, callback)
                true
            }
        }.getOrElse { throwable ->
            logShowSessionFailure(
                logger,
                "${source}_hotword_resume_failed",
                logFailures
            ) { "$source: 恢复软件热词检测失败，type=${throwable.safeLogType()}" }
            false
        }
    }

    private fun scheduleAssistantConfiguration(
        context: Context,
        userId: Int?,
        logger: ModuleLogger,
        handler: Handler,
        forceRefresh: Boolean,
        rebuildWhenVerified: Boolean,
        selectionRequest: SelectionRequest? = null,
    ): Boolean = handler.post {
        try {
            // 请求入队后目标或开关可能变化，真正执行前必须重新读取 RemotePreferences。
            val target = Prefs.powerAssistantTarget()
            val resolvedUserId = userId ?: resolveCurrentUserId()
            val selection = selectionRequest ?: readSelectionRequest(context, resolvedUserId)
            if (!isSelectionCurrent(context, resolvedUserId, selection) || target == PowerAssistantTarget.OEM) return@post
            val binding = assistantBindingFor(target) ?: return@post
            configureAssistantForUser(
                context = context,
                userId = resolvedUserId,
                binding = binding,
                logger = logger,
                handler = handler,
                forceRefresh = forceRefresh,
                rebuildWhenVerified = rebuildWhenVerified,
                selectionRequest = selection,
            )
        } catch (exception: Exception) {
            logger.errorThrottled(
                key = "assistant_configuration_task_failed",
                throwable = exception
            ) { "AssistantManager: 默认助理后台任务异常" }
        }
    }

    private fun schedulePreferenceSelection(
        context: Context,
        logger: ModuleLogger,
        userId: Int? = null,
        forceRefresh: Boolean = true,
        rebuildWhenVerified: Boolean = true,
        explicitSelection: Boolean = false,
    ) {
        val resolvedUserId = userId ?: resolveCurrentUserId()
        val target = Prefs.powerAssistantTarget()
        val autoConfigEnabled = Prefs.isEnabled(Prefs.Keys.ASSISTANT_AUTO_CONFIG)
        val selection = readSelectionRequest(context, resolvedUserId, explicitSelection)
        if (!isSelectionCurrent(context, resolvedUserId, selection)) return
        val owner = getSecureStringForUser(context.contentResolver, MANAGED_TARGET_SETTING, resolvedUserId)
        when (assistantSelectionAction(autoConfigEnabled, target, selection.explicit, !owner.isNullOrEmpty())) {
            AssistantSelectionAction.RESTORE_OEM -> scheduleOemAssistantRestoration(
                context = context,
                userId = resolvedUserId,
                logger = logger,
                handler = systemHandler,
                selectionRequest = selection,
            )
            AssistantSelectionAction.CONFIGURE_MANAGED -> scheduleAssistantConfiguration(
                context = context,
                userId = resolvedUserId,
                logger = logger,
                handler = systemHandler,
                forceRefresh = forceRefresh,
                rebuildWhenVerified = rebuildWhenVerified,
                selectionRequest = selection,
            )
            AssistantSelectionAction.NONE -> Unit
        }
    }

    private fun scheduleOemAssistantRestoration(
        context: Context,
        userId: Int?,
        logger: ModuleLogger,
        handler: Handler,
        selectionRequest: SelectionRequest? = null,
    ): Boolean = handler.post {
        if (Prefs.powerAssistantTarget() != PowerAssistantTarget.OEM) return@post
        val resolvedUserId = userId ?: resolveCurrentUserId()
        val selection = selectionRequest ?: readSelectionRequest(context, resolvedUserId)
        if (!isSelectionCurrent(context, resolvedUserId, selection)) return@post
        if (!selection.explicit) {
            if (!Prefs.isEnabled(Prefs.Keys.ASSISTANT_AUTO_CONFIG) ||
                !hasOwnedAssistantState(context, resolvedUserId)) return@post
        }
        val binding = resolveOemAssistantBinding(context, logger) ?: return@post
        configureAssistantForUser(
            context = context,
            userId = resolvedUserId,
            binding = binding,
            logger = logger,
            handler = handler,
            forceRefresh = false,
            rebuildWhenVerified = true,
            selectionRequest = selection,
        )
    }

    private fun readSelectionRequest(
        context: Context,
        userId: Int,
        explicitSelection: Boolean = false,
    ): SelectionRequest {
        val request = Prefs.getString(SELECTION_REQUEST_KEY)
        val scopedRequest = assistantSelectionRequestForUser(request, userId)
        val consumed = getSecureStringForUser(context.contentResolver, CONSUMED_REQUEST_SETTING, userId)
        return SelectionRequest(
            target = Prefs.powerAssistantTarget(),
            requestId = request,
            explicit = (scopedRequest != null && scopedRequest != consumed) ||
                (request.isBlank() && explicitSelection),
        )
    }

    private fun isSelectionCurrent(context: Context, userId: Int, selection: SelectionRequest): Boolean {
        if (selection.target != Prefs.powerAssistantTarget() ||
            selection.requestId != Prefs.getString(SELECTION_REQUEST_KEY)) return false
        if (selection.requestId.isNotBlank() &&
            assistantSelectionRequestForUser(selection.requestId, userId) == null) return false
        if (selection.explicit) return true
        if (!Prefs.isEnabled(Prefs.Keys.ASSISTANT_AUTO_CONFIG)) return false
        return selection.target != PowerAssistantTarget.OEM ||
            !getSecureStringForUser(context.contentResolver, MANAGED_TARGET_SETTING, userId).isNullOrBlank()
    }

    private fun acknowledgeSelection(context: Context, userId: Int, selection: SelectionRequest) {
        if (!isSelectionCurrent(context, userId, selection)) return
        putSecureStringForUser(
            context.contentResolver, MANAGED_TARGET_SETTING,
            selection.target.persistedValue.takeUnless { selection.target == PowerAssistantTarget.OEM }, userId,
        )
        if (selection.requestId.isNotBlank()) {
            putSecureStringForUser(context.contentResolver, CONSUMED_REQUEST_SETTING, selection.requestId, userId)
        }
    }

    private fun hasOwnedAssistantState(context: Context, userId: Int): Boolean {
        val owner = getSecureStringForUser(context.contentResolver, MANAGED_TARGET_SETTING, userId)
        val target = PowerAssistantTarget.entries.firstOrNull { it.persistedValue == owner } ?: return false
        val binding = assistantBindingFor(target) ?: return false
        return hasAssistantSettings(context, userId, binding) || hasAssistantRole(context, userId, binding)
    }

    private fun resolveOemAssistantBinding(context: Context, logger: ModuleLogger): AssistantBinding? {
        // ColorOS exposes an ASSIST Activity, not a VoiceInteractionService. Never invent a VIS.
        val component = runCatching {
            context.packageManager.resolveActivity(
                Intent(Intent.ACTION_ASSIST).setPackage(ModuleConfig.BREENO_PACKAGE),
                android.content.pm.PackageManager.MATCH_DEFAULT_ONLY,
            )?.activityInfo?.let { ComponentName(it.packageName, it.name) }
        }.getOrNull()
        if (component == null || component.packageName != ModuleConfig.BREENO_PACKAGE) {
            logger.warnThrottled("assistant_oem_entry_missing") { "AssistantManager: 无法解析小布 ASSIST 入口，保留现有默认助理" }
            return null
        }
        return AssistantBinding(PowerAssistantTarget.OEM, component.packageName, component.flattenToString(), "小布")
    }

    private fun configureAssistantForUser(
        context: Context,
        userId: Int,
        binding: AssistantBinding,
        logger: ModuleLogger,
        handler: Handler,
        forceRefresh: Boolean,
        rebuildWhenVerified: Boolean,
        selectionRequest: SelectionRequest,
    ) {
        if (!isSelectionCurrent(context, userId, selectionRequest)) return
        val configurationKey = ConfigurationKey(userId, binding.target)
        if (!beginConfiguration(configurationKey)) {
            logger.debug { "AssistantManager: 已有校正任务，跳过重复请求" }
            return
        }

        try {
            val now = SystemClock.uptimeMillis()
            if (!selectionRequest.explicit && !forceRefresh &&
                userId == lastVerifiedUserId &&
                binding.target == lastVerifiedTarget &&
                now - lastVerifiedUptime < CONFIG_VERIFY_COOLDOWN_MS
            ) {
                if (rebuildWhenVerified) {
                    rebuildVoiceInteractionImplementation(
                        logger = logger,
                        userId = userId,
                        force = false,
                        logFailures = false
                    )
                }
                finishConfiguration(configurationKey)
                return
            }

            val roleOk = hasAssistantRole(context, userId, binding)
            val settingsOk = hasAssistantSettings(context, userId, binding)
            if (!forceRefresh && roleOk && settingsOk) {
                acknowledgeSelection(context, userId, selectionRequest)
                markVerified(userId, binding.target, now)
                if (rebuildWhenVerified) {
                    rebuildVoiceInteractionImplementation(
                        logger = logger,
                        userId = userId,
                        force = false,
                        logFailures = false
                    )
                }
                finishConfiguration(configurationKey)
                return
            }

            if (!selectionRequest.explicit && forceRefresh &&
                userId == lastForcedRefreshUserId &&
                binding.target == lastForcedRefreshTarget &&
                now - lastForcedRefreshUptime < REFRESH_COOLDOWN_MS
            ) {
                if (roleOk && settingsOk) {
                    markVerified(userId, binding.target, now)
                    if (rebuildWhenVerified) {
                        rebuildVoiceInteractionImplementation(
                            logger = logger,
                            userId = userId,
                            force = false,
                            logFailures = false
                        )
                    }
                }
                finishConfiguration(configurationKey)
                return
            }
            if (forceRefresh) {
                lastForcedRefreshUptime = now
                lastForcedRefreshTarget = binding.target
                lastForcedRefreshUserId = userId
                // 先做一次无等待重建，角色核验完成后仍会按最终状态再次确认。
                rebuildVoiceInteractionImplementation(
                    logger = logger,
                    userId = userId,
                    force = true,
                    logFailures = false
                )
            }

            val onRoleMutationFinished: (Boolean) -> Unit = { roleChanged ->
                completeAssistantConfiguration(
                    context = context,
                    userId = userId,
                    binding = binding,
                    logger = logger,
                    handler = handler,
                    forceRefresh = forceRefresh,
                    rebuildWhenVerified = rebuildWhenVerified,
                    roleChanged = roleChanged,
                    selectionRequest = selectionRequest,
                )
            }

            if (!roleOk) {
                if (binding.target != PowerAssistantTarget.OEM) {
                    putSecureStringForUser(context.contentResolver, MANAGED_TARGET_SETTING, binding.target.persistedValue, userId)
                }
                addAssistantRoleAsync(
                    context = context,
                    userId = userId,
                    binding = binding,
                    logger = logger,
                    handler = handler,
                    onFinished = onRoleMutationFinished
                )
            } else {
                onRoleMutationFinished(false)
            }
        } catch (exception: Exception) {
            finishConfiguration(configurationKey)
            logger.warnThrottled("assistant_configuration_start_failed") {
                "AssistantManager: 启动默认助理校正失败，type=${exception.safeLogType()}"
            }
        }
    }

    private fun completeAssistantConfiguration(
        context: Context,
        userId: Int,
        binding: AssistantBinding,
        logger: ModuleLogger,
        handler: Handler,
        forceRefresh: Boolean,
        rebuildWhenVerified: Boolean,
        roleChanged: Boolean,
        selectionRequest: SelectionRequest,
    ) {
        val configurationKey = ConfigurationKey(userId, binding.target)
        try {
            // RoleManager 请求无法取消；回调到达时必须确认目标和开关仍与入队时一致。
            if (!isSelectionCurrent(context, userId, selectionRequest)) {
                invalidateVerificationCache()
                return
            }
            // A denied role request must not overwrite a different assistant selected by the user.
            if (!hasAssistantRole(context, userId, binding)) return
            val settingsChanged = updateAssistantSettings(
                context = context,
                userId = userId,
                binding = binding,
                forceRefresh = forceRefresh,
                logger = logger
            )
            if (!isSelectionCurrent(context, userId, selectionRequest)) {
                invalidateVerificationCache()
                return
            }
            val verified = hasAssistantRole(context, userId, binding) &&
                hasAssistantSettings(context, userId, binding)

            if (!verified) {
                invalidateVerificationCache()
                return
            }

            markVerified(userId, binding.target, SystemClock.uptimeMillis())
            acknowledgeSelection(context, userId, selectionRequest)
            if (roleChanged || settingsChanged || forceRefresh || rebuildWhenVerified) {
                rebuildVoiceInteractionImplementation(
                    logger = logger,
                    userId = userId,
                    force = forceRefresh || roleChanged || settingsChanged,
                    logFailures = false
                )
                logger.debug {
                    if (forceRefresh) {
                        "AssistantManager: 已刷新 ${binding.displayName} 默认助理绑定"
                    } else {
                        "AssistantManager: 已校正 ${binding.displayName} 默认助理绑定"
                    }
                }
            }
        } catch (exception: Exception) {
            invalidateVerificationCache()
            logger.warnThrottled("assistant_configuration_complete_failed") {
                "AssistantManager: 完成默认助理校正失败，type=${exception.safeLogType()}"
            }
        } finally {
            finishConfiguration(configurationKey)
            // Release in-flight ownership before reconciling a newer choice (especially OEM).
            if (!isSelectionCurrent(context, userId, selectionRequest)) {
                handler.post { schedulePreferenceSelection(context, logger, userId, forceRefresh = false) }
            }
        }
    }

    private fun resolveVoiceInteractionService(
        logger: ModuleLogger,
        source: String,
        logFailures: Boolean
    ): Any? {
        val binder = runCatching {
            val serviceManagerClass = Class.forName("android.os.ServiceManager")
            val getServiceMethod = serviceManagerClass.getDeclaredMethod("getService", String::class.java)
            getServiceMethod.invoke(null, ModuleConfig.VOICE_INTERACTION_SERVICE) as? IBinder
        }.getOrNull()
        if (binder == null) {
            logShowSessionFailure(
                logger,
                "${source}_voice_service_missing",
                logFailures
            ) { "$source: 无法取得 voiceinteraction binder" }
            return null
        }

        return runCatching {
            val stubClass = Class.forName("com.android.internal.app.IVoiceInteractionManagerService\$Stub")
            val asInterfaceMethod = stubClass.getDeclaredMethod("asInterface", IBinder::class.java)
            asInterfaceMethod.invoke(null, binder)
        }.getOrElse { throwable ->
            logShowSessionFailure(
                logger,
                "${source}_voice_service_as_interface_failed",
                logFailures
            ) {
                "$source: 解析 IVoiceInteractionManagerService 失败，type=${throwable.safeLogType()}"
            }
            null
        }
    }

    private fun addAssistantRoleAsync(
        context: Context,
        userId: Int,
        binding: AssistantBinding,
        logger: ModuleLogger,
        handler: Handler,
        onFinished: (Boolean) -> Unit
    ) {
        mutateRoleHoldersAsync(
            context = context,
            userId = userId,
            methodName = "addRoleHolderAsUser",
            baseArgs = arrayOf(
                ModuleConfig.ASSISTANT_ROLE,
                binding.packageName,
                0,
                resolveUserHandle(userId)
            ),
            logger = logger,
            handler = handler,
            configurationKey = ConfigurationKey(userId, binding.target),
            onFinished = onFinished
        )
    }

    private fun clearAssistantRoleAsync(
        context: Context,
        userId: Int,
        logger: ModuleLogger,
        handler: Handler,
        configurationKey: ConfigurationKey,
        onFinished: (Boolean) -> Unit,
    ) {
        mutateRoleHoldersAsync(
            context = context,
            userId = userId,
            methodName = "clearRoleHoldersAsUser",
            baseArgs = arrayOf(
                ModuleConfig.ASSISTANT_ROLE,
                0,
                resolveUserHandle(userId),
            ),
            logger = logger,
            handler = handler,
            configurationKey = configurationKey,
            onFinished = onFinished,
        )
    }

    private fun mutateRoleHoldersAsync(
        context: Context,
        userId: Int,
        methodName: String,
        baseArgs: Array<Any>,
        logger: ModuleLogger,
        handler: Handler,
        configurationKey: ConfigurationKey,
        onFinished: (Boolean) -> Unit
    ) {
        val roleManager = context.getSystemService(RoleManager::class.java)
        if (roleManager == null) {
            onFinished(false)
            return
        }
        val method = roleManager.javaClass.methods.firstOrNull {
            it.name == methodName && it.parameterTypes.size == baseArgs.size + 2
        } ?: run {
            logger.warnThrottled("assistant_role_method_$methodName") {
                "AssistantManager: RoleManager 缺少 $methodName"
            }
            onFinished(false)
            return
        }

        val completed = AtomicBoolean(false)
        lateinit var timeout: Runnable
        val complete: (Boolean) -> Unit = { success ->
            if (completed.compareAndSet(false, true)) {
                handler.removeCallbacks(timeout)
                try {
                    onFinished(success)
                } catch (exception: Exception) {
                    invalidateVerificationCache()
                    finishConfiguration(configurationKey)
                    logger.errorThrottled(
                        key = "assistant_role_completion_${methodName}_$userId",
                        throwable = exception
                    ) { "AssistantManager: $methodName 完成回调异常" }
                }
            }
        }
        timeout = Runnable {
            logger.warnThrottled("assistant_role_timeout_${methodName}_$userId") {
                "AssistantManager: $methodName 回调超过框架超时，核验最终角色状态"
            }
            complete(roleMutationReachedTarget(context, userId, configurationKey.target))
        }
        val executor = Executor { runnable ->
            if (!handler.post(runnable)) {
                logger.warnThrottled("assistant_role_callback_rejected_${methodName}_$userId") {
                    "AssistantManager: $methodName 回调无法投递到系统 Handler"
                }
                runnable.run()
            }
        }
        val callback = Consumer<Boolean> { result ->
            complete(result == true)
        }

        try {
            val args = arrayOfNulls<Any>(baseArgs.size + 2)
            baseArgs.copyInto(args, endIndex = baseArgs.size)
            args[baseArgs.size] = executor
            args[baseArgs.size + 1] = callback
            method.invoke(roleManager, *args)
            if (!handler.postDelayed(timeout, ROLE_OPERATION_WATCHDOG_MS)) {
                logger.warnThrottled("assistant_role_timeout_rejected_${methodName}_$userId") {
                    "AssistantManager: $methodName 超时兜底无法投递到系统 Handler"
                }
                complete(roleMutationReachedTarget(context, userId, configurationKey.target))
            }
        } catch (exception: Exception) {
            logger.warnThrottled("assistant_role_mutation_$methodName") {
                "AssistantManager: $methodName 失败，type=${exception.safeLogType()}"
            }
            complete(false)
        }
    }

    private fun updateAssistantSettings(
        context: Context,
        userId: Int,
        binding: AssistantBinding,
        forceRefresh: Boolean,
        logger: ModuleLogger
    ): Boolean {
        val resolver = context.contentResolver
        var changed = false
        changed = updateSecureString(
            resolver,
            ModuleConfig.SECURE_ASSISTANT,
            binding.componentName,
            userId,
            forceRefresh
        ) || changed
        changed = updateSecureString(
            resolver,
            ModuleConfig.SECURE_VOICE_INTERACTION_SERVICE,
            // Empty means the user explicitly chose an activity-based assistant.
            // Null is uninitialized and initForUser may pick another installed VIS.
            if (binding.target == PowerAssistantTarget.OEM) "" else binding.componentName,
            userId,
            forceRefresh
        ) || changed
        if (changed) {
            logger.debug { "AssistantManager: 已写入 ${binding.displayName} 助理 secure 配置" }
        }
        return changed
    }

    private fun updateSecureString(
        resolver: ContentResolver,
        key: String,
        targetValue: String?,
        userId: Int,
        forceRefresh: Boolean
    ): Boolean {
        val currentValue = getSecureStringForUser(resolver, key, userId)
        if (!forceRefresh && currentValue == targetValue) {
            return false
        }
        if (forceRefresh) {
            putSecureStringForUser(resolver, key, null, userId)
        }
        return putSecureStringForUser(resolver, key, targetValue, userId)
    }

    private fun hasAssistantRole(
        context: Context,
        userId: Int,
        binding: AssistantBinding,
    ): Boolean {
        val roleManager = context.getSystemService(RoleManager::class.java) ?: return false
        val method = roleManager.javaClass.methods.firstOrNull {
            it.name == "getRoleHoldersAsUser" && it.parameterTypes.size == 2
        } ?: return false
        val holders = runCatching {
            @Suppress("UNCHECKED_CAST")
            method.invoke(roleManager, ModuleConfig.ASSISTANT_ROLE, resolveUserHandle(userId)) as? List<String>
        }.getOrNull().orEmpty()
        return holders.contains(binding.packageName)
    }

    private fun hasManagedAssistantRole(context: Context, userId: Int): Boolean =
        PowerAssistantTarget.entries.asSequence()
            .mapNotNull(::assistantBindingFor)
            .any { hasAssistantRole(context, userId, it) }

    private fun hasManagedAssistantSettings(context: Context, userId: Int): Boolean {
        val resolver = context.contentResolver
        val assistant = getSecureStringForUser(resolver, ModuleConfig.SECURE_ASSISTANT, userId)
        val voiceInteraction = getSecureStringForUser(
            resolver,
            ModuleConfig.SECURE_VOICE_INTERACTION_SERVICE,
            userId,
        )
        return PowerAssistantTarget.entries.asSequence()
            .mapNotNull(::assistantBindingFor)
            .any { it.componentName == assistant || it.componentName == voiceInteraction }
    }

    private fun roleMutationReachedTarget(
        context: Context,
        userId: Int,
        target: PowerAssistantTarget,
    ): Boolean = assistantBindingFor(target)?.let { binding ->
        hasAssistantRole(context, userId, binding)
    } ?: !hasManagedAssistantRole(context, userId)

    private fun hasAssistantSettings(
        context: Context,
        userId: Int,
        binding: AssistantBinding,
    ): Boolean {
        val resolver = context.contentResolver
        return getSecureStringForUser(resolver, ModuleConfig.SECURE_ASSISTANT, userId) ==
            binding.componentName &&
            getSecureStringForUser(
                resolver,
                ModuleConfig.SECURE_VOICE_INTERACTION_SERVICE,
                userId
            ).orEmpty() == if (binding.target == PowerAssistantTarget.OEM) "" else binding.componentName
    }

    private fun getSecureStringForUser(
        resolver: ContentResolver,
        key: String,
        userId: Int
    ): String? =
        runCatching {
            val method = Settings.Secure::class.java.getDeclaredMethod(
                "getStringForUser",
                ContentResolver::class.java,
                String::class.java,
                Int::class.javaPrimitiveType
            )
            method.invoke(null, resolver, key, userId) as? String
        }.getOrNull()

    private fun putSecureStringForUser(
        resolver: ContentResolver,
        key: String,
        value: String?,
        userId: Int
    ): Boolean =
        runCatching {
            val method = Settings.Secure::class.java.getDeclaredMethod(
                "putStringForUser",
                ContentResolver::class.java,
                String::class.java,
                String::class.java,
                Int::class.javaPrimitiveType
            )
            method.invoke(null, resolver, key, value, userId) as? Boolean ?: false
        }.getOrDefault(false)

    private fun resolveUserHandle(userId: Int): Any =
        runCatching {
            val userHandleClass = Class.forName("android.os.UserHandle")
            val ofMethod = userHandleClass.methods.firstOrNull {
                it.name == "of" && it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType))
            }
            if (ofMethod != null) {
                return@runCatching ofMethod.invoke(null, userId) ?: error("UserHandle.of 返回 null")
            }
            val constructor = userHandleClass.getDeclaredConstructor(Int::class.javaPrimitiveType)
            constructor.isAccessible = true
            constructor.newInstance(userId) ?: error("UserHandle(int) 返回 null")
        }.getOrElse {
            error("无法构造 user=$userId 的 UserHandle")
        }

    private fun resolveCurrentUserId(): Int =
        runCatching {
            val activityManagerClass = Class.forName("android.app.ActivityManager")
            val method = activityManagerClass.getDeclaredMethod("getCurrentUser")
            method.invoke(null) as Int
        }.getOrDefault(0)

    private fun hookUserLifecycleSelfHeal(
        hooks: HookRegistrar,
        serviceClass: Class<*>?,
        methodName: String,
        parameterCount: Int
    ) {
        val logger = hooks.logger
        if (serviceClass == null) {
            hooks.skipped(
                id = "system.assistant-${methodName.removePrefix("on").lowercase()}",
                description = "VoiceInteractionManagerService.$methodName",
                detail = "未找到 VoiceInteractionManagerService，跳过 $methodName Hook"
            )
            return
        }
        val method = HookSupport.findPublicMethod(serviceClass) {
            it.name == methodName && it.parameterTypes.size == parameterCount
        }
        if (method == null) {
            hooks.missing(
                id = "system.assistant-${methodName.removePrefix("on").lowercase()}",
                description = "VoiceInteractionManagerService.$methodName",
                detail = "未找到 VoiceInteractionManagerService.$methodName/$parameterCount"
            )
            return
        }

        hooks.interceptGuarded(
            HookModuleId.VIRTUAL_DISPLAY_UNLOCK, "system.assistant-${methodName.removePrefix("on").lowercase()}",
            method, "VoiceInteractionManagerService.$methodName", guard = HookCircuitGuards.assistantLifecycle,
        ) { chain ->
            val targetUserId = when (methodName) {
                "onUserSwitching" -> resolveTargetUserId(chain.getArg(1))
                else -> resolveTargetUserId(chain.getArg(0))
            }
            val result = chain.proceed()
            val service = chain.getThisObject()
            captureVoiceInteractionManagerStub(service)
            captureSystemContext(service)
            val context = HookSupport.getFieldValue(service, "mContext") as? Context
            if (context != null) {
                schedulePreferenceSelection(
                    context = context,
                    userId = targetUserId,
                    logger = logger,
                    forceRefresh = false,
                    rebuildWhenVerified = true,
                )
            }
            result
        }
    }

    private fun resolveTargetUserId(targetUser: Any?): Int? =
        targetUser?.let {
            runCatching {
                val method = it.javaClass.methods.firstOrNull { candidate ->
                    candidate.name == "getUserIdentifier" && candidate.parameterTypes.isEmpty()
                } ?: return@runCatching null
                method.invoke(it) as? Int
            }.getOrNull()
        }

    private fun captureVoiceInteractionManagerStub(serviceInstance: Any) {
        val stub = HookSupport.getFieldValue(serviceInstance, "mServiceStub") ?: return
        voiceInteractionManagerStub = stub
    }

    private fun captureSystemContext(serviceInstance: Any) {
        val context = HookSupport.getFieldValue(serviceInstance, "mContext") as? Context ?: return
        systemContext = context
        registerOwnPackageRecovery(context)
    }

    private fun registerOwnPackageRecovery(context: Context) {
        if (packageReceiverRegistered) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context, intent: Intent) {
                if (intent.action != Intent.ACTION_PACKAGE_REPLACED && intent.action != Intent.ACTION_PACKAGE_ADDED) return
                if (intent.data?.scheme != "package" || intent.data?.schemeSpecificPart != ModuleConfig.NEXO_PACKAGE) return
                val uid = intent.getIntExtra(Intent.EXTRA_UID, -1)
                if (uid < 0) return
                val userId = android.os.UserHandle.getUserHandleForUid(uid).hashCode()
                if (userId != resolveCurrentUserId()) return
                // Updating the app never grants fresh consent or replays a completed manual choice.
                if (Prefs.powerAssistantTarget() != PowerAssistantTarget.NEXO ||
                    !Prefs.isEnabled(Prefs.Keys.ASSISTANT_AUTO_CONFIG) ||
                    getSecureStringForUser(context.contentResolver, MANAGED_TARGET_SETTING, userId) != PowerAssistantTarget.NEXO.persistedValue) return
                val logger = preferenceLogger ?: return
                schedulePreferenceSelection(context, logger, userId, forceRefresh = true)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addDataScheme("package")
        }
        runCatching {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            packageReceiverRegistered = true
        }.onFailure {
            preferenceLogger?.warnThrottled("assistant_update_receiver_failed") { "AssistantManager: 无法注册本包更新恢复监听" }
        }
    }

    private fun findSoftwareHotwordSession(impl: Any): Any? {
        val connection = HookSupport.getFieldValue(impl, "mHotwordDetectionConnection") ?: return null
        val detectorSessions = HookSupport.getFieldValue(connection, "mDetectorSessions") ?: return null
        val sizeMethod = HookSupport.findMethod(detectorSessions.javaClass, "size") ?: return null
        val valueAtMethod = HookSupport.findMethod(
            detectorSessions.javaClass,
            "valueAt",
            Int::class.javaPrimitiveType!!
        ) ?: return null
        val size = sizeMethod.invoke(detectorSessions) as? Int ?: return null
        repeat(size) { index ->
            val session = valueAtMethod.invoke(detectorSessions, index) ?: return@repeat
            if (session.javaClass.name == "com.android.server.voiceinteraction.SoftwareTrustedHotwordDetectorSession") {
                return session
            }
        }
        return null
    }

    private fun beginConfiguration(key: ConfigurationKey): Boolean = synchronized(configurationLock) {
        if (configurationsInFlight.any { it.userId == key.userId }) {
            false
        } else {
            configurationsInFlight.add(key)
        }
    }

    private fun finishConfiguration(key: ConfigurationKey) {
        synchronized(configurationLock) {
            configurationsInFlight.remove(key)
        }
    }

    private fun markVerified(userId: Int, target: PowerAssistantTarget, now: Long) {
        lastVerifiedUserId = userId
        lastVerifiedTarget = target
        lastVerifiedUptime = now
    }

    private fun invalidateVerificationCache() {
        lastVerifiedUserId = UserHandleHidden.USER_NULL
        lastVerifiedTarget = null
        lastVerifiedUptime = 0L
    }

    private fun logShowSessionFailure(
        logger: ModuleLogger,
        key: String,
        logFailures: Boolean,
        message: () -> String
    ) {
        if (!logFailures) return
        logger.warnThrottled(key, message = message)
    }

    private fun isKeyguardLocked(context: Context): Boolean =
        runCatching {
            val keyguardManager = context.getSystemService(KeyguardManager::class.java)
            keyguardManager?.isKeyguardLocked == true
        }.getOrDefault(false)

    private object UserHandleHidden {
        const val USER_NULL = -10_000
    }
}
