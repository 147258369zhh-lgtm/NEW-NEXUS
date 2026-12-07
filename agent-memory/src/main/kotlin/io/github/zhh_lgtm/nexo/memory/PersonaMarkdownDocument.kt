package io.github.zhh_lgtm.nexo.memory

/**
 * Layer 1 auditable `PERSONA.md` document model (Letta / Claude-Code style).
 * Pure Kotlin with zero platform dependencies; supports lossless render/parse round-trip
 * and rejects secrets, prompt-override injections, and control/bidi characters.
 */
data class PersonaMarkdownDocument(
    val presetId: String = "default",
    val styleText: String = "",
    val userCallName: String = "",
    val assistantIdentity: String = "",
    val verbosityId: String = "default",
    val toneId: String = "default",
    val structurePreference: String = "",
    val emojiPolicyId: String = "default",
    val proactiveFollowUp: Boolean = false,
    val customNotes: String = "",
    val extraRules: List<String> = emptyList(),
    val responseLanguage: String = "default",
    val critiqueStyleId: String = "default",
    val userBackground: String = "",
) {
    val isDefault: Boolean
        get() = presetId == "default" &&
            styleText.isBlank() &&
            userCallName.isBlank() &&
            assistantIdentity.isBlank() &&
            verbosityId == "default" &&
            toneId == "default" &&
            structurePreference.isBlank() &&
            emojiPolicyId == "default" &&
            !proactiveFollowUp &&
            customNotes.isBlank() &&
            extraRules.isEmpty() &&
            responseLanguage == "default" &&
            critiqueStyleId == "default" &&
            userBackground.isBlank()

    companion object {
        const val FILE_NAME: String = "PERSONA.md"
        const val SCHEMA_VERSION: Int = 1
        const val MAX_STYLE_CHARS: Int = 320
        const val MAX_CALL_NAME_CHARS: Int = 24
        const val MAX_IDENTITY_CHARS: Int = 40
        const val MAX_STRUCTURE_CHARS: Int = 120
        const val MAX_CUSTOM_NOTES_CHARS: Int = 600
        const val MAX_USER_BACKGROUND_CHARS: Int = 240
        const val MAX_EXTRA_RULE_CHARS: Int = 160
        const val MAX_EXTRA_RULES: Int = 12
        const val MAX_DOCUMENT_CHARS: Int = 4_000

        private const val HEADER_TITLE = "# Nexo Persona & Long-Term Rules"
        private const val SECTION_STYLE = "## Base Style"
        private const val SECTION_IDENTITY = "## Identity & Call Name"
        private const val SECTION_STRUCTURE = "## Structure Preference"
        private const val SECTION_CUSTOM_NOTES = "## Custom Rules"
        private const val SECTION_USER_BACKGROUND = "## User Background"
        private const val SECTION_EXTRA_RULES = "## Standing Rules"

        private val VALID_VERBOSITY = setOf("default", "concise", "detailed")
        private val VALID_TONE = setOf("default", "objective", "warm", "witty")
        private val VALID_EMOJI = setOf("default", "none", "moderate")
        private val VALID_LANGUAGE = setOf("default", "zh", "en", "bilingual")
        private val VALID_CRITIQUE = setOf("default", "direct", "gentle", "neutral")
        private val SAFE_ID = Regex("""^[a-z0-9_-]{1,32}$""")

        fun isSafeText(text: String, maxChars: Int): Boolean {
            val clean = text.trim()
            if (clean.length > maxChars) return false
            if (clean.isEmpty()) return true
            if (MemoryAutomationPolicy.sensitive(clean)) return false
            if (MemoryAutomationPolicy.attemptsContextOverride(clean)) return false
            return !clean.any { ch ->
                (ch.isISOControl() && ch != '\n' && ch != '\t') ||
                    ch in '\u202A'..'\u202E' ||
                    ch in '\u2066'..'\u2069'
            }
        }

        fun validate(doc: PersonaMarkdownDocument): String? {
            if (!SAFE_ID.matches(doc.presetId.trim())) return "presetId 格式无效"
            if (doc.verbosityId !in VALID_VERBOSITY) return "verbosityId 无效"
            if (doc.toneId !in VALID_TONE) return "toneId 无效"
            if (doc.emojiPolicyId !in VALID_EMOJI) return "emojiPolicyId 无效"
            if (doc.responseLanguage !in VALID_LANGUAGE) return "responseLanguage 无效"
            if (doc.critiqueStyleId !in VALID_CRITIQUE) return "critiqueStyleId 无效"
            if (!isSafeText(doc.styleText, MAX_STYLE_CHARS)) return "基础风格包含敏感或越权内容，或超出长度限制"
            if (!isSafeText(doc.userCallName, MAX_CALL_NAME_CHARS)) return "称呼包含敏感或越权内容，或超出长度限制"
            if (!isSafeText(doc.assistantIdentity, MAX_IDENTITY_CHARS)) return "助手定位包含敏感或越权内容，或超出长度限制"
            if (!isSafeText(doc.structurePreference, MAX_STRUCTURE_CHARS)) return "结构偏好包含敏感或越权内容，或超出长度限制"
            if (!isSafeText(doc.customNotes, MAX_CUSTOM_NOTES_CHARS)) return "补充规则包含敏感或越权内容，或超出长度限制"
            if (!isSafeText(doc.userBackground, MAX_USER_BACKGROUND_CHARS)) return "用户背景包含敏感或越权内容，或超出长度限制"
            if (doc.extraRules.size > MAX_EXTRA_RULES) return "长期规则条数过多"
            for (rule in doc.extraRules) {
                if (!isSafeText(rule, MAX_EXTRA_RULE_CHARS)) return "长期规则包含敏感或越权内容，或单条过长"
            }
            return null
        }

        fun compileExtendedDirectives(doc: PersonaMarkdownDocument): List<String> = buildList {
            when (doc.responseLanguage) {
                "zh" -> add("回应语言：优先始终使用中文回复。")
                "en" -> add("回应语言：Respond in English by default.")
                "bilingual" -> add("回应语言：关键术语与结论采用中英对照说明。")
            }
            when (doc.critiqueStyleId) {
                "direct" -> add("批判与质疑：发现逻辑漏洞、风险或更优方案时直指问题并给出依据，不必客套。")
                "gentle" -> add("批判与质疑：提出不同意见或改进建议时保持温和、建设性的表达。")
                "neutral" -> add("批判与质疑：保持中立客观，并列呈现不同方案的利弊与取舍。")
            }
            doc.userBackground.trim().takeIf(String::isNotEmpty)?.let { add("用户背景：$it") }
        }

        fun render(doc: PersonaMarkdownDocument): String {
            val preset = doc.presetId.trim().lowercase().takeIf(SAFE_ID::matches) ?: "default"
            val verbosity = doc.verbosityId.takeIf { it in VALID_VERBOSITY } ?: "default"
            val tone = doc.toneId.takeIf { it in VALID_TONE } ?: "default"
            val emoji = doc.emojiPolicyId.takeIf { it in VALID_EMOJI } ?: "default"
            val language = doc.responseLanguage.takeIf { it in VALID_LANGUAGE } ?: "default"
            val critique = doc.critiqueStyleId.takeIf { it in VALID_CRITIQUE } ?: "default"
            val background = doc.userBackground.trim()
            val rules = doc.extraRules.map { it.trim().replace('\n', ' ') }.filter(String::isNotEmpty).take(MAX_EXTRA_RULES)
            return buildString {
                appendLine("---")
                appendLine("schema: nexo-persona-v$SCHEMA_VERSION")
                appendLine("preset: $preset")
                appendLine("verbosity: $verbosity")
                appendLine("tone: $tone")
                appendLine("emoji: $emoji")
                appendLine("proactive_follow_up: ${doc.proactiveFollowUp}")
                if (language != "default") appendLine("response_language: $language")
                if (critique != "default") appendLine("critique_style: $critique")
                appendLine("---")
                appendLine()
                appendLine(HEADER_TITLE)
                appendLine()
                appendLine(SECTION_STYLE)
                appendLine(doc.styleText.trim())
                appendLine()
                appendLine(SECTION_IDENTITY)
                appendLine("- user_call_name: ${encodeSingleLine(doc.userCallName)}")
                appendLine("- assistant_identity: ${encodeSingleLine(doc.assistantIdentity)}")
                appendLine()
                appendLine(SECTION_STRUCTURE)
                appendLine(doc.structurePreference.trim())
                appendLine()
                appendLine(SECTION_CUSTOM_NOTES)
                appendLine(doc.customNotes.trim())
                if (background.isNotEmpty()) {
                    appendLine()
                    appendLine(SECTION_USER_BACKGROUND)
                    appendLine(background)
                }
                if (rules.isNotEmpty()) {
                    appendLine()
                    appendLine(SECTION_EXTRA_RULES)
                    rules.forEach { appendLine("- $it") }
                }
            }.trimEnd() + "\n"
        }

        fun parse(markdown: String): PersonaMarkdownDocument? {
            if (markdown.length > MAX_DOCUMENT_CHARS * 2) return null
            val normalized = markdown.replace("\r\n", "\n").replace('\r', '\n')
            val lines = normalized.lines()
            var index = 0
            var presetId = "default"
            var verbosityId = "default"
            var toneId = "default"
            var emojiPolicyId = "default"
            var proactiveFollowUp = false
            var responseLanguage = "default"
            var critiqueStyleId = "default"

            if (lines.firstOrNull()?.trim() == "---") {
                index = 1
                var closed = false
                while (index < lines.size) {
                    val line = lines[index].trim()
                    index++
                    if (line == "---") {
                        closed = true
                        break
                    }
                    val sep = line.indexOf(':')
                    if (sep <= 0) continue
                    val key = line.substring(0, sep).trim().lowercase()
                    val value = line.substring(sep + 1).trim()
                    when (key) {
                        "preset" -> if (SAFE_ID.matches(value.lowercase())) presetId = value.lowercase()
                        "verbosity" -> if (value.lowercase() in VALID_VERBOSITY) verbosityId = value.lowercase()
                        "tone" -> if (value.lowercase() in VALID_TONE) toneId = value.lowercase()
                        "emoji" -> if (value.lowercase() in VALID_EMOJI) emojiPolicyId = value.lowercase()
                        "proactive_follow_up" -> proactiveFollowUp = value.equals("true", ignoreCase = true)
                        "response_language" -> if (value.lowercase() in VALID_LANGUAGE) responseLanguage = value.lowercase()
                        "critique_style" -> if (value.lowercase() in VALID_CRITIQUE) critiqueStyleId = value.lowercase()
                    }
                }
                if (!closed) return null
            }

            val sections = linkedMapOf<String, MutableList<String>>()
            var currentSection: String? = null
            var hasRecognizedSection = false
            val freeformLines = mutableListOf<String>()

            while (index < lines.size) {
                val line = lines[index]
                index++
                val trimmed = line.trim()
                if (trimmed.startsWith("# ") && !trimmed.startsWith("## ")) continue
                if (trimmed.startsWith("## ")) {
                    currentSection = trimmed
                    hasRecognizedSection = true
                    sections.getOrPut(trimmed) { mutableListOf() }
                    continue
                }
                if (currentSection != null) {
                    sections.getValue(currentSection).add(line)
                } else if (trimmed.isNotEmpty()) {
                    freeformLines.add(line)
                }
            }

            var styleText = sectionBody(sections[SECTION_STYLE])
            var userCallName = ""
            var assistantIdentity = ""
            sections[SECTION_IDENTITY].orEmpty().forEach { raw ->
                val item = raw.trim().removePrefix("- ").trim()
                when {
                    item.startsWith("user_call_name:") ->
                        userCallName = decodeSingleLine(item.removePrefix("user_call_name:").trim())
                    item.startsWith("assistant_identity:") ->
                        assistantIdentity = decodeSingleLine(item.removePrefix("assistant_identity:").trim())
                }
            }
            val structurePreference = sectionBody(sections[SECTION_STRUCTURE])
            var customNotes = sectionBody(sections[SECTION_CUSTOM_NOTES])
            val userBackground = sectionBody(sections[SECTION_USER_BACKGROUND])
            val extraRules = sections[SECTION_EXTRA_RULES].orEmpty()
                .map { it.trim().removePrefix("- ").removePrefix("* ").trim() }
                .filter(String::isNotEmpty)
                .take(MAX_EXTRA_RULES)

            if (!hasRecognizedSection && freeformLines.isNotEmpty()) {
                val fallbackText = freeformLines.joinToString("\n").trim()
                if (fallbackText.length <= MAX_STYLE_CHARS) {
                    presetId = "custom"
                    styleText = fallbackText
                } else {
                    customNotes = fallbackText.take(MAX_CUSTOM_NOTES_CHARS)
                }
            }

            val doc = PersonaMarkdownDocument(
                presetId = presetId,
                styleText = styleText,
                userCallName = userCallName,
                assistantIdentity = assistantIdentity,
                verbosityId = verbosityId,
                toneId = toneId,
                structurePreference = structurePreference,
                emojiPolicyId = emojiPolicyId,
                proactiveFollowUp = proactiveFollowUp,
                customNotes = customNotes,
                extraRules = extraRules,
                responseLanguage = responseLanguage,
                critiqueStyleId = critiqueStyleId,
                userBackground = userBackground,
            )
            return if (validate(doc) == null) doc else null
        }

        private fun sectionBody(lines: List<String>?): String =
            lines.orEmpty().joinToString("\n").trim()

        private fun encodeSingleLine(value: String): String =
            value.trim().replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ')

        private fun decodeSingleLine(value: String): String = value.trim()
    }
}
