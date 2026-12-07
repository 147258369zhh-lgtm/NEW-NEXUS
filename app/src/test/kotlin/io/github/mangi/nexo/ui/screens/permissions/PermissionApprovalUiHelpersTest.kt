package io.github.mangi.nexo.ui.screens.permissions

import io.github.mangi.nexo.application.diagnostics.StorageDbHealthSnapshot
import io.github.mangi.nexo.application.diagnostics.StorageDiagnosticsService
import io.github.mangi.nexo.ui.GoogleSystemizerStatus
import io.github.mangi.nexo.ui.app.buildPrivilegedControlUi
import io.github.mangi.nexo.ui.components.NexoStatusTone
import io.github.mangi.nexo.ui.googleSystemizerStatusPill
import io.github.mangi.nexo.ui.googleSystemizerStatusText
import io.github.mangi.nexo.ui.navigation.SettingsNavigationHints
import io.github.mangi.nexo.ui.virtualDisplayReadinessBadge
import io.github.mangi.nexo.ui.virtualDisplayReadinessSummary
import io.github.zhh_lgtm.nexo.kernel.api.PrivilegedServerHealth
import io.github.zhh_lgtm.nexo.kernel.api.PrivilegedServerState
import io.github.zhh_lgtm.nexo.kernel.api.PrivilegedTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionApprovalUiHelpersTest {

    @Test
    fun protectedPackageValidationAddAndRemoveWorkCleanly() {
        assertNull(normalizeProtectedPackageInput(""))
        assertNull(normalizeProtectedPackageInput("   "))
        assertNull(normalizeProtectedPackageInput("notapackage"))
        assertNull(normalizeProtectedPackageInput("123.invalid.pkg"))
        assertNull(normalizeProtectedPackageInput("com.bad package"))

        assertEquals("com.tencent.mm", normalizeProtectedPackageInput("  Com.Tencent.MM  "))
        assertEquals("cmb.pb", normalizeProtectedPackageInput("cmb.pb"))

        val initial = setOf("com.eg.android.alipaygphone")
        val added = addProtectedPackage(initial, "Com.Tencent.MM")
        assertNotNull(added)
        assertEquals(setOf("com.eg.android.alipaygphone", "com.tencent.mm"), added)
        assertNull(addProtectedPackage(initial, "bad_pkg"))

        val removed = removeProtectedPackage(added!!, "COM.TENCENT.MM")
        assertEquals(setOf("com.eg.android.alipaygphone"), removed)
        assertTrue(COMMON_FINANCIAL_PACKAGE_PRESETS.all { normalizeProtectedPackageInput(it.packageName) != null })
    }

    @Test
    fun approvalValidityDaysDropdownMappingRoundTripsAndFallsBackSafely() {
        assertEquals(0, validityDaysToOptionIndex(1))
        assertEquals(1, validityDaysToOptionIndex(7))
        assertEquals(2, validityDaysToOptionIndex(30))
        assertEquals(1, validityDaysToOptionIndex(99))

        assertEquals(1, optionIndexToValidityDays(0))
        assertEquals(7, optionIndexToValidityDays(1))
        assertEquals(30, optionIndexToValidityDays(2))
        assertEquals(7, optionIndexToValidityDays(-1))
        assertEquals(7, optionIndexToValidityDays(99))
    }

    @Test
    fun permissionsNavigationHintsConsumeOnceForBothTabs() {
        SettingsNavigationHints.clearForTests()
        try {
            SettingsNavigationHints.requestPermissionsTab(SettingsNavigationHints.PERMISSIONS_TAB_APPROVAL)
            assertEquals(SettingsNavigationHints.PERMISSIONS_TAB_APPROVAL, SettingsNavigationHints.consumePermissionsTab())
            assertNull(SettingsNavigationHints.consumePermissionsTab())

            SettingsNavigationHints.requestPermissionsTab(SettingsNavigationHints.PERMISSIONS_TAB_SYSTEM)
            assertEquals(SettingsNavigationHints.PERMISSIONS_TAB_SYSTEM, SettingsNavigationHints.consumePermissionsTab())
            assertEquals(PERMISSIONS_UI_TAB_APPROVAL, mapPermissionsTabHint(SettingsNavigationHints.PERMISSIONS_TAB_APPROVAL))
            assertEquals(PERMISSIONS_UI_TAB_SYSTEM, mapPermissionsTabHint(SettingsNavigationHints.PERMISSIONS_TAB_SYSTEM))
            assertEquals(PERMISSIONS_UI_TAB_APPROVAL, mapPermissionsTabHint(null))
        } finally {
            SettingsNavigationHints.clearForTests()
        }
    }

    @Test
    fun privilegedControlUiProjectsAllThreeTiersRevocationAndDegradedShell() {
        val connectedRoot = buildPrivilegedControlUi(
            health = PrivilegedServerHealth(
                state = PrivilegedServerState.CONNECTED,
                tier = PrivilegedTier.TIER_1_ROOT,
                uid = 0,
                pid = 4321,
                transport = "local_abstract",
            ),
            activeTier = PrivilegedTier.TIER_1_ROOT,
            rootGranted = true,
            rootRevoked = false,
            wirelessAdbReady = false,
            wirelessAdbRevoked = false,
            accessibilityAvailable = true,
        )
        assertEquals("Tier 1 Root 特权服务", privilegedActiveTierLabel(connectedRoot))
        assertEquals(NexoStatusTone.Positive, privilegedServerStateTone(connectedRoot))
        assertFalse(connectedRoot.rootRevoked)
        assertEquals(4321, connectedRoot.pid)

        val rootRevokedFallbackAdb = buildPrivilegedControlUi(
            health = PrivilegedServerHealth(
                state = PrivilegedServerState.STOPPED,
                tier = PrivilegedTier.TIER_2_WIRELESS_ADB,
                revokedTiers = setOf(PrivilegedTier.TIER_1_ROOT),
            ),
            activeTier = PrivilegedTier.TIER_2_WIRELESS_ADB,
            rootGranted = true,
            rootRevoked = true,
            wirelessAdbReady = true,
            wirelessAdbRevoked = false,
            accessibilityAvailable = true,
        )
        assertTrue(rootRevokedFallbackAdb.rootRevoked)
        assertFalse(rootRevokedFallbackAdb.wirelessAdbRevoked)
        assertEquals("Tier 2 无线 ADB", privilegedActiveTierLabel(rootRevokedFallbackAdb))

        val degradedShell = buildPrivilegedControlUi(
            health = PrivilegedServerHealth(
                state = PrivilegedServerState.DEGRADED_SHELL_FALLBACK,
                tier = PrivilegedTier.TIER_1_ROOT,
                lastError = "PING_FAILED",
            ),
            activeTier = PrivilegedTier.TIER_1_ROOT,
            rootGranted = true,
            rootRevoked = false,
            wirelessAdbReady = false,
            wirelessAdbRevoked = false,
            accessibilityAvailable = false,
        )
        assertEquals("降级 Shell", privilegedActiveTierLabel(degradedShell))
        assertEquals(NexoStatusTone.Warning, privilegedServerStateTone(degradedShell))
        assertEquals("已降级至 Shell 兜底", privilegedServerStateLabel(degradedShell.serverState))
        assertEquals("PING_FAILED", degradedShell.lastError)
    }

    @Test
    fun virtualDisplayReadinessAndSystemizerStatusReflectPrerequisites() {
        assertEquals("就绪" to NexoStatusTone.Positive, virtualDisplayReadinessBadge(rootGranted = true, xposedConnected = true))
        assertEquals("部分就绪" to NexoStatusTone.Warning, virtualDisplayReadinessBadge(rootGranted = true, xposedConnected = false))
        assertEquals("缺 Root" to NexoStatusTone.Warning, virtualDisplayReadinessBadge(rootGranted = false, xposedConnected = true))
        assertTrue(virtualDisplayReadinessSummary(rootGranted = true, xposedConnected = true).contains("就绪"))
        assertTrue(virtualDisplayReadinessSummary(rootGranted = false, xposedConnected = false).contains("Root"))

        assertEquals("已系统化" to NexoStatusTone.Positive, googleSystemizerStatusPill(GoogleSystemizerStatus.SYSTEMIZED))
        assertEquals("未系统化" to NexoStatusTone.Warning, googleSystemizerStatusPill(GoogleSystemizerStatus.USER_APP))
        assertTrue(googleSystemizerStatusText(GoogleSystemizerStatus.SYSTEMIZED, rootGranted = true).contains("priv-app"))
        assertTrue(googleSystemizerStatusText(GoogleSystemizerStatus.USER_APP, rootGranted = false).contains("Root"))

        val summary = StorageDiagnosticsService.formatCompactSummary(
            listOf(
                StorageDbHealthSnapshot("nexo_core.db", "主进程", true, 4096L, 12, 100L),
                StorageDbHealthSnapshot("nexo_run.db", "主进程", false, 2048L, 4, 25L),
                StorageDbHealthSnapshot("nexo_automation.db", "主进程", true, 0L, 0, 0L),
                StorageDbHealthSnapshot("nexo_metrics.db", "主进程", false, 1024L, 2, 10L),
                StorageDbHealthSnapshot("nexo_a2a.db", ":a2a 进程", true, 0L, 0, 0L),
            ),
        )
        assertEquals("4+1 库 3/5 就绪 · 135 行", summary)
    }
}
