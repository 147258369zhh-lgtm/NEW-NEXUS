package io.github.zhh_lgtm.nexo.kernel.api

/**
 * Strict evidence gate for Skill self-evolution.
 * Smooth runs produce [NONE] and must never generate speculative diffs.
 */
enum class SkillEvolutionTriggerKind(
    val wireValue: String,
    val allowsEvolution: Boolean,
) {
    NONE("none", false),
    RECOVERED_AFTER_ERROR("recovered_after_error", true),
    EXPLICIT_USER_CORRECTION("explicit_user_correction", true),
    ;

    companion object {
        fun fromWireValue(value: String?): SkillEvolutionTriggerKind {
            val normalized = value?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.wireValue == normalized || it.name.equals(normalized, ignoreCase = true) }
                ?: NONE
        }
    }
}

/**
 * Structured evidence record justifying a Skill evolution Diff proposal.
 */
data class SkillEvolutionEvidence(
    val runId: String,
    val skillId: String,
    val triggerKind: SkillEvolutionTriggerKind,
    val errorCodes: List<String> = emptyList(),
    val correctionExcerpt: String = "",
    val verifiedTools: List<String> = emptyList(),
    val timestampMs: Long = 0L,
) {
    init {
        require(runId.isNotBlank()) { "SkillEvolutionEvidence runId must not be blank" }
        require(skillId.isNotBlank()) { "SkillEvolutionEvidence skillId must not be blank" }
        require(timestampMs >= 0L) { "SkillEvolutionEvidence timestampMs must be non-negative" }
        if (triggerKind == SkillEvolutionTriggerKind.RECOVERED_AFTER_ERROR) {
            require(errorCodes.any { it.isNotBlank() }) {
                "RECOVERED_AFTER_ERROR evidence requires at least one non-blank error code"
            }
        }
        if (triggerKind == SkillEvolutionTriggerKind.EXPLICIT_USER_CORRECTION) {
            require(correctionExcerpt.isNotBlank()) {
                "EXPLICIT_USER_CORRECTION evidence requires a non-blank correctionExcerpt"
            }
        }
    }
}

enum class DiffLineKind(val prefix: String) {
    CONTEXT(" "),
    ADDED("+"),
    REMOVED("-"),
}

data class SkillDiffLine(
    val kind: DiffLineKind,
    val oldLineNumber: Int? = null,
    val newLineNumber: Int? = null,
    val text: String,
) {
    init {
        require(oldLineNumber == null || oldLineNumber >= 1) {
            "SkillDiffLine oldLineNumber must be >= 1 when present"
        }
        require(newLineNumber == null || newLineNumber >= 1) {
            "SkillDiffLine newLineNumber must be >= 1 when present"
        }
    }
}

data class SkillDiffHunk(
    val oldStart: Int,
    val oldCount: Int,
    val newStart: Int,
    val newCount: Int,
    val lines: List<SkillDiffLine>,
) {
    init {
        require(oldStart >= 0 && oldCount >= 0 && newStart >= 0 && newCount >= 0) {
            "SkillDiffHunk line coordinates must be non-negative"
        }
        require(lines.isNotEmpty()) { "SkillDiffHunk must contain at least one line" }
    }

    val header: String
        get() = "@@ -$oldStart,$oldCount +$newStart,$newCount @@"
}

enum class SkillEvolutionDraftStatus(val wireValue: String) {
    PENDING("pending"),
    ADOPTED("adopted"),
    DISMISSED("dismissed"),
    ;

    companion object {
        fun fromWireValue(value: String?): SkillEvolutionDraftStatus {
            val normalized = value?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.wireValue == normalized || it.name.equals(normalized, ignoreCase = true) }
                ?: PENDING
        }
    }
}

/**
 * Evidence-backed line-diff proposal awaiting one-tap adoption or dismissal.
 */
data class SkillEvolutionDiffDraft(
    val draftId: String,
    val skillId: String,
    val baseVersion: Int,
    val title: String,
    val evidence: SkillEvolutionEvidence,
    val oldBody: String,
    val proposedBody: String,
    val hunks: List<SkillDiffHunk>,
    val addedLines: Int,
    val removedLines: Int,
    val summary: String,
    val createdAtMs: Long,
    val status: SkillEvolutionDraftStatus = SkillEvolutionDraftStatus.PENDING,
) {
    init {
        require(draftId.isNotBlank()) { "SkillEvolutionDiffDraft draftId must not be blank" }
        require(skillId.isNotBlank()) { "SkillEvolutionDiffDraft skillId must not be blank" }
        require(baseVersion >= 0) { "SkillEvolutionDiffDraft baseVersion must be non-negative" }
        require(title.isNotBlank()) { "SkillEvolutionDiffDraft title must not be blank" }
        require(evidence.triggerKind.allowsEvolution) {
            "SkillEvolutionDiffDraft requires an evolution-eligible trigger, got ${evidence.triggerKind}"
        }
        require(oldBody != proposedBody) { "SkillEvolutionDiffDraft cannot represent a no-op diff" }
        require(hunks.isNotEmpty()) { "SkillEvolutionDiffDraft must contain at least one diff hunk" }
        require(addedLines >= 0 && removedLines >= 0 && (addedLines + removedLines) > 0) {
            "SkillEvolutionDiffDraft must add or remove at least one line"
        }
        require(summary.isNotBlank()) { "SkillEvolutionDiffDraft summary must not be blank" }
        require(createdAtMs >= 0L) { "SkillEvolutionDiffDraft createdAtMs must be non-negative" }
    }
}

/**
 * Immutable content-addressed snapshot of a Skill version enabling one-tap rollback.
 */
data class SkillImmutableVersion(
    val skillId: String,
    val version: Int,
    val title: String,
    val description: String = "",
    val body: String,
    val tools: List<String> = emptyList(),
    val contentSha256: String,
    val parentVersion: Int? = null,
    val triggerKind: SkillEvolutionTriggerKind = SkillEvolutionTriggerKind.NONE,
    val evidenceRunId: String? = null,
    val createdAtMs: Long,
) {
    init {
        require(skillId.isNotBlank()) { "SkillImmutableVersion skillId must not be blank" }
        require(version >= 1) { "SkillImmutableVersion version must be >= 1: $version" }
        require(title.isNotBlank()) { "SkillImmutableVersion title must not be blank" }
        require(SHA256_HEX_PATTERN.matches(contentSha256)) {
            "SkillImmutableVersion contentSha256 must be a 64-character lowercase hex digest"
        }
        require(parentVersion == null || (parentVersion >= 1 && parentVersion < version)) {
            "SkillImmutableVersion parentVersion ($parentVersion) must be in 1..${version - 1}"
        }
        require(createdAtMs >= 0L) { "SkillImmutableVersion createdAtMs must be non-negative" }
    }

    companion object {
        val SHA256_HEX_PATTERN: Regex = Regex("^[0-9a-f]{64}$")
    }
}
