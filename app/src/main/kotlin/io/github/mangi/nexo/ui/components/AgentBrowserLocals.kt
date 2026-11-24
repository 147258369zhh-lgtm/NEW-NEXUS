package io.github.mangi.nexo.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import io.github.mangi.nexo.agent.browser.AgentBrowserSession

internal val LocalAgentBrowserSession = staticCompositionLocalOf<AgentBrowserSession?> { null }
