package io.github.mangi.nexo.ui.screens.plugin2

import androidx.compose.ui.graphics.Color

fun parsePlugin2Color(spec: String?, primary: Color, surface: Color, onSurface: Color): Color? {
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
