package io.github.mangi.nexo.ui.pages.providers

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import io.github.mangi.nexo.agent.model.EmbeddedMagpieDaemon
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * In-app WebView OAuth / SSO login window for Magpie domestic and global providers.
 * Handles desktop UA switching, popup windows, WeChat/Feishu/Alipay scheme handoff,
 * loopback callback capture (avoiding Android cleartext localhost blocks), and daemon polling.
 */
class MagpieWebLoginActivity : ComponentActivity() {
    private var webView: WebView? = null
    private var progressBar: ProgressBar? = null
    private var statusView: TextView? = null
    private var uaToggleBtn: TextView? = null
    private var finished = false
    private var loginSessionId = ""
    private var useDesktopUa = true

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val sessionId = intent.getStringExtra(EXTRA_SESSION_ID).orEmpty().trim()
        loginSessionId = sessionId
        val initialUrl = intent.getStringExtra(EXTRA_URL).orEmpty().trim()
        val titleText = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "账号授权登录" }
        useDesktopUa = intent.getBooleanExtra(EXTRA_USE_DESKTOP_UA, true)

        if (sessionId.isBlank() || (!initialUrl.startsWith("https://") && !initialUrl.startsWith("http://"))) {
            finishWithError("登录链接无效")
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0F172A.toInt())
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(36, 28, 28, 24)
            setBackgroundColor(0xFF181B21.toInt())
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleView = TextView(this).apply {
            text = titleText
            textSize = 15f
            setTextColor(0xFFF1F5F9.toInt())
        }
        val subtitleView = TextView(this).apply {
            text = "正在等待网页授权并同步凭据…"
            textSize = 12f
            setTextColor(0xFF94A3B8.toInt())
        }.also { statusView = it }
        titleCol.addView(titleView)
        titleCol.addView(subtitleView)

        val uaBtn = TextView(this).apply {
            text = if (useDesktopUa) "桌面版" else "移动版"
            textSize = 13f
            setPadding(20, 12, 20, 12)
            setTextColor(0xFF60A5FA.toInt())
            setOnClickListener {
                useDesktopUa = !useDesktopUa
                text = if (useDesktopUa) "桌面版" else "移动版"
                applyUserAgent(webView)
                webView?.reload()
            }
        }.also { uaToggleBtn = it }

        val extBtn = TextView(this).apply {
            text = "浏览器"
            textSize = 13f
            setPadding(16, 12, 16, 12)
            setTextColor(0xFF94A3B8.toInt())
            setOnClickListener {
                val target = webView?.url?.takeIf { it.startsWith("https://") } ?: initialUrl
                val err = openProviderAccountLink(this@MagpieWebLoginActivity, target)
                if (err != null) {
                    Toast.makeText(this@MagpieWebLoginActivity, err, Toast.LENGTH_SHORT).show()
                }
            }
        }

        val closeBtn = TextView(this).apply {
            text = "关闭"
            textSize = 13f
            setPadding(16, 12, 16, 12)
            setTextColor(0xFFF87171.toInt())
            setOnClickListener { finishCancelled() }
        }

        header.addView(titleCol)
        header.addView(uaBtn)
        header.addView(extBtn)
        header.addView(closeBtn)

        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                6,
            )
            visibility = View.GONE
        }.also { progressBar = it }

        val wv = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.setSupportMultipleWindows(true)
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            applyUserAgent(this)

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    bar.progress = newProgress
                    bar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                }

                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?,
                ): Boolean {
                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                    val temp = WebView(this@MagpieWebLoginActivity).apply {
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                v: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean {
                                val target = request?.url?.toString().orEmpty()
                                if (target.isNotBlank() && !handleCustomUrl(sessionId, target)) {
                                    view?.loadUrl(target)
                                }
                                destroy()
                                return true
                            }
                        }
                    }
                    transport.webView = temp
                    resultMsg.sendToTarget()
                    return true
                }
            }

            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    val target = url.orEmpty()
                    if (isLoopbackCallback(target)) {
                        submitLoopbackCallback(sessionId, target)
                    }
                }

                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val target = request?.url?.toString().orEmpty()
                    return handleCustomUrl(sessionId, target)
                }
            }
        }
        webView = wv

        root.addView(header)
        root.addView(bar)
        root.addView(wv)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, windowInsets ->
            val topBars = windowInsets.getInsets(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout())
            val bottomBars = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.ime())
            header.setPadding(36 + topBars.left, 28 + topBars.top, 28 + topBars.right, 24)
            v.setPadding(0, 0, 0, bottomBars.bottom)
            windowInsets
        }
        setContentView(root)
        ViewCompat.requestApplyInsets(root)

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (webView?.canGoBack() == true) {
                        webView?.goBack()
                    } else {
                        finishCancelled()
                    }
                }
            },
        )

        lifecycleScope.launch {
            while (!finished) {
                delay(1_200)
                val state = try {
                    withContext(Dispatchers.IO) { EmbeddedMagpieDaemon.pollSignIn(sessionId) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    continue
                }
                when (state.state) {
                    "done" -> {
                        finishSuccess(state.user, state.agent)
                        break
                    }
                    "failed" -> {
                        finishWithError(state.error.ifBlank { "登录未完成" })
                        break
                    }
                    "canceled" -> {
                        finishCancelled()
                        break
                    }
                }
            }
        }

        wv.loadUrl(initialUrl)
    }

    private fun applyUserAgent(wv: WebView?) {
        val settings = wv?.settings ?: return
        settings.userAgentString = if (useDesktopUa) DESKTOP_CHROME_UA else MOBILE_CHROME_UA
    }

    private fun handleCustomUrl(sessionId: String, target: String): Boolean {
        if (target.isBlank()) return false
        if (isLoopbackCallback(target)) {
            submitLoopbackCallback(sessionId, target)
            return true
        }
        if (target.startsWith("https://") || target.startsWith("http://")) {
            return false
        }
        val scheme = runCatching { Uri.parse(target).scheme.orEmpty().lowercase() }.getOrDefault("")
        if (scheme in HANDOFF_DESKTOP_SCHEMES) {
            statusView?.text = "授权已确认，正在完成凭据换取…"
            return true
        }
        if (scheme in APP_SSO_SCHEMES) {
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
            }.onFailure {
                Toast.makeText(this, "未检测到对应客户端，可切换扫码或手机号登录", Toast.LENGTH_SHORT).show()
            }
            return true
        }
        return true
    }

    private fun isLoopbackCallback(target: String): Boolean {
        val uri = runCatching { Uri.parse(target) }.getOrNull() ?: return false
        val host = uri.host.orEmpty().trim().removePrefix("[").removeSuffix("]").lowercase()
        return uri.scheme == "http" && (host == "127.0.0.1" || host == "localhost" || host == "::1")
    }

    private fun submitLoopbackCallback(sessionId: String, rawUrl: String) {
        statusView?.text = "收到登录回调，正在校验凭据…"
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                EmbeddedMagpieDaemon.submitSignInCallback(sessionId, rawUrl)
            }.onFailure { err ->
                withContext(Dispatchers.Main) {
                    statusView?.text = "回调处理失败：${err.message ?: "请重试"}"
                }
            }
        }
    }

    private fun finishSuccess(user: String, agent: String) {
        if (finished) return
        finished = true
        setResult(
            RESULT_OK,
            Intent()
                .putExtra(EXTRA_RESULT_SESSION_ID, loginSessionId)
                .putExtra(EXTRA_RESULT_USER, user)
                .putExtra(EXTRA_RESULT_AGENT, agent),
        )
        finish()
    }

    private fun finishWithError(message: String) {
        if (finished) return
        finished = true
        setResult(
            RESULT_ERROR,
            Intent().putExtra(EXTRA_RESULT_SESSION_ID, loginSessionId)
                .putExtra(EXTRA_RESULT_ERROR, message),
        )
        finish()
    }

    private fun finishCancelled() {
        if (finished) return
        finished = true
        setResult(RESULT_CANCELED, Intent().putExtra(EXTRA_RESULT_SESSION_ID, loginSessionId))
        finish()
    }

    override fun onDestroy() {
        webView?.destroy()
        webView = null
        uaToggleBtn = null
        progressBar = null
        statusView = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_SESSION_ID = "session_id"
        const val EXTRA_URL = "url"
        const val EXTRA_TITLE = "title"
        const val EXTRA_USE_DESKTOP_UA = "use_desktop_ua"
        const val EXTRA_RESULT_SESSION_ID = "result_session_id"
        const val EXTRA_RESULT_USER = "result_user"
        const val EXTRA_RESULT_AGENT = "result_agent"
        const val EXTRA_RESULT_ERROR = "result_error"
        const val RESULT_ERROR = RESULT_FIRST_USER

        private const val DESKTOP_CHROME_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val MOBILE_CHROME_UA =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        private val HANDOFF_DESKTOP_SCHEMES = setOf(
            "zcode",
            "qwenwork-cn",
            "qoder-app",
            "workbuddy",
            "trae",
        )

        private val APP_SSO_SCHEMES = setOf(
            "weixin",
            "wxwork",
            "lark",
            "feishu",
            "alipays",
            "alipay",
            "doubao",
            "snssdk1128",
            "mqq",
            "wtloginmqq",
            "miaccount",
        )
    }
}
