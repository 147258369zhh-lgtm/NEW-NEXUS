package io.github.zhh_lgtm.nexo.kernel.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessOwnershipTest {
    private val pkg = NexoProduct.APPLICATION_ID

    @Test
    fun declaresAllThirteenProcessesAcrossThreeTiers() {
        assertEquals(13, NexoProcess.entries.size)
        assertEquals(
            setOf(NexoProcess.MAIN, NexoProcess.ACCESSIBILITY, NexoProcess.A2A, NexoProcess.VOICE),
            NexoProcess.entries.filter { it.tier == ProcessTier.RESIDENT_CORE }.toSet(),
        )
        assertEquals(
            setOf(NexoProcess.LITERT, NexoProcess.GGUF, NexoProcess.MNN, NexoProcess.EMBEDDING),
            NexoProcess.entries.filter { it.tier == ProcessTier.ON_DEMAND_IDLE_RELEASE }.toSet(),
        )
        assertEquals(
            setOf(
                NexoProcess.PLUGIN2_SANDBOX,
                NexoProcess.PLUGIN_LOGIN,
                NexoProcess.RECOGNITION,
                NexoProcess.RESTORE,
                NexoProcess.ARTWORK,
            ),
            NexoProcess.entries.filter { it.tier == ProcessTier.EPHEMERAL_SANDBOX }.toSet(),
        )
        assertEquals(12, ProcessOwnership.allSecondarySuffixes().size)
        assertEquals(
            setOf(
                ":accessibility", ":a2a", ":voice",
                ":litert", ":gguf", ":mnn", ":embedding",
                ":plugin2_sandbox", ":plugin_login", ":recognition", ":restore", ":artwork",
            ),
            ProcessOwnership.allSecondarySuffixes(),
        )
    }

    @Test
    fun onlyMainProcessCanWriteSettingsDataStore() {
        assertEquals(listOf(NexoProcess.MAIN), NexoProcess.entries.filter { it.canWriteSettingsDataStore })
    }

    @Test
    fun enforcesDatabaseAccessMatrix() {
        val mainDbs = setOf(
            ProcessOwnership.CORE_DB_NAME,
            ProcessOwnership.RUN_DB_NAME,
            ProcessOwnership.AUTOMATION_DB_NAME,
            ProcessOwnership.METRICS_DB_NAME,
        )
        val a2aDb = ProcessOwnership.A2A_DB_NAME

        mainDbs.forEach { db ->
            assertTrue("MAIN should access $db", ProcessOwnership.canAccessDatabase(NexoProcess.MAIN, db))
        }
        assertTrue("MAIN client bridge may access $a2aDb", ProcessOwnership.canAccessDatabase(NexoProcess.MAIN, a2aDb))
        assertFalse(ProcessOwnership.canAccessDatabase(NexoProcess.MAIN, "unknown.db"))

        assertTrue(ProcessOwnership.canAccessDatabase(NexoProcess.A2A, a2aDb))
        mainDbs.forEach { db ->
            assertFalse(":a2a must not access $db", ProcessOwnership.canAccessDatabase(NexoProcess.A2A, db))
        }

        val statelessProcesses = NexoProcess.entries.filter { it != NexoProcess.MAIN && it != NexoProcess.A2A }
        assertEquals(11, statelessProcesses.size)
        statelessProcesses.forEach { proc ->
            ProcessOwnership.allKnownDatabases.forEach { db ->
                assertFalse("${proc.name} must not access $db", ProcessOwnership.canAccessDatabase(proc, db))
            }
        }
    }

    @Test
    fun resolvesMainSecondaryAndIsolatedSandboxProcessNames() {
        assertEquals(NexoProcess.MAIN, ProcessOwnership.resolve(pkg, pkg))
        assertEquals(NexoProcess.A2A, ProcessOwnership.resolve("$pkg:a2a", pkg))
        assertEquals(NexoProcess.VOICE, ProcessOwnership.resolve("$pkg:voice", pkg))
        assertEquals(NexoProcess.PLUGIN2_SANDBOX, ProcessOwnership.resolve("$pkg:plugin2_sandbox", pkg))
        assertEquals(NexoProcess.PLUGIN2_SANDBOX, ProcessOwnership.resolve("$pkg:plugin2_sandbox:0", pkg))
        assertEquals(NexoProcess.PLUGIN2_SANDBOX, ProcessOwnership.resolve("$pkg:plugin2_sandbox:instance_1", pkg))
        assertNull(ProcessOwnership.resolve("$pkg:unknown", pkg))
        assertNull(ProcessOwnership.resolve("$pkg:plugin_login_extra", pkg))
        assertNull(ProcessOwnership.resolve(null, pkg))
        assertNull(ProcessOwnership.resolve("", pkg))
        assertNull(ProcessOwnership.resolve("com.other.app:a2a", pkg))
    }

    @Test
    fun killableRestoreSetIncludesSandboxAndProtectsSystemBoundProcesses() {
        val killable = ProcessOwnership.killableSiblingSuffixesForRestore()
        assertEquals(
            setOf(":a2a", ":litert", ":gguf", ":mnn", ":embedding", ":plugin2_sandbox", ":plugin_login", ":artwork"),
            killable,
        )
        assertFalse(":accessibility" in killable)
        assertFalse(":voice" in killable)
        assertFalse(":recognition" in killable)
        assertFalse(":restore" in killable)
        assertFalse("" in killable)

        assertTrue(ProcessOwnership.isKillableSiblingProcessForRestore("$pkg:plugin2_sandbox:0", pkg))
        assertTrue(ProcessOwnership.isKillableSiblingProcessForRestore("$pkg:a2a", pkg))
        assertFalse(ProcessOwnership.isKillableSiblingProcessForRestore("$pkg:accessibility", pkg))
        assertFalse(ProcessOwnership.isKillableSiblingProcessForRestore("$pkg:voice", pkg))
        assertFalse(ProcessOwnership.isKillableSiblingProcessForRestore("$pkg:recognition", pkg))
        assertFalse(ProcessOwnership.isKillableSiblingProcessForRestore("$pkg:restore", pkg))
        assertFalse(ProcessOwnership.isKillableSiblingProcessForRestore(pkg, pkg))
    }
}
