package io.github.mangi.nexo.agent.memory

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
internal abstract class MemoryAutomationDao {
    @Query("SELECT * FROM memory_entries WHERE id NOT IN (SELECT entryId FROM memory_search_tokens WHERE token = '') LIMIT 128")
    abstract suspend fun unindexedEntries(): List<MemoryEntry>
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertTokens(entries: List<MemorySearchToken>)
    @Query("DELETE FROM memory_search_tokens WHERE entryId = :id")
    protected abstract suspend fun deleteTokens(id: String)

    @Query("""SELECT m.* FROM memory_search_tokens t JOIN memory_entries m ON m.id = t.entryId
        WHERE t.token IN (:terms) AND m.scope IN (:scopes) AND m.status = 'active'
          AND (m.expiresAt IS NULL OR m.expiresAt > :now)
        GROUP BY m.id ORDER BY count(*) DESC, m.updatedAt DESC, m.id LIMIT :limit""")
    abstract suspend fun searchActive(terms: List<String>, scopes: List<String>, now: Long, limit: Int): List<MemoryEntry>

    @Query("""SELECT m.* FROM memory_search_tokens t JOIN memory_entries m ON m.id = t.entryId
        WHERE t.token IN (:terms) AND (:scope = 'all' OR m.scope = :scope) AND (:layer = 'all' OR m.layer = :layer)
          AND m.status <> 'forgotten' AND CASE :filter
          WHEN 0 THEN m.status IN ('butler_approved','pending','butler_review','conflict') AND (m.expiresAt IS NULL OR m.expiresAt > :now)
          WHEN 1 THEN m.status = 'active' AND (m.expiresAt IS NULL OR m.expiresAt > :now)
          WHEN 2 THEN (m.status = 'conflict' OR m.conflictIds <> '') AND m.status IN ('butler_approved','pending','butler_review','conflict') AND (m.expiresAt IS NULL OR m.expiresAt > :now)
          WHEN 3 THEN m.status IN ('archived','rejected','superseded')
          ELSE m.expiresAt <= :now END
        GROUP BY m.id ORDER BY count(*) DESC, m.updatedAt DESC, m.id LIMIT 100""")
    abstract suspend fun searchLibrary(terms: List<String>, scope: String, layer: String, filter: Int, now: Long): List<MemoryEntry>

    @Query("SELECT * FROM memory_entries WHERE scope = :scope AND status = 'active' AND (layer IN ('core','working','project') OR (scope = 'global' AND layer = 'long_term')) AND (expiresAt IS NULL OR expiresAt > :now) ORDER BY updatedAt DESC, id LIMIT :limit")
    abstract suspend fun activeResident(scope: String, now: Long, limit: Int): List<MemoryEntry>

    @Query("SELECT * FROM memory_entries WHERE status <> 'forgotten' ORDER BY updatedAt DESC LIMIT 1000")
    abstract fun observeEntries(): Flow<List<MemoryEntry>>
    @Query("SELECT * FROM memory_entries WHERE status = 'active' ORDER BY updatedAt DESC, id")
    abstract fun observeActiveEntries(): Flow<List<MemoryEntry>>
    @Query("SELECT * FROM memory_entries ORDER BY updatedAt DESC")
    abstract suspend fun entries(): List<MemoryEntry>
    @Query("SELECT * FROM memory_entries WHERE scope = :scope ORDER BY updatedAt DESC")
    abstract suspend fun entriesInScope(scope: String): List<MemoryEntry>
    @Query("SELECT DISTINCT scope FROM memory_entries")
    abstract suspend fun entryScopes(): List<String>
    @Query("SELECT * FROM memory_entries WHERE scope IN (:scopes) AND status = 'active' AND (expiresAt IS NULL OR expiresAt > :now) ORDER BY updatedAt DESC")
    abstract suspend fun activeEntries(scopes: List<String>, now: Long): List<MemoryEntry>
    @Query("SELECT * FROM memory_entries WHERE id = :id")
    abstract suspend fun entry(id: String): MemoryEntry?
    @Insert(onConflict = OnConflictStrategy.ABORT)
    protected abstract suspend fun insertRow(entry: MemoryEntry)
    @Update
    protected abstract suspend fun updateRow(entry: MemoryEntry)
    @Transaction
    open suspend fun insert(entry: MemoryEntry) {
        insertRow(entry)
        insertTokens(MemoryLexicalIndex.forEntry(entry))
    }
    @Transaction
    open suspend fun update(entry: MemoryEntry) {
        val previous = entry(entry.id)
        updateRow(entry)
        if (previous == null || previous.content != entry.content || previous.topic != entry.topic || entry.status == "forgotten") {
            deleteTokens(entry.id)
            insertTokens(MemoryLexicalIndex.forEntry(entry))
        }
    }
    @Query("DELETE FROM memory_entries")
    abstract suspend fun clearEntries()
    @Query("SELECT * FROM memory_jobs WHERE source = 'run_feedback' AND status = 'done' ORDER BY updatedAt DESC LIMIT 40")
    abstract suspend fun recentWorkspaceFeedback(): List<MemoryJob>
    @Query("SELECT * FROM memory_jobs ORDER BY createdAt DESC LIMIT 40")
    abstract fun observeJobs(): Flow<List<MemoryJob>>
    @Query("SELECT * FROM memory_jobs WHERE status = 'queued' ORDER BY createdAt LIMIT 1")
    abstract suspend fun nextJob(): MemoryJob?
    @Query("SELECT COALESCE(SUM(attempts), 0) FROM memory_jobs WHERE attempts > 0 AND updatedAt >= :since")
    abstract suspend fun attemptsSince(since: Long): Int
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertJob(job: MemoryJob): Long
    @Query("SELECT * FROM memory_jobs")
    abstract suspend fun jobs(): List<MemoryJob>
    @Query("SELECT * FROM memory_jobs WHERE id = :id")
    abstract suspend fun job(id: String): MemoryJob?
    @Query("DELETE FROM memory_jobs")
    abstract suspend fun clearJobs()
    @Update
    abstract suspend fun updateJob(job: MemoryJob)
    @Query("UPDATE memory_jobs SET status = 'queued', detail = 'interrupted' WHERE status = 'running'")
    abstract suspend fun recoverJobs()
    @Query("DELETE FROM memory_jobs WHERE status NOT IN ('queued', 'running') AND createdAt < :before")
    abstract suspend fun pruneJobs(before: Long)
    @Query("UPDATE memory_jobs SET status = 'expired', text = '', detail = '来源超过 7 天', updatedAt = :now WHERE status = 'queued' AND createdAt < :before")
    abstract suspend fun expireJobs(before: Long, now: Long)
    @Query("SELECT count(*) FROM memory_jobs WHERE status IN ('queued', 'running')")
    abstract suspend fun queueSize(): Int
    @Query("SELECT count(*) FROM memory_jobs WHERE status IN ('queued', 'running')")
    abstract fun observeQueueSize(): Flow<Int>
}
