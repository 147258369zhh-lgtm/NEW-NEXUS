package io.github.mangi.nexo.agent.browser

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import io.github.mangi.nexo.appBrowserSessions
import io.github.mangi.nexo.ui.screens.browser.AgentBrowserActivity
import org.json.JSONObject

class BrowserPopupProbe : Instrumentation() {
    private var requestedMode: String? = null

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        requestedMode = arguments?.getString("mode")
        start()
    }

    override fun onStart() {
        val evidence = Bundle()
        val status = try {
            check(Build.HARDWARE in setOf("ranchu", "goldfish"))
            io.github.mangi.nexo.data.datastore.SettingsDataStore.init(targetContext)
            evidence.putString("webview", WebView.getCurrentWebViewPackage()?.versionName)
            @Suppress("DEPRECATION")
            val version = targetContext.packageManager.getPackageInfo(targetContext.packageName, 0).versionName
            evidence.putString("target_version", version)
            val modes = listOf("direct", "popup", "cross", "wrong-origin", "back")
            val requested = requestedMode
            require(requested == null || requested in modes) { "Unknown popup test mode: $requested" }
            for (mode in if (requested == null) modes else listOf(requested)) exercise(mode, evidence)
            Activity.RESULT_OK
        } catch (e: Throwable) {
            evidence.putString("failure", android.util.Log.getStackTraceString(e)); Activity.RESULT_CANCELED
        }
        finish(status, evidence)
    }

    private fun exercise(mode: String, evidence: Bundle) {
        val key = "probe-$mode"
        val session = appBrowserSessions.get(key)
        val lease = appBrowserSessions.acquireRun(key, key)
        val activity = startActivitySync(AgentBrowserActivity.createIntent(targetContext, key,
            "http://127.0.0.1:18785/index.html?$mode").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            awaitPage { session.snapshots.value.title == "Parent ready" && session.snapshots.value.isUserControlling }
            waitForIdleSync()
            val view = requireNotNull(webView(activity.window.decorView))
            val painted = java.util.concurrent.CountDownLatch(1)
            runOnMainSync { view.postVisualStateCallback(1, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) { painted.countDown() }
            }) }
            check(painted.await(10, java.util.concurrent.TimeUnit.SECONDS))
            val now = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                runOnMainSync {
                    val event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, 40f, 40f, 0)
                    event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                    try { view.dispatchTouchEvent(event) } finally { event.recycle() }
                }
                if (action == MotionEvent.ACTION_DOWN) Thread.sleep(70)
            }
            val expected = when (mode) {
                "wrong-origin" -> "Unexpected sender ignored"
                "back" -> "Parent waiting"
                else -> "Parent received result"
            }
            if (mode == "back") {
                awaitPage { session.snapshots.value.title == "Child connected" && session.snapshots.value.host == "localhost" }
                evidence.putString("back_child_url", session.snapshots.value.url)
                check(JSONObject(session.goBackFromUser().content).getBoolean("ok"))
            }
            awaitPage { session.snapshots.value.title in setOf(expected, "Child detached") }
            evidence.putString("${mode}_title", session.snapshots.value.title)
            runOnMainSync { activity.finish() }
            awaitPage { !session.snapshots.value.isUserControlling }
            val result = JSONObject(session.execute(targetContext, JSONObject().put("action", "get_text"), key, "read").content)
            evidence.putString("${mode}_result", result.toString().take(1600))
            check(result.optBoolean("ok") && result.optString("text") == expected &&
                result.optString("url") == "http://127.0.0.1:18785/index.html?$mode") { "$mode lost the parent result" }
        } finally {
            runOnMainSync { if (!activity.isFinishing) activity.finish() }
            lease.close()
            appBrowserSessions.requestRemove(key)
        }
    }

    private fun webView(view: View): WebView? {
        if (view is WebView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) webView(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun awaitPage(condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 20_000
        while (!condition()) { check(SystemClock.elapsedRealtime() < deadline) { "Timed out waiting for test page" }; Thread.sleep(50) }
    }
}
