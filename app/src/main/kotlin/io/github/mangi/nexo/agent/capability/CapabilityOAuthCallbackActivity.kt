package io.github.mangi.nexo.agent.capability

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import io.github.mangi.nexo.core.NexoUiContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Receives the OAuth redirect without rendering callbacks or credentials. */
open class CapabilityOAuthCallbackActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                ApiOAuth2Client(applicationContext).use { it.completeAuthorization(intent?.data) }
            }
            startActivity(
                NexoUiContract.launchIntent(this@CapabilityOAuthCallbackActivity).addFlags(
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
                ),
            )
            finish()
        }
    }
}
