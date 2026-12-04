package io.github.mangi.nexo.agent.runtime

import io.github.zhh_lgtm.nexo.toolpermissions.AgentToolPolicy
import io.github.zhh_lgtm.nexo.metrics.LocalRuntimeBackend
import io.github.zhh_lgtm.nexo.metrics.LocalRuntimeMetrics
import io.github.mangi.nexo.agent.model.AgentContextSnapshot
import io.github.mangi.nexo.agent.model.AssistantScreenContextProjection

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Parcel
import android.os.ParcelFileDescriptor
import io.github.mangi.nexo.BuildConfig
import io.github.mangi.nexo.agent.model.AgentConversationCodec
import io.github.mangi.nexo.agent.model.AgentModelClient
import io.github.mangi.nexo.agent.prompt.PromptRunScope
import io.github.mangi.nexo.config.Prefs
import io.github.mangi.nexo.data.model.CustomBody
import io.github.mangi.nexo.data.model.CustomHeader
import io.github.mangi.nexo.data.model.ModelReasoningCapabilities
import io.github.mangi.nexo.data.model.ProviderAuthModes
import io.github.mangi.nexo.data.model.ReasoningEffort
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.encodeToString
import kotlinx.serialization.Serializable
import java.io.File
import kotlinx.serialization.json.Json

/**
 * AgentRuntime 跨进程通信协议。
 *
 * 入口进程通过 bind + Messenger 与模块自身进程的 [AgentRuntimeService] 通信：
 * 发送一次运行请求，接收事件流和最终结果。
 *
 * 不引入 AIDL：结构化字段使用 [Bundle]，图片正文使用 [ParcelFileDescriptor]，避免占用 Binder 事务缓冲区。
 */
internal object AgentRuntimeWire {
    const val MSG_READ_CONTEXT_RESULT = 15
    const val OP_CHAT = "chat"
    // Preserve the existing model session identity. It selects a schema shortcut, never authority.
    const val SOFTWARE_BUTLER_SESSION_ID = "nexo-app-control-console"
    const val OP_RESUME_INPUT = "resume_input"
    const val OP_COMPACT = "compact"
    const val OP_REWRITE_REPLY = "rewrite_reply"
    const val OP_MODEL_TASK = "model_task"
    const val OP_PACKAGE_ACTION = "package_action"
    const val OP_DIRECT_MEDIA = "direct_media"

    const val AGENT_UI_HANDOFF_SOURCE = "agent_ui"
    const val NEXO_VOICE_HANDOFF_SOURCE = "nexo_voice"
    const val MEETING_HANDOFF_SOURCE = "meeting"
    const val SCHEDULED_TASK_HANDOFF_SOURCE = "scheduled_task"

    internal class PayloadTooLargeException(sizeBytes: Int) : IllegalArgumentException(
        "Agent Runtime 请求元数据过大（$sizeBytes bytes）；请缩短输入或会话历史后重试"
    )

    /** bind 获取服务端 Messenger 的 Intent action。 */
    const val ACTION_BIND = "io.github.mangi.nexo.agent.runtime.BIND"

    // Messenger.what
    /** client -> service：开始一次 Agent 运行，[Message.replyTo] 携带 client Messenger。 */
    const val MSG_START_RUN = 1

    /** service -> client：推送一个 [AgentEvent]。 */
    const val MSG_EVENT = 2

    /** service -> client：最终结果。 */
    const val MSG_RESULT = 3

    /** client -> service：取消当前运行。 */
    const val MSG_CANCEL = 4

    /** client -> service：确认一个最终结果已经被入口层成功展示。 */
    const val MSG_ACK_RESULT = 5

    /** client -> service：拉取尚未被入口层确认展示的最终结果。 */
    const val MSG_DRAIN_RESULTS = 6

    /** service -> client：返回一组尚未确认展示的最终结果。 */
    const val MSG_DRAIN_RESULTS_RESPONSE = 7

    const val RESULT_PAGE_SIZE = 8
    const val KEY_RESULT_AFTER_CREATED_AT = "result_after_created_at"
    const val KEY_RESULT_AFTER_RUN_ID = "result_after_run_id"

    /** service -> client：请求图片已经摄取，入口进程可以关闭文件描述符并删除临时文件。 */
    const val MSG_REQUEST_INGESTED = 8

    /** client -> service：查询当前仍在执行或提交终态的 run。 */
    const val MSG_QUERY_ACTIVE_RUN = 9

    /** service -> client：返回当前 active runId；空字符串表示没有。 */
    const val MSG_QUERY_ACTIVE_RUN_RESPONSE = 10

    /** client -> service：重新订阅指定 run 的安全事件重放、实时事件和最终结果。 */
    const val MSG_ATTACH_RUN = 11

    /** service -> client：返回是否成功重新订阅指定 run。 */
    const val MSG_ATTACH_RUN_RESPONSE = 12

    /** client -> service：枚举已接纳、尚未发布终态的运行。 */
    const val MSG_QUERY_ACTIVE_RUNS = 16

    /** service -> client：返回各运行的会话归属与当前阶段。 */
    const val MSG_QUERY_ACTIVE_RUNS_RESPONSE = 17
    const val MSG_SUPPLEMENT = 18
    const val MSG_SUPPLEMENT_RESPONSE = 19
    const val MSG_SAVE_OWNER_GOAL = 20
    const val MSG_SAVE_OWNER_GOAL_RESPONSE = 21

    // The source namespace and installed application id are intentionally different in this fork.
    // Resolve the component from the generated build metadata so Runtime binding follows the APK.
    private val MODULE_PACKAGE = BuildConfig.APPLICATION_ID
    private const val SERVICE_CLASS = "io.github.mangi.nexo.agent.runtime.AgentRuntimeService"

    private const val KEY_TYPE = "type"
    private const val KEY_RUN_ID = "run_id"
    private const val KEY_COMPACTION_START = "compaction_start"
    private const val KEY_COMPACTION_END = "compaction_end"
    private const val KEY_COMPACTION_RANGES = "compaction_ranges"
    private const val KEY_PROMPT = "prompt"
    private const val KEY_ASSISTANT_SCREEN_CONTEXT = "assistant_screen_context"
    private const val KEY_MODEL_SESSION_ID = "model_session_id"
    private const val KEY_PROVIDER_ID = "provider_id"
    private const val KEY_PROVIDER_NAME = "provider_name"
    private const val KEY_PROVIDER_TYPE = "provider_type"
    private const val KEY_PROVIDER_SOURCE_TYPE = "provider_source_type"
    private const val KEY_BASE_URL = "base_url"
    private const val KEY_API_KEY = "api_key"
    private const val KEY_AUTH_MODE = "auth_mode"
    private const val KEY_MODEL = "model"
    private const val KEY_MODEL_DISPLAY_NAME = "model_display_name"
    private const val KEY_CONTEXT_WINDOW = "context_window"
    private const val KEY_AUTO_COMPACTION_ENABLED = "auto_compaction_enabled"
    private const val KEY_SYSTEM_PROMPT = "system_prompt"
    private const val KEY_ANTHROPIC_VERSION = "anthropic_version"
    private const val KEY_OPENAI_ENDPOINT_MODE = "openai_endpoint_mode"
    private const val KEY_SUPPORTS_SEARCH_SUGGESTIONS = "supports_search_suggestions"
    private const val KEY_SUPPORTS_TOOLS = "supports_tools"
    private const val KEY_SUPPORTS_STRUCTURED_OUTPUT = "supports_structured_output"
    private const val KEY_SUPPORTS_IMAGE_INPUT = "supports_image_input"
    private const val KEY_HOSTED_WEB_SEARCH_ENABLED = "hosted_web_search_enabled"
    private const val KEY_QUIET_PROGRESS = "quiet_progress"
    private const val KEY_GEMINI_ENDPOINT_MODE = "gemini_endpoint_mode"
    private const val KEY_TERMINAL_TOOLS = "terminal_tools"
    private const val KEY_BROWSER_TOOLS = "browser_tools"
    private const val KEY_DEVICE_DIRECT_TOOLS = "device_direct_tools"
    private const val KEY_DEVICE_SENSITIVE_READ_TOOLS = "device_sensitive_read_tools"
    private const val KEY_DEVICE_SENSITIVE_ACTION_TOOLS = "device_sensitive_action_tools"
    private const val KEY_SUBAGENT_TOOLS = "subagent_tools"
    private const val KEY_THINKING_ENABLED = "thinking_enabled"
    private const val KEY_REASONING_EFFORT = "reasoning_effort"
    private const val KEY_REASONING_CAPABILITIES_JSON = "reasoning_capabilities_json"
    private const val KEY_EXTRA_BODY_JSON = "extra_body_json"
    private const val KEY_CUSTOM_HEADERS_JSON = "custom_headers_json"
    private const val KEY_CUSTOM_BODY_JSON = "custom_body_json"
    private const val KEY_IMAGES = "images"
    private const val KEY_HISTORY = "history"
    private const val KEY_CONTENT_JSON = "content_json"
    private const val KEY_TOOL_CALL_ID = "tool_call_id"
    private const val KEY_TOOL_CALLS_JSON = "tool_calls_json"
    private const val KEY_ROLE = "role"
    private const val KEY_DATA_URL = "data_url"
    private const val KEY_IMAGE_URL = "image_url"
    private const val KEY_IMAGE_FD = "image_fd"
    private const val KEY_MIME_TYPE = "mime_type"
    private const val KEY_BYTES = "bytes"
    private const val KEY_WIDTH = "width"
    private const val KEY_HEIGHT = "height"
    private const val KEY_SOURCE = "source"
    private const val KEY_PRESERVE_ORIGINAL = "preserve_original"
    private const val KEY_OK = "ok"
    private const val KEY_CONTENT = "content"
    private const val KEY_REASONING_CONTENT = "reasoning_content"
    private const val KEY_ERROR = "error"
    private const val KEY_RESULT = "result"
    private const val KEY_TRANSCRIPT_JSON = "transcript_json"
    private const val KEY_HANDOFF = "handoff"
    private const val KEY_HANDOFF_ID = "handoff_id"
    private const val KEY_HANDOFF_SOURCE = "handoff_source"
    private const val KEY_HANDOFF_PAYLOAD = "handoff_payload"
    private const val KEY_HANDOFF_DISMISS_ENTRY_SURFACE_ON_FOREGROUND_OPERATION =
        "handoff_dismiss_entry_surface_on_foreground_operation"
    private const val KEY_TOOL_ALLOWLIST = "tool_allowlist"
    private const val KEY_TOOL_DENYLIST = "tool_denylist"
    private const val KEY_PROMPT_SCOPE_JSON = "prompt_scope_json"
    private const val LEGACY_BREENO_HANDOFF_SOURCE = "breeno"
    private const val KEY_CREATED_AT = "created_at"
    private const val KEY_RESULTS = "results"
    private const val MAX_RESULT_CONTENT_CHARS = 64_000
    private const val MAX_RESULT_REASONING_CHARS = 32_000
    private const val MAX_DRAIN_CONTENT_CHARS = 16_000
    private const val MAX_DRAIN_REASONING_CHARS = 4_000
    /** 排空结果只携带暂停摘要本身；正文仍走上限更低的预览通道。 */
    private const val MAX_DRAIN_PAUSE_CHARS = 16_384
    private const val MAX_PAUSE_QUESTION_CHARS = 2_000
    private const val MAX_PAUSE_OPTION_CHARS = 200
    private const val MAX_PAUSE_OPTIONS = 8
    private const val MAX_PAUSE_REASON_CHARS = 600
    private const val MAX_PAUSE_SETTLED_CALLS = 32
    private const val MAX_PAUSE_IDENTITY_CHARS = 128
    private const val TRUNCATED_SUFFIX = "\n\n[跨进程预览过长，已省略中段并保留结尾]\n\n"
    private const val MAX_START_REQUEST_PARCEL_BYTES = 768 * 1024

    data class RunRequest(
        val runId: String,
        val prompt: String,
        val config: AgentModelClient.ModelConfig,
        val images: List<AgentModelClient.ModelImage>,
        val history: List<AgentModelClient.ConversationMessage> = emptyList(),
        val handoff: EntryHandoff? = null,
        val modelSessionId: String = "",
        val operation: String = OP_CHAT,
        val rewriteTargetMessageId: String? = null,
        val assistantScreenContext: String = "",
        val toolPolicy: AgentToolPolicy = AgentToolPolicy.UNRESTRICTED,
        val compactionSelection: IntRange? = null,
        val compactionSelections: List<IntRange> = emptyList(),
        val promptScope: PromptRunScope = PromptRunScope(),
        val a2aLocalApproval: A2ALocalApprovalGrant? = null,
        /** Independently supplied execution facts; never parsed from remote A2A metadata. */
        val a2aContinuationCount: Int? = null,
        /**
         * Local digests of inbound A2A calls that already settled before an owner approval.
         * The runtime blocks an identical tool, effect and canonical-argument call instead of
         * executing it again. Never populated from remote metadata.
         */
        val a2aSettledCalls: List<String> = emptyList(),
        val quietProgress: Boolean = false,
        /** Private command input, not part of the persisted result handoff. */
        val directMediaArguments: String? = null,
        /** Already loaded into a scheduled workflow step's input; used only for quality accounting. */
        val preloadedWorkflowSkill: PreloadedWorkflowSkill? = null,
        /** Origin-computed restriction for this task. Never copied from remote metadata. */
        val onDeviceOnly: Boolean = false,
    ) {
        // 旧入口沿用会话 handoff；无持久会话的入口以首个 run 为会话起点。
        val effectiveModelSessionId: String
            get() = modelSessionId.ifBlank {
                handoff?.takeIf { it.source == AGENT_UI_HANDOFF_SOURCE }
                    ?.let { AgentUiHandoffPayload.from(it.payload).conversationId }
                    ?.takeIf { it.isNotBlank() } ?: runId
            }
    }

    data class PreloadedWorkflowSkill(val id: String, val tools: List<String>)

    /** Internal IPC only. Never populated from remote A2A metadata. */
    data class A2ALocalApprovalGrant(
        val taskId: String,
        val messageId: String,
        val continuationCount: Int,
        val allowedTools: Set<String>,
        /** Stable `toolName=EffectClass` pairs accepted by this one-turn grant. */
        val allowedToolEffects: Set<String>,
        val originalGrantFingerprint: String,
        val currentGrantFingerprint: String,
        /** Exact call released by this one-shot approval; every other call stays gated or denied. */
        val pendingTool: String = "",
        val pendingEffect: String = "",
        val pendingArgumentsDigest: String = "",
    )

    enum class RunPhase(val wireValue: String) {
        Preparing("preparing"),
        Running("running"),
        WaitingForGui("waiting_for_gui"),
        WaitingForAuthorization("waiting_for_authorization"),
        WaitingForInput("waiting_for_input"),
        Paused("paused"),
        Committing("committing");

        companion object {
            fun fromWireValue(value: String): RunPhase = entries.firstOrNull { it.wireValue == value } ?: Running
        }
    }

    data class ActiveRunSnapshot(
        val runId: String,
        val conversationId: String,
        val phase: RunPhase = RunPhase.Running,
        val operation: String = OP_CHAT,
        val handoffSource: String = "",
        val hostStatesJson: String = "[]",
    )

    /**
     * 单张图片在 IPC 层的表示。远程 URL 可直接放入 Bundle，本地或内联图片只传只读文件描述符。
     */
    data class WireImage(
        val remoteUrl: String? = null,
        val fileDescriptor: ParcelFileDescriptor? = null,
        val mimeType: String,
        val bytes: Int,
        val width: Int? = null,
        val height: Int? = null,
        val source: String = "unknown",
        val preserveOriginal: Boolean = false,
    )

    /** 接收端在后台完成图片物化前持有文件描述符；关闭后不可再次使用。 */
    class IncomingRunRequest internal constructor(
        val request: RunRequest,
        val images: List<WireImage>,
        private val textBundle: Bundle? = null,
    ) : Closeable {
        private val closed = AtomicBoolean(false)

        val hasDeferredPrompt: Boolean get() = textBundle?.let { AgentWireText.hasDescriptor(it, KEY_PROMPT) } == true

        fun materializeText(): RunRequest {
            check(!closed.get()) { "Request already closed" }
            return textBundle?.let { requestFromBundle(it, emptyList(), readText = true) } ?: request
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            textBundle?.let(AgentWireText::close)
            images.forEach { image -> runCatching { image.fileDescriptor?.close() } }
        }
    }

    @Serializable
    data class RunResult(
        val runId: String,
        val ok: Boolean,
        val content: String,
        val error: String? = null,
        val reasoningContent: String = "",
        val transcript: List<AgentModelClient.ConversationMessage> = emptyList(),
        val contextSnapshot: AgentContextSnapshot? = null,
        val contextSnapshotRef: String = "",
        val operation: String = OP_CHAT,
        val rewriteTargetMessageId: String? = null,
        val failureCode: String? = null,
        /**
         * Set when the run stopped because only the caller of this runtime can unblock it.
         * Carries a bounded, non-secret summary; never the private local transcript.
         */
        val pause: RunPause? = null,
        val onDeviceOnly: Boolean? = null,
    )

    /**
     * Safe description of a run that stopped waiting for a caller decision. Entry surfaces that
     * cannot answer on the user's behalf (an inbound A2A peer, for example) map this to their own
     * waiting state instead of inventing an answer or replaying the turn.
     */
    @Serializable
    data class RunPause(
        val kind: String,
        val question: String = "",
        val options: List<String> = emptyList(),
        val allowFreeText: Boolean = true,
        val reason: String = "",
        /** Local identity of the call waiting for owner approval; never a remote field. */
        val pendingCallId: String = "",
        val pendingTool: String = "",
        val pendingEffect: String = "",
        val pendingArgumentsDigest: String = "",
        /** True only if this pause cannot prove the pending call never started. */
        val pendingExecuted: Boolean = false,
        /** tool|effect|argumentsDigest of calls that already settled in this turn. */
        val settledCalls: List<String> = emptyList(),
        val settledEffectful: Boolean = false,
    ) {
        companion object {
            const val KIND_INPUT_REQUIRED = "INPUT_REQUIRED"
            const val KIND_AUTH_REQUIRED = "AUTH_REQUIRED"
        }
    }

    data class EntryHandoff(
        val id: String,
        val source: String,
        val payload: String,
        val dismissEntrySurfaceOnForegroundOperation: Boolean = false
    )

    data class CompletedRun(
        val handoff: EntryHandoff,
        val result: RunResult,
        val createdAt: Long
    )

    fun serviceIntent(): Intent =
        Intent(ACTION_BIND).setComponent(ComponentName(MODULE_PACKAGE, SERVICE_CLASS))

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    fun toBundle(request: RunRequest, images: List<WireImage>, payloadDirectory: File? = null): Bundle {
        require(images.size == request.images.size) { "图片传输项与请求图片数量不一致" }
        val imageBundles = images.map { image ->
            require((image.remoteUrl == null) xor (image.fileDescriptor == null)) {
                "图片传输项必须且只能包含远程 URL 或文件描述符"
            }
            Bundle().apply {
                image.remoteUrl?.let { putString(KEY_IMAGE_URL, it) }
                image.fileDescriptor?.let { putParcelable(KEY_IMAGE_FD, it) }
                putString(KEY_MIME_TYPE, image.mimeType)
                putInt(KEY_BYTES, image.bytes)
                image.width?.let { putInt(KEY_WIDTH, it) }
                image.height?.let { putInt(KEY_HEIGHT, it) }
                putString(KEY_SOURCE, image.source)
                putBoolean(KEY_PRESERVE_ORIGINAL, image.preserveOriginal)
            }
        }
        return requestBundle(request, imageBundles, payloadDirectory)
    }

    /** 兼容旧客户端与协议测试；新请求不得通过 Binder 内联图片正文。 */
    fun toLegacyBundle(request: RunRequest): Bundle = requestBundle(
        request = request,
        imageBundles = request.images.map { image ->
            Bundle().apply {
                putString(KEY_DATA_URL, image.reference)
                putString(KEY_MIME_TYPE, image.mimeType)
                putInt(KEY_BYTES, image.bytes)
                image.width?.let { putInt(KEY_WIDTH, it) }
                image.height?.let { putInt(KEY_HEIGHT, it) }
                putString(KEY_SOURCE, image.source)
                putBoolean(KEY_PRESERVE_ORIGINAL, image.preserveOriginal)
            }
        },
    )

    private fun requestBundle(request: RunRequest, imageBundles: List<Bundle>, payloadDirectory: File? = null): Bundle = Bundle().apply {
        require(request.assistantScreenContext.length <= AssistantScreenContextProjection.MAX_CHARS) {
            "助理屏幕上下文超过容量预算"
        }
        AgentWireText.put(this, "history_json", AgentConversationCodec.encodeTranscriptForStorage(request.history), payloadDirectory)
        putString(KEY_RUN_ID, request.runId)
        AgentWireText.put(this, KEY_PROMPT, request.prompt, payloadDirectory)
        putString(KEY_ASSISTANT_SCREEN_CONTEXT, request.assistantScreenContext)
        putString(KEY_MODEL_SESSION_ID, request.modelSessionId)
        putString(KEY_PROVIDER_ID, request.config.providerId)
        putString(KEY_PROVIDER_NAME, request.config.providerName)
        putString(KEY_PROVIDER_TYPE, request.config.providerType)
        putString(KEY_PROVIDER_SOURCE_TYPE, request.config.providerSourceType)
        putString(KEY_BASE_URL, request.config.baseUrl)
        putString(KEY_AUTH_MODE, request.config.authMode)
        putString(KEY_API_KEY, request.config.apiKey.takeIf { request.config.authMode == ProviderAuthModes.API_KEY }.orEmpty())
        putString(KEY_MODEL, request.config.model)
        putString(KEY_MODEL_DISPLAY_NAME, request.config.modelDisplayName)
        putString("operation", request.operation)
        request.directMediaArguments?.let {
            require(request.operation == OP_DIRECT_MEDIA && it.length <= RuntimeDirectMediaActions.MAX_ARGUMENT_CHARS)
            putString("direct_media_arguments", it)
        }
        request.compactionSelection?.let { putInt(KEY_COMPACTION_START, it.first); putInt(KEY_COMPACTION_END, it.last) }
        if (request.compactionSelections.isNotEmpty()) {
            val flat = IntArray(request.compactionSelections.size * 2)
            request.compactionSelections.forEachIndexed { idx, r ->
                flat[idx * 2] = r.first
                flat[idx * 2 + 1] = r.last
            }
            putIntArray(KEY_COMPACTION_RANGES, flat)
        }
        request.rewriteTargetMessageId?.let { putString("rewrite_target_message_id", it) }
        request.config.contextWindow?.let { putInt(KEY_CONTEXT_WINDOW, it) }
        putBoolean(KEY_AUTO_COMPACTION_ENABLED, request.config.autoCompactionEnabled)
        AgentWireText.put(this, KEY_SYSTEM_PROMPT, request.config.systemPrompt, payloadDirectory)
        putString(KEY_ANTHROPIC_VERSION, request.config.anthropicVersion)
        putString(KEY_OPENAI_ENDPOINT_MODE, request.config.openAiEndpointMode)
        putBoolean(KEY_HOSTED_WEB_SEARCH_ENABLED, request.config.hostedWebSearchEnabled)
        putString(KEY_GEMINI_ENDPOINT_MODE, request.config.geminiEndpointMode)
        putBoolean(KEY_SUPPORTS_SEARCH_SUGGESTIONS, request.config.supportsSearchSuggestions)
        putBoolean(KEY_SUPPORTS_TOOLS, request.config.supportsTools)
        putBoolean(KEY_SUPPORTS_STRUCTURED_OUTPUT, request.config.supportsStructuredOutput)
        putBoolean(KEY_SUPPORTS_IMAGE_INPUT, request.config.supportsImageInput)
        putBoolean(KEY_TERMINAL_TOOLS, request.config.terminalTools)
        putBoolean(KEY_BROWSER_TOOLS, request.config.browserTools)
        putBoolean(KEY_DEVICE_DIRECT_TOOLS, request.config.deviceDirectTools)
        putBoolean(KEY_DEVICE_SENSITIVE_READ_TOOLS, request.config.deviceSensitiveReadTools)
        putBoolean(KEY_DEVICE_SENSITIVE_ACTION_TOOLS, request.config.deviceSensitiveActionTools)
        putBoolean(KEY_SUBAGENT_TOOLS, request.config.subagentTools)
        putBoolean(KEY_THINKING_ENABLED, request.config.effectiveReasoningEffort.enablesReasoning)
        putString(KEY_REASONING_EFFORT, request.config.effectiveReasoningEffort.wireValue)
        request.config.reasoningCapabilities?.let {
            putString(KEY_REASONING_CAPABILITIES_JSON, json.encodeToString(it))
        }
        putString(KEY_EXTRA_BODY_JSON, request.config.extraBodyJson)
        putString(KEY_CUSTOM_HEADERS_JSON, json.encodeToString(request.config.customHeaders))
        putString(KEY_CUSTOM_BODY_JSON, json.encodeToString(request.config.customBody))
        request.toolPolicy.allowedTools?.let {
            putStringArrayList(KEY_TOOL_ALLOWLIST, ArrayList(it))
        }
        putStringArrayList(KEY_TOOL_DENYLIST, ArrayList(request.toolPolicy.disallowedTools))
        putString(KEY_PROMPT_SCOPE_JSON, request.promptScope.toJson().toString())
        request.handoff?.let { putBundle(KEY_HANDOFF, toBundle(it)) }
        if (request.quietProgress) putBoolean(KEY_QUIET_PROGRESS, true)
        if (request.onDeviceOnly) putBoolean("on_device_only", true)
        request.preloadedWorkflowSkill?.let {
            putString("preloaded_workflow_skill", it.id)
            putStringArrayList("preloaded_workflow_skill_tools", ArrayList(it.tools))
        }
        request.a2aLocalApproval?.let { grant ->
            putBundle("a2a_local_approval", Bundle().apply {
                putString("task_id", grant.taskId); putString("message_id", grant.messageId)
                putInt("continuation_count", grant.continuationCount)
                putStringArrayList("allowed_tools", ArrayList(grant.allowedTools))
                putStringArrayList("allowed_tool_effects", ArrayList(grant.allowedToolEffects))
                putString("original_fingerprint", grant.originalGrantFingerprint)
                putString("current_fingerprint", grant.currentGrantFingerprint)
                putString("pending_tool", grant.pendingTool)
                putString("pending_effect", grant.pendingEffect)
                putString("pending_arguments_digest", grant.pendingArgumentsDigest)
            })
        }
        request.a2aContinuationCount?.let { putInt("a2a_continuation_count", it) }
        if (request.a2aSettledCalls.isNotEmpty()) {
            putStringArrayList("a2a_settled_calls", ArrayList(request.a2aSettledCalls))
        }
        putParcelableArrayList(
            KEY_HISTORY,
            ArrayList(AgentConversationCodec.decodeTranscript(AgentLegacyConversationProjection.encode(request.history, AgentLegacyConversationProjection.DIRECT_CHARS)).map { message ->
                Bundle().apply {
                    putString(KEY_ROLE, message.role)
                    putString(KEY_CONTENT, message.content)
                    putString(KEY_CONTENT_JSON, message.contentJson)
                    putString(KEY_TOOL_CALL_ID, message.toolCallId)
                    putString(KEY_REASONING_CONTENT, message.reasoningContent)
                    putString(KEY_TOOL_CALLS_JSON, message.toolCallsJson)
                }
            })
        )
        putParcelableArrayList(
            KEY_IMAGES,
            ArrayList(imageBundles)
        )
    }.also { bundle ->
        try { requireStartRequestWithinBinderBudget(bundle) } catch (failure: Exception) {
            AgentWireText.close(bundle)
            throw failure
        }
    }

    fun incomingRunRequestFromBundle(bundle: Bundle): IncomingRunRequest {
        val images = mutableListOf<WireImage>()
        try {
            bundle.getParcelableArrayList(KEY_IMAGES, Bundle::class.java).orEmpty().forEach { image ->
                val descriptor = image.getParcelable(KEY_IMAGE_FD, ParcelFileDescriptor::class.java)
                val reference = image.getString(KEY_IMAGE_URL)
                    ?: image.getString(KEY_DATA_URL) // 兼容升级前仍内联 data URL 的入口进程。
                require((reference == null) xor (descriptor == null)) {
                    "图片传输项必须且只能包含引用或文件描述符"
                }
                images += WireImage(
                    remoteUrl = reference,
                    fileDescriptor = descriptor,
                    mimeType = image.getString(KEY_MIME_TYPE).orEmpty(),
                    bytes = image.getInt(KEY_BYTES),
                    width = image.optionalInt(KEY_WIDTH),
                    height = image.optionalInt(KEY_HEIGHT),
                    source = image.getString(KEY_SOURCE).orEmpty(),
                    preserveOriginal = image.getBoolean(KEY_PRESERVE_ORIGINAL, false),
                )
            }
            return IncomingRunRequest(
                request = requestFromBundle(bundle, images = emptyList(), readText = false),
                images = images,
                textBundle = bundle,
            )
        } catch (throwable: Throwable) {
            closeImageDescriptors(bundle)
            throw throwable
        }
    }

    /** 拒绝或解析失败的请求不会进入 [IncomingRunRequest]，需显式释放其中的描述符。 */
    fun closeImageDescriptors(bundle: Bundle?) {
        if (bundle != null) AgentWireText.close(bundle)
        runCatching {
            bundle?.getParcelableArrayList(KEY_IMAGES, Bundle::class.java).orEmpty().forEach { image ->
                runCatching { image.getParcelable(KEY_IMAGE_FD, ParcelFileDescriptor::class.java)?.close() }
            }
        }
    }

    /** 只用于无文件描述符的旧协议读取。 */
    fun runRequestFromBundle(bundle: Bundle): RunRequest =
        incomingRunRequestFromBundle(bundle).use { incoming ->
            require(incoming.images.none { it.fileDescriptor != null }) {
                "包含文件描述符的请求必须先在 Runtime 后台物化"
            }
            incoming.materializeText().copy(
                images = incoming.images.map { image ->
                    AgentModelClient.ModelImage(
                        reference = image.remoteUrl.orEmpty(),
                        mimeType = image.mimeType,
                        bytes = image.bytes,
                        width = image.width,
                        height = image.height,
                        source = image.source,
                        preserveOriginal = image.preserveOriginal,
                    )
                },
            )
        }

    private fun requestFromBundle(
        bundle: Bundle,
        images: List<AgentModelClient.ModelImage>,
        readText: Boolean,
    ): RunRequest = RunRequest(
            runId = bundle.getString(KEY_RUN_ID).orEmpty(),
            prompt = if (readText) AgentWireText.read(bundle, KEY_PROMPT).orEmpty() else bundle.getString(KEY_PROMPT).orEmpty(),
            assistantScreenContext = bundle.getString(KEY_ASSISTANT_SCREEN_CONTEXT).orEmpty().also {
                require(it.length <= AssistantScreenContextProjection.MAX_CHARS) { "助理屏幕上下文超过容量预算" }
            },
            operation = bundle.getString("operation")?.also { require(it in setOf(OP_CHAT, OP_RESUME_INPUT, OP_COMPACT, OP_REWRITE_REPLY, OP_MODEL_TASK, OP_PACKAGE_ACTION, OP_DIRECT_MEDIA)) } ?: OP_CHAT,
            compactionSelection = if (bundle.containsKey(KEY_COMPACTION_START) && bundle.containsKey(KEY_COMPACTION_END)) {
                bundle.getInt(KEY_COMPACTION_START)..bundle.getInt(KEY_COMPACTION_END)
            } else null,
            compactionSelections = bundle.getIntArray(KEY_COMPACTION_RANGES)?.let { flat ->
                buildList {
                    var i = 0
                    while (i + 1 < flat.size) {
                        add(flat[i]..flat[i + 1])
                        i += 2
                    }
                }
            }.orEmpty(),
            rewriteTargetMessageId = bundle.getString("rewrite_target_message_id")?.also {
                require(it.isNotBlank() && it.length <= 256) { "Invalid rewrite target" }
            },
            modelSessionId = bundle.getString(KEY_MODEL_SESSION_ID).orEmpty(),
            config = AgentModelClient.ModelConfig(
                providerId = bundle.getString(KEY_PROVIDER_ID).orEmpty(),
                providerName = bundle.getString(KEY_PROVIDER_NAME).orEmpty(),
                providerType = bundle.getString(KEY_PROVIDER_TYPE).orEmpty()
                    .ifBlank { io.github.mangi.nexo.data.model.ProviderTypes.OPENAI_COMPATIBLE },
                providerSourceType = bundle.getString(KEY_PROVIDER_SOURCE_TYPE).orEmpty(),
                baseUrl = bundle.getString(KEY_BASE_URL).orEmpty(),
                apiKey = bundle.getString(KEY_API_KEY).orEmpty().takeIf {
                    bundle.getString(KEY_AUTH_MODE, ProviderAuthModes.API_KEY) == ProviderAuthModes.API_KEY
                }.orEmpty(),
                authMode = bundle.getString(KEY_AUTH_MODE) ?: ProviderAuthModes.API_KEY,
                model = bundle.getString(KEY_MODEL).orEmpty(),
                modelDisplayName = bundle.getString(KEY_MODEL_DISPLAY_NAME).orEmpty(),
                contextWindow = bundle.optionalInt(KEY_CONTEXT_WINDOW),
                autoCompactionEnabled = bundle.getBoolean(
                    KEY_AUTO_COMPACTION_ENABLED,
                    Prefs.Keys.BOOLEAN_DEFAULTS.getValue(Prefs.Keys.AGENT_AUTO_COMPACTION_ENABLED),
                ),
                systemPrompt = if (readText) AgentWireText.read(bundle, KEY_SYSTEM_PROMPT).orEmpty() else "",
                anthropicVersion = bundle.getString(KEY_ANTHROPIC_VERSION).orEmpty()
                    .ifBlank { io.github.mangi.nexo.data.model.AnthropicProviderSetting.DEFAULT_ANTHROPIC_VERSION },
                openAiEndpointMode = bundle.getString(KEY_OPENAI_ENDPOINT_MODE).orEmpty()
                    .ifBlank { io.github.mangi.nexo.data.model.OpenAiEndpointMode.CHAT_COMPLETIONS },
                hostedWebSearchEnabled = bundle.getBoolean(KEY_HOSTED_WEB_SEARCH_ENABLED, false),
                geminiEndpointMode = bundle.getString(KEY_GEMINI_ENDPOINT_MODE).orEmpty(),
                supportsSearchSuggestions = bundle.getBoolean(KEY_SUPPORTS_SEARCH_SUGGESTIONS, false),
                // Missing capability fields come from older IPC payloads. Keep them closed,
                // matching the model database projection and avoiding unsupported provider fields.
                supportsTools = bundle.getBoolean(KEY_SUPPORTS_TOOLS, false),
                supportsStructuredOutput = bundle.getBoolean(KEY_SUPPORTS_STRUCTURED_OUTPUT, false),
                supportsImageInput = bundle.getBoolean(KEY_SUPPORTS_IMAGE_INPUT, false),
                terminalTools = bundle.getBoolean(KEY_TERMINAL_TOOLS),
                browserTools = if (bundle.containsKey(KEY_BROWSER_TOOLS)) {
                    bundle.getBoolean(KEY_BROWSER_TOOLS)
                } else {
                    true
                },
                deviceDirectTools = if (bundle.containsKey(KEY_DEVICE_DIRECT_TOOLS)) {
                    bundle.getBoolean(KEY_DEVICE_DIRECT_TOOLS)
                } else {
                    true
                },
                deviceSensitiveReadTools =
                    bundle.getBoolean(KEY_DEVICE_SENSITIVE_READ_TOOLS, false),
                deviceSensitiveActionTools =
                    bundle.getBoolean(KEY_DEVICE_SENSITIVE_ACTION_TOOLS, false),
                subagentTools = bundle.getBoolean(
                    KEY_SUBAGENT_TOOLS,
                    Prefs.Keys.BOOLEAN_DEFAULTS.getValue(Prefs.Keys.AGENT_SUBAGENT_ENABLED),
                ),
                thinkingEnabled = bundle.getBoolean(KEY_THINKING_ENABLED),
                reasoningEffort = if (bundle.containsKey(KEY_REASONING_EFFORT)) {
                    ReasoningEffort.fromWireValue(bundle.getString(KEY_REASONING_EFFORT))
                        ?: ReasoningEffort.DEFAULT
                } else {
                    ReasoningEffort.fromLegacy(bundle.getBoolean(KEY_THINKING_ENABLED))
                },
                reasoningCapabilities = decodeReasoningCapabilities(
                    bundle.getString(KEY_REASONING_CAPABILITIES_JSON)
                ),
                extraBodyJson = bundle.getString(KEY_EXTRA_BODY_JSON).orEmpty(),
                customHeaders = decodeCustomHeaders(bundle.getString(KEY_CUSTOM_HEADERS_JSON)),
                customBody = decodeCustomBody(bundle.getString(KEY_CUSTOM_BODY_JSON))
            ),
            history = if (!readText) emptyList() else AgentWireText.read(bundle, "history_json")?.let(AgentConversationCodec::decodeTranscript)
                ?: bundle.getParcelableArrayList(KEY_HISTORY, Bundle::class.java).orEmpty().map { message ->
                AgentModelClient.ConversationMessage(
                    role = message.getString(KEY_ROLE).orEmpty(),
                    content = message.getString(KEY_CONTENT).orEmpty(),
                    contentJson = message.getString(KEY_CONTENT_JSON).orEmpty(),
                    toolCallId = message.getString(KEY_TOOL_CALL_ID).orEmpty(),
                    reasoningContent = message.getString(KEY_REASONING_CONTENT).orEmpty(),
                    toolCallsJson = message.getString(KEY_TOOL_CALLS_JSON).orEmpty(),
                )
            },
            images = images,
            handoff = bundle.getBundle(KEY_HANDOFF)?.let(::entryHandoffFromBundle),
            toolPolicy = AgentToolPolicy(
                allowedTools = bundle.getStringArrayList(KEY_TOOL_ALLOWLIST),
                disallowedTools = bundle.getStringArrayList(KEY_TOOL_DENYLIST).orEmpty(),
            ),
            promptScope = PromptRunScope.fromJson(bundle.getString(KEY_PROMPT_SCOPE_JSON)),
            a2aLocalApproval = bundle.getBundle("a2a_local_approval")?.let { grant ->
                A2ALocalApprovalGrant(grant.getString("task_id").orEmpty(), grant.getString("message_id").orEmpty(),
                    grant.getInt("continuation_count"), grant.getStringArrayList("allowed_tools").orEmpty().toSet(),
                    grant.getStringArrayList("allowed_tool_effects").orEmpty().toSet(),
                    grant.getString("original_fingerprint").orEmpty(), grant.getString("current_fingerprint").orEmpty(),
                    grant.getString("pending_tool").orEmpty(), grant.getString("pending_effect").orEmpty(),
                    grant.getString("pending_arguments_digest").orEmpty())
            },
            a2aContinuationCount = if (bundle.containsKey("a2a_continuation_count")) {
                bundle.getInt("a2a_continuation_count")
            } else null,
            a2aSettledCalls = bundle.getStringArrayList("a2a_settled_calls").orEmpty().toList(),
            quietProgress = bundle.getBoolean(KEY_QUIET_PROGRESS, false),
            onDeviceOnly = bundle.getBoolean("on_device_only", false),
            preloadedWorkflowSkill = bundle.getString("preloaded_workflow_skill")?.let {
                PreloadedWorkflowSkill(it, bundle.getStringArrayList("preloaded_workflow_skill_tools").orEmpty())
            },
            directMediaArguments = bundle.getString("direct_media_arguments")?.also {
                require(bundle.getString("operation") == OP_DIRECT_MEDIA && it.length <= RuntimeDirectMediaActions.MAX_ARGUMENT_CHARS)
            },
        )

    fun toBundle(handoff: EntryHandoff): Bundle = Bundle().apply {
        putString(KEY_HANDOFF_ID, handoff.id)
        putString(KEY_HANDOFF_SOURCE, handoff.source)
        putString(KEY_HANDOFF_PAYLOAD, handoff.payload)
        putBoolean(
            KEY_HANDOFF_DISMISS_ENTRY_SURFACE_ON_FOREGROUND_OPERATION,
            handoff.dismissEntrySurfaceOnForegroundOperation
        )
    }

    fun entryHandoffFromBundle(bundle: Bundle): EntryHandoff {
        val source = bundle.getString(KEY_HANDOFF_SOURCE).orEmpty()
        return EntryHandoff(
            id = bundle.getString(KEY_HANDOFF_ID).orEmpty(),
            source = source,
            payload = bundle.getString(KEY_HANDOFF_PAYLOAD).orEmpty(),
            dismissEntrySurfaceOnForegroundOperation = if (
                bundle.containsKey(KEY_HANDOFF_DISMISS_ENTRY_SURFACE_ON_FOREGROUND_OPERATION)
            ) {
                bundle.getBoolean(KEY_HANDOFF_DISMISS_ENTRY_SURFACE_ON_FOREGROUND_OPERATION)
            } else {
                source == LEGACY_BREENO_HANDOFF_SOURCE
            }
        )
    }

    fun toBundle(result: RunResult, payloadDirectory: File? = null): Bundle =
        result.toBundle(compactForDrain = false, payloadDirectory)

    private fun RunResult.toBundle(compactForDrain: Boolean, payloadDirectory: File? = null): Bundle = Bundle().apply {
        if (!compactForDrain) AgentWireText.put(this, "complete_result_json", json.encodeToString(this@toBundle), payloadDirectory)
        putString("operation", operation)
        rewriteTargetMessageId?.let { putString("rewrite_target_message_id", it) }
        if (compactForDrain && runId.isNotBlank()) {
            putString("context_snapshot_ref", runId)
        } else {
            contextSnapshot?.encode()?.takeIf { it.length <= 16_384 }?.let { putString("context_snapshot", it) }
        }
        putString(KEY_RUN_ID, runId)
        putBoolean(KEY_OK, ok)
        onDeviceOnly?.let { putBoolean("on_device_only", it) }
        putString(
            KEY_CONTENT,
            content.boundedText(
                if (compactForDrain) MAX_DRAIN_CONTENT_CHARS else MAX_RESULT_CONTENT_CHARS
            ),
        )
        putString(
            KEY_REASONING_CONTENT,
            reasoningContent.boundedText(
                if (compactForDrain) MAX_DRAIN_REASONING_CHARS else MAX_RESULT_REASONING_CHARS
            ),
        )
        putString(KEY_ERROR, error?.boundedText(MAX_DRAIN_CONTENT_CHARS))
        failureCode?.let { putString("failure_code", it) }
        // 暂停详情不是正文预览：它决定 A2A 能否恢复待答问题/待批调用。排空结果也必须带上，
        // 否则客户端断连后 outbox 只剩 A2A_* 失败码，暂停无法在重连时恢复。
        pause?.let { pause ->
            val encoded = json.encodeToString(if (compactForDrain) pause.boundedForDrain() else pause)
            if (!compactForDrain || encoded.length <= MAX_DRAIN_PAUSE_CHARS) putString("pause_json", encoded)
        }
        putString(
            KEY_TRANSCRIPT_JSON,
            if (compactForDrain) {
                AgentLegacyConversationProjection.encode(transcript, AgentLegacyConversationProjection.DRAIN_CHARS)
            } else {
                AgentLegacyConversationProjection.encode(transcript, AgentLegacyConversationProjection.DIRECT_CHARS)
            },
        )
    }

    fun runResultFromBundle(bundle: Bundle): RunResult =
        AgentWireText.read(bundle, "complete_result_json")?.let { json.decodeFromString<RunResult>(it) } ?: RunResult(
            contextSnapshot = AgentContextSnapshot.decode(bundle.getString("context_snapshot")),
            contextSnapshotRef = bundle.getString("context_snapshot_ref").orEmpty(),
            operation = bundle.getString("operation") ?: OP_CHAT,
            rewriteTargetMessageId = bundle.getString("rewrite_target_message_id"),
            runId = bundle.getString(KEY_RUN_ID).orEmpty(),
            ok = bundle.getBoolean(KEY_OK),
            onDeviceOnly = if (bundle.containsKey("on_device_only")) bundle.getBoolean("on_device_only") else null,
            content = bundle.getString(KEY_CONTENT).orEmpty(),
            error = bundle.getString(KEY_ERROR),
            failureCode = bundle.getString("failure_code"),
            pause = pauseFromJson(bundle.getString("pause_json")),
            reasoningContent = bundle.getString(KEY_REASONING_CONTENT).orEmpty(),
            transcript = AgentConversationCodec.decodeTranscript(bundle.getString(KEY_TRANSCRIPT_JSON)),
        )

    /** 终端结果落 outbox 时复用同一 [RunPause] 编码，恢复时不需要第二套格式。 */
    fun pauseToJson(pause: RunPause): String = json.encodeToString(pause)

    /** 缺失、损坏或跨版本的暂停摘要按无暂停处理，绝不猜测。 */
    fun pauseFromJson(encoded: String?): RunPause? =
        encoded?.takeIf(String::isNotBlank)
            ?.let { value -> runCatching { json.decodeFromString<RunPause>(value) }.getOrNull() }

    fun toBundle(completedRun: CompletedRun): Bundle = completedRun.toBundle(compactForDrain = false)

    private fun CompletedRun.toBundle(compactForDrain: Boolean): Bundle = Bundle().apply {
        putBundle(KEY_HANDOFF, toBundle(handoff))
        putBundle(KEY_RESULT, result.toBundle(compactForDrain))
        putLong(KEY_CREATED_AT, createdAt)
    }

    fun completedRunFromBundle(bundle: Bundle): CompletedRun =
        CompletedRun(
            handoff = entryHandoffFromBundle(bundle.getBundle(KEY_HANDOFF) ?: Bundle()),
            result = runResultFromBundle(bundle.getBundle(KEY_RESULT) ?: Bundle()),
            createdAt = bundle.getLong(KEY_CREATED_AT)
        )

    fun completedResultsQueryBundle(source: String?, after: CompletedRun? = null): Bundle = Bundle().apply {
        putBoolean("complete_result_refs", true)
        putString("handoff_source", source)
        putLong(KEY_RESULT_AFTER_CREATED_AT, after?.createdAt ?: Long.MIN_VALUE)
        putString(KEY_RESULT_AFTER_RUN_ID, after?.result?.runId.orEmpty())
    }

    fun completedRunsToBundle(results: List<CompletedRun>): Bundle = Bundle().apply {
        putParcelableArrayList(
            KEY_RESULTS,
            ArrayList(results.map { it.toBundle(compactForDrain = true) }),
        )
    }

    fun completedRunsFromBundle(bundle: Bundle): List<CompletedRun> =
        bundle.getParcelableArrayList(KEY_RESULTS, Bundle::class.java)
            .orEmpty()
            .map(::completedRunFromBundle)

    fun ackBundle(runId: String): Bundle = Bundle().apply {
        putString(KEY_RUN_ID, runId)
    }

    fun activeRunsToBundle(runs: List<ActiveRunSnapshot>): Bundle = Bundle().apply {
        putParcelableArrayList("active_runs", ArrayList(runs.map { run ->
            Bundle().apply {
                putString(KEY_RUN_ID, run.runId)
                putString("conversation_id", run.conversationId)
                putString("phase", run.phase.wireValue)
                putString("operation", run.operation)
                putString("handoff_source", run.handoffSource)
                putString("host_states", run.hostStatesJson.take(64_000))
            }
        }))
    }

    fun activeRunsFromBundle(bundle: Bundle): List<ActiveRunSnapshot> =
        bundle.getParcelableArrayList("active_runs", Bundle::class.java).orEmpty().mapNotNull { item ->
            val runId = runIdFromBundle(item).takeIf(String::isNotBlank) ?: return@mapNotNull null
            ActiveRunSnapshot(
                runId = runId,
                conversationId = item.getString("conversation_id").orEmpty(),
                phase = RunPhase.fromWireValue(item.getString("phase").orEmpty()),
                operation = item.getString("operation") ?: OP_CHAT,
                handoffSource = item.getString("handoff_source").orEmpty(),
                hostStatesJson = item.getString("host_states") ?: "[]",
            )
        }

    fun attachRunResponseBundle(runId: String, attached: Boolean): Bundle = Bundle().apply {
        putString(KEY_RUN_ID, runId)
        putBoolean(KEY_OK, attached)
    }

    fun attachRunSucceeded(bundle: Bundle): Boolean = bundle.getBoolean(KEY_OK)

    fun runIdFromBundle(bundle: Bundle): String =
        bundle.getString(KEY_RUN_ID).orEmpty()

    private fun String.boundedText(maxChars: Int): String =
        if (length <= maxChars) {
            this
        } else {
            val available = (maxChars - TRUNCATED_SUFFIX.length).coerceAtLeast(2)
            val headChars = available * 3 / 5
            val tailChars = available - headChars
            take(headChars) + TRUNCATED_SUFFIX + takeLast(tailChars)
        }

    /**
     * 排空通道的暂停摘要：字段与生成端已有的校验上限一致，只截断不重写。
     * 仍由调用方在编码后检查总长度，超限时退回失败码，绝不发送被截断的半截 JSON。
     */
    private fun RunPause.boundedForDrain(): RunPause = copy(
        question = question.take(MAX_PAUSE_QUESTION_CHARS),
        options = options.take(MAX_PAUSE_OPTIONS).map { it.take(MAX_PAUSE_OPTION_CHARS) },
        reason = reason.take(MAX_PAUSE_REASON_CHARS),
        pendingCallId = pendingCallId.take(MAX_PAUSE_IDENTITY_CHARS),
        pendingTool = pendingTool.take(MAX_PAUSE_IDENTITY_CHARS),
        pendingEffect = pendingEffect.take(MAX_PAUSE_IDENTITY_CHARS),
        pendingArgumentsDigest = pendingArgumentsDigest.take(MAX_PAUSE_IDENTITY_CHARS),
        settledCalls = settledCalls.take(MAX_PAUSE_SETTLED_CALLS)
            .map { it.take(MAX_PAUSE_IDENTITY_CHARS * 2) },
    )

    private fun requireStartRequestWithinBinderBudget(bundle: Bundle) {
        val parcel = Parcel.obtain()
        val sizeBytes = try {
            parcel.writeBundle(bundle)
            parcel.dataSize()
        } finally {
            parcel.recycle()
        }
        if (sizeBytes > MAX_START_REQUEST_PARCEL_BYTES) {
            throw PayloadTooLargeException(sizeBytes)
        }
    }

    /** 将 [AgentEvent] 打包为可跨进程传递的 [Bundle]。 */
    fun eventToBundle(event: AgentEvent): Bundle = Bundle().apply {
        when (event) {
            is AgentEvent.PluginUiFrame -> {
                putString(KEY_TYPE, "plugin_ui_frame")
                putString("package_id", event.packageId); putString("digest", event.digest); putString("module_id", event.moduleId)
                putInt("sequence", event.sequence); putString("document_json", event.documentJson)
            }
            is AgentEvent.AccessibilityWaiting -> {
                putString(KEY_TYPE, "accessibility_wait")
                putInt("outage", event.outage)
                putString("phase", event.phase.wireValue)
            }
            is AgentEvent.GuiControlChanged -> {
                putString(KEY_TYPE, "gui_control_changed")
                putString("status", event.status.wireValue)
            }
            is AgentEvent.ApprovalChanged -> {
                putString(KEY_TYPE, "approval_changed")
                putString("approval_id", event.approvalId)
                putString("tool_name", event.toolName)
                putString("phase", event.phase.name)
            }
            is AgentEvent.RunStarted -> {
                putString(KEY_TYPE, "run_started")
                putInt("initial_images", event.initialImages)
                putInt("initial_image_bytes", event.initialImageBytes)
                putInt("tool_count", event.toolCount)
                putBoolean("terminal_tools", event.terminalTools)
            }

            is AgentEvent.RoundStarted -> {
                putString(KEY_TYPE, "round_started")
                putInt("round", event.round)
                putInt("message_count", event.messageCount)
            }

            is AgentEvent.ContextCompaction -> {
                putString(KEY_TYPE, "context_compaction")
                putString("operation_id", event.operationId)
                putString("phase", event.phase)
                event.tokensBefore?.let { putInt("tokens_before", it) }
                event.tokensAfter?.let { putInt("tokens_after", it) }
                putString("reason_code", event.reasonCode)
            }

            is AgentEvent.ModelRetryScheduled -> {
                putString(KEY_TYPE, "model_retry_scheduled")
                putInt("round", event.round)
                putInt("attempt", event.attempt)
                putInt("max_attempts", event.maxAttempts)
                putInt("delay_ms", event.delayMs)
                putString("reason_code", event.reasonCode)
            }

            is AgentEvent.ProviderRequestStarted -> {
                putString(KEY_TYPE, "provider_request_started")
                putInt("round", event.round)
            }

            is AgentEvent.ProviderResponseStarted -> {
                putString(KEY_TYPE, "provider_response_started")
                putInt("round", event.round)
                putInt("http_code", event.httpCode)
            }

            is AgentEvent.AssistantBlockStart -> {
                putString(KEY_TYPE, "assistant_block_start")
                putInt("round", event.round)
                putString("kind", event.kind.name)
                putInt("index", event.index)
                putString("block_id", event.blockId)
                putString("name", event.name)
            }

            is AgentEvent.AssistantBlockDelta -> {
                putString(KEY_TYPE, "assistant_block_delta")
                putInt("round", event.round)
                putString("kind", event.kind.name)
                putInt("index", event.index)
                putInt("delta_chars", event.deltaChars)
                putString("delta", event.delta)
            }

            is AgentEvent.AssistantBlockEnd -> {
                putString(KEY_TYPE, "assistant_block_end")
                putInt("round", event.round)
                putString("kind", event.kind.name)
                putInt("index", event.index)
                putString("block_id", event.blockId)
                putString("name", event.name)
                putInt("content_chars", event.contentChars)
                putString("replacement_content", event.replacementContent)
            }

            is AgentEvent.SearchSuggestions -> {
                require(SearchSuggestionsPayload.isValidHtml(event.html)) { "SEARCH_SUGGESTIONS_INVALID_PAYLOAD" }
                putString(KEY_TYPE, "search_suggestions")
                putInt("round", event.round)
                putInt("index", event.index)
                putString("html", event.html)
            }

            is AgentEvent.AssistantReceived -> {
                putString(KEY_TYPE, "assistant_received")
                putInt("round", event.round)
                putInt("content_chars", event.contentChars)
                putString("reasoning_content", event.reasoningContent)
                putStringArrayList("tool_names", ArrayList(event.toolNames))
                if (event.artifacts.isNotEmpty()) putString("artifacts", AgentArtifactReferenceCodec.encode(event.artifacts).toString())
            }

            is AgentEvent.UsageReceived -> {
                putString(KEY_TYPE, "usage_received")
                putInt("round", event.round)
                putTokenUsage(event.usage)
            }

            is AgentEvent.UserSupplementReceived -> {
                putString(KEY_TYPE, "user_supplement_received")
                putInt("index", event.index)
                putString("text", event.text)
                putString("queue_id", event.queueId)
            }

            is AgentEvent.ToolStarted -> {
                putString(KEY_TYPE, "tool_started")
                putInt("round", event.round)
                putString("tool_call_id", event.toolCallId)
                putString("name", event.name)
                putString("args_preview", event.argsPreview)
                event.command?.let { putString("command", it) }
            }

            is AgentEvent.ToolFinished -> {
                putString(KEY_TYPE, "tool_finished")
                putInt("round", event.round)
                putString("tool_call_id", event.toolCallId)
                putString("name", event.name)
                putString("result_summary", event.resultSummary)
                putInt("image_count", event.imageCount)
                putInt("image_bytes", event.imageBytes)
                event.success?.let { putBoolean("success", it) }
                if (event.effectUnknown) putBoolean("effect_unknown", true)
                event.command?.let { putString("command", it.boundedText(MAX_DRAIN_CONTENT_CHARS)) }
                event.artifactId?.let { putString("artifact_id", it) }
                event.artifactName?.let { putString("artifact_name", it) }
                if (event.artifacts.isNotEmpty()) putString("artifacts", AgentArtifactReferenceCodec.encode(event.artifacts).toString())
                event.workflowReference?.let { putString("workflow_reference", it) }
            }

            is AgentEvent.SubagentProgress -> {
                putString(KEY_TYPE, "subagent_progress")
                putInt("round", event.round)
                putString("tool_call_id", event.toolCallId)
                putString("subagent_id", event.subagentId)
                putString("subagent_type", event.subagentType)
                putString("snapshot_json", event.snapshotJson.boundedText(MAX_DRAIN_CONTENT_CHARS))
            }

            is AgentEvent.SubagentQueued -> {
                putString(KEY_TYPE, "subagent_queued")
                putInt("round", event.round)
                putString("tool_call_id", event.toolCallId)
                putString("subagent_type", event.subagentType)
                putInt("max_parallel_agents", event.maxParallelAgents)
                putInt("queue_position", event.queuePosition)
            }

            is AgentEvent.SubagentAdmitted -> {
                putString(KEY_TYPE, "subagent_admitted")
                putInt("round", event.round)
                putString("tool_call_id", event.toolCallId)
                putString("subagent_type", event.subagentType)
                putLong("waited_millis", event.waitedMillis)
            }

            is AgentEvent.HostedToolStarted -> {
                putString(KEY_TYPE, "hosted_tool_started")
                putInt("round", event.round)
                putString("tool_call_id", event.toolCallId)
                putString("name", event.name)
            }

            is AgentEvent.HostedToolFinished -> {
                putString(KEY_TYPE, "hosted_tool_finished")
                putInt("round", event.round)
                putString("tool_call_id", event.toolCallId)
                putString("name", event.name)
                putBoolean("success", event.success)
            }

            is AgentEvent.ToolImagesAttached -> {
                putString(KEY_TYPE, "tool_images_attached")
                putInt("round", event.round)
                putString("tool_name", event.toolName)
                putInt("image_count", event.imageCount)
                putInt("image_bytes", event.imageBytes)
            }

            is AgentEvent.RunFinished -> {
                putString(KEY_TYPE, "run_finished")
                putInt("round", event.round)
                putInt("content_chars", event.contentChars)
            }

            is AgentEvent.RunFailed -> {
                putString(KEY_TYPE, "run_failed")
                putString("reason", event.reason)
            }
        }
    }

    /** 将 [Bundle] 还原为 [AgentEvent]，无法识别时返回 null。 */
    fun eventFromBundle(bundle: Bundle): AgentEvent? = when (bundle.getString(KEY_TYPE)) {
        "approval_changed" -> RunApprovalPhase.entries.firstOrNull {
            it.name == bundle.getString("phase")
        }?.let { phase ->
            AgentEvent.ApprovalChanged(
                bundle.getString("approval_id").orEmpty(),
                bundle.getString("tool_name").orEmpty(),
                phase,
            )
        }
        "accessibility_wait" -> io.github.mangi.nexo.agent.accessibility.AccessibilityWaitPhase
            .fromWireValue(bundle.getString("phase").orEmpty())
            ?.let { AgentEvent.AccessibilityWaiting(bundle.getInt("outage"), it) }
        "gui_control_changed" -> GuiControlStatus.fromWireValue(bundle.getString("status").orEmpty())
            ?.let { AgentEvent.GuiControlChanged(it) }
        "run_started" -> AgentEvent.RunStarted(
            initialImages = bundle.getInt("initial_images"),
            initialImageBytes = bundle.getInt("initial_image_bytes"),
            toolCount = bundle.getInt("tool_count"),
            terminalTools = bundle.getBoolean("terminal_tools"),
        )

        "round_started" -> AgentEvent.RoundStarted(
            round = bundle.getInt("round"),
            messageCount = bundle.getInt("message_count"),
        )

        "context_compaction" -> AgentEvent.ContextCompaction(
            operationId = bundle.getString("operation_id").orEmpty(),
            phase = bundle.getString("phase").orEmpty(),
            tokensBefore = bundle.optionalInt("tokens_before"),
            tokensAfter = bundle.optionalInt("tokens_after"),
            reasonCode = bundle.getString("reason_code").orEmpty(),
        )
        "model_retry_scheduled" -> AgentEvent.ModelRetryScheduled(
            round = bundle.getInt("round"),
            attempt = bundle.getInt("attempt", 1),
            maxAttempts = bundle.getInt("max_attempts", 3),
            delayMs = bundle.getInt("delay_ms", 2_000),
            reasonCode = bundle.getString("reason_code").orEmpty(),
        )

        "provider_request_started" -> AgentEvent.ProviderRequestStarted(
            round = bundle.getInt("round"),
        )

        "provider_response_started" -> AgentEvent.ProviderResponseStarted(
            round = bundle.getInt("round"),
            httpCode = bundle.getInt("http_code"),
        )

        "assistant_block_start" -> AgentEvent.AssistantBlockStart(
            round = bundle.getInt("round"),
            kind = AgentEvent.AssistantBlockKind.valueOf(
                bundle.getString("kind").orEmpty()
            ),
            index = bundle.getInt("index"),
            blockId = bundle.getString("block_id"),
            name = bundle.getString("name"),
        )

        "assistant_block_delta" -> AgentEvent.AssistantBlockDelta(
            round = bundle.getInt("round"),
            kind = AgentEvent.AssistantBlockKind.valueOf(
                bundle.getString("kind").orEmpty()
            ),
            index = bundle.getInt("index"),
            deltaChars = bundle.getInt("delta_chars"),
            delta = bundle.getString("delta").orEmpty(),
        )

        "assistant_block_end" -> AgentEvent.AssistantBlockEnd(
            round = bundle.getInt("round"),
            kind = AgentEvent.AssistantBlockKind.valueOf(
                bundle.getString("kind").orEmpty()
            ),
            index = bundle.getInt("index"),
            blockId = bundle.getString("block_id"),
            name = bundle.getString("name"),
            contentChars = bundle.getInt("content_chars"),
            replacementContent = bundle.getString("replacement_content"),
        )

        "plugin_ui_frame" -> runCatching { AgentEvent.PluginUiFrame(bundle.getString("package_id").orEmpty(), bundle.getString("digest").orEmpty(),
            bundle.getString("module_id").orEmpty(), bundle.getInt("sequence"), bundle.getString("document_json").orEmpty()) }.getOrNull()
        "search_suggestions" -> bundle.getString("html")
            ?.takeIf(SearchSuggestionsPayload::isValidHtml)
            ?.let { html ->
                AgentEvent.SearchSuggestions(bundle.getInt("round"), bundle.getInt("index"), html)
                    .takeIf { it.round >= 0 && it.index >= 0 }
            }

        "assistant_received" -> AgentEvent.AssistantReceived(
            round = bundle.getInt("round"),
            contentChars = bundle.getInt("content_chars"),
            reasoningContent = bundle.getString("reasoning_content").orEmpty(),
            toolNames = bundle.getStringArrayList("tool_names").orEmpty(),
            artifacts = AgentArtifactReferenceCodec.decode(bundle.getString("artifacts")),
        )

        "usage_received" -> AgentEvent.UsageReceived(
            round = bundle.getInt("round"),
            usage = bundle.getTokenUsage(),
        )

        "user_supplement_received" -> AgentEvent.UserSupplementReceived(
            index = bundle.getInt("index"),
            text = bundle.getString("text").orEmpty(),
            queueId = bundle.getString("queue_id"),
        )

        "tool_started" -> AgentEvent.ToolStarted(
            round = bundle.getInt("round"),
            toolCallId = bundle.getString("tool_call_id").orEmpty(),
            name = bundle.getString("name").orEmpty(),
            argsPreview = bundle.getString("args_preview").orEmpty(),
            command = bundle.getString("command"),
        )

        "tool_finished" -> AgentEvent.ToolFinished(
            round = bundle.getInt("round"),
            toolCallId = bundle.getString("tool_call_id").orEmpty(),
            name = bundle.getString("name").orEmpty(),
            resultSummary = bundle.getString("result_summary").orEmpty(),
            imageCount = bundle.getInt("image_count"),
            imageBytes = bundle.getInt("image_bytes"),
            // 旧版本 Runtime 不发送 success，缺省为 null 由消费端回退判断
            success = if (bundle.containsKey("success")) bundle.getBoolean("success") else null,
            effectUnknown = bundle.getBoolean("effect_unknown", false),
            command = bundle.getString("command"),
            artifactId = bundle.getString("artifact_id")?.takeIf { it.matches(Regex("[A-Za-z0-9][A-Za-z0-9._:-]{0,255}")) },
            artifactName = bundle.getString("artifact_name")?.take(255),
            artifacts = AgentArtifactReferenceCodec.decode(bundle.getString("artifacts")),
            workflowReference = bundle.getString("workflow_reference")?.takeIf {
                it.matches(Regex("nexo-workflow://[a-f0-9]{64}/(?:plan|goal|notepad)/[a-f0-9]{64}"))
            },
        )

        "subagent_progress" -> AgentEvent.SubagentProgress(
            round = bundle.getInt("round"),
            toolCallId = bundle.getString("tool_call_id").orEmpty(),
            subagentId = bundle.getString("subagent_id").orEmpty(),
            subagentType = bundle.getString("subagent_type").orEmpty(),
            snapshotJson = bundle.getString("snapshot_json").orEmpty(),
        )

        "subagent_queued" -> AgentEvent.SubagentQueued(
            round = bundle.getInt("round"),
            toolCallId = bundle.getString("tool_call_id").orEmpty(),
            subagentType = bundle.getString("subagent_type").orEmpty(),
            maxParallelAgents = bundle.getInt("max_parallel_agents"),
            queuePosition = bundle.getInt("queue_position"),
        )

        "subagent_admitted" -> AgentEvent.SubagentAdmitted(
            round = bundle.getInt("round"),
            toolCallId = bundle.getString("tool_call_id").orEmpty(),
            subagentType = bundle.getString("subagent_type").orEmpty(),
            waitedMillis = bundle.getLong("waited_millis"),
        )

        "hosted_tool_started" -> AgentEvent.HostedToolStarted(
            round = bundle.getInt("round"),
            toolCallId = bundle.getString("tool_call_id").orEmpty(),
            name = bundle.getString("name").orEmpty(),
        )

        "hosted_tool_finished" -> AgentEvent.HostedToolFinished(
            round = bundle.getInt("round"),
            toolCallId = bundle.getString("tool_call_id").orEmpty(),
            name = bundle.getString("name").orEmpty(),
            success = bundle.getBoolean("success"),
        )

        "tool_images_attached" -> AgentEvent.ToolImagesAttached(
            round = bundle.getInt("round"),
            toolName = bundle.getString("tool_name").orEmpty(),
            imageCount = bundle.getInt("image_count"),
            imageBytes = bundle.getInt("image_bytes"),
        )

        "run_finished" -> AgentEvent.RunFinished(
            round = bundle.getInt("round"),
            contentChars = bundle.getInt("content_chars"),
        )

        "run_failed" -> AgentEvent.RunFailed(
            reason = bundle.getString("reason").orEmpty(),
        )

        else -> null
    }

    private fun Bundle.optionalInt(key: String): Int? =
        if (containsKey(key)) getInt(key) else null

    private fun Bundle.putTokenUsage(usage: AgentTokenUsage) {
        usage.contextTokens?.let { putInt("usage_context", it) }
        usage.inputTokens?.let { putInt("usage_input", it) }
        usage.outputTokens?.let { putInt("usage_output", it) }
        usage.reasoningTokens?.let { putInt("usage_reasoning", it) }
        usage.cachedTokens?.let { putInt("usage_cache", it) }
        putInt("usage_billing_basis", usage.billingBasis)
        usage.cacheWriteTokens?.let { putInt("usage_cache_write", it) }
        usage.toolUseTokens?.let { putInt("usage_tool_use", it) }
        usage.localRuntime?.let { metrics ->
            putString("local_runtime_backend", metrics.backend.name)
            putString("local_runtime_format", metrics.modelFormat)
            putString("local_runtime_model", metrics.modelId)
            metrics.backendDetail?.let { putString("local_runtime_backend_detail", it) }
            metrics.loadMs?.let { putLong("local_runtime_load_ms", it) }
            metrics.firstTokenMs?.let { putLong("local_runtime_first_token_ms", it) }
            metrics.observedFirstTokenMs?.let { putLong("local_runtime_observed_first_token_ms", it) }
            metrics.engineFirstTokenMs?.let { putLong("local_runtime_engine_first_token_ms", it) }
            metrics.decodeRateSource?.let { putString("local_runtime_decode_rate_source", it) }
            metrics.promptTokens?.let { putInt("local_runtime_prompt_tokens", it) }
            metrics.generatedTokens?.let { putInt("local_runtime_generated_tokens", it) }
            metrics.tokensPerSecond?.let { putDouble("local_runtime_tps", it) }
            metrics.promptCacheHitTokens?.let { putInt("local_runtime_cache_hit_tokens", it) }
            metrics.promptCacheReusedTokens?.let { putInt("local_runtime_cache_reused_tokens", it) }
            metrics.kvCacheUsedTokens?.let { putInt("local_runtime_kv_used", it) }
            metrics.kvCacheCapacityTokens?.let { putInt("local_runtime_kv_capacity", it) }
            metrics.contextWindow?.let { putInt("local_runtime_context_window", it) }
            metrics.prefillMs?.let { putLong("local_runtime_prefill_ms", it) }
            metrics.decodeMs?.let { putLong("local_runtime_decode_ms", it) }
            metrics.totalMs?.let { putLong("local_runtime_total_ms", it) }
            metrics.finishReason?.let { putString("local_runtime_finish_reason", it) }
            metrics.failureCode?.let { putString("local_runtime_failure_code", it) }
            putLong("local_runtime_started_at", metrics.startedAt)
            putLong("local_runtime_completed_at", metrics.completedAt)
        }
    }

    private fun Bundle.getTokenUsage(): AgentTokenUsage =
        AgentTokenUsage(
            contextTokens = optionalInt("usage_context"),
            inputTokens = optionalInt("usage_input"),
            outputTokens = optionalInt("usage_output"),
            reasoningTokens = optionalInt("usage_reasoning"),
            cachedTokens = optionalInt("usage_cache"),
            billingBasis = getInt("usage_billing_basis", AgentBillingTokens.UNKNOWN),
            cacheWriteTokens = optionalInt("usage_cache_write"),
            toolUseTokens = optionalInt("usage_tool_use"),
            localRuntime = getLocalRuntimeMetrics(),
        )

    private fun Bundle.getLocalRuntimeMetrics(): LocalRuntimeMetrics? {
        val backend = getString("local_runtime_backend")
            ?.let { runCatching { LocalRuntimeBackend.valueOf(it) }.getOrNull() }
            ?: return null
        val format = getString("local_runtime_format")?.takeIf { it.isNotBlank() } ?: return null
        val model = getString("local_runtime_model")?.takeIf { it.isNotBlank() } ?: return null
        return LocalRuntimeMetrics(
            backend = backend,
            modelFormat = format,
            modelId = model,
            backendDetail = getString("local_runtime_backend_detail"),
            loadMs = optionalLong("local_runtime_load_ms"),
            firstTokenMs = optionalLong("local_runtime_first_token_ms"),
            observedFirstTokenMs = optionalLong("local_runtime_observed_first_token_ms"),
            engineFirstTokenMs = optionalLong("local_runtime_engine_first_token_ms"),
            decodeRateSource = getString("local_runtime_decode_rate_source"),
            promptTokens = optionalInt("local_runtime_prompt_tokens"),
            generatedTokens = optionalInt("local_runtime_generated_tokens"),
            tokensPerSecond = optionalDouble("local_runtime_tps"),
            promptCacheHitTokens = optionalInt("local_runtime_cache_hit_tokens"),
            promptCacheReusedTokens = optionalInt("local_runtime_cache_reused_tokens"),
            kvCacheUsedTokens = optionalInt("local_runtime_kv_used"),
            kvCacheCapacityTokens = optionalInt("local_runtime_kv_capacity"),
            contextWindow = optionalInt("local_runtime_context_window"),
            prefillMs = optionalLong("local_runtime_prefill_ms"),
            decodeMs = optionalLong("local_runtime_decode_ms"),
            totalMs = optionalLong("local_runtime_total_ms"),
            finishReason = getString("local_runtime_finish_reason"),
            failureCode = getString("local_runtime_failure_code"),
            startedAt = optionalLong("local_runtime_started_at") ?: 0L,
            completedAt = optionalLong("local_runtime_completed_at") ?: 0L,
        )
    }

    private fun Bundle.optionalLong(key: String): Long? =
        if (containsKey(key)) getLong(key) else null

    private fun Bundle.optionalDouble(key: String): Double? =
        if (containsKey(key)) getDouble(key) else null

    private fun decodeCustomHeaders(raw: String?): List<CustomHeader> =
        if (raw.isNullOrBlank()) emptyList()
        else runCatching { json.decodeFromString<List<CustomHeader>>(raw) }.getOrDefault(emptyList())

    private fun decodeCustomBody(raw: String?): List<CustomBody> =
        if (raw.isNullOrBlank()) emptyList()
        else runCatching { json.decodeFromString<List<CustomBody>>(raw) }.getOrDefault(emptyList())

    private fun decodeReasoningCapabilities(raw: String?): ModelReasoningCapabilities? =
        if (raw.isNullOrBlank()) null
        else runCatching { json.decodeFromString<ModelReasoningCapabilities>(raw) }.getOrNull()

}
