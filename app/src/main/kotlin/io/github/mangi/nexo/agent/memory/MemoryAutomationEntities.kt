package io.github.mangi.nexo.agent.memory

import androidx.room.Entity
import androidx.room.Index
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import io.github.zhh_lgtm.nexo.memory.MemoryRetrievalEntry

@Serializable
@Entity(tableName = "memory_entries", indices = [Index("scope"), Index("status"), Index("fingerprint")])
data class MemoryEntry(
    @PrimaryKey override val id: String,
    override val scope: String,
    val layer: String,
    override val topic: String,
    override val content: String,
    override val evidence: String,
    override val source: String,
    val fingerprint: String,
    override val status: String = "pending",
    val confidence: Double = 0.7,
    val createdAt: Long,
    override val updatedAt: Long,
    override val expiresAt: Long? = null,
    val conflictIds: String = "",
    val supersedes: String = "",
) : MemoryRetrievalEntry {
    fun category() = io.github.zhh_lgtm.nexo.memory.MemoryCategory.classify(topic, content)
}

@Entity(tableName = "memory_jobs", indices = [Index("status"), Index("createdAt")])
internal data class MemoryJob(
    @PrimaryKey val id: String,
    val source: String,
    val scopes: String,
    val text: String,
    val createdAt: Long,
    val status: String = "queued",
    val attempts: Int = 0,
    val updatedAt: Long = createdAt,
    val detail: String = "",
)

/** Derived local index. Only fingerprints/entries, never an extra copy of the raw transcript. */
@Entity(tableName = "memory_search_tokens", primaryKeys = ["token", "entryId"], indices = [Index("entryId")],
    foreignKeys = [ForeignKey(entity = MemoryEntry::class, parentColumns = ["id"], childColumns = ["entryId"], onDelete = ForeignKey.CASCADE)])
internal data class MemorySearchToken(val token: String, val entryId: String)
