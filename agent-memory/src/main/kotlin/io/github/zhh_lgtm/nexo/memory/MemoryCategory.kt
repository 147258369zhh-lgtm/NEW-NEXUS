package io.github.zhh_lgtm.nexo.memory

/** A presentation classification. Never grants access, changes retention or affects retrieval. */
enum class MemoryCategory(val label: String) {
    PREFERENCE("偏好"), FACT("事实"), DECISION("决议"), PROCEDURE("做法"), OTHER("未分类");

    companion object {
        private val rules = listOf(
            DECISION to Regex("决议|决定|已确认|最终选择|\\bdecision\\b|\\bdecided\\b", RegexOption.IGNORE_CASE),
            PREFERENCE to Regex("偏好|最喜欢|喜欢|默认|优先|习惯|\\bprefer(?:ence|s)?\\b|\\bdefault\\b", RegexOption.IGNORE_CASE),
            PROCEDURE to Regex("操作步骤|步骤|做法|先.{1,50}再|\\bprocedure\\b|\\bworkflow\\b", RegexOption.IGNORE_CASE),
            FACT to Regex("事实|位于|名称|编号|地址|日期|\\bfact\\b|\\blocated\\b", RegexOption.IGNORE_CASE),
        )

        fun classify(topic: String, content: String): MemoryCategory = rules.firstOrNull { (_, pattern) ->
            pattern.containsMatchIn(topic) || pattern.containsMatchIn(content)
        }?.first ?: OTHER
    }
}
