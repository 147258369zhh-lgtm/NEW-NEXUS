package io.github.mangi.nexo.agent.model

import android.content.Context
import androidx.annotation.VisibleForTesting
import io.github.mangi.nexo.data.datastore.SettingsDataStore
import io.github.mangi.nexo.data.repository.LocalModelFormat
import io.github.mangi.nexo.data.repository.LocalModelRecord
import io.github.mangi.nexo.data.repository.LocalModelRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Restores only the built-in model that is still the globally selected chat model. */
internal object LocalModelStartupCoordinator {
    private val mutex = Mutex()
    private var resumed = false

    suspend fun resumeSelectedModel(context: Context) = mutex.withLock {
        if (resumed) return@withLock
        resumed = true
        warmSelectedInternal(context)
    }

    /** Non-blocking background warm-up when user selects or enters chat with a local model. */
    suspend fun warmSelectedOnSwitch(context: Context, providerId: String?, modelId: String?) {
        if (!LocalEngineKind.isBuiltInLocalProviderId(providerId)) return
        if (NexoLocalEngines.arbiter.state.value.hasExclusiveVoiceReservation) return
        mutex.withLock {
            withContext(Dispatchers.IO) {
                NexoLocalEngines.bindContext(context.applicationContext)
                if (LocalModelRepository.models.value.isEmpty()) {
                    LocalModelRepository.init(context.applicationContext)
                }
                val record = chooseRecord(providerId, modelId, LocalModelRepository.models.value) ?: return@withContext
                LocalModelApplicationService().warmConversationText(record)
            }
        }
    }

    private suspend fun warmSelectedInternal(context: Context) {
        withContext(Dispatchers.IO) {
            NexoLocalEngines.bindContext(context.applicationContext)
            if (NexoLocalEngines.arbiter.state.value.hasExclusiveVoiceReservation) return@withContext
            val snapshot = io.github.mangi.nexo.application.model.NexoModelCatalog.ensureLoadedSnapshot()
            val primary = snapshot.primaryChat ?: return@withContext
            if (!LocalEngineKind.isBuiltInLocalProviderId(primary.providerId)) return@withContext
            val revision = SettingsDataStore.settingsWithModelSelectionRevision().second
            LocalModelRepository.init(context.applicationContext)
            val record = chooseRecord(
                providerId = primary.providerId,
                modelId = primary.modelId,
                models = LocalModelRepository.models.value,
            ) ?: return@withContext
            LocalModelApplicationService().warmSelectedText(record, revision)
        }
    }

    @VisibleForTesting
    internal fun chooseRecord(
        providerId: String?,
        modelId: String?,
        models: List<LocalModelRecord>,
    ): LocalModelRecord? = models.firstOrNull { record ->
        providerId != null &&
            modelId != null &&
            record.format in setOf(LocalModelFormat.LITERT_LM, LocalModelFormat.GGUF, LocalModelFormat.MNN) &&
            record.runtimeSettings.autoConnect &&
            record.runtimeSettings.autoStart &&
            record.boundProviderId == providerId &&
            record.boundModelSelectionId == modelId
    }
}
