package io.github.mangi.nexo.data.repository

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import io.github.zhh_lgtm.nexo.kernel.api.RunRequest
import org.json.JSONObject

/** Derived only from the immutable admitted request, never from the current budget-bearing request. */
internal object NexoExecutionRunLinks {
    fun createSchema(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS execution_run_links (
            run_id TEXT PRIMARY KEY NOT NULL,
            session_id TEXT,
            parent_run_id TEXT,
            FOREIGN KEY(run_id) REFERENCES execution_runs(run_id) ON DELETE CASCADE
        ) WITHOUT ROWID""")
        // Parent links deliberately have no foreign key: a run can be admitted before its parent.
        db.execSQL("""CREATE INDEX IF NOT EXISTS execution_run_links_root_session
            ON execution_run_links(session_id,run_id) WHERE parent_run_id IS NULL""")
        db.execSQL("""CREATE INDEX IF NOT EXISTS execution_run_links_parent
            ON execution_run_links(parent_run_id,run_id) WHERE parent_run_id IS NOT NULL""")
        db.execSQL("""CREATE INDEX IF NOT EXISTS execution_events_successful_tool_receipt
            ON execution_events(run_id,item_id) WHERE type='TOOL_ITEM_COMPLETED' AND success=1""")
    }

    /** SQLiteOpenHelper runs schema changes and this backfill in the same upgrade transaction. */
    fun backfill(db: SQLiteDatabase) {
        createSchema(db)
        db.execSQL("DELETE FROM execution_run_links") // Rebuild the projection, not the evidence.
        db.compileStatement("INSERT INTO execution_run_links(run_id,session_id,parent_run_id) VALUES (?,?,?)").use { insert ->
            db.rawQuery("SELECT run_id,admitted_request_json FROM execution_runs", null).use { rows ->
                while (rows.moveToNext()) {
                    val request = JSONObject(rows.getString(1))
                    insert.clearBindings()
                    insert.bindString(1, rows.getString(0))
                    if (!request.isNull("session_id")) insert.bindString(2, request.getString("session_id"))
                    if (!request.isNull("parent_run_id")) insert.bindString(3, request.getString("parent_run_id"))
                    insert.executeInsert()
                }
            }
        }
    }

    fun insert(db: SQLiteDatabase, request: RunRequest) {
        db.insertOrThrow("execution_run_links", null, ContentValues(3).apply {
            put("run_id", request.runId.value)
            put("session_id", request.sessionId?.value)
            put("parent_run_id", request.parentRunId?.value)
        })
    }

    const val SUCCESSFUL_TOOL_RECEIPTS = """
        SELECT item_id FROM execution_events
            WHERE run_id=? AND type='TOOL_ITEM_COMPLETED' AND success=1
    """

    // Each child has one parent, so a cycle cannot be reachable from a parentless root.
    const val FAMILY_QUERY = """
        WITH RECURSIVE family(run_id,is_root) AS (
            SELECT run_id,1 FROM execution_run_links
                WHERE session_id=? AND parent_run_id IS NULL
            UNION ALL
            SELECT child.run_id,0 FROM family
                JOIN execution_run_links AS child ON child.parent_run_id=family.run_id
        )
        SELECT family.run_id,runs.state,family.is_root FROM family
            CROSS JOIN execution_runs AS runs ON runs.run_id=family.run_id
    """
}
