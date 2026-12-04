package io.github.mangi.nexo.agent.ime

import android.content.ComponentName
import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import io.github.mangi.nexo.core.AndroidAgentLogger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 轻量内置兜底虚拟输入法服务：
 * 仅在无障碍 ACTION_SET_TEXT 与系统剪贴板粘贴均不可用（如部分微信/自定义控件场景）且已具 Root 时，
 * 由 Nexo 临时切换并在注入 UTF-8 文本后立即切回用户原默认输入法；平时不弹出任何键盘界面。
 */
internal class NexoVirtualInputMethodService : InputMethodService() {
    override fun onCreate() {
        super.onCreate()
        activeInstance = this
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        super.onDestroy()
    }

    override fun onEvaluateInputViewShown(): Boolean = false

    override fun onEvaluateFullscreenMode(): Boolean = false

    internal fun injectUtf8Text(text: String, replaceExisting: Boolean): Boolean {
        val ic = currentInputConnection ?: return false
        val latch = CountDownLatch(1)
        var ok = false
        mainHandler.post {
            ok = runCatching {
                commitToConnection(ic, text, replaceExisting)
            }.getOrDefault(false)
            latch.countDown()
        }
        latch.await(1_200L, TimeUnit.MILLISECONDS)
        return ok
    }

    private fun commitToConnection(
        ic: InputConnection,
        text: String,
        replaceExisting: Boolean,
    ): Boolean {
        ic.beginBatchEdit()
        return try {
            if (replaceExisting) {
                val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)?.text
                if (!extracted.isNullOrEmpty()) {
                    ic.setSelection(0, extracted.length)
                    ic.commitText("", 1)
                } else {
                    ic.performContextMenuAction(android.R.id.selectAll)
                    ic.deleteSurroundingText(4096, 4096)
                }
            }
            val committed = ic.commitText(text, 1)
            committed
        } finally {
            ic.endBatchEdit()
        }
    }

    companion object {
        private val mainHandler = Handler(Looper.getMainLooper())
        @Volatile
        var activeInstance: NexoVirtualInputMethodService? = null
            private set

        fun componentName(context: Context): String =
            ComponentName(context.packageName, NexoVirtualInputMethodService::class.java.name)
                .flattenToShortString()
    }
}

internal object NexoVirtualImeHelper {
    private val imeSwitchLock = Any()

    fun tryInjectText(
        context: Context?,
        text: String,
        replaceExisting: Boolean,
        canContinue: () -> Boolean,
        runRoot: (String) -> Pair<Int, String>,
    ): Boolean {
        if (context == null || text.isEmpty()) return false
        val component = NexoVirtualInputMethodService.componentName(context)
        val quotedComponent = "'${component.replace("'", "")}'"
        synchronized(imeSwitchLock) {
            if (!canContinue()) return false
            val prevOut = runRoot("settings get secure default_input_method")
            if (prevOut.first != 0) return false
            val previousIme = prevOut.second.lineSequence().firstOrNull()?.trim()
                ?.takeIf { it.isNotEmpty() && it != "null" && '/' in it }
            var switched = false
            return try {
                if (previousIme != component) {
                    val enableRes = runRoot("ime enable $quotedComponent")
                    if (enableRes.first != 0) return false
                    val setRes = runRoot("ime set $quotedComponent")
                    if (setRes.first != 0) return false
                    switched = true
                }
                val deadline = SystemClock.elapsedRealtime() + 900L
                var injected = false
                while (canContinue() && SystemClock.elapsedRealtime() < deadline) {
                    val service = NexoVirtualInputMethodService.activeInstance
                    if (service != null && service.injectUtf8Text(text, replaceExisting)) {
                        injected = true
                        break
                    }
                    Thread.sleep(60L)
                }
                injected
            } catch (t: Throwable) {
                AndroidAgentLogger.warn("Virtual IME text fallback failed: ${t.javaClass.simpleName}")
                false
            } finally {
                if (switched && previousIme != null) {
                    val quotedPrev = "'${previousIme.replace("'", "")}'"
                    runCatching { runRoot("ime set $quotedPrev") }
                }
            }
        }
    }
}
