package io.github.mangi.nexo.agent.memory

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.util.concurrent.atomic.AtomicInteger

/**
 * Tracks whether any Nexo activity is visible. Local embedded inference yields while the app is
 * foregrounded, and moving back to background nudges pending automatic memory work.
 */
internal object AppForegroundState {
    private val resumed = AtomicInteger(0)

    val isVisible: Boolean get() = resumed.get() > 0

    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                val count = resumed.incrementAndGet()
                // A foreground visit is user activity: restart the idle quiet window.
                runCatching { MemoryAutomationSettingsStore.touch(activity.applicationContext) }
                if (count == 1) {
                    runCatching {
                        io.github.mangi.nexo.agent.accessibility.RootAccessibilityRecovery
                            .onUserForeground(activity.applicationContext)
                    }
                }
            }

            override fun onActivityPaused(activity: Activity) {
                while (true) {
                    val current = resumed.get()
                    if (current <= 0) return
                    if (resumed.compareAndSet(current, current - 1)) {
                        if (current - 1 == 0) {
                            runCatching { MemoryMaintenanceScheduler.enqueueIfPending(activity.applicationContext) }
                        }
                        return
                    }
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /** Test hook; production state comes from the activity lifecycle. */
    internal fun setVisibleForTesting(value: Boolean) {
        resumed.set(if (value) 1 else 0)
    }
}
