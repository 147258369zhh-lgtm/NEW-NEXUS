package io.github.mangi.nexo.ui.model

import io.github.mangi.nexo.data.model.CatalogCapability
import io.github.mangi.nexo.data.repository.ModelHealthRecord
import java.text.DateFormat
import java.util.Date

private const val HEALTH_FRESHNESS_MS = 24L * 60 * 60 * 1000

internal fun healthIsStale(checkedAt: Long, now: Long = System.currentTimeMillis()): Boolean =
    checkedAt > now || now - checkedAt >= HEALTH_FRESHNESS_MS

internal fun healthCheckedAt(checkedAt: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(checkedAt))

internal fun modelHealthLabel(health: ModelHealthRecord?, now: Long = System.currentTimeMillis()): String = when {
    health == null -> "未验证"
    healthIsStale(health.checkedAt, now) -> if (health.verified) "曾验证文本 · 已过期" else "曾检测失败 · 已过期"
    health.verified -> "基础文本已验证"
    else -> "检测失败"
}

internal fun modelCatalogDetails(
    source: String,
    capabilities: List<CatalogCapability>,
    status: String,
    selectionIssue: String?,
): String = buildList {
    selectionIssue?.let(::add)
    add(source)
    add(status)
    if (capabilities.isEmpty()) add("能力未标注") else capabilities.forEach { add(it.label) }
}.joinToString(" · ")
