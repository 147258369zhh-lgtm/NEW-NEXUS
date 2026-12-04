package io.github.mangi.nexo.agent.phone

import android.content.ContentProviderOperation
import android.content.ContentProviderResult
import android.database.Cursor
import android.net.Uri

interface CalendarProviderAccess {
    fun query(
        uri: Uri,
        columns: Array<String>,
        selection: String?,
        args: Array<String>?,
        sort: String?,
    ): Cursor?

    fun delete(uri: Uri, selection: String?, args: Array<String>?): Int

    fun applyBatch(
        authority: String,
        operations: ArrayList<ContentProviderOperation>,
    ): Array<ContentProviderResult>
}
