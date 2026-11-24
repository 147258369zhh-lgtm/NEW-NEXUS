// Adapted from Oo0520/Nexo-por @ 5ac565675cb958a073bf956d0cf0a469998b99f9.
// PolyForm Noncommercial 1.0.0; Required Notice: Copyright © 2026 蛮吉 (Mangi-11).
package io.github.mangi.nexo.agent.virtualdisplay

import kotlin.math.min

/** FIT_CENTER mapping shared by user input and gesture indicators. Letterboxing is not interactive. */
internal data class VirtualDisplayViewport(
    val left: Float,
    val top: Float,
    val scale: Float,
    val screenWidth: Int,
    val screenHeight: Int,
) {
    data class Point(val x: Int, val y: Int)

    fun toDisplay(x: Float, y: Float, clamp: Boolean = false): Point? {
        if (!x.isFinite() || !y.isFinite()) return null
        val dx = (x - left) / scale
        val dy = (y - top) / scale
        if (!clamp && (dx < 0 || dy < 0 || dx >= screenWidth || dy >= screenHeight)) return null
        return Point(
            dx.toInt().coerceIn(0, screenWidth - 1),
            dy.toInt().coerceIn(0, screenHeight - 1)
        )
    }

    companion object {
        fun fit(
            viewWidth: Int,
            viewHeight: Int,
            screenWidth: Int,
            screenHeight: Int
        ): VirtualDisplayViewport? {
            if (min(min(viewWidth, viewHeight), min(screenWidth, screenHeight)) <= 0) return null
            val scale = min(viewWidth.toFloat() / screenWidth, viewHeight.toFloat() / screenHeight)
            return VirtualDisplayViewport(
                (viewWidth - screenWidth * scale) / 2,
                (viewHeight - screenHeight * scale) / 2, scale, screenWidth, screenHeight
            )
        }
    }
}
