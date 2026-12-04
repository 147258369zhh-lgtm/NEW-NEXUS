package io.github.mangi.nexo.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import io.github.mangi.nexo.agent.overlay.AgentOverlayStatus
import io.github.mangi.nexo.agent.overlay.localizedText as resourceText
import io.github.mangi.nexo.agent.overlay.toolDisplayName as resourceToolName

@Composable
internal fun AgentOverlayStatus.localizedText(): String = resourceText(LocalResources.current)

@Composable
internal fun toolDisplayName(name: String): String = resourceToolName(LocalResources.current, name)
