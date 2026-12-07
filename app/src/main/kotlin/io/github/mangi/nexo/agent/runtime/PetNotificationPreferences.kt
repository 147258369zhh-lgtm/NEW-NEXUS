package io.github.mangi.nexo.agent.runtime

import io.github.mangi.nexo.data.repository.AppearanceSettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight agent-layer bridge for reading `petMascotEnabled && petInNotifications`
 * without pulling UI code into `agent/` or throwing in unit tests where DataStore is uninitialized.
 */
internal object PetNotificationPreferences {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val observing = AtomicBoolean(false)
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    @Volatile
    private var showPetInNotifications: Boolean = true

    fun isEnabled(): Boolean {
        ensureObserving()
        return showPetInNotifications
    }

    fun addListener(listener: () -> Unit) {
        ensureObserving()
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun ensureObserving() {
        runCatching { AppearanceSettingsRepository.startupSnapshot() }
            .getOrNull()
            ?.let { snapshot ->
                showPetInNotifications = snapshot.petMascotEnabled && snapshot.petInNotifications
            }
        if (!observing.compareAndSet(false, true)) return
        scope.launch {
            runCatching {
                AppearanceSettingsRepository.settingsFlow()
                    .map { it.petMascotEnabled && it.petInNotifications }
                    .distinctUntilChanged()
                    .collect { enabled ->
                        if (showPetInNotifications != enabled) {
                            showPetInNotifications = enabled
                            listeners.forEach { listener -> runCatching { listener() } }
                        } else {
                            showPetInNotifications = enabled
                        }
                    }
            }.onFailure {
                // Allow retry once SettingsDataStore is initialized (e.g. Robolectric or early cold boot).
                observing.set(false)
            }
        }
    }
}
