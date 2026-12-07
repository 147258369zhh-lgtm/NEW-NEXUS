package io.github.mangi.nexo.storage

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.mangi.nexo.data.db.AgentTextChunkEntity
import io.github.mangi.nexo.data.db.RuntimeArchiveEventEntity
import io.github.mangi.nexo.data.db.RuntimeArchiveRunEntity
import io.github.mangi.nexo.data.db.RuntimeInFlightEventEntity
import io.github.mangi.nexo.data.db.RuntimeInFlightRunEntity
import io.github.mangi.nexo.data.db.RuntimeResultEntity
import io.github.mangi.nexo.data.db.RuntimeRunDao
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "approval_audit",
    indices = [
        Index(value = ["channel", "id"]),
        Index(value = ["channel", "created_at"]),
    ],
)
internal data class ApprovalAuditEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val channel: String,
    val payload: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Entity(tableName = "approval_audit_migrations")
internal data class ApprovalAuditMigrationEntity(
    @PrimaryKey val channel: String,
)

@Dao
internal interface ApprovalAuditDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun markMigrated(marker: ApprovalAuditMigrationEntity): Long

    @Insert
    fun insert(row: ApprovalAuditEntity): Long

    @Insert
    fun insertAll(rows: List<ApprovalAuditEntity>)

    @Query("SELECT payload FROM approval_audit WHERE channel = :channel ORDER BY id ASC")
    fun payloads(channel: String): List<String>

    @Query(
        "DELETE FROM approval_audit WHERE channel = :channel AND id <= (" +
            "SELECT id FROM approval_audit WHERE channel = :channel ORDER BY id DESC LIMIT 1 OFFSET :maxRows" +
            ")",
    )
    fun trimChannel(channel: String, maxRows: Int)

    @Query("DELETE FROM approval_audit WHERE channel = :channel")
    fun clearChannel(channel: String)

    @Query("DELETE FROM approval_audit_migrations WHERE channel = :channel")
    fun clearMigration(channel: String)

    @Transaction
    fun discardChannel(channel: String) {
        clearChannel(channel)
        clearMigration(channel)
    }
}

@Entity(
    tableName = "pending_approvals",
    indices = [
        Index(value = ["status", "created_at"]),
        Index(value = ["run_id", "status"]),
    ],
)
internal data class PendingApprovalEntity(
    @PrimaryKey @ColumnInfo(name = "approval_id") val approvalId: String,
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "tool_name") val toolName: String,
    val origin: String,
    @ColumnInfo(name = "risk_class") val riskClass: String,
    @ColumnInfo(name = "summary_json") val summaryJson: String,
    val status: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "expires_at") val expiresAt: Long,
    @ColumnInfo(name = "resolved_at") val resolvedAt: Long? = null,
)

@Dao
internal interface PendingApprovalDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: PendingApprovalEntity)

    @Query("SELECT * FROM pending_approvals WHERE status = :status ORDER BY created_at DESC")
    suspend fun byStatus(status: String): List<PendingApprovalEntity>

    @Query("SELECT * FROM pending_approvals WHERE approval_id = :approvalId")
    suspend fun find(approvalId: String): PendingApprovalEntity?

    @Query("UPDATE pending_approvals SET status = :status, resolved_at = :resolvedAt WHERE approval_id = :approvalId")
    suspend fun resolve(approvalId: String, status: String, resolvedAt: Long): Int

    @Query("UPDATE pending_approvals SET status = :status, resolved_at = :resolvedAt WHERE approval_id = :approvalId AND status = 'PENDING' AND expires_at > :resolvedAt")
    suspend fun resolveIfPending(approvalId: String, status: String, resolvedAt: Long): Int

    @Query("SELECT * FROM pending_approvals WHERE status = 'PENDING' AND expires_at > :now ORDER BY created_at DESC")
    fun observePending(now: Long): Flow<List<PendingApprovalEntity>>

    @Query("UPDATE pending_approvals SET status = 'EXPIRED', resolved_at = :now WHERE status = 'PENDING' AND expires_at <= :now")
    suspend fun expireStale(now: Long): Int

    @Query("SELECT * FROM pending_approvals WHERE run_id = :runId ORDER BY created_at DESC LIMIT 1")
    suspend fun latestForRun(runId: String): PendingApprovalEntity?

    @Query("DELETE FROM pending_approvals WHERE run_id = :runId")
    suspend fun deleteForRun(runId: String)
}

@Database(
    entities = [
        AgentTextChunkEntity::class,
        RuntimeResultEntity::class,
        RuntimeArchiveRunEntity::class,
        RuntimeArchiveEventEntity::class,
        RuntimeInFlightRunEntity::class,
        RuntimeInFlightEventEntity::class,
        ApprovalAuditEntity::class,
        ApprovalAuditMigrationEntity::class,
        PendingApprovalEntity::class,
    ],
    version = DatabaseRegistry.RUN_DB_VERSION,
    exportSchema = true,
)
internal abstract class NexoRunDatabase : RoomDatabase() {
    abstract fun runtimeRunDao(): RuntimeRunDao
    abstract fun approvalAuditDao(): ApprovalAuditDao
    abstract fun pendingApprovalDao(): PendingApprovalDao

    companion object {
        const val DATABASE_NAME: String = DatabaseRegistry.RUN_DB_NAME

        @Volatile
        private var instance: NexoRunDatabase? = null
        @Volatile
        private var ownerContext: Context? = null

        fun get(context: Context): NexoRunDatabase {
            DatabaseRegistry.requireAccess(context, DATABASE_NAME)
            val app = context.applicationContext ?: context
            val existing = instance
            if (existing != null && ownerContext === app) return existing
            return synchronized(this) {
                val current = instance
                if (current != null) {
                    if (ownerContext === app) return@synchronized current
                    runCatching { current.close() }
                    instance = null
                    ownerContext = null
                }
                Room.databaseBuilder(
                    app,
                    NexoRunDatabase::class.java,
                    DATABASE_NAME,
                )
                    .addCallback(object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            NexoRunLedgerSchema.install(db)
                        }

                        override fun onOpen(db: SupportSQLiteDatabase) {
                            NexoRunLedgerSchema.install(db)
                        }
                    })
                    .build()
                    .also {
                        instance = it
                        ownerContext = app
                    }
            }
        }

        internal fun isOpen(): Boolean = instance != null

        @VisibleForTesting
        internal fun closeForTests() {
            synchronized(this) {
                instance?.close()
                instance = null
                ownerContext = null
            }
        }
    }
}
