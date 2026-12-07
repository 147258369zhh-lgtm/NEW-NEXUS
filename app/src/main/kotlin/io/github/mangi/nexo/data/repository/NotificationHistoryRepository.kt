package io.github.mangi.nexo.data.repository

import android.content.Context
import android.os.Looper
import androidx.room.RoomDatabase
import io.github.mangi.nexo.storage.NexoAutomationDatabase
import io.github.mangi.nexo.storage.NotificationHistoryEntity
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import org.json.JSONArray
import org.json.JSONObject

/** 仅在用户授予通知访问后保存有限期通知，内容不进入 Agent 会话持久记录。 */
internal class NotificationHistoryRepository(context: Context) {
    private val appContext: Context = context.applicationContext

    fun record(
        key: String,
        packageName: String,
        title: String?,
        text: String?,
        subText: String?,
        postedAt: Long,
    ) {
        if (title.isNullOrBlank() && text.isNullOrBlank() && subText.isNullOrBlank()) return
        val row = NotificationHistoryEntity(
            notificationKey = key.take(MAX_KEY_CHARS),
            packageName = packageName.take(MAX_PACKAGE_CHARS),
            title = title.bounded(),
            text = text.bounded(),
            subText = subText.bounded(),
            postedAt = postedAt,
        )
        val db = NexoAutomationDatabase.get(appContext)
        runOffMain(db) {
            db.notificationHistoryDao().recordAndPrune(
                row = row,
                cutoff = System.currentTimeMillis() - RETENTION_MS,
                maxRecords = MAX_RECORDS,
            )
        }
    }

    fun search(query: String, packageName: String, maxAgeHours: Int, limit: Int): String {
        val minPostedAt = System.currentTimeMillis() - maxAgeHours * HOUR_MS
        val likePattern = if (query.isNotBlank()) "%${query.escapeLike()}%" else ""
        val db = NexoAutomationDatabase.get(appContext)
        val rows = runOffMain(db) {
            db.notificationHistoryDao().search(
                minPostedAt = minPostedAt,
                packageName = packageName,
                likePattern = likePattern,
                limit = limit,
            )
        }
        val items = JSONArray()
        rows.forEach { row ->
            items.put(
                JSONObject()
                    .put("package_name", row.packageName)
                    .put("title", row.title)
                    .put("text", row.text)
                    .put("sub_text", row.subText)
                    .put("posted_at", row.postedAt),
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("tool", "search_notification_history")
            .put("items", items)
            .put("count", items.length())
            .put("retention_days", RETENTION_DAYS)
            .put("truncated", items.length() == limit)
            .toString()
    }

    private fun String?.bounded(): String? = this?.take(MAX_FIELD_CHARS)

    private fun String.escapeLike(): String =
        replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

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

    private companion object {
        const val MAX_RECORDS = 1_000
        const val RETENTION_DAYS = 7
        const val HOUR_MS = 60L * 60 * 1_000
        const val RETENTION_MS = RETENTION_DAYS * 24L * HOUR_MS
        const val MAX_FIELD_CHARS = 4_000
        const val MAX_KEY_CHARS = 1_000
        const val MAX_PACKAGE_CHARS = 255
    }
}
