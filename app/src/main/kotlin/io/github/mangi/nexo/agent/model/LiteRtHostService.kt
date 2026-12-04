package io.github.mangi.nexo.agent.model

import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.os.SharedMemory
import android.util.Base64
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.BackendType
import com.google.ai.edge.litertlm.BenchmarkInfo
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.LiteRtLmJniException
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.Modality
import com.google.ai.edge.litertlm.ModelInfo
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingMode
import com.google.ai.edge.litertlm.ThinkingConfig
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Owns all LiteRT-LM Engine/Conversation/JNI objects in the same-UID private :litert process. */
class LiteRtHostService : Service() {
    private data class EngineSlot(val engine: Engine, val speculationMode: SpeculativeDecodingMode)
    private data class ConversationSlot(val engineId: String, val value: Conversation)
    private val engines = ConcurrentHashMap<String, EngineSlot>()
    private val conversations = ConcurrentHashMap<String, ConversationSlot>()
    private val activeRuns = ConcurrentHashMap<String, String>()
    private val canceledRuns = ConcurrentHashMap.newKeySet<String>()
    private val seenRuns = ConcurrentHashMap<String, String>()
    private val host = object : ILiteRtHost.Stub() {
        private fun checkCaller() = check(Binder.getCallingUid() == applicationInfo.uid) { "LITERT_HOST_CALLER_DENIED" }
        override fun pid(): Int { checkCaller(); return Process.myPid() }
        override fun processName(): String { checkCaller(); return android.app.Application.getProcessName() }

        override fun bundleSupportsMtp(modelPath: String): Boolean {
            checkCaller()
            return try {
                ModelInfo.from(modelPath).use { info ->
                    info is ModelInfo.Llm && info.hasSpeculativeDecodingSupport() &&
                        info.inputModalities().text && BackendType.GPU in info.supportedBackends(Modality.TEXT)
                }
            } catch (_: LiteRtLmJniException) {
                false
            }
        }

        override fun openEngine(config: Bundle): Bundle {
            checkCaller()
            val modelPath = config.requiredString("modelPath")
            val backend = backend(config.requiredString("backend"), config.getInt("threads", 1), config.getString("npuRuntimeDirectory"))
            val visionBackend = config.getString("visionBackend")?.takeIf(String::isNotBlank)?.let {
                backend(it, config.getInt("threads", 1), config.getString("npuRuntimeDirectory"))
            }
            val requestedMode = speculationMode(config.getString("speculationMode"))
            val modeCache = config.getString("cacheDir")?.takeIf(String::isNotBlank)
            val plainCache = config.getString("fallbackCacheDir")?.takeIf(String::isNotBlank)
            fun create(mode: SpeculativeDecodingMode): Engine = Engine(EngineConfig(
                modelPath = modelPath,
                backend = backend,
                visionBackend = visionBackend,
                maxNumTokens = config.getInt("maxNumTokens", 4096),
                maxNumImages = config.getInt("maxNumImages", 1),
                cacheDir = if (mode == SpeculativeDecodingMode.OFF) plainCache ?: modeCache else modeCache,
                speculativeDecodingConfig = SpeculativeDecodingConfig(mode),
            ))
            var mode = requestedMode
            var engine = create(mode)
            try {
                try {
                    engine.initialize()
                } catch (failure: LiteRtLmJniException) {
                    if (mode == SpeculativeDecodingMode.OFF) throw failure
                    runCatching { engine.close() }
                    mode = SpeculativeDecodingMode.OFF
                    engine = create(mode)
                    engine.initialize()
                }
                val id = UUID.randomUUID().toString()
                engines[id] = EngineSlot(engine, mode)
                return Bundle().apply {
                    putString("engineId", id)
                    putString("speculationMode", mode.name)
                }
            } catch (failure: Throwable) {
                runCatching { engine.close() }
                throw failure
            }
        }

        override fun createConversation(engineId: String, requestId: String, initialTurns: SharedMemory, config: Bundle): Bundle {
            checkCaller()
            require(requestId.isNotBlank()) { "LITERT_CREATE_REQUEST_ID_REQUIRED" }
            val slot = requireNotNull(engines[engineId]) { "LITERT_ENGINE_HANDLE_INVALID" }
            val turns = LiteRtHostPayload.decode(initialTurns)
            val initialMessages = (0 until turns.length()).mapNotNull { index ->
                val turn = turns.getJSONObject(index)
                when (turn.getString("role")) {
                    "user" -> messageForTurn(turn)
                    "assistant" -> Message.model(Contents.of(turn.optString("text")))
                    "system" -> null
                    else -> error("LITERT_IPC_ROLE_INVALID")
                }
            }
            val system = turns.optJSONObject(0)?.takeIf { it.optString("role") == "system" }
                ?.optString("text")?.takeIf(String::isNotBlank)
            val thinkingEnabled = config.getBoolean("thinkingEnabled", false)
            val thinkingBudget = config.getInt("thinkingBudgetTokens", 2048)
            val requestedMode = speculationMode(config.getString("speculationMode"))
            fun conversationConfig(mode: SpeculativeDecodingMode, thinking: ThinkingConfig?) = ConversationConfig(
                systemInstruction = system?.let(Contents::of),
                initialMessages = initialMessages,
                samplerConfig = if (config.getBoolean("isNpu", false)) null else SamplerConfig(
                    topK = config.getInt("topK", 40),
                    topP = config.getDouble("topP", 0.95),
                    temperature = config.getDouble("temperature", 0.7),
                    seed = -1,
                ),
                thinkingConfig = thinking,
                speculativeDecodingConfig = SpeculativeDecodingConfig(mode),
            )
            val thinking = if (thinkingEnabled) ThinkingConfig(true, thinkingBudget) else ThinkingConfig(false)
            var actualMode = requestedMode
            var fallback = false
            val conversation = try {
                slot.engine.createConversation(conversationConfig(actualMode, thinking))
            } catch (failure: LiteRtLmJniException) {
                if (actualMode != SpeculativeDecodingMode.OFF) {
                    actualMode = SpeculativeDecodingMode.OFF
                    fallback = true
                    try {
                        slot.engine.createConversation(conversationConfig(actualMode, thinking))
                    } catch (fallbackFailure: LiteRtLmJniException) {
                        fallback = true
                        slot.engine.createConversation(conversationConfig(actualMode, null))
                    }
                } else {
                    fallback = true
                    slot.engine.createConversation(conversationConfig(actualMode, null))
                }
            }
            val conversationId = UUID.randomUUID().toString()
            conversations[conversationId] = ConversationSlot(engineId, conversation)
            return Bundle().apply {
                putString("conversationId", conversationId)
                putBoolean("thinkingConfigFallback", fallback)
                putString("speculationMode", actualMode.name)
            }
        }

        override fun generate(conversationId: String, requestId: String, requestDigest: String,
            prompt: SharedMemory, config: Bundle, events: ILiteRtEvents): Bundle {
            checkCaller()
            require(requestId.isNotBlank() && requestDigest.matches(Regex("[a-f0-9]{64}"))) { "LITERT_RUN_ID_INVALID" }
            // Main-process LiteRtRunJournal verifies the full payload digest; this host enforces request-ID single use within its lifetime.
            val previous = seenRuns.putIfAbsent(requestId, requestDigest)
            check(previous == null) { if (previous == requestDigest) "LITERT_RUN_NO_REPLAY" else "LITERT_RUN_ID_CONFLICT" }
            if (seenRuns.size > MAX_SEEN_RUNS) {
                seenRuns.remove(requestId, requestDigest)
                error("LITERT_HOST_RUN_CAPACITY")
            }
            val slot = requireNotNull(conversations[conversationId]) { "LITERT_CONVERSATION_HANDLE_INVALID" }
            check(activeRuns.putIfAbsent(requestId, conversationId) == null) { "LITERT_RUN_ALREADY_ACTIVE" }
            val conversation = slot.value
            try {
                check(!canceledRuns.remove(requestId)) { "LITERT_RUN_CANCELED" }
                val turns = LiteRtHostPayload.decode(prompt)
                require(turns.length() == 1 && turns.getJSONObject(0).getString("role") == "user") {
                    "LITERT_PROMPT_INVALID"
                }
                val turn = turns.getJSONObject(0)
                val message = messageForTurn(turn)
                val outputTokens = config.getInt("maxOutputTokens", 512).coerceIn(1, 65_536)
                val thinkingEnabled = config.getBoolean("thinkingEnabled", false)
                val thinking = if (thinkingEnabled) ThinkingConfig(true, config.getInt("thinkingBudgetTokens", 2048))
                    else ThinkingConfig(false)
                val timeoutMs = config.getLong("timeoutMs", 0L).coerceIn(0L, 60_000L)
                suspend fun stream() {
                    conversation.sendMessageAsync(
                        message,
                        mapOf("enable_thinking" to thinkingEnabled),
                        maxOutputToken = outputTokens,
                        thinkingConfig = thinking,
                    ).buffer(Channel.UNLIMITED).collect { response ->
                        if (canceledRuns.contains(requestId)) {
                            runCatching { conversation.cancelProcess() }
                            throw LiteRtHostCanceledException()
                        }
                        val delta = liteRtStreamDelta(response.contents)
                        if (delta.isNotEmpty() && !events.delta(requestId, delta)) throw LiteRtHostCanceledException()
                    }
                }
                try {
                    runBlocking { if (timeoutMs == 0L) stream() else withTimeout(timeoutMs) { stream() } }
                    check(!canceledRuns.contains(requestId)) { "LITERT_RUN_CANCELED" }
                } catch (failure: Throwable) {
                    runCatching { conversation.cancelProcess() }
                    throw IllegalStateException("LITERT_GENERATE_FAILED: ${failure.message.orEmpty()}", failure)
                }
                return Bundle().apply { putString("requestId", requestId); putInt("tokenCount", runCatching { conversation.getTokenCount() }.getOrDefault(-1)) }
            } finally {
                activeRuns.remove(requestId, conversationId)
                canceledRuns.remove(requestId)
            }
        }

        override fun cancel(requestId: String) {
            if (Binder.getCallingUid() != applicationInfo.uid) return
            val id = activeRuns[requestId]
            if (id == null && seenRuns.containsKey(requestId)) return
            // A one-way cancel can arrive just before generate. Retain a bounded set of
            // pending cancellations so a dropped/late cancel cannot grow the host indefinitely.
            if (id != null || canceledRuns.size < MAX_PENDING_CANCELS) canceledRuns.add(requestId)
            if (id != null) conversations[id]?.value?.let { conversation -> runCatching { conversation.cancelProcess() } }
        }

        override fun tokenCount(conversationId: String): Int {
            checkCaller()
            return requireNotNull(conversations[conversationId]) { "LITERT_CONVERSATION_HANDLE_INVALID" }.value.getTokenCount()
        }

        override fun benchmark(conversationId: String): Bundle {
            checkCaller()
            val info = benchmarkInfo(requireNotNull(conversations[conversationId]) { "LITERT_CONVERSATION_HANDLE_INVALID" }.value)
            return info.toBundle()
        }

        override fun closeConversation(conversationId: String) {
            checkCaller()
            conversations.remove(conversationId)?.value?.let { value ->
                runCatching { value.cancelProcess() }
                runCatching { value.close() }
            }
        }

        override fun closeEngine(engineId: String) {
            checkCaller()
            conversations.entries.filter { it.value.engineId == engineId }.forEach { (id, _) -> closeConversation(id) }
            engines.remove(engineId)?.engine?.let { runCatching { it.close() } }
        }
    }

    override fun onBind(intent: Intent) = host.asBinder()

    override fun onDestroy() {
        conversations.keys.toList().forEach { id ->
            conversations.remove(id)?.value?.let { runCatching { it.cancelProcess() }; runCatching { it.close() } }
        }
        engines.values.forEach { runCatching { it.engine.close() } }
        engines.clear()
        super.onDestroy()
    }

    private fun backend(name: String, threads: Int, npuRuntimeDirectory: String? = null): Backend = when (name) {
        "cpu" -> Backend.CPU(threads.coerceIn(1, 256))
        "gpu" -> Backend.GPU()
        "npu" -> Backend.NPU(npuRuntimeDirectory?.takeIf(String::isNotBlank) ?: applicationInfo.nativeLibraryDir)
        else -> error("LITERT_BACKEND_INVALID")
    }

    private fun speculationMode(value: String?): SpeculativeDecodingMode = runCatching {
        SpeculativeDecodingMode.valueOf(value.orEmpty())
    }.getOrDefault(SpeculativeDecodingMode.OFF)

    private fun messageForTurn(turn: JSONObject): Message {
        val text = turn.optString("text")
        val images = turn.optJSONArray("images") ?: JSONArray()
        if (images.length() == 0) return Message.user(text)
        val contents = ArrayList<Content>(images.length() + 1)
        for (index in 0 until images.length()) contents += imageContent(images.getString(index))
        if (text.isNotEmpty()) contents += Content.Text(text)
        require(contents.isNotEmpty()) { "LITERT_USER_MESSAGE_EMPTY" }
        return Message.user(Contents.of(contents))
    }

    private fun imageContent(reference: String): Content {
        if (reference.startsWith("data:image/", true)) {
            val comma = reference.indexOf(',')
            require(comma > 0 && reference.substring(0, comma).endsWith(";base64", true)) { "LITERT_IMAGE_DATA_URL_INVALID" }
            val bytes = Base64.decode(reference.substring(comma + 1), Base64.DEFAULT)
            require(bytes.isNotEmpty() && bytes.size <= LiteRtHostPayload.MAX_IMAGE_BYTES) { "LITERT_IMAGE_SIZE_INVALID" }
            return Content.ImageBytes(bytes)
        }
        val file = when {
            reference.startsWith("file://", true) -> Uri.parse(reference).path?.let(::File)
            reference.startsWith('/') -> File(reference)
            else -> null
        }
        require(file?.isFile == true) { "LITERT_IMAGE_FILE_INVALID" }
        return Content.ImageFile(file.absolutePath)
    }

    @OptIn(ExperimentalApi::class)
    private fun benchmarkInfo(conversation: Conversation): BenchmarkInfo? = runCatching { conversation.getBenchmarkInfo() }.getOrNull()

    private fun BenchmarkInfo?.toBundle() = Bundle().apply {
        val info = this@toBundle ?: return@apply
        putBoolean("available", true)
        putInt("maxNumTokens", info.maxNumTokens)
        putInt("lastPrefillTokenCount", info.lastPrefillTokenCount)
        putInt("lastDecodeTokenCount", info.lastDecodeTokenCount)
        putDouble("lastPrefillTokensPerSecond", info.lastPrefillTokensPerSecond)
        putDouble("lastDecodeTokensPerSecond", info.lastDecodeTokensPerSecond)
        putDouble("timeToFirstTokenInSecond", info.timeToFirstTokenInSecond)
    }

    private fun Bundle.requiredString(key: String): String = getString(key)?.takeIf(String::isNotBlank)
        ?: error("LITERT_CONFIG_${key}_REQUIRED")

    companion object {
        private const val MAX_SEEN_RUNS = 8_192
        private const val MAX_PENDING_CANCELS = 256
    }

    private class LiteRtHostCanceledException : RuntimeException("LITERT_RUN_CANCELED")
}

/** LiteRT-LM emits deltas, including text identical to earlier chunks. */
internal fun liteRtStreamDelta(contents: Contents): String = contents.contents
    .filterIsInstance<Content.Text>().joinToString("") { it.text }
