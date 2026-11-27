package io.github.mangi.nexo.ui.screens.plugin2

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import io.github.mangi.nexo.agent.plugin2.Plugin2Store
import io.github.mangi.nexo.agent.plugin2.Plugin2StyleTokens
import io.github.mangi.nexo.ui.navigation.AppRoute

internal val LocalPlugin2UiStyle = staticCompositionLocalOf<Plugin2StyleTokens?> { null }
internal val LocalPlugin2Navigator = staticCompositionLocalOf<((AppRoute) -> Unit)?> { null }

@Composable
internal fun ProvidePlugin2UiStyle(
    content: @Composable () -> Unit,
) {
    val context: Context = LocalContext.current.applicationContext
    val store = remember(context) { Plugin2Store(context) }
    val rev by store.revisionFlow().collectAsState()
    val tokens = remember(store, rev) { store.activeStyleTokens() }
    CompositionLocalProvider(LocalPlugin2UiStyle provides tokens, content = content)
}

internal fun parsePlugin2Color(spec: String?, primary: Color, surface: Color, onSurface: Color): Color? {
    val s = spec?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return when (s) {
        "primary" -> primary
        "surface", "cardSurface", "pageBackground", "mutedSurface" -> surface
        "onSurface", "subtleText" -> onSurface
        else -> if (s.startsWith("#")) {
            runCatching { Color(android.graphics.Color.parseColor(s)) }.getOrNull()
        } else null
    }
}
