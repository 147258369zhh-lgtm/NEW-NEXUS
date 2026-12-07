package io.github.mangi.nexo.agent.runtime

import android.content.Context
import io.github.zhh_lgtm.nexo.metrics.AgentTokenPrice
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.json.JSONObject

/**
 * Per-model user pricing policy supporting:
 * 1. 1-tap Free override (`isFree = true` -> ¥0 / $0, revision `free:v1`).
 * 2. General custom time-of-day / peak-offpeak schedules for ANY provider/model
 *    (supporting overnight hour ranges such as 23..7, custom timezone, weekdays-only, and DeepSeek preset).
 */
internal data class CustomModelPriceRule(
    val providerId: String,
    val modelId: String,
    val isFree: Boolean = false,
    val scheduleEnabled: Boolean = false,
    val currency: String = "CNY",
    val timezoneId: String = "UTC",
    /** Inclusive start hour (0..23) of the off-peak/discount window. */
    val discountStartHour: Int = 0,
    /** Exclusive end hour (0..23) of the off-peak/discount window (supports overnight wrap when end <= start). */
    val discountEndHour: Int = 8,
    val weekendAlwaysDiscount: Boolean = false,
    val standardInput: String = "",
    val standardOutput: String = "",
    val standardCacheRead: String = "",
    val standardCacheWrite: String = "",
    val discountInput: String = "",
    val discountOutput: String = "",
    val discountCacheRead: String = "",
    val discountCacheWrite: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
) {
    fun isDiscountWindow(now: Long = System.currentTimeMillis()): Boolean {
        val zone = runCatching { ZoneId.of(timezoneId) }.getOrElse { ZoneId.systemDefault() }
        val zoned = Instant.ofEpochMilli(now).atZone(zone)
        if (weekendAlwaysDiscount && zoned.dayOfWeek in setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)) {
            return true
        }
        val hour = zoned.hour
        val start = discountStartHour.coerceIn(0, 23)
        val end = discountEndHour.coerceIn(0, 23)
        return when {
            start == end -> false
            start < end -> hour in start until end
            else -> hour >= start || hour < end
        }
    }

    fun resolvePrice(now: Long = System.currentTimeMillis()): AgentTokenPrice? {
        if (isFree) {
            return AgentTokenPrice.create(
                currency = currency.trim().uppercase(Locale.ROOT).takeIf { it.length == 3 } ?: "CNY",
                input = "0",
                output = "0",
                cacheRead = "0",
                cacheWrite = "0",
                now = now,
                revision = FREE_REVISION,
            )
        }
        if (!scheduleEnabled) return null
        val inDiscount = isDiscountWindow(now)
        val inRate = (if (inDiscount) discountInput else standardInput).trim()
        val outRate = (if (inDiscount) discountOutput else standardOutput).trim()
        val readRate = (if (inDiscount) discountCacheRead else standardCacheRead).trim()
        val writeRate = (if (inDiscount) discountCacheWrite else standardCacheWrite).trim()
        if (inRate.isEmpty() || outRate.isEmpty()) return null
        val tag = if (inDiscount) "schedule:offpeak:v1" else "schedule:peak:v1"
        return runCatching {
            AgentTokenPrice.create(
                currency = currency,
                input = inRate,
                output = outRate,
                cacheRead = readRate,
                cacheWrite = writeRate,
                now = now,
                revision = tag,
            )
        }.getOrNull()
    }

    companion object {
        const val FREE_REVISION = "free:v1"

        fun deepSeekPreset(providerId: String, modelId: String): CustomModelPriceRule {
            val isReasoner = modelId.contains("reasoner", ignoreCase = true) ||
                modelId.contains("r1", ignoreCase = true) ||
                modelId.contains("pro", ignoreCase = true)
            return CustomModelPriceRule(
                providerId = providerId,
                modelId = modelId,
                isFree = false,
                scheduleEnabled = true,
                currency = "CNY",
                timezoneId = "Asia/Shanghai",
                discountStartHour = 0,
                discountEndHour = 8,
                weekendAlwaysDiscount = false,
                standardInput = if (isReasoner) "4" else "2",
                standardOutput = if (isReasoner) "16" else "8",
                standardCacheRead = if (isReasoner) "1" else "0.5",
                standardCacheWrite = "",
                discountInput = if (isReasoner) "1" else "1",
                discountOutput = if (isReasoner) "4" else "4",
                discountCacheRead = if (isReasoner) "0.25" else "0.25",
                discountCacheWrite = "",
            )
        }
    }
}

internal object CustomPriceScheduleStore {
    private const val PREFS = "nexo_custom_price_rules"
    private const val KEY_PREFIX = "rule."

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun storageKey(providerId: String, modelId: String): String =
        "$KEY_PREFIX${providerId.length}:$providerId$modelId"

    fun get(context: Context, providerId: String, modelId: String): CustomModelPriceRule? {
        val raw = prefs(context).getString(storageKey(providerId, modelId), null) ?: return null
        return runCatching { decode(JSONObject(raw)) }.getOrNull()
    }

    fun listAll(context: Context): List<CustomModelPriceRule> =
        prefs(context).all.values.mapNotNull { raw ->
            (raw as? String)?.let { runCatching { decode(JSONObject(it)) }.getOrNull() }
        }

    fun save(context: Context, rule: CustomModelPriceRule) {
        require(rule.providerId.isNotBlank() && rule.modelId.isNotBlank())
        val encoded = encode(rule.copy(updatedAt = System.currentTimeMillis())).toString()
        prefs(context).edit().putString(storageKey(rule.providerId, rule.modelId), encoded).apply()
    }

    fun remove(context: Context, providerId: String, modelId: String) {
        prefs(context).edit().remove(storageKey(providerId, modelId)).apply()
    }

    fun resolveNow(
        context: Context,
        providerId: String,
        modelId: String,
        now: Long = System.currentTimeMillis(),
    ): AgentTokenPrice? = get(context, providerId, modelId)?.resolvePrice(now)

    private fun encode(rule: CustomModelPriceRule): JSONObject = JSONObject()
        .put("providerId", rule.providerId)
        .put("modelId", rule.modelId)
        .put("isFree", rule.isFree)
        .put("scheduleEnabled", rule.scheduleEnabled)
        .put("currency", rule.currency)
        .put("timezoneId", rule.timezoneId)
        .put("discountStartHour", rule.discountStartHour)
        .put("discountEndHour", rule.discountEndHour)
        .put("weekendAlwaysDiscount", rule.weekendAlwaysDiscount)
        .put("standardInput", rule.standardInput)
        .put("standardOutput", rule.standardOutput)
        .put("standardCacheRead", rule.standardCacheRead)
        .put("standardCacheWrite", rule.standardCacheWrite)
        .put("discountInput", rule.discountInput)
        .put("discountOutput", rule.discountOutput)
        .put("discountCacheRead", rule.discountCacheRead)
        .put("discountCacheWrite", rule.discountCacheWrite)
        .put("updatedAt", rule.updatedAt)

    private fun decode(json: JSONObject): CustomModelPriceRule = CustomModelPriceRule(
        providerId = json.getString("providerId"),
        modelId = json.getString("modelId"),
        isFree = json.optBoolean("isFree", false),
        scheduleEnabled = json.optBoolean("scheduleEnabled", false),
        currency = json.optString("currency", "CNY"),
        timezoneId = json.optString("timezoneId", "UTC"),
        discountStartHour = json.optInt("discountStartHour", 0).coerceIn(0, 23),
        discountEndHour = json.optInt("discountEndHour", 8).coerceIn(0, 23),
        weekendAlwaysDiscount = json.optBoolean("weekendAlwaysDiscount", false),
        standardInput = json.optString("standardInput", ""),
        standardOutput = json.optString("standardOutput", ""),
        standardCacheRead = json.optString("standardCacheRead", ""),
        standardCacheWrite = json.optString("standardCacheWrite", ""),
        discountInput = json.optString("discountInput", ""),
        discountOutput = json.optString("discountOutput", ""),
        discountCacheRead = json.optString("discountCacheRead", ""),
        discountCacheWrite = json.optString("discountCacheWrite", ""),
        updatedAt = json.optLong("updatedAt", 0L),
    )
}
