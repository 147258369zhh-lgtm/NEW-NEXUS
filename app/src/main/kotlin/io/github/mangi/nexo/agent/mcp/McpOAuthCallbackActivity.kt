package io.github.mangi.nexo.agent.mcp

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import io.github.mangi.nexo.core.NexoUiContract
import kotlinx.coroutines.launch

/** The registered native callback accepts one state-bound attempt. */
internal class McpOAuthCallbackActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action != Intent.ACTION_VIEW) { finish(); return }
        val callback = McpOAuthAndroidFlow.receiveCallback(applicationContext, intent.data)
        lifecycleScope.launch {
            try {
                val status = callback.await()
                if (status.serverId != null) {
                    val launch = NexoUiContract.launchIntent(this@McpOAuthCallbackActivity)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    startActivity(launch)
                }
            } finally { finish() }
        }
    }
}
