package io.github.zhh_lgtm.nexo.kernel.api

enum class ProcessTier {
    RESIDENT_CORE,
    ON_DEMAND_IDLE_RELEASE,
    EPHEMERAL_SANDBOX,
}

enum class NexoProcess(
    val suffix: String,
    val tier: ProcessTier,
    val canWriteSettingsDataStore: Boolean,
    val ownedDatabases: Set<String>,
    val killableOnRestore: Boolean,
) {
    MAIN(
        suffix = "",
        tier = ProcessTier.RESIDENT_CORE,
        canWriteSettingsDataStore = true,
        ownedDatabases = setOf(
            ProcessOwnership.CORE_DB_NAME,
            ProcessOwnership.RUN_DB_NAME,
            ProcessOwnership.AUTOMATION_DB_NAME,
            ProcessOwnership.METRICS_DB_NAME,
        ),
        killableOnRestore = false,
    ),
    ACCESSIBILITY(
        suffix = ":accessibility",
        tier = ProcessTier.RESIDENT_CORE,
        canWriteSettingsDataStore = false,
        ownedDatabases = emptySet(),
        killableOnRestore = false,
    ),
    A2A(
        suffix = ":a2a",
        tier = ProcessTier.RESIDENT_CORE,
        canWriteSettingsDataStore = false,
        ownedDatabases = setOf(ProcessOwnership.A2A_DB_NAME),
        killableOnRestore = true,
    ),
    VOICE(
        suffix = ":voice",
        tier = ProcessTier.RESIDENT_CORE,
        canWriteSettingsDataStore = false,
        ownedDatabases = emptySet(),
        killableOnRestore = false,
    ),
    LITERT(
        suffix = ":litert",
        tier = ProcessTier.ON_DEMAND_IDLE_RELEASE,
        canWriteSettingsDataStore = false,
        ownedDatabases = emptySet(),
        killableOnRestore = true,
    ),
    GGUF(
        suffix = ":gguf",
        tier = ProcessTier.ON_DEMAND_IDLE_RELEASE,
        canWriteSettingsDataStore = false,
        ownedDatabases = emptySet(),
        killableOnRestore = true,
    ),
    MNN(
        suffix = ":mnn",
        tier = ProcessTier.ON_DEMAND_IDLE_RELEASE,
        canWriteSettingsDataStore = false,
        ownedDatabases = emptySet(),
        killableOnRestore = true,
    ),
    EMBEDDING(
        suffix = ":embedding",
        tier = ProcessTier.ON_DEMAND_IDLE_RELEASE,
        canWriteSettingsDataStore = false,
        ownedDatabases = emptySet(),
        killableOnRestore = true,
    ),
    PLUGIN2_SANDBOX(
        suffix = ":plugin2_sandbox",
        tier = ProcessTier.EPHEMERAL_SANDBOX,
        canWriteSettingsDataStore = false,
        ownedDatabases = emptySet(),
        killableOnRestore = true,
    ),
    PLUGIN_LOGIN(
        suffix = ":plugin_login",
        tier = ProcessTier.EPHEMERAL_SANDBOX,
        canWriteSettingsDataStore = false,
        ownedDatabases = emptySet(),
        killableOnRestore = true,
    ),
    RECOGNITION(
        suffix = ":recognition",
        tier = ProcessTier.EPHEMERAL_SANDBOX,
        canWriteSettingsDataStore = false,
        ownedDatabases = emptySet(),
        killableOnRestore = false,
    ),
    RESTORE(
        suffix = ":restore",
        tier = ProcessTier.EPHEMERAL_SANDBOX,
        canWriteSettingsDataStore = false,
        ownedDatabases = emptySet(),
        killableOnRestore = false,
    ),
    ARTWORK(
        suffix = ":artwork",
        tier = ProcessTier.EPHEMERAL_SANDBOX,
        canWriteSettingsDataStore = false,
        ownedDatabases = emptySet(),
        killableOnRestore = true,
    ),
    ;

    val isMain: Boolean
        get() = this == MAIN

    val isSecondary: Boolean
        get() = suffix.isNotEmpty()
}

data class DatabaseDescriptor(
    val fileName: String,
    val version: Int,
    val owner: NexoProcess,
    val backedUp: Boolean,
    val description: String,
) {
    init {
        require(fileName.isNotBlank()) { "Database fileName must not be blank" }
        require(version > 0) { "Database version must be positive" }
    }
}

object ProcessOwnership {
    const val CORE_DB_NAME: String = "nexo_core.db"
    const val RUN_DB_NAME: String = "nexo_run.db"
    const val AUTOMATION_DB_NAME: String = "nexo_automation.db"
    const val METRICS_DB_NAME: String = "nexo_metrics.db"
    const val A2A_DB_NAME: String = "nexo_a2a.db"

    val allKnownDatabases: Set<String> = setOf(
        CORE_DB_NAME,
        RUN_DB_NAME,
        AUTOMATION_DB_NAME,
        METRICS_DB_NAME,
        A2A_DB_NAME,
    )

    fun resolve(processName: String?, packageName: String): NexoProcess? {
        if (processName.isNullOrBlank() || packageName.isBlank()) return null
        if (processName == packageName) return NexoProcess.MAIN
        if (!processName.startsWith("$packageName:")) return null
        val suffix = processName.removePrefix(packageName)
        if (suffix == NexoProcess.PLUGIN2_SANDBOX.suffix ||
            suffix.startsWith("${NexoProcess.PLUGIN2_SANDBOX.suffix}:")
        ) {
            return NexoProcess.PLUGIN2_SANDBOX
        }
        return NexoProcess.entries.firstOrNull { it.suffix == suffix }
    }

    fun allSecondarySuffixes(): Set<String> =
        NexoProcess.entries.mapNotNullTo(linkedSetOf()) { proc -> proc.suffix.takeIf { it.isNotEmpty() } }

    fun canAccessDatabase(process: NexoProcess, fileName: String): Boolean {
        if (fileName in process.ownedDatabases) return true
        // Main process hosts the outbound A2A client bridge, A2A settings UI, and backup snapshots.
        if (process == NexoProcess.MAIN && fileName == A2A_DB_NAME) return true
        return false
    }

    fun killableSiblingSuffixesForRestore(): Set<String> =
        NexoProcess.entries
            .filter { it.suffix.isNotEmpty() && it.killableOnRestore }
            .mapTo(linkedSetOf()) { it.suffix }

    fun isKillableSiblingProcessForRestore(processName: String?, packageName: String): Boolean {
        val resolved = resolve(processName, packageName) ?: return false
        return resolved.isSecondary && resolved.killableOnRestore
    }
}
