package io.github.mangi.nexo.agent.approval

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

internal class ApprovalAuditJournal private constructor(context: Context, databaseName: String) :
    SQLiteOpenHelper(context.applicationContext, databaseName, null, 1) {

    override fun onConfigure(db: SQLiteDatabase) {
        db.execSQL("PRAGMA synchronous=FULL")
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE audit (id INTEGER PRIMARY KEY, payload TEXT NOT NULL)")
        db.execSQL("CREATE TABLE migration (id INTEGER PRIMARY KEY)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
        error("Unsupported approval audit schema")

    fun append(value: JSONObject, legacyAudit: String?) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (legacyAudit != null && db.insertWithOnConflict(
                    "migration", null, ContentValues(1).apply { put("id", 1) }, SQLiteDatabase.CONFLICT_IGNORE,
                ) != -1L) {
                val previous = try {
                    JSONArray(legacyAudit)
                } catch (_: org.json.JSONException) {
                    JSONArray()
                }
                for (index in maxOf(0, previous.length() - MAX_ROWS) until previous.length()) {
                    previous.optJSONObject(index)?.let { insert(db, it) }
                }
            }
            insert(db, value)
            db.execSQL("DELETE FROM audit WHERE id <= (SELECT id FROM audit ORDER BY id DESC LIMIT 1 OFFSET $MAX_ROWS)")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    internal fun records(): List<JSONObject> =
        readableDatabase.rawQuery("SELECT payload FROM audit ORDER BY id", null).use { cursor ->
            buildList { while (cursor.moveToNext()) add(JSONObject(cursor.getString(0))) }
        }

    private fun insert(db: SQLiteDatabase, row: JSONObject) {
        db.insertOrThrow("audit", null, ContentValues(1).apply { put("payload", row.toString()) })
    }

    companion object {
        const val DATABASE_NAME = "nexo_approval_audit.db"
        private const val PLUGIN_DATABASE_NAME = "nexo_plugin_authorization_audit.db"
        private const val MAX_ROWS = 500
        private var instance: Pair<Context, ApprovalAuditJournal>? = null
        private var pluginInstance: Pair<Context, ApprovalAuditJournal>? = null

        @Synchronized
        fun get(context: Context): ApprovalAuditJournal {
            val app = context.applicationContext
            instance?.let { (owner, journal) ->
                if (app === owner) return journal
                journal.close()
            }
            return ApprovalAuditJournal(app, DATABASE_NAME).also { instance = app to it }
        }

        @Synchronized
        fun forPluginBridge(context: Context): ApprovalAuditJournal {
            val app = context.applicationContext
            pluginInstance?.let { (owner, journal) ->
                if (app === owner) return journal
                journal.close()
            }
            return ApprovalAuditJournal(app, PLUGIN_DATABASE_NAME).also { pluginInstance = app to it }
        }

        @Synchronized
        fun closeForRestore() {
            instance?.second?.close()
            instance = null
        }

        @Synchronized
        fun discardForRestore(context: Context) {
            closeForRestore()
            val db = context.getDatabasePath(DATABASE_NAME)
            if (db.exists()) check(context.deleteDatabase(DATABASE_NAME)) { "APPROVAL_STORAGE_UNAVAILABLE" }
        }
    }
}
