package io.github.mangi.nexo.agent.model

import android.content.Context
import io.github.mangi.nexo.agent.runtime.LocalInferenceScheduling
import io.github.mangi.nexo.agent.voice.LocalSpeechRuntime
import io.github.mangi.nexo.agent.voice.localSpeechKind
import io.github.mangi.nexo.agent.voice.LocalSpeechKind
import io.github.mangi.nexo.data.datastore.SettingsDataStore
import io.github.mangi.nexo.data.model.AsrProvider
import io.github.mangi.nexo.data.model.TtsProvider
import io.github.mangi.nexo.data.repository.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** Existing UI and startup entry points share the native owners and the same generation slot. */
internal class LocalModelApplicationService {
    val speechStates get() = LocalSpeechRuntime.states
    val embeddingState get() = LocalEmbeddingRuntime.state

    suspend fun startEmbedding(record: LocalModelRecord) =
        LocalEmbeddingRuntime.warmUp(SettingsDataStore.applicationContext(), record)

    suspend fun embed(recordId: String, text: String): LocalEmbeddingResult {
        val record = LocalModelRepository.record(recordId) ?: throw IllegalArgumentException("本地向量模型记录不存在")
        return LocalEmbeddingRuntime.embed(SettingsDataStore.applicationContext(), record, text)
    }

    suspend fun stopEmbedding(recordId: String) = LocalEmbeddingRuntime.stop(recordId)

    /** Make the model available without loading it or changing the default selection. */
    suspend fun registerText(recordId: String) = LocalModelRepository.activateBuiltInRuntime(recordId)

    suspend fun refreshCatalog(context: Context) {
        withContext(Dispatchers.IO) { LocalModelRepository.init(context.applicationContext) }
        LocalModelRepository.refresh()
    }

    suspend fun benchmark(record: LocalModelRecord) {
        val result = LocalModelPerformanceMonitor.benchmark(record)
        LocalModelRepository.recordBenchmark(record.id, result)
    }

    private companion object { val textSelectionIntent = AtomicLong() }

    suspend fun startText(record: LocalModelRecord, automatic: Boolean = false): LocalModelRuntimeSnapshot {
        val ticket = textSelectionIntent.incrementAndGet()
        val (_, revision) = SettingsDataStore.settingsWithModelSelectionRevision()
        registerText(record.id)
        val result = loadText(record, automatic) {
            if (textSelectionIntent.get() != ticket || SettingsDataStore.settingsWithModelSelectionRevision().second != revision) {
                throw CancellationException("Local model choice superseded")
            }
        }
        if (textSelectionIntent.get() == ticket) LocalModelRepository.selectBuiltInRuntime(record.id, revision)
        return result
    }

    /** Startup warms an already registered choice only; it must never rewrite the model selection. */
    suspend fun warmSelectedText(record: LocalModelRecord, expectedRevision: Long) {
        val ticket = textSelectionIntent.get()
        loadText(record, automatic = true) {
            val (settings, revision) = SettingsDataStore.settingsWithModelSelectionRevision()
            if (textSelectionIntent.get() != ticket || revision != expectedRevision ||
                settings.selectedProviderId != record.boundProviderId || settings.selectedModelId != record.boundModelSelectionId ||
                !io.github.mangi.nexo.core.NexoUiPresence.isForeground || LocalModelRepository.runtime.value.state in
                setOf(LocalModelRuntimeState.READY, LocalModelRuntimeState.GENERATING, LocalModelRuntimeState.STARTING)) {
                throw CancellationException("Selected local model no longer needs startup warmup")
            }
        }
    }

    /** Silently warms a conversation-scoped local model without modifying global model selection. */
    suspend fun warmConversationText(record: LocalModelRecord) {
        val current = LocalModelRepository.runtime.value
        if (current.recordId == record.id && current.state in setOf(
                LocalModelRuntimeState.READY,
                LocalModelRuntimeState.GENERATING,
                LocalModelRuntimeState.STARTING,
            )
        ) {
            return
        }
        loadText(record, automatic = true) {
            if (!io.github.mangi.nexo.core.NexoUiPresence.isForeground) {
                throw CancellationException("Conversation warm-up deferred while app backgrounded")
            }
        }
    }

    private suspend fun loadText(record: LocalModelRecord, automatic: Boolean, beforeLoad: suspend () -> Unit): LocalModelRuntimeSnapshot {
        require(record.format in setOf(LocalModelFormat.LITERT_LM, LocalModelFormat.GGUF, LocalModelFormat.MNN)) {
            "LOCAL_TEXT_FORMAT_UNSUPPORTED"
        }
        return LocalInferenceScheduling.warmUp(record.id, automatic) {
            beforeLoad()
            LocalModelResourceOwner.prepareText(when (record.format) {
                LocalModelFormat.LITERT_LM -> "litert_lm_builtin"
                LocalModelFormat.GGUF -> "llama_cpp_gguf_builtin"
                else -> "mnn_builtin"
            })
            val launch = if (automatic) NativeLaunchKind.AUTOMATIC else NativeLaunchKind.USER
            when (record.format) {
                LocalModelFormat.LITERT_LM -> LiteRtLmRuntimeManager.warmUp(record.id, launch)
                LocalModelFormat.GGUF -> LlamaCppRuntimeManager.warmUp(record.id, launch)
                LocalModelFormat.MNN -> MnnRuntimeManager.warmUp(record.id, launch)
                else -> error("LOCAL_TEXT_FORMAT_UNSUPPORTED")
            }
        }
    }

    suspend fun startSpeech(record: LocalModelRecord) {
        val kind = requireNotNull(localSpeechKind(record)) { "LOCAL_SPEECH_FORMAT_UNSUPPORTED" }
        val (before, revision) = SettingsDataStore.speechSettingsWithRevision()
        val next = when (kind) {
            LocalSpeechKind.TTS -> before.copy(tts = TtsProvider.LOCAL, localTtsModelId = record.id,
                localTtsVoiceId = before.localTtsVoiceId.takeIf { before.localTtsModelId == record.id }.orEmpty(),
                localTtsLocale = before.localTtsLocale.takeIf { before.localTtsModelId == record.id }.orEmpty())
            LocalSpeechKind.ASR -> before.copy(asr = AsrProvider.LOCAL, localAsrModelId = record.id)
        }
        LocalSpeechRuntime.warmUp(next, kind)
        SpeechSettingsRepository.saveAfterWarmup(next, revision)
    }

    suspend fun stop(record: LocalModelRecord) {
        if ("keyword" in record.outputModalities) {
            io.github.mangi.nexo.agent.voice.BackgroundWakeWordRuntime.stopModel(SettingsDataStore.applicationContext(), record.id); return
        }
        if ("speaker_embedding" in record.outputModalities) { io.github.mangi.nexo.agent.voice.LocalSpeakerModel.release(record.id); return }
        if ("embedding" in record.outputModalities) return LocalEmbeddingRuntime.stop(record.id)
        if (localSpeechKind(record) != null) return LocalSpeechRuntime.stop(record.id)
        LocalInferenceScheduling.stopModel(record.id).use {
            withContext(Dispatchers.IO) {
                withTimeout(5_000) {
                    when (record.format) {
                        LocalModelFormat.LITERT_LM -> LiteRtLmRuntimeManager.stop(record.id)
                        LocalModelFormat.GGUF -> LlamaCppRuntimeManager.stop(record.id)
                        LocalModelFormat.MNN -> MnnRuntimeManager.stop(record.id)
                        else -> Unit
                    }
                }
            }
        }
    }

    suspend fun delete(context: Context, record: LocalModelRecord) {
        if (record.outputModalities.any { it in setOf("keyword", "speaker_embedding", "embedding") }) stop(record)
        suspend fun removeRecord() {
            val wakeStore = io.github.mangi.nexo.agent.voice.WakeWordStore(context)
            val wake = wakeStore.read()
            if (wake.modelId == record.id || wake.speakerModelId == record.id) wakeStore.write(wake.copy(
                enabled = if (wake.modelId == record.id) false else wake.enabled,
                modelId = if (wake.modelId == record.id) "" else wake.modelId,
                speakerModelId = if (wake.speakerModelId == record.id) "" else wake.speakerModelId,
                voiceprintEnabled = if (wake.speakerModelId == record.id) false else wake.voiceprintEnabled))
            val speech = SpeechSettingsRepository.settings()
            if (speech.localTtsModelId == record.id || speech.localAsrModelId == record.id) {
                val removingAsr = speech.localAsrModelId == record.id
                SpeechSettingsRepository.save(speech.copy(
                    tts = if (speech.localTtsModelId == record.id) TtsProvider.NONE else speech.tts,
                    recognitionEnabled = if (removingAsr) false else speech.recognitionEnabled,
                    localTtsModelId = if (speech.localTtsModelId == record.id) "" else speech.localTtsModelId,
                    localAsrModelId = if (removingAsr) "" else speech.localAsrModelId))
            }
            LocalModelRepository.delete(context, record.id)
        }
        if ("embedding" in record.outputModalities) LocalInferenceScheduling.stopModel(record.id).use {
            LocalEmbeddingRuntime.stop(record.id)
            removeRecord()
        }
        else if ("speaker_embedding" in record.outputModalities) io.github.mangi.nexo.agent.voice.LocalSpeakerModel.whileStopped(record.id) { removeRecord() }
        else if (localSpeechKind(record) != null) LocalSpeechRuntime.whileStopped(record.id) { removeRecord() }
        else LocalInferenceScheduling.stopModel(record.id).use { stop(record); removeRecord() }
    }
}
