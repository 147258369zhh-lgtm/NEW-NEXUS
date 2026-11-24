package io.github.mangi.nexo.ui.markdown

import android.content.Context
import android.graphics.Typeface
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.ratex.DisplayItem
import io.ratex.DisplayList
import io.ratex.RaTeXColor
import io.ratex.RaTeXEngine
import io.ratex.RaTeXException
import io.ratex.RaTeXFontLoader
import io.ratex.RaTeXRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.ceil

/** Layout belongs to the source and math mode. Font size and ink color only affect drawing. */
internal object NexoMathRenderer {
    private data class Key(val latex: String, val display: Boolean)
    private data class Result(val layout: DisplayList?)
    private val serial = Mutex()
    private val cache = object : LruCache<Key, Result>(24_000) {
        override fun sizeOf(key: Key, value: Result): Int =
            32 + key.latex.length / 4 + (value.layout?.itemCost() ?: 0)
    }
    private var fontsLoaded = false
    private var nativeUnavailable = false
    @Volatile private var calligraphicBold: Typeface? = null

    suspend fun layout(context: Context, input: String, display: Boolean): DisplayList? {
        if (input.length > MAX_INPUT) return null
        val latex = input.trim()
        if (!isSupportedMathInput(latex)) return null
        val key = Key(latex, display)
        cache.get(key)?.let { return it.layout }
        return withContext(Dispatchers.Default) {
            serial.withLock {
                cache.get(key)?.let { return@withLock it.layout }
                if (nativeUnavailable) return@withLock null
                val layout = try {
                    if (!fontsLoaded) withContext(Dispatchers.IO) {
                        RaTeXFontLoader.ensureLoaded(context, "fonts")
                        calligraphicBold = try {
                            Typeface.createFromAsset(context.assets, "fonts/KaTeX_Caligraphic-Bold.ttf")
                        } catch (_: RuntimeException) { null }
                        fontsLoaded = true
                    }
                    currentCoroutineContext().ensureActive()
                    RaTeXEngine.parseBlocking(latex = latex, displayMode = display, color = 0)
                        .takeIf { it.width.isFinite() && it.height.isFinite() && it.depth.isFinite() &&
                            it.width in 0.0..400.0 && it.height in 0.0..80.0 &&
                            it.depth in 0.0..80.0 && it.items.size in 1..4096 && it.itemCost() <= 16_000 }
                } catch (_: RaTeXException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                } catch (error: LinkageError) {
                    nativeUnavailable = true
                    AndroidAgentLogger.warn("Nexo native math unavailable: ${error.javaClass.simpleName}")
                    null
                }
                currentCoroutineContext().ensureActive()
                cache.put(key, Result(layout))
                layout
            }
        }
    }

    fun cached(latex: String, display: Boolean): DisplayList? =
        if (latex.length <= MAX_INPUT) cache.get(Key(latex.trim(), display))?.layout else null

    fun renderer(layout: DisplayList, pixels: Float, ink: Color): RaTeXRenderer {
        val color = RaTeXColor(ink.red, ink.green, ink.blue, ink.alpha)
        val colored = layout.copy(items = layout.items.map { item ->
            when (item) {
                is DisplayItem.GlyphPath -> if (item.color.a <= 0f) item.copy(color = color) else item
                is DisplayItem.Line -> if (item.color.a <= 0f) item.copy(color = color) else item
                is DisplayItem.Rect -> if (item.color.a <= 0f) item.copy(color = color) else item
                is DisplayItem.Path -> if (item.color.a <= 0f) item.copy(color = color) else item
            }
        })
        return RaTeXRenderer(colored, pixels) { id ->
            RaTeXFontLoader.getTypeface(id) ?: calligraphicBold.takeIf { id == "Caligraphic-Bold" } ?: Typeface.DEFAULT
        }
    }
}

private fun DisplayList.itemCost(): Int = items.sumOf { item ->
    1 + when (item) {
        is DisplayItem.Path -> item.commands.size
        is DisplayItem.GlyphPath -> item.commands.size
        is DisplayItem.Line, is DisplayItem.Rect -> 0
    }
}

internal data class InlineMathBaseline(val boxHeightPx: Float, val drawTopPx: Float)

/** Reserve an equal amount of space above and below the surrounding text's visual center. */
internal fun inlineMathBaseline(heightEm: Double, depthEm: Double, pixels: Float, ascent: Float, descent: Float): InlineMathBaseline {
    val above = (heightEm * pixels).toFloat() + 1f // RaTeX adds a 1 px glyph margin per edge.
    val below = (depthEm * pixels).toFloat() + 1f
    val textCenter = (ascent + descent) / 2f
    val height = ceil(2 * maxOf(above + textCenter, below - textCenter, 1f))
    return InlineMathBaseline(height, (height / 2f - textCenter - above).coerceAtLeast(0f))
}

private const val MAX_INPUT = 4096
private val blockedMathCommands = Regex("""\\(?:includegraphics|input|include|write|openout|read|newcommand|renewcommand|def|gdef|edef|xdef|let|futurelet|expandafter|loop|csname|catcode)\b""")

internal fun isSupportedMathInput(latex: String): Boolean {
    if (latex.isBlank() || latex.length > MAX_INPUT || '\u0000' in latex || blockedMathCommands.containsMatchIn(latex)) return false
    var depth = 0
    var escaped = false
    for (char in latex) {
        if (escaped) { escaped = false; continue }
        when (char) {
            '\\' -> escaped = true
            '{' -> if (++depth > 32) return false
            '}' -> if (--depth < 0) return false
        }
    }
    return depth == 0
}

@Composable
internal fun rememberMathLayout(latex: String, display: Boolean): DisplayList? {
    val context = LocalContext.current.applicationContext
    // Key the state itself as well as the coroutine: a new formula must never draw the old result.
    return androidx.compose.runtime.key(latex, display, context) {
        val layout by produceState(NexoMathRenderer.cached(latex, display)) { value = NexoMathRenderer.layout(context, latex, display) }
        layout
    }
}

@Composable
internal fun NativeMathCanvas(layout: DisplayList, pixels: Float, ink: Color, modifier: Modifier, x: Float = 0f, y: Float = 0f) {
    val renderer = remember(layout, pixels, ink) { NexoMathRenderer.renderer(layout, pixels, ink) }
    Canvas(modifier) {
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val state = native.save()
            try {
                native.translate(x, y)
                renderer.draw(native)
            } finally {
                native.restoreToCount(state)
            }
        }
    }
}
