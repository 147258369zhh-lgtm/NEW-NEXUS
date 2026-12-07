package io.github.mangi.nexo.application.plugin2

import android.content.Context
import android.net.Uri
import io.github.mangi.nexo.agent.plugin2.CapabilityAuditRecord
import io.github.mangi.nexo.agent.plugin2.MiniAppPermissionState
import io.github.mangi.nexo.agent.plugin2.MiniAppShowcaseCatalog
import io.github.mangi.nexo.agent.plugin2.MiniAppStorageSummary
import io.github.mangi.nexo.agent.plugin2.NexoAppInspectReport
import io.github.mangi.nexo.agent.plugin2.NexusAppPackager
import io.github.mangi.nexo.agent.plugin2.Plugin2LogEntry
import io.github.mangi.nexo.agent.plugin2.Plugin2Record
import io.github.mangi.nexo.agent.plugin2.Plugin2RuntimeManager
import io.github.mangi.nexo.agent.plugin2.Plugin2Scaffold
import io.github.mangi.nexo.agent.plugin2.Plugin2SecurityAuditor
import io.github.mangi.nexo.agent.plugin2.Plugin2ValidationReport
import io.github.mangi.nexo.agent.plugin2.Plugin2Validator
import io.github.mangi.nexo.agent.plugin2.PluginAiSecurityReviewer
import io.github.zhh_lgtm.nexo.kernel.api.PluginSecurityAuditReport
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Application-layer facade for Nexo Mini App Launcher, Tool Plugin Manager,
 * Showcase Apps, Capability Permissions & Audit Log, keeping UI free of runtime/storage internals.
 */
internal class MiniAppCenterFacade private constructor(private val appContext: Context) {
    private val manager: Plugin2RuntimeManager = Plugin2RuntimeManager.get(appContext)
    private val store = manager.store

    fun revisionFlow(): StateFlow<Int> = store.revisionFlow()
    fun permissionRevisionFlow(): StateFlow<Long> = manager.permissionStore.revisionFlow
    fun auditLogFlow(): StateFlow<List<CapabilityAuditRecord>> = manager.capabilityBroker.auditLogFlow

    fun isSafeMode(): Boolean = store.isSafeMode()
    fun setSafeMode(enabled: Boolean) {
        if (enabled) manager.stopAllWorkers()
        store.setSafeMode(enabled)
    }

    fun listAllRecords(): List<Plugin2Record> = store.listRecords()
    fun listMiniApps(): List<Plugin2Record> = store.listRecords().filter { it.manifest.isMiniApp }
    fun listToolPlugins(): List<Plugin2Record> = store.listRecords().filter { !it.manifest.isMiniApp }
    fun listDevDirectories(): List<File> = store.listDevDirectories()
    fun validateDevDirectory(dir: File): Plugin2ValidationReport = Plugin2Validator.validateDirectory(dir, store.devRoot)
    fun auditDevDirectory(dir: File): PluginSecurityAuditReport = Plugin2SecurityAuditor.auditDirectory(dir, sourceKind = "dev")
    fun auditRecord(record: Plugin2Record): PluginSecurityAuditReport =
        Plugin2SecurityAuditor.auditDirectory(File(record.installDir), record.sourceKind, record.manifest)
    fun listSnapshots(pluginId: String): List<String> = store.listSnapshots(pluginId)
    fun devRootPath(): String = store.devRoot.absolutePath

    fun permissionStates(record: Plugin2Record): List<MiniAppPermissionState> =
        manager.permissionStore.listStates(record)

    fun setPermissionGrant(pluginId: String, capability: String, granted: Boolean) {
        manager.permissionStore.setGrant(pluginId, capability, granted)
    }

    fun storageSummary(pluginId: String): MiniAppStorageSummary =
        manager.storageEngine.summary(pluginId)

    suspend fun installShowcaseApp(showcaseId: String): Plugin2Record {
        val dirName = when (showcaseId) {
            "field_inspection", "field_inspection_v2" -> MiniAppShowcaseCatalog.ID_FIELD_INSPECTION.replace('.', '_')
            "data_studio" -> MiniAppShowcaseCatalog.ID_DATA_STUDIO.replace('.', '_')
            else -> error("未知标杆应用：$showcaseId")
        }
        val sourceDir = File(store.devRoot, dirName)
        if (sourceDir.exists()) sourceDir.deleteRecursively()
        when (showcaseId) {
            "field_inspection" -> MiniAppShowcaseCatalog.writeFieldInspectionV1(sourceDir)
            "field_inspection_v2" -> MiniAppShowcaseCatalog.writeFieldInspectionV2(sourceDir)
            "data_studio" -> MiniAppShowcaseCatalog.writeDataStudio(sourceDir)
        }
        val rec = store.installFromDirectory(sourceDir, sourceKind = "showcase")
        return if (!rec.approved) store.recordPrivilegedApproval(rec, granted = true) else rec
    }

    suspend fun installBothShowcases(): List<Plugin2Record> = listOf(
        installShowcaseApp("field_inspection"),
        installShowcaseApp("data_studio"),
    )

    fun inspectZipUri(uri: Uri): NexoAppInspectReport {
        val tmpParent = File(appContext.cacheDir, "nexusapp_inspect")
        return appContext.contentResolver.openInputStream(uri)?.use { stream ->
            NexusAppPackager.inspectZip(stream, tmpParent)
        } ?: NexoAppInspectReport(
            ok = false,
            pluginId = "",
            name = "",
            version = "",
            appType = "unknown",
            permissions = emptyList(),
            fileCount = 0,
            totalBytes = 0L,
            hasDataExport = false,
            warnings = emptyList(),
            errors = listOf("无法打开所选安装包"),
        )
    }

    suspend fun inspectZipUriWithAi(
        uri: Uri,
        aiReviewer: PluginAiSecurityReviewer? = null,
    ): NexoAppInspectReport {
        val report = inspectZipUri(uri)
        val audit = report.auditReport
        if (!report.ok || audit == null || aiReviewer == null) return report
        val summary = runCatching {
            aiReviewer.review(audit, "", emptyMap())?.trim()?.takeIf(String::isNotBlank)
        }.getOrNull()
        return if (summary != null) report.copy(auditReport = audit.copy(aiReviewSummary = summary)) else report
    }

    suspend fun installFromZipUri(uri: Uri): Plugin2Record = store.installFromZipUri(uri)

    fun exportNexusAppToUri(record: Plugin2Record, uri: Uri, includeData: Boolean = true): Long {
        val dataJson = if (includeData) manager.storageEngine.exportDataJson(record.id) else null
        return appContext.contentResolver.openOutputStream(uri)?.use { out ->
            NexusAppPackager.exportToZip(record, out, includeDataJson = dataJson)
        } ?: error("无法创建 .nexusapp 输出文件")
    }

    fun createCleanProject(pluginId: String, title: String, template: String): File {
        val folderName = pluginId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(store.devRoot, folderName)
        require(!target.exists()) { "开发目录已存在：$folderName" }
        return Plugin2Scaffold.create(target, pluginId, title, template)
    }

    suspend fun installFromDevDir(dir: File): Plugin2Record = store.installFromDirectory(dir, sourceKind = "dev")

    suspend fun approveInstallation(record: Plugin2Record): Plugin2Record =
        store.recordPrivilegedApproval(record, granted = true)

    suspend fun setEnabled(pluginId: String, enabled: Boolean): Plugin2Record {
        if (!enabled) manager.stopWorker(pluginId)
        return store.setEnabled(pluginId, enabled)
    }

    suspend fun reload(pluginId: String): Plugin2Record {
        manager.stopWorker(pluginId)
        return store.reload(pluginId)
    }

    suspend fun rollback(pluginId: String, targetVersion: String? = null): Plugin2Record {
        manager.stopWorker(pluginId)
        return store.rollback(pluginId, targetVersion)
    }

    suspend fun uninstallApp(pluginId: String) {
        manager.uninstallApp(pluginId)
    }

    fun logsFor(pluginId: String): List<Plugin2LogEntry> = manager.logsFor(pluginId)
    fun clearLogs(pluginId: String) = manager.clearLogs(pluginId)

    companion object {
        @Volatile
        private var instance: MiniAppCenterFacade? = null

        fun get(context: Context): MiniAppCenterFacade =
            instance ?: synchronized(this) {
                instance ?: MiniAppCenterFacade(context.applicationContext).also { instance = it }
            }
    }
}
