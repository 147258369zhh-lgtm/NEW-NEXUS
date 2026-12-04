package io.github.mangi.nexo

import android.content.Intent
import io.github.mangi.nexo.agent.browser.BrowserSessionRegistry
import io.github.mangi.nexo.ui.screens.browser.AgentBrowserActivity

internal val appBrowserSessions by lazy {
    BrowserSessionRegistry { context, sessionKey ->
        context.startActivity(AgentBrowserActivity.createIntent(context, sessionKey).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }
}
