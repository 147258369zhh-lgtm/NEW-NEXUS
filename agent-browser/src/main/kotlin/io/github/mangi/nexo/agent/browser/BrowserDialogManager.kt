package io.github.mangi.nexo.agent.browser

import android.webkit.JsPromptResult
import android.webkit.JsResult
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONArray
import org.json.JSONObject

data class BrowserPendingDialogInfo(
    val dialogId: String,
    val type: String,
    val url: String,
    val message: String,
    val defaultPrompt: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("dialog_id", dialogId)
        .put("type", type)
        .put("url", url)
        .put("message", message)
        .put("created_at_ms", createdAtMs)
        .apply { defaultPrompt?.let { put("default_prompt", it) } }
}

/**
 * Per-tab JS dialog queue (`alert`, `confirm`, `prompt`, `beforeunload`).
 * Prevents WebView from ever hanging when an agent triggers a JS dialog, by auto-dismissing
 * unresponded dialogs after [autoDismissMs].
 */
internal class BrowserDialogManager(
    val autoDismissMs: Long = DEFAULT_AUTO_DISMISS_MS,
) {
    private data class Entry(
        val info: BrowserPendingDialogInfo,
        val onAccept: (String?) -> Unit,
        val onDismiss: () -> Unit,
        var cancelTimeout: (() -> Unit)? = null,
        var resolved: Boolean = false,
    )

    private val lock = Any()
    private val seq = AtomicInteger(0)
    private val queue = ArrayDeque<Entry>()

    fun enqueue(
        type: String,
        url: String,
        message: String,
        defaultPrompt: String? = null,
        result: JsResult? = null,
        promptResult: JsPromptResult? = null,
        onAccept: ((String?) -> Unit)? = null,
        onDismiss: (() -> Unit)? = null,
        scheduleAutoDismiss: ((delayMs: Long, action: () -> Unit) -> () -> Unit)? = null,
    ): BrowserPendingDialogInfo {
        val cleanType = type.trim().lowercase().ifEmpty { "alert" }
        val info = BrowserPendingDialogInfo(
            dialogId = "dlg_${seq.incrementAndGet()}",
            type = cleanType,
            url = url.take(320),
            message = message.filterNot(Char::isISOControl).take(1_000),
            defaultPrompt = defaultPrompt?.filterNot(Char::isISOControl)?.take(400),
        )
        val acceptFn: (String?) -> Unit = onAccept ?: { text ->
            when {
                promptResult != null -> promptResult.confirm(text ?: defaultPrompt.orEmpty())
                result != null -> result.confirm()
            }
        }
        val dismissFn: () -> Unit = onDismiss ?: {
            when {
                promptResult != null -> promptResult.cancel()
                result != null -> result.cancel()
            }
        }
        val entry = Entry(info = info, onAccept = acceptFn, onDismiss = dismissFn)
        synchronized(lock) {
            if (queue.size >= MAX_PENDING_DIALOGS) {
                val oldest = queue.removeFirst()
                resolveLocked(oldest, accept = false, promptText = null)
            }
            queue.addLast(entry)
        }
        if (scheduleAutoDismiss != null && autoDismissMs > 0L) {
            entry.cancelTimeout = scheduleAutoDismiss(autoDismissMs) {
                autoDismiss(info.dialogId)
            }
        }
        return info
    }

    fun hasPending(): Boolean = synchronized(lock) { queue.isNotEmpty() }

    fun pendingList(): List<BrowserPendingDialogInfo> = synchronized(lock) { queue.map(Entry::info) }

    fun pendingToJson(): JSONArray = JSONArray().apply { pendingList().forEach { put(it.toJson()) } }

    fun handle(
        accept: Boolean,
        promptText: String? = null,
        dialogId: String? = null,
    ): BrowserPendingDialogInfo? {
        val entry = synchronized(lock) {
            val targetId = dialogId?.trim()?.takeIf(String::isNotBlank)
            val idx = if (targetId != null) {
                queue.indexOfFirst { it.info.dialogId == targetId }
            } else {
                if (queue.isEmpty()) -1 else 0
            }
            if (idx < 0) return null
            queue.removeAt(idx)
        }
        resolveEntry(entry, accept = accept, promptText = promptText)
        return entry.info
    }

    fun dismissAll() {
        val toDismiss = synchronized(lock) {
            val snapshot = queue.toList()
            queue.clear()
            snapshot
        }
        toDismiss.forEach { resolveEntry(it, accept = false, promptText = null) }
    }

    private fun autoDismiss(dialogId: String) {
        val entry = synchronized(lock) {
            val idx = queue.indexOfFirst { it.info.dialogId == dialogId }
            if (idx < 0) return
            queue.removeAt(idx)
        }
        resolveEntry(entry, accept = false, promptText = null)
    }

    private fun resolveLocked(entry: Entry, accept: Boolean, promptText: String?) {
        if (entry.resolved) return
        entry.resolved = true
        runCatching { entry.cancelTimeout?.invoke() }
        runCatching { if (accept) entry.onAccept(promptText) else entry.onDismiss() }
    }

    private fun resolveEntry(entry: Entry, accept: Boolean, promptText: String?) {
        val shouldRun = synchronized(lock) {
            if (entry.resolved) false else { entry.resolved = true; true }
        }
        if (!shouldRun) return
        runCatching { entry.cancelTimeout?.invoke() }
        runCatching { if (accept) entry.onAccept(promptText) else entry.onDismiss() }
    }

    companion object {
        const val DEFAULT_AUTO_DISMISS_MS = 15_000L
        const val MAX_PENDING_DIALOGS = 16
    }
}
