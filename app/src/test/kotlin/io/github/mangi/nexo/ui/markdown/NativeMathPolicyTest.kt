package io.github.mangi.nexo.ui.markdown

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeMathPolicyTest {
    @Test fun closedMathDoesNotGetTruncatedAsATableOrALink() {
        val source = "求值 \$\\left|[x\\right|\$ 后续"
        val parsed = StreamingGfmParserSession().parse(source, isComplete = false)
        assertEquals(source, parsed.renderedSource)
    }

    @Test fun dollarInLinkDestinationDoesNotHideACompleteLink() {
        val source = "Read [Docs](https://example.com/\$slug)"
        val parser = StreamingGfmParserSession()
        assertEquals("Read ", parser.parse(source.dropLast(1), isComplete = false).renderedSource)
        assertEquals(source, parser.parse(source, isComplete = false).renderedSource)
    }

    @Test fun dollarInImageDestinationSupportsNestedAndEscapedParentheses() {
        val source = "Image ![Graph](https://example.com/(v1)/\$name\\).png)"
        assertEquals("Image ", StreamingGfmProjection.project(source.dropLast(1), isComplete = false))
        assertEquals(source, StreamingGfmProjection.project(source, isComplete = false))
    }

    @Test fun linkLikeTexDoesNotAffectProjection() {
        val source = "Solve \$\\text{[a](b)|c}\$"
        assertEquals(source, StreamingGfmProjection.project(source, isComplete = false))
    }

    @Test fun repeatedPricesStayLiteralAndDoNotHideMathOnTheNextLine() {
        val prices = "\$5 ".repeat(8_000)
        val source = "${prices}\nSolve \$5+3+[x]|y\$"
        assertEquals(prices, maskMathForProjection(prices))
        assertEquals(source, StreamingGfmProjection.project(source, isComplete = false))
    }

    @Test fun partialTexPreservesItsSourceWithoutSyntheticEmphasis() {
        val source = "等待 \\(a_{i}|[x"
        assertEquals(source, StreamingGfmParserSession().parse(source, isComplete = false).renderedSource)
    }

    @Test fun keepsTheOriginalBlockForCopy() {
        val source = "\\[\n\\frac{1}{2}\n\\]"
        val block = StreamingGfmParserSession().parse(source, true).document.blocks.single() as MarkdownMath
        assertEquals(source, block.rawSource)
    }

    @Test fun formulaRevealTreatsTheWholePlaceholderAsOneStep() {
        assertArrayEquals(intArrayOf(0, 1, 6, 7), mathRevealBoundaries("甲\$x^2\$乙", listOf(1 until 6)))
    }

    @Test fun tallInlineMathReservesSpaceWithoutMovingItsBaseline() {
        val metrics = inlineMathBaseline(heightEm = 1.2, depthEm = 0.4, pixels = 20f, ascent = -16f, descent = 4f)
        // Surrounding text center is -6 px relative to baseline; formula baseline is 25 px from its own top.
        assertEquals(38f, metrics.boxHeightPx, 0.01f)
        assertEquals(0f, metrics.drawTopPx, 0.01f)
        val lower = inlineMathBaseline(heightEm = 0.5, depthEm = 0.7, pixels = 20f, ascent = -16f, descent = 4f)
        assertEquals(42f, lower.boxHeightPx, 0.01f)
        assertEquals(16f, lower.drawTopPx, 0.01f)
    }

    @Test fun boundsNativeInputAndAllowsEscapedBraces() {
        assertTrue(isSupportedMathInput("\\left\\{x\\right\\}"))
        assertFalse(isSupportedMathInput("\\def\\foo{1}\\foo"))
        assertFalse(isSupportedMathInput("{".repeat(33) + "1" + "}".repeat(33)))
        assertFalse(isSupportedMathInput("x}"))
        assertFalse(isSupportedMathInput("a".repeat(4097)))
    }
}
