package io.github.mangi.nexo.ui.markdown

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownFeatureTest {
    @Test
    fun blockMathBecomesRenderedMathBlock() {
        val document = StreamingGfmParserSession().parse("\$\$x^2 + \\frac{1}{2}\$\$", isComplete = true).document

        val math = document.blocks.filterIsInstance<MarkdownMath>().single()
        assertTrue(math.latex.contains("x^2"))
        assertTrue(LatexToUnicodeFormatter.format(math.latex).contains("x²"))
    }

    @Test
    fun latexEnvironmentAndMalformedFragmentNeverCrashRenderer() {
        val matrix = LatexToUnicodeFormatter.format("""\begin{matrix}a&b\\c&d\end{matrix}""")
        val malformed = LatexToUnicodeFormatter.format("""\begin{bmatrix}x&y""")

        assertTrue(matrix.contains("a"))
        assertTrue(matrix.contains("b"))
        assertFalse(matrix.contains("\\begin"))
        assertTrue(malformed.isNotEmpty())
    }

    @Test
    fun inlineMathRetainsTheCopyableSourceAndItsRenderRange() {
        val paragraph = StreamingGfmParserSession().parse("结果为 \$x_1 + \\sqrt{9}\$。", isComplete = true)
            .document.blocks.filterIsInstance<MarkdownParagraph>().single()

        assertEquals("结果为 \$x_1 + \\sqrt{9}\$。", paragraph.text.text)
        val formula = paragraph.text.getStringAnnotations("NEXO_LATEX", 0, paragraph.text.length).single()
        assertEquals("x_1 + \\sqrt{9}", formula.item)
        assertEquals("\$x_1 + \\sqrt{9}\$", paragraph.text.text.substring(formula.start, formula.end))
    }

    @Test
    fun standaloneImageBecomesImageBlock() {
        val image = StreamingGfmParserSession()
            .parse("![diagram](https://example.com/chart.png)", isComplete = true)
            .document.blocks.filterIsInstance<MarkdownImage>().single()

        assertEquals("diagram", image.alt)
        assertEquals("https://example.com/chart.png", image.url)
    }

    @Test
    fun safeHtmlProducesStylesWithoutLeakingTags() {
        val paragraph = StreamingGfmParserSession().parse("<strong>重要</strong>内容", isComplete = true)
            .document.blocks.filterIsInstance<MarkdownParagraph>().single()

        assertEquals("重要内容", paragraph.text.text)
        assertTrue(paragraph.text.spanStyles.isNotEmpty())
    }

    @Test
    fun codeHighlightingPreservesSource() {
        val source = "fun main() { println(\"ok\") }"
        val highlighted = highlightCode(
            source,
            "kotlin",
            CodeHighlightPalette(Color.Red, Color.Green, Color.Blue, Color.Gray, Color.Yellow, Color.Cyan),
        )

        assertEquals(source, highlighted.text)
        assertTrue(highlighted.spanStyles.isNotEmpty())
    }

    @Test
    fun overlayPrefixHighlightPreservesPrefixSpansDuringStreamingAndDropsOnReplace() {
        val palette = CodeHighlightPalette(Color.Red, Color.Green, Color.Blue, Color.Gray, Color.Yellow, Color.Cyan)
        val prefix = "fun greet(name: String) {\n    println(\"hi\")"
        val prefixHighlighted = highlightCode(prefix, "kotlin", palette)
        val extended = "$prefix\n    return\n}"

        val overlaid = overlayPrefixHighlight(extended, prefixHighlighted)
        assertEquals(extended, overlaid.text)
        assertEquals(prefixHighlighted.spanStyles, overlaid.spanStyles)

        val replaced = "val x = 42"
        val fallback = overlayPrefixHighlight(replaced, prefixHighlighted)
        assertEquals(replaced, fallback.text)
        assertTrue(fallback.spanStyles.isEmpty())
    }

    @Test
    fun streamingHighlightDoesNotPolluteCompletedHighlightCache() {
        clearCodeHighlightCache()
        val palette = CodeHighlightPalette(Color.Red, Color.Green, Color.Blue, Color.Gray, Color.Yellow, Color.Cyan)
        val completed = "fun done() = 1"
        val cached = highlightCodeCached(completed, "kotlin", palette)
        assertEquals(completed, peekHighlightedCode(completed, "kotlin", palette)?.text)

        // Streaming calls use uncached highlightCode; global cache retains completed blocks.
        repeat(80) { step ->
            highlightCode("fun stream$step() = $step", "kotlin", palette)
        }
        assertEquals(cached, peekHighlightedCode(completed, "kotlin", palette))
    }
}
