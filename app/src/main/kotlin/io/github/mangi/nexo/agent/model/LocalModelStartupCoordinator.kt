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
        withContext(Dispatchers.IO) {
            val (selection, revision) = SettingsDataStore.settingsWithModelSelectionRevision()
            if (selection.selectedProviderId !in setOf(LocalModelRepository.BUILTIN_PROVIDER_ID,
                    LocalModelRepository.BUILTIN_GGUF_PROVIDER_ID, LocalModelRepository.BUILTIN_MNN_PROVIDER_ID)) return@withContext
            LocalModelRepository.init(context.applicationContext)
            val record = chooseRecord(
                providerId = selection.selectedProviderId,
                modelId = selection.selectedModelId,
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
