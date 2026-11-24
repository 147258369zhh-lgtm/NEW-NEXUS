package io.github.mangi.nexo.data.repository

import io.github.zhh_lgtm.nexo.application.api.MigrationPurpose
import io.github.zhh_lgtm.nexo.application.api.NexoMigrationValidator
import io.github.zhh_lgtm.nexo.kernel.api.*

/** The existing archive remains the transport; its verified files implement the migration contract. */
internal object NexoBackupMigration {
    fun validate(manifest: NexoFullBackupManifest): NexoMigrationManifest? {
        if (manifest.schemaVersion < 4 && manifest.migrationSchemaVersion == null) return null
        val source = manifest.sourceApplicationId ?: throw NexoBackupException("迁移包缺少来源应用")
        val version = manifest.appVersion.takeIf(String::isNotBlank) ?: throw NexoBackupException("迁移包缺少来源版本")
        val contract = try {
            NexoMigrationManifest(schemaVersion = manifest.migrationSchemaVersion ?: error("MIGRATION_SCHEMA_MISSING"),
                sourceApplicationId = source, sourceVersionName = version, sourceDatabaseVersions = manifest.databaseVersions,
                createdAt = manifest.exportedAt, encrypted = manifest.encrypted,
                entries = manifest.entries.map { entry -> MigrationArtifactEntry(entry.path, entry.sha256, entry.size,
                    MigrationCategory.valueOf(entry.category ?: error("MIGRATION_CATEGORY_MISSING"))) })
        } catch (failure: IllegalArgumentException) { throw NexoBackupException("迁移清单元数据无效", failure)
        } catch (failure: IllegalStateException) { throw NexoBackupException("迁移清单缺少必要元数据", failure) }
        val purpose = if (source == NexoProduct.APPLICATION_ID) MigrationPurpose.RESTORE_NEXO else MigrationPurpose.IMPORT_LEGACY
        val validation = NexoMigrationValidator.validate(contract, purpose)
        if (!validation.valid) throw NexoBackupException("迁移校验未通过：${validation.issues.joinToString(", ")}")
        return contract
    }

    fun category(path: String, section: String, encrypted: Boolean): MigrationCategory = when {
        path in setOf("data/no_backup/nexo-portable-secrets.json", "data/no_backup/eta-portable-secrets.json") -> if (encrypted) MigrationCategory.CREDENTIALS else MigrationCategory.SETTINGS
        path.startsWith("data/files/local_models/") -> MigrationCategory.MODELS
        path.startsWith("data/files/terminal") -> MigrationCategory.LINUX_HOST
        path.contains("/dsh/") -> MigrationCategory.DSH_HOST
        path.contains("/workflow-state/") || path.contains("/independent-notepad/") || path.contains("/nexo_app_control/") || path.contains("/eta_app_control/") -> MigrationCategory.SETTINGS
        path.contains("/agent-memory") || path.contains("/memories/") -> MigrationCategory.MEMORY
        path.contains("/skills/") || path.contains("/skill-") -> MigrationCategory.SKILLS
        path.contains("/capability-center/") -> MigrationCategory.CONNECTORS
        else -> when (section) {
            "core", "conversation_extensions" -> MigrationCategory.CONVERSATIONS
            "meeting", "meeting_artifacts" -> MigrationCategory.MEETINGS
            "projects" -> MigrationCategory.PROJECTS
            "learning" -> MigrationCategory.LEARNING
            "tasks" -> MigrationCategory.TASKS
            "a2a", "mcp_skills" -> MigrationCategory.CONNECTORS
            "settings", "secrets", "runtime", "notifications" -> MigrationCategory.SETTINGS
            else -> MigrationCategory.WORKSPACE_FILES
        }
    }
}
