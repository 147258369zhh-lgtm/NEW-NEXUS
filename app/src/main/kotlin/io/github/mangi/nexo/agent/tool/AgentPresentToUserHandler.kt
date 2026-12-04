package io.github.mangi.nexo.agent.tool

import io.github.mangi.nexo.agent.virtualdisplay.CanvasRoutingPolicy
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplaySnapshot
import org.json.JSONObject

/** Coordinates user presentation while the host remains the owner of display and lease state. */
internal class AgentPresentToUserHandler(private val host: Host) {
    interface Host {
        fun selectRequestedSessionError(args: JSONObject): String?
        fun currentDisplaySnapshot(): VirtualDisplaySnapshot
        fun activeDisplayId(): Int
        fun handoffToMainDisplay(): Boolean
        fun clearPublishedObservation()
        fun selectMainDisplayAndReleaseLease()
        fun addDisplaySessions(result: JSONObject): JSONObject
    }

    fun execute(args: JSONObject): String {
        host.selectRequestedSessionError(args)?.let { return it }
        val snapshot = host.currentDisplaySnapshot()
        val wasVirtual = snapshot.active || CanvasRoutingPolicy.isVirtualDisplay(host.activeDisplayId())
        val presented = if (wasVirtual) host.handoffToMainDisplay() else true
        if (!presented && wasVirtual) {
            host.clearPublishedObservation()
            return errorResult("DISPLAY_HANDOFF_FAILED", "画面交接未确认完成，请重新观察当前会话后重试")
        }
        host.selectMainDisplayAndReleaseLease()
        val reason = args.optString("reason").trim()
        return host.addDisplaySessions(
            JSONObject()
                .put("ok", true)
                .put("tool", "present_to_user")
                .put("canvas", CanvasRoutingPolicy.CanvasTarget.MAIN_DISPLAY.wireName)
                .put("display_id", android.view.Display.DEFAULT_DISPLAY)
                .put("presented", presented)
                .put("source_session_id", snapshot.sessionId)
                .put("source_display_id", snapshot.displayId)
                .apply {
                    if (snapshot.appName.isNotBlank()) put("app_name", snapshot.appName)
                    if (snapshot.packageName.isNotBlank()) put("package_name", snapshot.packageName)
                    if (reason.isNotBlank()) put("reason", reason)
                },
        ).toString()
    }

    private fun errorResult(code: String, message: String): String =
        JSONObject().put("ok", false).put("code", code).put("message", message).toString()
}
