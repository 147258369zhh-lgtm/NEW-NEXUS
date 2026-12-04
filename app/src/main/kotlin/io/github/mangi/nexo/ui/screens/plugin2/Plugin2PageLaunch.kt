package io.github.mangi.nexo.ui.screens.plugin2

import io.github.mangi.nexo.agent.plugin2.Plugin2PageBridgePolicy

import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import io.github.mangi.nexo.agent.plugin2.Plugin2Record

internal const val PLUGIN2_APPROVAL_REQUIRED_MESSAGE =
    "该应用包含高敏感权限声明，请在应用详情页确认批准后再启动"

internal enum class Plugin2PageBlock(val message: String) {
    SAFE_MODE("当前已开启全局安全模式，请在「安全与权限」页关闭后启动应用"),
    APPROVAL(PLUGIN2_APPROVAL_REQUIRED_MESSAGE),
    DISABLED("该应用已停用，请在应用详情中重新启用"),
    TRIPPED("该应用已因运行异常暂停，请在应用详情中检查运行日志"),
}

internal fun plugin2PageBlock(record: Plugin2Record, safeMode: Boolean): Plugin2PageBlock? = when {
    safeMode -> Plugin2PageBlock.SAFE_MODE
    !record.approved -> Plugin2PageBlock.APPROVAL
    record.trippedReason != null -> Plugin2PageBlock.TRIPPED
    !record.enabled -> Plugin2PageBlock.DISABLED
    else -> null
}

internal fun plugin2ApprovalScopeLines(record: Plugin2Record): List<String> = buildList {
    addAll(record.manifest.permissionSummaryLines())
    record.manifest.login?.allowedOrigins?.let { origins ->
        add("网页登录范围")
        addAll(origins)
    }
    if (isEmpty()) add("插件声明了需批准的应用界面或运行能力。")
}

internal open class Plugin2LoggingWebChromeClient(
    private val pagePolicy: Plugin2PageBridgePolicy,
    private val isCurrent: () -> Boolean,
    private val appendLog: (level: String, message: String) -> Unit,
) : WebChromeClient() {
    override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
        if (consoleMessage == null || !isCurrent()) return false
        val level = when (consoleMessage.messageLevel()) {
            ConsoleMessage.MessageLevel.ERROR -> "WEBVIEW_ERR"
            ConsoleMessage.MessageLevel.WARNING -> "WEBVIEW_WARN"
            ConsoleMessage.MessageLevel.DEBUG -> "WEBVIEW_DEBUG"
            ConsoleMessage.MessageLevel.TIP, ConsoleMessage.MessageLevel.LOG -> "WEBVIEW_LOG"
            else -> return false
        }
        val source = consoleMessage.sourceId()?.let(pagePolicy::pluginFile)
        val body = consoleMessage.message().orEmpty().take(680)
        val location = source?.let { " (${it.take(90)}:${consoleMessage.lineNumber()})" }.orEmpty()
        appendLog(level, body + location)
        return true
    }
}
