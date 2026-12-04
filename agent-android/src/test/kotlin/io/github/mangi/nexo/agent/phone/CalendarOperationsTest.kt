package io.github.mangi.nexo.agent.phone

import android.content.ContentProviderOperation
import android.content.ContentProviderResult
import android.database.MatrixCursor
import android.net.Uri
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CalendarOperationsTest {
    @Test
    fun searchUsesScopedOriginalIdsAndClosesThePagedCursor() {
        val provider = object : CalendarProviderAccess {
            lateinit var cursor: MatrixCursor
            override fun query(uri: Uri, columns: Array<String>, selection: String?, args: Array<String>?, sort: String?): MatrixCursor {
                assertEquals("content://10@com.android.calendar/events", uri.toString())
                assertEquals("dtstart ASC, _id ASC", sort)
                assertEquals("deleted=0", selection)
                cursor = MatrixCursor(columns)
                for (id in 7..10) cursor.addRow(columns.map { if (it == "_id") id else null })
                return cursor
            }
            override fun delete(uri: Uri, selection: String?, args: Array<String>?) = error("unexpected mutation")
            override fun applyBatch(authority: String, operations: ArrayList<ContentProviderOperation>): Array<ContentProviderResult> =
                error("unexpected mutation")
        }
        val result = CalendarOperations(provider, 10) { error("search marked a mutation") }.execute(
            "search_calendar_events",
            JSONObject().put("offset", 1).put("limit", 2).put("sort", "oldest"),
        )
        val page = result.getJSONArray("items")
        assertEquals(listOf("8", "9"), (0 until page.length()).map { page.getJSONObject(it).getString("event_id") })
        assertTrue(result.getBoolean("has_more"))
        assertEquals(3, result.getInt("next_offset"))
        assertTrue(provider.cursor.isClosed)
    }

    @Test
    fun deletionMarksMutationBeforeDispatchAndReadsBackTheOriginalRecord() {
        var marked = false
        var deleted = false
        var recordReads = 0
        val provider = object : CalendarProviderAccess {
            override fun query(uri: Uri, columns: Array<String>, selection: String?, args: Array<String>?, sort: String?): MatrixCursor =
                MatrixCursor(columns).apply {
                    if (uri.lastPathSegment == "events") {
                        recordReads++
                        assertEquals(listOf("42"), args?.toList())
                        if (!deleted) addRow(columns.map { if (it == "_id") "42" else null })
                    }
                }
            override fun delete(uri: Uri, selection: String?, args: Array<String>?): Int {
                assertTrue(marked)
                assertEquals("content://com.android.calendar/events/42", uri.toString())
                deleted = true
                return 1
            }
            override fun applyBatch(authority: String, operations: ArrayList<ContentProviderOperation>): Array<ContentProviderResult> =
                error("unexpected batch")
        }
        val result = CalendarOperations(provider, null) { marked = true }.execute(
            "delete_calendar_event", JSONObject().put("event_id", "42"),
        )
        assertTrue(result.getBoolean("verified"))
        assertEquals("42", result.getString("event_id"))
        assertEquals(2, recordReads)
    }
}
