package io.github.mangi.nexo.agent.runtime

import android.content.Context

internal data class MetricsBudgetSettings(
    val dailyLimitCny: Double? = null,
    val monthlyLimitCny: Double? = null,
    val warnPercent: Int = 80,
)

internal object AgentMetricsBudgetStore {
    private const val PREFS = "nexo_metrics_budget"
    private const val KEY_DAILY = "daily_limit_cny"
    private const val KEY_MONTHLY = "monthly_limit_cny"
    private const val KEY_WARN = "warn_percent"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun read(context: Context): MetricsBudgetSettings {
        val sp = prefs(context)
        val daily = sp.getString(KEY_DAILY, null)?.toDoubleOrNull()?.takeIf { it > 0.0 }
        val monthly = sp.getString(KEY_MONTHLY, null)?.toDoubleOrNull()?.takeIf { it > 0.0 }
        val warn = sp.getInt(KEY_WARN, 80).coerceIn(50, 99)
        return MetricsBudgetSettings(daily, monthly, warn)
    }

    fun save(context: Context, settings: MetricsBudgetSettings) {
        prefs(context).edit().apply {
            val d = settings.dailyLimitCny?.takeIf { it.isFinite() && it > 0.0 }
            val m = settings.monthlyLimitCny?.takeIf { it.isFinite() && it > 0.0 }
            if (d == null) remove(KEY_DAILY) else putString(KEY_DAILY, d.toString())
            if (m == null) remove(KEY_MONTHLY) else putString(KEY_MONTHLY, m.toString())
            putInt(KEY_WARN, settings.warnPercent.coerceIn(50, 99))
        }.apply()
    }
}
