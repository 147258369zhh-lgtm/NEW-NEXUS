package io.github.mangi.nexo.agent.model

/** Local storage retains whole turns. This projection is only for a model's input. */
internal object ChatHistoryPrivacy {
    fun cloudHistory(history: List<AgentModelClient.ConversationMessage>) = project(history, embedded = false)

    /** A compacted checkpoint may retain a turn's input but omit its later restrictive supplement. */
    fun restoreFromJournal(history: List<AgentModelClient.ConversationMessage>, journal: List<AgentModelClient.ConversationMessage>):
        List<AgentModelClient.ConversationMessage> {
        if (journal.isEmpty() || history === journal) return history
        val attributed = project(journal, embedded = true)
        if (attributed === journal) return history
        val privateRuns = mutableSetOf<String>()
        val privateIds = mutableSetOf<String>()
        val anonymous = mutableSetOf<AgentModelClient.ConversationMessage>()
        attributed.forEachIndexed { index, entry ->
            if (entry.onDeviceOnly == true) {
                if (entry.historyRunId.isNotEmpty()) privateRuns += entry.historyRunId
                if (entry.messageId.isNotEmpty()) privateIds += entry.messageId
                else anonymous += journal[index]
            }
        }
        return history.map { entry ->
            if (entry.historyRunId in privateRuns || entry.messageId in privateIds || entry in anonymous)
                entry.copy(onDeviceOnly = true) else entry
        }
    }

    fun project(history: List<AgentModelClient.ConversationMessage>, embedded: Boolean): List<AgentModelClient.ConversationMessage> {
        if (history.isEmpty()) return history
        val owners = ArrayList<String>(history.size)
        val restricted = mutableSetOf<String>()
        var owner = "legacy:prefix"
        var legacyStart: Int? = 0
        history.forEachIndexed { i, message ->
            if (message.contextSummary) {
                val summaryOwner = message.historyRunId.ifEmpty { "summary:$i" }
                owners += summaryOwner
                if (message.onDeviceOnly != false) restricted += summaryOwner
                return@forEachIndexed
            }
            val supplement = message.role == "user" && message.messageId.startsWith("user-") &&
                message.messageId.substringAfterLast("-supplement-", "").toIntOrNull() != null
            val previousOwner = owner
            owner = when {
                message.historyRunId.isNotEmpty() -> message.historyRunId
                supplement -> message.messageId.removePrefix("user-").substringBeforeLast("-supplement-")
                message.role == "user" -> message.messageId.removePrefix("user-").ifEmpty { "legacy:$i" }
                else -> owner
            }
            if (message.role == "user" && !supplement) legacyStart = i.takeIf { message.historyRunId.isEmpty() }
            else if (legacyStart != null && owner != previousOwner) {
                // A supplement can be the first durable run ID in an older turn.
                for (j in checkNotNull(legacyStart) until i) if (owners[j] == previousOwner) owners[j] = owner
                if (previousOwner in restricted) restricted += owner
                legacyStart = null
            }
            owners += owner
            if (message.onDeviceOnly == true || (message.onDeviceOnly == null && message.role == "user" &&
                    AuxiliaryHistoryPrivacy.legacyUserRequiresDevice(message))) restricted += owner
        }
        if (restricted.isEmpty()) return history
        var sawRestricted = false
        return history.mapIndexedNotNull { i, message ->
            val restrictedOwner = owners[i] in restricted
            if (restrictedOwner) sawRestricted = true
            val mustStayLocal = restrictedOwner || (sawRestricted && message.onDeviceOnly == null && message.role != "user")
            when {
                !mustStayLocal -> message
                embedded -> message.copy(onDeviceOnly = true)
                else -> null
            }
        }
    }
}
