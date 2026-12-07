package io.github.mangi.nexo.agent.approval

import android.content.Context
import android.os.Looper
import androidx.room.RoomDatabase
import io.github.mangi.nexo.storage.ApprovalAuditEntity
import io.github.mangi.nexo.storage.ApprovalAuditMigrationEntity
import io.github.mangi.nexo.storage.DatabaseRegistry
import io.github.mangi.nexo.storage.NexoRunDatabase
import java.io.Closeable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import org.json.JSONArray
import org.json.JSONObject

internal class ApprovalAuditJournal private constructor(
    context: Context,
    private val channel: String,
) : Closeable {
    private val appContext: Context = context.applicationContext

    fun append(value: JSONObject, legacyAudit: String?) {
        val db = NexoRunDatabase.get(appContext)
        runOffMain(db) {
            val dao = db.approvalAuditDao()
            db.runInTransaction {
                val now = System.currentTimeMillis()
                if (legacyAudit != null && dao.markMigrated(ApprovalAuditMigrationEntity(channel)) != -1L) {
                    val previous = try {
                        JSONArray(legacyAudit)
                    } catch (_: org.json.JSONException) {
                        JSONArray()
                    }
                    val migratedRows = buildList {
                        for (index in maxOf(0, previous.length() - MAX_ROWS) until previous.length()) {
                            previous.optJSONObject(index)?.let { row ->
                                add(
                                    ApprovalAuditEntity(
                                        channel = channel,
                                        payload = row.toString(),
                                        createdAt = now,
                                    ),
                                )
                            }
                        }
                    }
                    if (migratedRows.isNotEmpty()) {
                        dao.insertAll(migratedRows)
                    }
                }
                dao.insert(
                    ApprovalAuditEntity(
                        channel = channel,
                        payload = value.toString(),
                        createdAt = now,
                    ),
                )
                dao.trimChannel(channel, MAX_ROWS)
            }
        }
    }

    internal fun records(): List<JSONObject> {
        val db = NexoRunDatabase.get(appContext)
        return runOffMain(db) {
            db.approvalAuditDao().payloads(channel).map(::JSONObject)
        }
    }

    override fun close() = Unit

    companion object {
        const val DATABASE_NAME: String = DatabaseRegistry.RUN_DB_NAME
        internal const val CHANNEL_EXECUTION: String = "execution"
        internal const val CHANNEL_PLUGIN_BRIDGE: String = "plugin_bridge"
        private const val MAX_ROWS: Int = 500

        private var instance: Pair<Context, ApprovalAuditJournal>? = null
        private var pluginInstance: Pair<Context, ApprovalAuditJournal>? = null

        @Synchronized
        fun get(context: Context): ApprovalAuditJournal {
            val app = context.applicationContext
            instance?.let { (owner, journal) ->
                if (app === owner) return journal
            }
            return ApprovalAuditJournal(app, CHANNEL_EXECUTION).also { instance = app to it }
        }

        @Synchronized
        fun forPluginBridge(context: Context): ApprovalAuditJournal {
            val app = context.applicationContext
            pluginInstance?.let { (owner, journal) ->
                if (app === owner) return journal
            }
            return ApprovalAuditJournal(app, CHANNEL_PLUGIN_BRIDGE).also { pluginInstance = app to it }
        }

        @Synchronized
        fun closeForRestore() {
            instance = null
            pluginInstance = null
            NexoRunDatabase.closeForTests()
        }

        @Synchronized
        fun discardForRestore(context: Context) {
            val app = context.applicationContext
            runCatching {
                val db = NexoRunDatabase.get(app)
                runOffMain(db) {
                    db.approvalAuditDao().discardChannel(CHANNEL_EXECUTION)
                }
            }
            closeForRestore()
        }

        private inline fun <T> runOffMain(db: RoomDatabase, crossinline block: () -> T): T {
            if (Looper.myLooper() != Looper.getMainLooper()) return block()
            val future = CompletableFuture<T>()
            db.queryExecutor.execute {
                try {
                    future.complete(block())
                } catch (error: Throwable) {
                    future.completeExceptionally(error)
                }
            }
            return try {
                future.get()
            } catch (error: ExecutionException) {
                throw error.cause ?: error
            }
        }
    }
}
