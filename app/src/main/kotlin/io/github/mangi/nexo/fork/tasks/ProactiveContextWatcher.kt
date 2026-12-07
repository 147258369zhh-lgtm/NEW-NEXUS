package io.github.mangi.nexo.fork.tasks

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.room.withTransaction
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.context.PersonalContextQueryService
import io.github.mangi.nexo.agent.context.PersonalContextSources
import io.github.mangi.nexo.agent.context.RootDmpQueryTransport
import io.github.mangi.nexo.agent.device.BoundedRootCommandExecutor
import io.github.mangi.nexo.agent.device.DeviceToolContract
import io.github.mangi.nexo.agent.device.RootAccess
import io.github.mangi.nexo.agent.model.AgentHttpClient
import io.github.mangi.nexo.agent.tool.AgentToolCapabilities
import io.github.mangi.nexo.agent.web.AgentWebTools
import io.github.mangi.nexo.agent.web.WebHttpTransport
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.NexoUiContract
import io.github.mangi.nexo.data.db.ConversationEntity
import io.github.mangi.nexo.data.db.ConversationMessageEntity
import io.github.mangi.nexo.data.db.NexoDatabase
import io.github.mangi.nexo.data.model.WebToolsRuntimeConfig
import io.github.mangi.nexo.data.repository.WebToolsSettingsRepository
import io.github.mangi.nexo.storage.NexoAutomationDatabase
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

internal data class UpcomingMeetingItem(
    val id: String,
    val title: String,
    val startAtMs: Long,
    val location: String = "",
)

internal data class UpcomingTravelItem(
    val id: String,
    val title: String,
    val number: String,
    val departAtMs: Long,
    val origin: String = "",
    val destination: String = "",
)

internal data class UpcomingBillItem(
    val id: String,
    val label: String,
    val amountText: String = "",
    val dueAtMs: Long? = null,
)

internal enum class ProactiveDigestPeriod(
    val label: String,
    val notificationTitle: String,
) {
    MORNING("早报", "早安简报"),
    EVENING("晚报", "晚安简报"),
}

internal data class DigestTopicHighlight(
    val title: String,
    val snippet: String = "",
    val url: String = "",
)

internal data class DigestTopicBriefing(
    val topic: String,
    val highlights: List<DigestTopicHighlight> = emptyList(),
    val fallbackNote: String? = null,
)

internal interface DigestTopicBriefingProvider {
    suspend fun fetchBriefings(topics: List<String>, nowMs: Long): List<DigestTopicBriefing>
}

internal interface ProactiveDigestDelivery {
    suspend fun deliverToDedicatedChat(
        period: ProactiveDigestPeriod,
        title: String,
        markdownBody: String,
        nowMs: Long,
    ): Boolean

    fun postDigestNotification(
        period: ProactiveDigestPeriod,
        title: String,
        summary: String,
        fullBody: String,
        openDigestChat: Boolean,
    ): Boolean
}

internal class WebDigestTopicBriefingProvider(
    context: Context? = null,
) : DigestTopicBriefingProvider {
    private val appContext = context?.applicationContext ?: context

    override suspend fun fetchBriefings(topics: List<String>, nowMs: Long): List<DigestTopicBriefing> =
        withContext(Dispatchers.IO) {
            val cleanTopics = ProactiveGovernanceSettings.sanitizeCustomTopics(topics)
            if (cleanTopics.isEmpty()) return@withContext emptyList()
            val client = AgentHttpClient.client.newBuilder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(6, TimeUnit.SECONDS)
                .callTimeout(8, TimeUnit.SECONDS)
                .build()
            val resolvedConfig = appContext?.let { ctx ->
                runCatching { WebToolsSettingsRepository.resolveRuntimeConfig(ctx) }.getOrNull()
            } ?: WebToolsRuntimeConfig()
            AgentWebTools(
                transport = WebHttpTransport(client),
                runtimeConfig = { resolvedConfig },
            ).use { webTools ->
                coroutineScope {
                    cleanTopics.map { topic ->
                        async { fetchSingleTopic(webTools, topic) }
                    }.awaitAll()
                }
            }
        }

    private suspend fun fetchSingleTopic(webTools: AgentWebTools, topic: String): DigestTopicBriefing {
        val raw = runCatching {
            withTimeoutOrNull(PER_TOPIC_TIMEOUT_MS) {
                webTools.execute(
                    "web_search",
                    JSONObject().put("query", topic).put("max_results", 3),
                )
            }
        }.getOrNull() ?: return offlineFallback(topic)

        val highlights = runCatching {
            val root = JSONObject(raw)
            if (!root.optBoolean("ok", false)) return@runCatching emptyList()
            val arr = root.optJSONArray("results") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val title = item.optString("title").trim().take(80)
                    if (title.isBlank()) continue
                    val snippet = item.optString("snippet").trim().take(120)
                    val url = item.optString("url").trim().take(240)
                    add(DigestTopicHighlight(title = title, snippet = snippet, url = url))
                    if (size >= 3) break
                }
            }
        }.getOrDefault(emptyList())

        return if (highlights.isNotEmpty()) {
            DigestTopicBriefing(topic = topic, highlights = highlights)
        } else {
            offlineFallback(topic)
        }
    }

    companion object {
        private const val PER_TOPIC_TIMEOUT_MS = 6_500L
        const val OFFLINE_FALLBACK_NOTE = "离线或暂未获取到最新联网摘要，可稍后在对话中继续检索"

        fun offlineFallback(topic: String): DigestTopicBriefing =
            DigestTopicBriefing(topic = topic, fallbackNote = OFFLINE_FALLBACK_NOTE)
    }
}

internal class DefaultProactiveDigestDelivery(context: Context) : ProactiveDigestDelivery {
    private val appContext = context.applicationContext ?: context

    override suspend fun deliverToDedicatedChat(
        period: ProactiveDigestPeriod,
        title: String,
        markdownBody: String,
        nowMs: Long,
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val db = NexoDatabase.get(appContext)
            db.withTransaction {
                val dao = db.conversationDao()
                val existing = dao.conversationMetadataRow(DIGEST_CONVERSATION_ID)
                if (existing == null) {
                    dao.insertConversations(
                        listOf(
                            ConversationEntity(
                                id = DIGEST_CONVERSATION_ID,
                                title = DIGEST_CONVERSATION_TITLE,
                                thinkingEnabled = false,
                                createdAt = nowMs,
                                updatedAt = nowMs,
                                isPinned = false,
                            ),
                        ),
                    )
                } else {
                    dao.updateConversationTitle(
                        conversationId = DIGEST_CONVERSATION_ID,
                        title = existing.title.ifBlank { DIGEST_CONVERSATION_TITLE },
                        updatedAt = nowMs,
                        isPinned = existing.isPinned,
                    )
                }
                val nextIndex = dao.nextMessageIndex(DIGEST_CONVERSATION_ID)
                val message = ConversationMessageEntity(
                    id = "digest-${period.name.lowercase()}-$nowMs-${UUID.randomUUID().toString().take(8)}",
                    conversationId = DIGEST_CONVERSATION_ID,
                    sortIndex = nextIndex,
                    type = "assistant",
                    content = markdownBody,
                    renderMarkdown = true,
                )
                dao.insertMessages(listOf(message))
            }
            true
        }.getOrDefault(false)
    }

    override fun postDigestNotification(
        period: ProactiveDigestPeriod,
        title: String,
        summary: String,
        fullBody: String,
        openDigestChat: Boolean,
    ): Boolean = runCatching {
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return false
        if (!manager.areNotificationsEnabled()) return false
        manager.createNotificationChannel(
            NotificationChannel(
                DIGEST_NOTIFICATION_CHANNEL_ID,
                DIGEST_CONVERSATION_TITLE,
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
        val launchIntent = if (openDigestChat) {
            NexoUiContract.launchIntent(appContext, NexoUiContract.ACTION_OPEN_CONVERSATION_ID)
                .putExtra(NexoUiContract.EXTRA_CONVERSATION_ID, DIGEST_CONVERSATION_ID)
        } else {
            NexoUiContract.launchIntent(appContext)
        }
        val requestCode = ("digest-notif:${period.name}").hashCode()
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            requestCode,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(appContext, DIGEST_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title.take(100))
            .setContentText(summary.ifBlank { title }.take(200))
            .setStyle(NotificationCompat.BigTextStyle().bigText(fullBody.take(3_500)))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        manager.notify(requestCode, notification)
        true
    }.getOrDefault(false)

    companion object {
        const val DIGEST_CONVERSATION_ID = "nexo_proactive_digest_feed"
        const val DIGEST_CONVERSATION_TITLE = "晨晚报简报"
        const val DIGEST_NOTIFICATION_CHANNEL_ID = "nexo-proactive-digest"
    }
}

internal interface ProactiveContextDataSource {
    suspend fun upcomingMeetings(nowMs: Long, horizonMs: Long): List<UpcomingMeetingItem>
    suspend fun upcomingTravels(nowMs: Long, horizonMs: Long): List<UpcomingTravelItem>
    suspend fun upcomingBills(nowMs: Long, lookbackMs: Long): List<UpcomingBillItem>
    suspend fun activeTaskCount(): Int
    suspend fun todayCompletedRecap(nowMs: Long): List<String> = emptyList()
}

/**
 * Read-only context adapter reusing Android [CalendarContract.Instances],
 * [PersonalContextQueryService] / [PersonalContextSources] (when Root + ColorOS DMP are available),
 * and local [NexoAutomationDatabase] tasks. Never performs writes or external egress.
 */
internal class DefaultProactiveContextDataSource(context: Context) : ProactiveContextDataSource {
    private val appContext = context.applicationContext ?: context

    override suspend fun upcomingMeetings(nowMs: Long, horizonMs: Long): List<UpcomingMeetingItem> =
        withContext(Dispatchers.IO) {
            val native = queryAndroidCalendar(nowMs, nowMs + horizonMs)
            if (native.isNotEmpty()) return@withContext native
            queryDmpCalendar(nowMs, nowMs + horizonMs)
        }

    override suspend fun upcomingTravels(nowMs: Long, horizonMs: Long): List<UpcomingTravelItem> =
        withContext(Dispatchers.IO) {
            queryDmpTravels(nowMs, nowMs + horizonMs)
        }

    override suspend fun upcomingBills(nowMs: Long, lookbackMs: Long): List<UpcomingBillItem> =
        withContext(Dispatchers.IO) {
            queryDmpBills(nowMs - lookbackMs, nowMs)
        }

    override suspend fun activeTaskCount(): Int = withContext(Dispatchers.IO) {
        runCatching {
            NexoAutomationDatabase.get(appContext).agentTaskDao().definitionsNow().count { it.enabled }
        }.getOrDefault(0)
    }

    override suspend fun todayCompletedRecap(nowMs: Long): List<String> = withContext(Dispatchers.IO) {
        val startOfDayMs = Instant.ofEpochMilli(nowMs)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        val lines = mutableListOf<String>()
        runCatching {
            val taskDao = NexoAutomationDatabase.get(appContext).agentTaskDao()
            val defs = taskDao.definitionsNow().associateBy { it.id }
            var completedCount = 0
            for (def in defs.values) {
                val todayDone = taskDao.runsForDefinition(def.id).filter {
                    it.updatedAt >= startOfDayMs && it.state.name in setOf("SUCCEEDED", "COMPLETED")
                }
                if (todayDone.isNotEmpty()) {
                    completedCount += todayDone.size
                    if (lines.size < 4) {
                        lines += "自动任务「${def.title.take(20)}」今日完成 ${todayDone.size} 次"
                    }
                }
            }
            if (completedCount > 4) {
                lines += "今日共完成 $completedCount 次自动任务"
            }
        }
        runCatching {
            val convDao = NexoDatabase.get(appContext).conversationDao()
            val todayConvs = convDao.conversationIndex()
                .filter { it.updatedAt >= startOfDayMs && it.id != DefaultProactiveDigestDelivery.DIGEST_CONVERSATION_ID }
                .take(4)
            todayConvs.forEach { conv ->
                val title = conv.title.trim().ifBlank { "未命名对话" }.take(24)
                lines += "今日推进对话：$title"
            }
        }
        lines.take(8)
    }

    private fun queryAndroidCalendar(startMs: Long, endMs: Long): List<UpcomingMeetingItem> {
        val granted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return emptyList()
        return runCatching {
            val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
            ContentUris.appendId(builder, startMs)
            ContentUris.appendId(builder, endMs)
            val projection = arrayOf(
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.EVENT_LOCATION,
                CalendarContract.Instances.ALL_DAY,
            )
            val out = mutableListOf<UpcomingMeetingItem>()
            appContext.contentResolver.query(
                builder.build(),
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { cursor ->
                while (cursor.moveToNext() && out.size < 20) {
                    val allDay = cursor.getInt(4) == 1
                    val title = cursor.getString(1)?.trim().orEmpty()
                    val begin = cursor.getLong(2)
                    if (allDay || title.isBlank() || begin <= startMs) continue
                    val eventId = cursor.getLong(0).toString()
                    val location = cursor.getString(3)?.trim().orEmpty()
                    out += UpcomingMeetingItem(
                        id = "cal:$eventId:$begin",
                        title = title,
                        startAtMs = begin,
                        location = location,
                    )
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    private fun queryDmpSource(sourceId: String, startMs: Long, endMs: Long, limit: Int = 10): JSONArray {
        if (!RootAccess.isGranted || !AgentToolCapabilities.isColorOsDevice()) return JSONArray()
        if (PersonalContextSources.find(sourceId) == null) return JSONArray()
        return runCatching {
            BoundedRootCommandExecutor(AndroidAgentLogger).use { root ->
                val service = PersonalContextQueryService(
                    RootDmpQueryTransport(root, DeviceToolContract.appUserId(appContext)),
                )
                val args = JSONObject()
                    .put("action", "search")
                    .put("source", sourceId)
                    .put("start_time", isoUtc(startMs))
                    .put("end_time", isoUtc(endMs))
                    .put("sort", "oldest")
                    .put("limit", limit)
                val result = service.execute(args)
                if (result.optBoolean("ok")) result.optJSONArray("items") ?: JSONArray() else JSONArray()
            }
        }.getOrDefault(JSONArray())
    }

    private fun queryDmpCalendar(startMs: Long, endMs: Long): List<UpcomingMeetingItem> {
        val items = queryDmpSource("calendar", startMs, endMs)
        return buildList {
            for (i in 0 until items.length()) {
                val obj = items.optJSONObject(i) ?: continue
                val title = obj.optString("title").trim()
                val time = obj.optLong("time", 0L)
                if (title.isBlank() || time <= startMs || obj.optInt("all_day", 0) == 1) continue
                add(
                    UpcomingMeetingItem(
                        id = "dmp-cal:${obj.optString("id", i.toString())}:$time",
                        title = title,
                        startAtMs = time,
                        location = obj.optString("location").trim(),
                    ),
                )
            }
        }
    }

    private fun queryDmpTravels(startMs: Long, endMs: Long): List<UpcomingTravelItem> {
        val out = mutableListOf<UpcomingTravelItem>()
        listOf("flights" to "航班", "trains" to "列车").forEach { (sourceId, fallbackTitle) ->
            val items = queryDmpSource(sourceId, startMs, endMs)
            for (i in 0 until items.length()) {
                val obj = items.optJSONObject(i) ?: continue
                val departAt = obj.optLong("time", 0L)
                if (departAt <= startMs) continue
                val number = obj.optString("number").trim()
                val title = obj.optString("title").trim().ifBlank { number.ifBlank { fallbackTitle } }
                out += UpcomingTravelItem(
                    id = "dmp-$sourceId:${obj.optString("id", i.toString())}:$departAt",
                    title = title,
                    number = number,
                    departAtMs = departAt,
                    origin = obj.optString("departure").trim(),
                    destination = obj.optString("arrival").trim(),
                )
            }
        }
        return out
    }

    private fun queryDmpBills(startMs: Long, endMs: Long): List<UpcomingBillItem> {
        val items = queryDmpSource("bills", startMs, endMs, limit = 8)
        return buildList {
            for (i in 0 until items.length()) {
                val obj = items.optJSONObject(i) ?: continue
                val title = obj.optString("title").trim()
                val merchant = obj.optString("merchant").trim()
                val amount = obj.optString("amount").trim()
                val label = merchant.ifBlank { title }.ifBlank { continue }
                val time = obj.optLong("transaction_time", 0L).takeIf { it > 0L }
                add(
                    UpcomingBillItem(
                        id = "dmp-bill:${obj.optString("id", i.toString())}",
                        label = label,
                        amountText = if (amount.isNotBlank()) "¥$amount" else "",
                        dueAtMs = time,
                    ),
                )
            }
        }
    }

    private fun isoUtc(epochMs: Long): String =
        Instant.ofEpochMilli(epochMs).atOffset(ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
}

/**
 * T-minus watcher for upcoming meetings (T-30m), flights/trains (T-2h), bills,
 * and Morning/Evening Digest compilation (read-only context -> concise proposal cards).
 */
internal class ProactiveContextWatcher(
    private val repository: ProactiveProposalRepository,
    private val dataSource: ProactiveContextDataSource,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zoneId: () -> ZoneId = ZoneId::systemDefault,
    private val topicBriefingProvider: DigestTopicBriefingProvider? = null,
    private val digestDelivery: ProactiveDigestDelivery? = null,
) {
    suspend fun scanUpcoming(nowMs: Long = clock()): List<ProactiveProposalEntity> {
        val settings = repository.governanceEngine().settings()
        if (!settings.enabled || !settings.upcomingContextEnabled) return emptyList()
        val emitted = mutableListOf<ProactiveProposalEntity>()

        // 1. T-30m upcoming meeting -> pre-meeting brief proposal
        val meetings = runCatching { dataSource.upcomingMeetings(nowMs, MEETING_LOOKAHEAD_MS) }.getOrDefault(emptyList())
        for (meeting in meetings) {
            val delta = meeting.startAtMs - nowMs
            if (delta !in 1L..MEETING_LOOKAHEAD_MS) continue
            val mins = ((delta + 59_999L) / 60_000L).coerceAtLeast(1L)
            val payload = JSONObject()
                .put("eventId", meeting.id)
                .put("title", meeting.title)
                .put("startAtMs", meeting.startAtMs)
                .put("location", meeting.location)
                .toString()
            val draft = ProactiveProposalDraft(
                dedupKey = "tminus:meeting:${meeting.id}",
                category = ProactiveProposalCategory.MEETING,
                urgency = ProactiveProposalUrgency.HIGH,
                title = "会前准备 · ${meeting.title.take(12)}",
                shortSummary = "${mins}分钟后开始",
                actionType = ProactiveProposalRepository.ACTION_PREPARE_MEETING_BRIEF,
                actionPayloadJson = payload,
                ttlMs = delta + 30L * 60L * 1_000L,
                cooldownMs = 4L * 60L * 60L * 1_000L,
            )
            repository.submit(draft).proposal?.let(emitted::add)
        }

        // 2. T-2h flight/train -> travel checklist proposal
        val travels = runCatching { dataSource.upcomingTravels(nowMs, TRAVEL_LOOKAHEAD_MS) }.getOrDefault(emptyList())
        for (trip in travels) {
            val delta = trip.departAtMs - nowMs
            if (delta !in 1L..TRAVEL_LOOKAHEAD_MS) continue
            val mins = ((delta + 59_999L) / 60_000L).coerceAtLeast(1L)
            val label = trip.number.ifBlank { trip.title }.take(10)
            val summary = if (mins >= 60L) "约${mins / 60}小时后出发" else "${mins}分钟后出发"
            val payload = JSONObject()
                .put("tripId", trip.id)
                .put("number", trip.number)
                .put("title", trip.title)
                .put("departAtMs", trip.departAtMs)
                .put("origin", trip.origin)
                .put("destination", trip.destination)
                .toString()
            val draft = ProactiveProposalDraft(
                dedupKey = "tminus:travel:${trip.id}",
                category = ProactiveProposalCategory.TRAVEL,
                urgency = ProactiveProposalUrgency.HIGH,
                title = "出行清单 · $label",
                shortSummary = summary.take(12),
                actionType = ProactiveProposalRepository.ACTION_OPEN_TRAVEL_BRIEF,
                actionPayloadJson = payload,
                ttlMs = delta + 60L * 60L * 1_000L,
                cooldownMs = 6L * 60L * 60L * 1_000L,
            )
            repository.submit(draft).proposal?.let(emitted::add)
        }

        // 3. Upcoming / recent bill review proposal (read-only review, never auto-pays)
        val bills = runCatching { dataSource.upcomingBills(nowMs, BILL_LOOKBACK_MS) }.getOrDefault(emptyList())
        for (bill in bills.take(3)) {
            val summary = if (bill.amountText.isNotBlank()) {
                "${bill.label.take(6)} ${bill.amountText}".take(12)
            } else {
                bill.label.take(12)
            }
            val payload = JSONObject()
                .put("billId", bill.id)
                .put("label", bill.label)
                .put("amount", bill.amountText)
                .toString()
            val draft = ProactiveProposalDraft(
                dedupKey = "tminus:bill:${bill.id}",
                category = ProactiveProposalCategory.BILL,
                urgency = ProactiveProposalUrgency.NORMAL,
                title = "账单核对",
                shortSummary = summary,
                actionType = ProactiveProposalRepository.ACTION_REVIEW_BILL,
                actionPayloadJson = payload,
                ttlMs = 48L * 60L * 60L * 1_000L,
                cooldownMs = 24L * 60L * 60L * 1_000L,
            )
            repository.submit(draft).proposal?.let(emitted::add)
        }
        return emitted
    }

    suspend fun compileAndSubmitDigest(
        period: ProactiveDigestPeriod,
        nowMs: Long = clock(),
        bypassCooldown: Boolean = false,
    ): ProactiveProposalEntity? {
        val settings = repository.governanceEngine().settings()
        val localDate = Instant.ofEpochMilli(nowMs).atZone(zoneId()).toLocalDate()
        val meetings = runCatching { dataSource.upcomingMeetings(nowMs, DAY_MS) }.getOrDefault(emptyList())
        val travels = runCatching { dataSource.upcomingTravels(nowMs, DAY_MS) }.getOrDefault(emptyList())
        val bills = runCatching { dataSource.upcomingBills(nowMs, BILL_LOOKBACK_MS) }.getOrDefault(emptyList())
        val recapLines = if (period == ProactiveDigestPeriod.EVENING) {
            runCatching { dataSource.todayCompletedRecap(nowMs) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val activeNonDigest = repository.listActive().filter { it.parsedCategory() != ProactiveProposalCategory.DIGEST }
        val pendingCount = activeNonDigest.size
        val silentBatched = activeNonDigest.filter { it.deliveryMode == ProactiveDeliveryMode.DIGEST_BATCH.name }
        val activeTasks = runCatching { dataSource.activeTaskCount() }.getOrDefault(0)
        val customTopics = settings.customDigestTopics
        val topicBriefings = if (customTopics.isNotEmpty()) {
            runCatching {
                topicBriefingProvider?.fetchBriefings(customTopics, nowMs)
            }.getOrNull() ?: customTopics.map { WebDigestTopicBriefingProvider.offlineFallback(it) }
        } else {
            emptyList()
        }

        val parts = buildList {
            if (recapLines.isNotEmpty()) add("${recapLines.size}复盘")
            if (meetings.isNotEmpty()) add("${meetings.size}日程")
            if (travels.isNotEmpty()) add("${travels.size}行程")
            if (bills.isNotEmpty()) add("${bills.size}账单")
            if (topicBriefings.isNotEmpty()) add("${topicBriefings.size}主题")
            if (pendingCount > 0) add("${pendingCount}建议")
            if (activeTasks > 0) add("${activeTasks}任务")
        }
        val shortSummary = if (parts.isEmpty()) "今日安排平稳" else parts.joinToString(" · ").take(24)
        val hmFormatter = DateTimeFormatter.ofPattern("HH:mm")
        val meetingLines = meetings.take(6).map { m ->
            val timeStr = Instant.ofEpochMilli(m.startAtMs).atZone(zoneId()).format(hmFormatter)
            if (m.location.isNotBlank()) "$timeStr ${m.title}（${m.location}）" else "$timeStr ${m.title}"
        }
        val travelLines = travels.take(4).map { t ->
            val timeStr = Instant.ofEpochMilli(t.departAtMs).atZone(zoneId()).format(hmFormatter)
            val route = listOf(t.origin, t.destination).filter(String::isNotBlank).joinToString("→")
            val tag = t.number.ifBlank { t.title }
            if (route.isNotBlank()) "$timeStr $tag（$route）" else "$timeStr $tag"
        }
        val billLines = bills.take(5).map { b ->
            if (b.amountText.isNotBlank()) "${b.label} ${b.amountText}" else b.label
        }
        val digestBody = buildString {
            appendLine("## ${period.notificationTitle} · $localDate")
            if (recapLines.isNotEmpty()) {
                appendLine()
                appendLine("### 今日复盘（${recapLines.size} 项）")
                recapLines.forEach { appendLine("- $it") }
            }
            if (meetingLines.isNotEmpty()) {
                appendLine()
                appendLine("### ${if (period == ProactiveDigestPeriod.EVENING) "明日与后续日程" else "日程安排"}（${meetings.size} 项）")
                meetingLines.forEach { appendLine("- $it") }
            }
            if (travelLines.isNotEmpty()) {
                appendLine()
                appendLine("### 出行安排（${travels.size} 项）")
                travelLines.forEach { appendLine("- $it") }
            }
            if (billLines.isNotEmpty()) {
                appendLine()
                appendLine("### 近期账单（${bills.size} 项）")
                billLines.forEach { appendLine("- $it") }
            }
            if (silentBatched.isNotEmpty()) {
                appendLine()
                appendLine("### 静默汇总建议（${silentBatched.size} 条）")
                silentBatched.take(8).forEach { item ->
                    val detail = if (item.shortSummary.isNotBlank()) " · ${item.shortSummary}" else ""
                    appendLine("- [${item.parsedCategory().label}] ${item.title}$detail")
                }
            }
            if (topicBriefings.isNotEmpty()) {
                appendLine()
                appendLine("### 自定义关注主题（${topicBriefings.size} 项）")
                topicBriefings.forEach { briefing ->
                    appendLine("**${briefing.topic}**")
                    if (briefing.highlights.isNotEmpty()) {
                        briefing.highlights.forEach { item ->
                            val detail = if (item.snippet.isNotBlank()) "：${item.snippet}" else ""
                            appendLine("- ${item.title}$detail")
                        }
                    } else {
                        appendLine("- ${briefing.fallbackNote ?: WebDigestTopicBriefingProvider.OFFLINE_FALLBACK_NOTE}")
                    }
                }
            }
            if (pendingCount > 0 || activeTasks > 0) {
                appendLine()
                if (pendingCount > 0) appendLine("- 待处理建议：$pendingCount 条")
                if (activeTasks > 0) appendLine("- 已启用自动任务：$activeTasks 项")
            }
            if (recapLines.isEmpty() && meetingLines.isEmpty() && travelLines.isEmpty() && billLines.isEmpty() &&
                silentBatched.isEmpty() && topicBriefings.isEmpty() && pendingCount == 0 && activeTasks == 0
            ) {
                appendLine("今日安排平稳，暂无待办事项。")
            }
        }.trim()
        val topicJson = JSONArray().apply {
            topicBriefings.forEach { briefing ->
                put(
                    JSONObject()
                        .put("topic", briefing.topic)
                        .put("highlights", JSONArray(briefing.highlights.map { it.title }))
                        .put("fallbackNote", briefing.fallbackNote.orEmpty()),
                )
            }
        }
        val payload = JSONObject()
            .put("period", period.name)
            .put("date", localDate.toString())
            .put("recapLines", JSONArray(recapLines))
            .put("silentBatchCount", silentBatched.size)
            .put("meetingCount", meetings.size)
            .put("nextMeeting", meetings.firstOrNull()?.title.orEmpty())
            .put("meetings", JSONArray(meetingLines))
            .put("travelCount", travels.size)
            .put("nextTravel", travels.firstOrNull()?.number.orEmpty())
            .put("travels", JSONArray(travelLines))
            .put("billCount", bills.size)
            .put("bills", JSONArray(billLines))
            .put("customTopics", JSONArray(customTopics))
            .put("topicBriefings", topicJson)
            .put("pendingProposals", pendingCount)
            .put("activeTasks", activeTasks)
            .put("body", digestBody)
            .toString()
        val title = "${period.label} · ${localDate.monthValue}月${localDate.dayOfMonth}日"
        val dedup = if (bypassCooldown) {
            "digest:${period.name.lowercase()}:$localDate:manual:$nowMs"
        } else {
            "digest:${period.name.lowercase()}:$localDate"
        }
        val draft = ProactiveProposalDraft(
            dedupKey = dedup,
            category = ProactiveProposalCategory.DIGEST,
            urgency = ProactiveProposalUrgency.NORMAL,
            title = title,
            shortSummary = shortSummary,
            actionType = ProactiveProposalRepository.ACTION_OPEN_DIGEST,
            actionPayloadJson = payload,
            ttlMs = 16L * 60L * 60L * 1_000L,
            cooldownMs = if (bypassCooldown) 0L else 12L * 60L * 60L * 1_000L,
        )
        val submitResult = repository.submit(draft, allowHeadsUpNotification = false)
        val proposal = submitResult.proposal ?: return null
        val channel = settings.digestDeliveryChannel
        if (channel.writesToDigestChat) {
            runCatching {
                digestDelivery?.deliverToDedicatedChat(
                    period = period,
                    title = title,
                    markdownBody = digestBody,
                    nowMs = nowMs,
                )
            }
        }
        if (submitResult.deliveryMode == ProactiveDeliveryMode.HEADS_UP) {
            runCatching {
                digestDelivery?.postDigestNotification(
                    period = period,
                    title = period.notificationTitle,
                    summary = shortSummary,
                    fullBody = digestBody,
                    openDigestChat = channel.writesToDigestChat,
                )
            }
        }
        return proposal
    }

    companion object {
        const val MEETING_LOOKAHEAD_MS = 35L * 60L * 1_000L
        const val TRAVEL_LOOKAHEAD_MS = 130L * 60L * 1_000L
        const val BILL_LOOKBACK_MS = 24L * 60L * 60L * 1_000L
        const val DAY_MS = 24L * 60L * 60L * 1_000L

        fun forContext(context: Context): ProactiveContextWatcher = ProactiveContextWatcher(
            repository = ProactiveProposalRepository.forContext(context),
            dataSource = DefaultProactiveContextDataSource(context),
            topicBriefingProvider = WebDigestTopicBriefingProvider(context),
            digestDelivery = DefaultProactiveDigestDelivery(context),
        )
    }
}
