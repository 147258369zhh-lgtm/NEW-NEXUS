package io.github.zhh_lgtm.nexo.kernel.api

enum class MigrationCategory {
    SETTINGS,
    CONVERSATIONS,
    MEETINGS,
    PROJECTS,
    MEMORY,
    LEARNING,
    TASKS,
    SKILLS,
    CONNECTORS,
    CREDENTIALS,
    WORKSPACE_FILES,
    MODELS,
    LINUX_HOST,
    DSH_HOST,
}

data class MigrationArtifactEntry(
    val path: String,
    val sha256: String,
    val bytes: Long,
    val category: MigrationCategory,
) {
    init {
        require(path.isNotBlank() && path.length <= 4096 && !path.startsWith('/') && '\\' !in path && '\u0000' !in path &&
            !Regex("^[A-Za-z]:").containsMatchIn(path) && path.split('/').none { it.isEmpty() || it == "." || it == ".." }) { "Unsafe migration path" }
        require(sha256.matches(Regex("[a-fA-F0-9]{64}"))) { "Invalid SHA-256" }
        require(bytes >= 0) { "Invalid artifact size" }
    }
}

data class NexoMigrationManifest(
    val schemaVersion: Int = NexoProduct.DATA_SCHEMA_VERSION,
    val sourceApplicationId: String,
    val sourceVersionName: String,
    val sourceDatabaseVersions: Map<String, Int>,
    val createdAt: Long,
    val encrypted: Boolean,
    val entries: List<MigrationArtifactEntry>,
) {
    init {
        require(schemaVersion > 0) { "Invalid migration schema" }
        require(sourceApplicationId.isNotBlank()) { "Source application ID is required" }
        require(sourceVersionName.isNotBlank()) { "Source version is required" }
        require(createdAt >= 0) { "Invalid creation time" }
        require(entries.map(MigrationArtifactEntry::path).toSet().size == entries.size) { "Duplicate migration path" }
    }
}
