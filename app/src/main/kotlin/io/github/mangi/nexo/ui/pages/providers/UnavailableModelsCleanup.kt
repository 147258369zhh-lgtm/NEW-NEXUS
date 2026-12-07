package io.github.mangi.nexo.ui.pages.providers

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.application.model.NexoModelCatalog
import io.github.mangi.nexo.data.model.ModelCandidateBinding
import io.github.mangi.nexo.data.model.ProviderSetting
import io.github.mangi.nexo.data.repository.ModelHealthKey
import io.github.mangi.nexo.data.repository.ModelHealthRecord
import io.github.mangi.nexo.data.repository.ProviderConnectionHealthStore
import io.github.mangi.nexo.ui.app.LocalAppearanceSettings
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import io.github.mangi.nexo.ui.app.LocalNexoThemeTokens
import io.github.mangi.nexo.ui.components.MiuixDialogActions
import io.github.mangi.nexo.ui.components.NexoSculptedIcon
import io.github.mangi.nexo.ui.components.nexoPressScale
import io.github.zhh_lgtm.nexo.ui.foundation.resolveNexoButtonCornerRadius
import io.github.zhh_lgtm.nexo.ui.foundation.resolveNexoButtonMinHeight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.mangi.nexo.ui.components.NexoOverlayDialog as OverlayDialog

internal data class UnavailableModelRef(
    val providerId: String,
    val providerName: String,
    val modelId: String,
    val displayName: String,
    val wireModelId: String,
    val failureMessage: String,
)

/**
 * Collects all models whose current health record matches [Model.modelId] (`wireModelId`) and
 * recorded a failed probe (`!verified`). Healthy, unchecked, or mismatched-wireId models are skipped.
 */
internal fun collectUnavailableModels(
    providers: List<ProviderSetting>,
    modelHealth: Map<ModelHealthKey, ModelHealthRecord>,
): List<UnavailableModelRef> = providers.flatMap { provider ->
    provider.models.mapNotNull { model ->
        val record = modelHealth[ModelHealthKey(provider.id, model.id)] ?: return@mapNotNull null
        if (record.wireModelId != model.modelId || record.verified) return@mapNotNull null
        UnavailableModelRef(
            providerId = provider.id,
            providerName = provider.name,
            modelId = model.id,
            displayName = model.displayName.ifBlank { model.modelId },
            wireModelId = model.modelId,
            failureMessage = record.message,
        )
    }
}

/**
 * Filters out deleted model refs and any orphaned/removed candidate bindings whose provider or model
 * no longer exists in [providers].
 */
internal fun pruneUnavailableAndStaleCandidates(
    candidates: List<ModelCandidateBinding>,
    providers: List<ProviderSetting>,
    removedRefs: Collection<UnavailableModelRef> = emptyList(),
): List<ModelCandidateBinding> {
    val removedKeys = removedRefs.mapTo(mutableSetOf()) { it.providerId to it.modelId }
    val validKeys = providers.flatMap { provider ->
        provider.models.map { model -> provider.id to model.id }
    }.toHashSet()
    return candidates.filter { binding ->
        val key = binding.providerId to binding.modelId
        key in validKeys && key !in removedKeys
    }
}

internal fun countStaleCandidates(
    candidates: List<ModelCandidateBinding>,
    providers: List<ProviderSetting>,
): Int {
    val validKeys = providers.flatMap { provider ->
        provider.models.map { model -> provider.id to model.id }
    }.toHashSet()
    return candidates.count { (it.providerId to it.modelId) !in validKeys }
}

internal fun unavailableProvidersSummary(refs: List<UnavailableModelRef>): String {
    if (refs.isEmpty()) return ""
    val grouped = refs.groupBy { it.providerName.ifBlank { it.providerId } }
        .entries
        .sortedByDescending { it.value.size }
    val preview = grouped.take(3).joinToString("、") { (name, items) -> "$name(${items.size})" }
    return if (grouped.size > 3) "$preview 等 ${grouped.size} 个服务商" else preview
}

/**
 * Deletes every failed model in [refs], clears its persisted health entry, and prunes any orphaned
 * or deleted bindings from the global fallback chain.
 */
internal suspend fun deleteUnavailableModels(
    context: Context,
    refs: List<UnavailableModelRef>,
): Int {
    if (refs.isEmpty()) return 0
    val appContext = context.applicationContext
    var deletedCount = 0
    refs.forEach { ref ->
        NexoModelCatalog.deleteModel(ref.providerId, ref.modelId)
        withContext(Dispatchers.IO) {
            ProviderConnectionHealthStore.clearModel(appContext, ref.providerId, ref.modelId)
        }
        deletedCount += 1
    }
    val snapshot = NexoModelCatalog.snapshot.value
    val prunedCandidates = pruneUnavailableAndStaleCandidates(
        candidates = snapshot.candidateSettings.candidates,
        providers = snapshot.providers,
        removedRefs = refs,
    )
    if (prunedCandidates != snapshot.candidateSettings.candidates) {
        NexoModelCatalog.updateFallbackChain(prunedCandidates)
    }
    return deletedCount
}

@Composable
internal fun DestructiveCompactAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    horizontalPadding: Dp = 11.dp,
) {
    val themeTokens = LocalNexoThemeTokens.current
    val tokens = LocalNexoDesignTokens.current
    val appearance = LocalAppearanceSettings.current
    val effectiveRadius = resolveNexoButtonCornerRadius(
        baseCornerRadius = 13.dp,
        cornerRadiusScale = tokens.cornerRadiusScale,
        buttonCornerScale = appearance.buttonCornerScale,
    )
    val effectiveMinHeight = resolveNexoButtonMinHeight(
        baseMinHeight = 40.dp,
        buttonHeightScale = appearance.buttonHeightScale,
    )
    val errorColor = MiuixTheme.colorScheme.error
    val container = errorColor.copy(alpha = if (themeTokens.isDark) 0.16f else 0.10f)
    val border = errorColor.copy(alpha = if (themeTokens.isDark) 0.30f else 0.20f)
    val shape = RoundedCornerShape(effectiveRadius)
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .widthIn(min = 44.dp)
            .heightIn(min = effectiveMinHeight)
            .nexoPressScale(interaction, enabled, 0.95f, "destructive:$text")
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .background(container, shape)
            .border(themeTokens.border.hairlineWidth, border, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = horizontalPadding, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            NexoSculptedIcon(icon = icon, contentDescription = null, size = 16.dp, tint = errorColor)
        }
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote1.copy(fontSize = 13.sp, lineHeight = 18.sp),
            fontWeight = FontWeight.Medium,
            color = errorColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun UnavailableModelsBanner(
    count: Int,
    busy: Boolean,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (count <= 0) return
    val themeTokens = LocalNexoThemeTokens.current
    val errorColor = MiuixTheme.colorScheme.error
    val shape = RoundedCornerShape(themeTokens.radius.card)
    val bg = errorColor.copy(alpha = if (themeTokens.isDark) 0.14f else 0.08f)
    val stroke = errorColor.copy(alpha = if (themeTokens.isDark) 0.28f else 0.18f)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg, shape)
            .border(themeTokens.border.hairlineWidth, stroke, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(errorColor),
        )
        Text(
            text = "检测到 $count 个不可用模型",
            modifier = Modifier.weight(1f),
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        DestructiveCompactAction(
            text = if (busy) "删除中…" else "一键删除",
            enabled = !busy,
            onClick = onDeleteClick,
            horizontalPadding = 12.dp,
        )
    }
}

@Composable
internal fun UnavailableModelsConfirmDialog(
    refs: List<UnavailableModelRef>,
    deleting: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    if (refs.isEmpty()) return
    val summary = buildString {
        append("将删除 ${refs.size} 个不可用模型")
        val providers = unavailableProvidersSummary(refs)
        if (providers.isNotBlank()) {
            append("（$providers）")
        }
        append("，并同步清理全局模型顺序中的失效绑定。")
    }
    OverlayDialog(
        show = true,
        title = "删除不可用模型",
        summary = summary,
        onDismissRequest = { if (!deleting) onDismiss() },
    ) {
        MiuixDialogActions(
            confirmText = if (deleting) "删除中…" else "删除 (${refs.size})",
            cancelEnabled = !deleting,
            confirmEnabled = !deleting,
            destructive = true,
            onCancel = onDismiss,
            onConfirm = onConfirm,
        )
    }
}
