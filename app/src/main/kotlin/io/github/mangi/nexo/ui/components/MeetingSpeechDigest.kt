package io.github.mangi.nexo.ui.components

import androidx.compose.runtime.Immutable

/**
 * Distilled compact summary for long multi-paragraph meeting room speeches on small screens.
 * Keeps key thesis + up to 2 concise takeaways visible by default while allowing one-tap expansion.
 */
@Immutable
internal data class MeetingSpeechDigest(
    val thesis: String,
    val takeaways: List<String>,
    val charCount: Int,
    val paragraphCount: Int,
    val hasCodeBlock: Boolean,
)

internal object MeetingSpeechDigestExtractor {
    private const val COMPACT_MIN_CHARS = 240
    private const val COMPACT_MIN_LINES = 5
    private const val COMPACT_MULTI_PARAGRAPH_CHARS = 160
    private const val MAX_THESIS_CHARS = 88
    private const val MAX_TAKEAWAY_CHARS = 82

    private val FENCED_CODE_REGEX = Regex("```[\\s\\S]*?```")
    private val MARKDOWN_LINK_REGEX = Regex("\\[([^\\]]+)]\\([^)]+\\)")
    private val HEADING_PREFIX_REGEX = Regex("^#{1,6}\\s+")
    private val BULLET_PREFIX_REGEX = Regex("^(?:[-*+•]|\\d+[.)、])\\s+")
    private val QUOTE_PREFIX_REGEX = Regex("^>+\\s*")
    private val INLINE_FORMATTING_REGEX = Regex("[*_~`]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val SENTENCE_SPLIT_REGEX = Regex("(?<=[。！？；!?])|(?<=[.;])\\s+")

    /**
     * Returns a compact [MeetingSpeechDigest] only for long / multi-paragraph completed speeches.
     * Short replies return null so they stay directly readable without extra chrome.
     */
    fun extract(content: String): MeetingSpeechDigest? {
        val normalized = content.replace("\r\n", "\n").trim()
        if (normalized.isEmpty()) return null
        val charCount = normalized.length
        val nonBlankLines = normalized.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val paragraphs = normalized.split(Regex("\n\\s*\n")).map { it.trim() }.filter { it.isNotEmpty() }
        val shouldCompact = charCount >= COMPACT_MIN_CHARS ||
            nonBlankLines.size >= COMPACT_MIN_LINES ||
            (paragraphs.size >= 2 && charCount >= COMPACT_MULTI_PARAGRAPH_CHARS)
        if (!shouldCompact) return null

        val hasCodeBlock = normalized.contains("```")
        val cleanedCandidates = collectCandidates(normalized)
        if (cleanedCandidates.isEmpty()) return null

        val thesis = ellipsize(cleanedCandidates.first(), MAX_THESIS_CHARS)
        val takeaways = cleanedCandidates
            .drop(1)
            .filter { !it.equals(cleanedCandidates.first(), ignoreCase = true) }
            .distinctBy { it.lowercase() }
            .take(2)
            .map { ellipsize(it, MAX_TAKEAWAY_CHARS) }

        return MeetingSpeechDigest(
            thesis = thesis,
            takeaways = takeaways,
            charCount = charCount,
            paragraphCount = paragraphs.size.coerceAtLeast(1),
            hasCodeBlock = hasCodeBlock,
        )
    }

    /** Extracts up to [maxBullets] concise plain-text bullets from summary/viewpoint markdown. */
    fun extractBullets(
        content: String,
        maxBullets: Int = 3,
        maxChars: Int = 92,
    ): List<String> {
        val normalized = content.replace("\r\n", "\n").trim()
        if (normalized.isEmpty() || maxBullets <= 0) return emptyList()
        return collectCandidates(normalized)
            .distinctBy { it.lowercase() }
            .take(maxBullets)
            .map { ellipsize(it, maxChars) }
    }

    private fun collectCandidates(normalized: String): List<String> {
        val proseOnly = FENCED_CODE_REGEX.replace(normalized, "\n")
        val bulletLines = mutableListOf<String>()
        val proseLines = mutableListOf<String>()
        proseOnly.lineSequence().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEach
            if (trimmed.startsWith("|") && trimmed.endsWith("|")) return@forEach
            if (trimmed.matches(Regex("^[-=:|\\s]{3,}$"))) return@forEach
            val isBullet = BULLET_PREFIX_REGEX.containsMatchIn(trimmed)
            val cleaned = cleanMarkdownLine(trimmed)
            if (cleaned.length < 4) return@forEach
            if (isBullet) {
                bulletLines += cleaned
            } else {
                proseLines += cleaned
            }
        }

        val sentences = mutableListOf<String>()
        val firstProse = proseLines.firstOrNull()
        if (firstProse != null) {
            splitSentences(firstProse).forEach { sentences += it }
        }
        bulletLines.forEach { line ->
            val piece = splitSentences(line).firstOrNull() ?: line
            if (piece.length >= 4) sentences += piece
        }
        proseLines.drop(1).forEach { line ->
            splitSentences(line).forEach { sentences += it }
        }
        if (sentences.isEmpty() && normalized.contains("```")) {
            sentences += "包含代码片段或结构化输出，点击展开查看完整内容"
        }
        return sentences.filter { it.length >= 4 }
    }

    private fun cleanMarkdownLine(line: String): String {
        var text = line
        text = QUOTE_PREFIX_REGEX.replace(text, "")
        text = HEADING_PREFIX_REGEX.replace(text, "")
        text = BULLET_PREFIX_REGEX.replace(text, "")
        text = MARKDOWN_LINK_REGEX.replace(text, "$1")
        text = INLINE_FORMATTING_REGEX.replace(text, "")
        return MULTI_SPACE_REGEX.replace(text, " ").trim()
    }

    private fun splitSentences(line: String): List<String> =
        SENTENCE_SPLIT_REGEX.split(line)
            .map { it.trim() }
            .filter { it.length >= 4 }
            .ifEmpty { listOf(line.trim()).filter { it.isNotEmpty() } }

    private fun ellipsize(text: String, maxChars: Int): String =
        if (text.length <= maxChars) text else text.take((maxChars - 1).coerceAtLeast(1)).trimEnd() + "…"
}
