package io.github.mangi.nexo.ui.screens.plugin2

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import org.json.JSONObject

/**
 * Isolated WebView login activity for plugins via `nexo.ui.openLogin(...)`.
 * Returns final URL + explicitly requested cookies (`extractCookieNames`) on finish.
 */
class Plugin2LoginWebViewActivity : ComponentActivity() {
    private var webView: WebView? = null
    private var finished = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        val titleText = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "账号授权登录" }
        val successHost = intent.getStringExtra(EXTRA_SUCCESS_HOST).orEmpty().trim()
        val successPath = intent.getStringExtra(EXTRA_SUCCESS_PATH).orEmpty().trim()
        val extractCookies = intent.getStringArrayListExtra(EXTRA_EXTRACT_COOKIES).orEmpty()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(36, 28, 36, 24)
            setBackgroundColor(0xFF181B21.toInt())
        }
        val titleView = TextView(this).apply {
            text = titleText
            textSize = 16f
            setTextColor(0xFFF1F5F9.toInt())
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val doneBtn = TextView(this).apply {
            text = "完成授权"
            textSize = 14f
            setPadding(24, 12, 24, 12)
            setTextColor(0xFF60A5FA.toInt())
            setOnClickListener { completeWithCookies(webView?.url.orEmpty(), extractCookies) }
        }
        val cancelBtn = TextView(this).apply {
            text = "取消"
            textSize = 14f
            setPadding(24, 12, 16, 12)
            setTextColor(0xFF94A3B8.toInt())
            setOnClickListener { finishCancelled() }
        }
        header.addView(titleView)
        header.addView(doneBtn)
        header.addView(cancelBtn)

        val wv = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = settings.userAgentString
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val target = request?.url?.toString().orEmpty()
                    if (matchesSuccess(target, successHost, successPath)) {
                        completeWithCookies(target, extractCookies)
                        return true
                    }
                    return false
                }

                override fun onPageFinished(view: WebView?, currentUrl: String?) {
                    super.onPageFinished(view, currentUrl)
                    val u = currentUrl.orEmpty()
                    if (matchesSuccess(u, successHost, successPath)) {
                        completeWithCookies(u, extractCookies)
                    }
                }
            }
        }
        webView = wv
        root.addView(header)
        root.addView(wv)
        setContentView(root)

        if (url.startsWith("https://") || url.startsWith("http://")) {
            wv.loadUrl(url)
        } else {
            finishCancelled()
        }
    }

    private fun matchesSuccess(url: String, successHost: String, successPath: String): Boolean {
        if (successHost.isBlank() && successPath.isBlank()) return false
        val uri = runCatching { android.net.Uri.parse(url) }.getOrNull() ?: return false
        val hostOk = successHost.isBlank() || (uri.host.orEmpty().equals(successHost, ignoreCase = true) ||
            uri.host.orEmpty().endsWith(".$successHost", ignoreCase = true))
        val pathOk = successPath.isBlank() || uri.path.orEmpty().startsWith(successPath)
        return hostOk && pathOk
    }

    private fun completeWithCookies(currentUrl: String, extractCookieNames: List<String>) {
        if (finished) return
        finished = true
        val cookieObj = JSONObject()
        val rawCookies = runCatching { CookieManager.getInstance().getCookie(currentUrl) }.getOrNull().orEmpty()
        if (rawCookies.isNotBlank()) {
            val map = rawCookies.split(';').mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null
                else part.substring(0, idx).trim() to part.substring(idx + 1).trim()
            }.toMap()
            if (extractCookieNames.isEmpty()) {
                map.forEach { (k, v) -> cookieObj.put(k, v) }
            } else {
                extractCookieNames.forEach { name ->
                    map[name]?.let { cookieObj.put(name, it) }
                }
            }
        }
        setResult(
            RESULT_OK,
            Intent()
                .putExtra(RESULT_FINAL_URL, currentUrl)
                .putExtra(RESULT_COOKIES_JSON, cookieObj.toString()),
        )
        finish()
    }

    private fun finishCancelled() {
        if (finished) return
        finished = true
        setResult(RESULT_CANCELED)
        finish()
    }

    override fun onDestroy() {
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_TITLE = "title"
        const val EXTRA_SUCCESS_HOST = "success_host"
        const val EXTRA_SUCCESS_PATH = "success_path"
        const val EXTRA_EXTRACT_COOKIES = "extract_cookies"
        const val RESULT_FINAL_URL = "final_url"
        const val RESULT_COOKIES_JSON = "cookies_json"
    }
}
