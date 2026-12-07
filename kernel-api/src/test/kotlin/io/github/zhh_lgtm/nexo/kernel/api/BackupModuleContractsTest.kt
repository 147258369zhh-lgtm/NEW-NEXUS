package io.github.zhh_lgtm.nexo.kernel.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupModuleContractsTest {
    @Test
    fun definesAllEightSwitchPhoneModulesWithUniqueWireIds() {
        assertEquals(8, BackupModuleId.entries.size)
        assertEquals(8, BackupModuleId.ALL.size)
        assertEquals(8, BackupModuleId.entries.map { it.wireId }.toSet().size)
        for (module in BackupModuleId.entries) {
            assertEquals(module, BackupModuleId.fromWireId(module.wireId))
            assertEquals(module, BackupModuleId.fromWireId(module.name))
            assertTrue(module.title.isNotBlank())
            assertTrue(module.summary.isNotBlank())
        }
        assertNull(BackupModuleId.fromWireId("nonexistent_module"))
    }

    @Test
    fun secretBearingModuleFlagsMatchPolicy() {
        assertTrue(BackupModuleId.MODELS_AND_CREDENTIALS.containsPotentialSecrets)
        assertTrue(BackupModuleId.NEXO_PLUGINS.containsPotentialSecrets)
        assertTrue(BackupModuleId.SKILLS_AND_MCP.containsPotentialSecrets)
        assertFalse(BackupModuleId.CONVERSATIONS_AND_BRANCHES.containsPotentialSecrets)
        assertFalse(BackupModuleId.MEMORY_AND_PERSONA.containsPotentialSecrets)
        assertFalse(BackupModuleId.TASKS_AND_AUTOMATION.containsPotentialSecrets)
        assertFalse(BackupModuleId.APP_SETTINGS.containsPotentialSecrets)
        assertFalse(BackupModuleId.WORKSPACE_FILES.containsPotentialSecrets)
    }

    @Test
    fun scanReportComputesPasswordRequirementAndSelectionTotals() {
        val items = listOf(
            BackupModuleScanItem(BackupModuleId.MODELS_AND_CREDENTIALS, itemCount = 5, estimatedBytes = 1024L, hasSecrets = true),
            BackupModuleScanItem(BackupModuleId.CONVERSATIONS_AND_BRANCHES, itemCount = 12, estimatedBytes = 4096L, hasSecrets = false),
            BackupModuleScanItem(BackupModuleId.MEMORY_AND_PERSONA, itemCount = 3, estimatedBytes = 512L, hasSecrets = false),
            BackupModuleScanItem(BackupModuleId.NEXO_PLUGINS, itemCount = 1, estimatedBytes = 2048L, hasSecrets = false),
        )
        val report = BackupScanReport(
            modules = items,
            excludedLinuxBytes = 500_000_000L,
            excludedLocalModelBytes = 2_000_000_000L,
            scannedAt = 1_700_000_000_000L,
        )

        assertTrue(report.requiresPassword(setOf(BackupModuleId.MODELS_AND_CREDENTIALS, BackupModuleId.CONVERSATIONS_AND_BRANCHES)))
        assertFalse(report.requiresPassword(setOf(BackupModuleId.CONVERSATIONS_AND_BRANCHES, BackupModuleId.MEMORY_AND_PERSONA)))
        assertFalse(report.requiresPassword(setOf(BackupModuleId.NEXO_PLUGINS)))
        assertEquals(4608L, report.estimatedBytes(setOf(BackupModuleId.CONVERSATIONS_AND_BRANCHES, BackupModuleId.MEMORY_AND_PERSONA)))
        assertEquals(15, report.totalItemCount(setOf(BackupModuleId.CONVERSATIONS_AND_BRANCHES, BackupModuleId.MEMORY_AND_PERSONA)))
        assertEquals(2_500_000_000L, report.totalExcludedBytes)
        assertEquals(2_500_000_000L, report.excluded.totalExcludedBytes)
        assertEquals(items.first(), report.module(BackupModuleId.MODELS_AND_CREDENTIALS))
        assertNull(report.module(BackupModuleId.WORKSPACE_FILES))
    }

    @Test
    fun rejectsNegativeCountsSizesAndDuplicateModules() {
        assertTrue(runCatching { BackupModuleScanItem(BackupModuleId.APP_SETTINGS, -1, 0L, false) }.isFailure)
        assertTrue(runCatching { BackupModuleScanItem(BackupModuleId.APP_SETTINGS, 0, -1L, false) }.isFailure)
        assertTrue(runCatching { ExcludedArtifactSummary(linuxRootfsBytes = -1L) }.isFailure)
        assertTrue(runCatching { ExcludedArtifactSummary(localModelWeightsBytes = -1L) }.isFailure)
        assertTrue(runCatching {
            BackupScanReport(
                modules = listOf(
                    BackupModuleScanItem(BackupModuleId.APP_SETTINGS, 1, 10L, false),
                    BackupModuleScanItem(BackupModuleId.APP_SETTINGS, 2, 20L, false),
                ),
                scannedAt = 1L,
            )
        }.isFailure)
    }
}
