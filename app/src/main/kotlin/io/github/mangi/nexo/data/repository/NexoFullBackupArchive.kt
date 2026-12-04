package io.github.mangi.nexo.data.repository

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import io.github.mangi.nexo.agent.approval.ApprovalAuditJournal
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import io.github.mangi.nexo.agent.auth.EncryptedProviderCredentialStorage
import io.github.mangi.nexo.agent.auth.ProviderCredential
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.safeLogType
import io.github.mangi.nexo.core.safeStackTrace
import io.github.mangi.nexo.data.db.NexoDatabase
import io.github.mangi.nexo.agent.runtime.AgentMetricsDatabase
import io.github.mangi.nexo.agent.runtime.AgentRunMetricsStore
import io.github.mangi.nexo.fork.a2a.A2ADatabase
import io.github.mangi.nexo.fork.a2a.A2AInboundConfigStore
import io.github.mangi.nexo.fork.a2a.A2ASecretStore
import io.github.mangi.nexo.fork.conversations.ConversationExtensionDatabase
import io.github.mangi.nexo.fork.learning.LearningDatabase
import io.github.mangi.nexo.fork.meeting.MeetingDatabase
import io.github.mangi.nexo.fork.projects.ProjectDatabase
import io.github.mangi.nexo.fork.tasks.AgentTaskDatabase
import io.github.mangi.nexo.data.model.SpeechCredentials
import io.github.mangi.nexo.data.model.ProviderAuthModes
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * Versioned full backup archive.
 *
 * The logical JSON remains the compatibility contract. Complete app data is stored beside it under
 * `data/`, allowing databases, DataStore, SharedPreferences, Keystore ciphertext and workspace
 * artifacts to travel together. Import is staged and applied before Room/DataStore are opened.
 */
internal object NexoFullBackupArchive {
    const val SUFFIX = ".nexo-backup"
    const val FORMAT = "nexo-full-backup"
    const val SCHEMA_VERSION = 10 // First full filesystem layout for the new Android identity.

    private fun NexoFullBackupManifest.canReplaceFiles() =
        format == FORMAT && schemaVersion == SCHEMA_VERSION && sourceApplicationId == io.github.zhh_lgtm.nexo.kernel.api.NexoProduct.APPLICATION_ID

    private fun NexoFullBackupManifest.requireCurrentIdentity() {
        if (!canReplaceFiles()) throw NexoBackupException("旧版或来源不匹配的完整备份仅可查看，请在原应用导出兼容的 JSON 备份")
    }

    private const val JSON_ENTRY = "nexo-backup.json"
    private val NexoFullBackupManifest.logicalEntry: String
        get() = JSON_ENTRY
    private const val MANIFEST_ENTRY = "manifest.json"
    private const val DATA_PREFIX = "data/"
    private const val CONTROL_DIR = "nexo_restore_control"
    private val stagingMutex = Mutex()
    private const val MAX_ENTRIES = 200_000
    private const val MAX_ARCHIVE_BYTES = 8L * 1024L * 1024L * 1024L
    private const val MAX_MANIFEST_BYTES = 16L * 1024L * 1024L
    private val roots = listOf("databases", "shared_prefs", "files", "no_backup")
    private const val LOCAL_MODELS_SCOPE = "files/local_models"
    private const val LOCAL_MODEL_INDEX = "$LOCAL_MODELS_SCOPE/index-v1.json"
    private const val NOTEPAD_SCOPE = "files/independent-notepad"
    private val configurationFileScopes = listOf("files/datastore", "files/memory", "files/workflow-state", "files/independent-notepad", "files/nexo_app_control",
        "files/workspace-artifacts.json", "files/capability-center", "files/capability-packages", "files/skills", LOCAL_MODEL_INDEX, "files/linux-environment",
        "files/roleplay", "files/conversation_attachment_drafts", "files/conversation_attachment_images")
    private val legacyConfigurationFileScopesV4 = configurationFileScopes.filterNot { it == "files/linux-environment" || it == "files/independent-notepad" }
    private val legacyConfigurationFileScopesV5 = configurationFileScopes.filterNot { it == "files/independent-notepad" }
    private val noMcpCredentialFiles = setOf(
        "no_backup/mcp-oauth-v1",
        "shared_prefs/${McpSecretStore.PROTECTED_PREFERENCES_NAME}.xml",
        "shared_prefs/${McpSecretStore.PROTECTED_PREFERENCES_NAME}.xml.bak",
    )
    private const val RETIRED_PORTABLE_SECRETS_PATH = "no_backup/eta-portable-secrets.json"
    private val localAuthorizationFiles = setOf("no_backup/${io.github.mangi.nexo.agent.plugin2.Plugin2Store.APPROVALS_DIRECTORY}")
    private val excludedPaths = noMcpCredentialFiles + localAuthorizationFiles + setOf(
        "shared_prefs/${McpSecretStore.PREFERENCES_NAME}.xml",
        "shared_prefs/${McpSecretStore.PREFERENCES_NAME}.xml.bak",
        CONTROL_DIR,
        "files/eta-restore-staging",
        "files/nexo-restore-staging",
        "files/eta-restore-rollback",
        "files/nexo-restore-rollback",
        "files/capability-packages/events.db",
        "files/capability-packages/events.db-wal",
        "files/capability-packages/events.db-shm",
        "files/capability-packages/events.db-journal",
        "files/capability-packages/widget-bindings.json",
        "files/capability-packages/widget-bindings.json.bak",
        "files/capability-packages/widget-bindings.json.new",
        RETIRED_PORTABLE_SECRETS_PATH,
        "no_backup/nexo-portable-secrets.json",
        "no_backup/mcp-continuations",
        "shared_prefs/eta_auto_backup_secret.xml",
        "shared_prefs/nexo_auto_backup_secret.xml",
        "no_backup/androidx.work.workdb",
        "no_backup/androidx.work.workdb-wal",
        "no_backup/androidx.work.workdb-shm",
        "no_backup/androidx.work.workdb-journal",
        "databases/androidx.work.workdb",
        "databases/androidx.work.workdb-wal",
        "databases/androidx.work.workdb-shm",
        "databases/androidx.work.workdb-journal",
    ) + listOf("", "-wal", "-shm", "-journal").map { "databases/${ApprovalAuditJournal.DATABASE_NAME}$it" }
    private const val PORTABLE_SECRETS_ENTRY = "data/no_backup/nexo-portable-secrets.json"
    private const val MAX_PORTABLE_SECRETS_BYTES = 4 * 1024 * 1024
    private const val MAX_STAGED_SECRETS_BYTES = 6 * 1024 * 1024
    private val guestLinkPath = Regex("^data/files/terminal(?:-user)?/proot/[^/]+/.+")
    private val drivePrefix = Regex("^[A-Za-z]:")

    private val json = NexoBackupJsonStreams.json

    suspend fun requiresEncryption(context: Context): Boolean =
        hasProviderApiKeys(context) || containsCredentials(context, capturePortableSecrets(context))

    /** Export a full archive. A non-empty password encrypts the entire ZIP container. */
    suspend fun export(
        context: Context,
        output: OutputStream,
        password: String? = null,
        onPhase: (String) -> Unit = {},
        onProgress: (NexoBackupProgress) -> Unit = {},
        includeAppFiles: Boolean = true,
        includeNotepad: Boolean = true,
        compression: NexoBackupCompression = NexoBackupCompression.COMPACT,
        includeLocalModelFiles: Boolean = false,
        providerKeyCipher: ProviderApiKeyCipher = ProviderApiKeyCipher(context),
    ): NexoBackupSummary = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val secret = password?.takeIf(String::isNotEmpty)
        var phase = "checkpoint_databases"
        var privateBytes = 0L
        var privateFiles = 0
        var logicalRecords = 0L
        var lastUpdate = 0L
        fun progress(force: Boolean = false) {
            val now = System.nanoTime()
            if (force || now - lastUpdate >= 200_000_000L) {
                onProgress(NexoBackupProgress(phase, privateFiles, logicalRecords, privateBytes))
                lastUpdate = now
            }
        }
        try {
            onPhase(phase)
            progress(true)
            checkpointDatabases(appContext)
            if (secret == null && hasProviderApiKeys(appContext)) {
                throw NexoBackupException("完整备份包含 API 密钥或登录凭据，请设置备份密码")
            }
            val portableSecrets = capturePortableSecrets(appContext, providerKeyCipher)
            if (secret == null && containsCredentials(appContext, portableSecrets)) {
                throw NexoBackupException("完整备份包含 API 密钥或登录凭据，请设置备份密码")
            }
            val recordCounts = collectRecordCounts(appContext)
            val jsonFile = File(appContext.cacheDir, "nexo-backup-${UUID.randomUUID()}.json")
            val entries = mutableListOf<NexoBackupEntryManifest>()
            val links = mutableListOf<NexoBackupLinkManifest>()
            val directories = mutableListOf<NexoBackupDirectoryManifest>()
            try {
                phase = "logical_snapshot"
                onPhase(phase)
                progress(true)
                val logical = jsonFile.outputStream().buffered().use {
                    NexoBackupRepository.export(appContext, it, includeApprovalEvidence = true) { progressValue ->
                        phase = progressValue.phase
                        logicalRecords = progressValue.records
                        progress()
                    }
                }
                val sink = if (secret == null) output else NexoBackupEncryptedOutputStream(output, secret)
                // Buffer ZIP headers and deflater output; remote document streams are not byte sinks.
                val borrowed = object : OutputStream() {
                    override fun write(value: Int) = sink.write(value)
                    override fun write(buffer: ByteArray, offset: Int, length: Int) = sink.write(buffer, offset, length)
                    override fun flush() = sink.flush()
                    override fun close() = flush()
                }
                ZipOutputStream(borrowed.buffered(256 * 1024), Charsets.UTF_8).use { zip ->
                    zip.setLevel(
                        if (compression == NexoBackupCompression.FAST) Deflater.NO_COMPRESSION
                        else Deflater.BEST_SPEED,
                    )
                    phase = "logical_snapshot"
                    entries += writeFileEntry(zip, JSON_ENTRY, jsonFile, "core", logical.conversationCount)

                    phase = "private_data"
                    onPhase(phase)
                    progress(true)
                    val selectedFileScopes = configurationScopes(includeNotepad, includeLocalModelFiles)
                    val exportRoots = if (includeAppFiles) roots else roots - "files" + selectedFileScopes
                    val exclusions = excludedPaths + listOfNotNull(
                        NOTEPAD_SCOPE.takeUnless { includeNotepad },
                        LOCAL_MODELS_SCOPE.takeIf { includeAppFiles && !includeLocalModelFiles },
                    )
                    NexoBackupFileTree.walk(appContext.dataDir, exportRoots, exclusions, MAX_ENTRIES - 3) { file, attributes ->
                        currentCoroutineContext().ensureActive()
                        val relative = file.relativeTo(appContext.dataDir).invariantSeparatorsPath
                        val path = normalizeEntry(DATA_PREFIX + relative)
                        when {
                            attributes.isSymbolicLink -> {
                                links += NexoBackupLinkManifest(path, Files.readSymbolicLink(file.toPath()).toString())
                                privateFiles++
                            }
                            attributes.isDirectory -> {
                                directories += NexoBackupDirectoryManifest(path, NexoBackupFileTree.mode(file.toPath()))
                                zip.putNextEntry(ZipEntry("$path/"))
                                zip.closeEntry()
                            }
                            else -> {
                                if (attributes.size() > MAX_ARCHIVE_BYTES - privateBytes - jsonFile.length()) {
                                    throw NexoBackupException("备份内容超过 8 GiB 限制，请清理后重试")
                                }
                                entries += writeFileEntry(zip, path, file, sectionFor(relative), maxBytes = attributes.size()) { count ->
                                    privateBytes += count
                                    progress()
                                }
                                privateFiles++
                            }
                        }
                        progress()
                    }

                    phase = "portable_secrets"
                    onPhase(phase)
                    progress(true)
                    val secretBytes = json.encodeToString(portableSecrets).toByteArray(Charsets.UTF_8)
                    try {
                        if (secretBytes.size > MAX_PORTABLE_SECRETS_BYTES) throw NexoBackupException("迁移凭据条目超过大小限制")
                        zip.putNextEntry(ZipEntry(PORTABLE_SECRETS_ENTRY))
                        zip.write(secretBytes)
                        zip.closeEntry()
                        entries += NexoBackupEntryManifest(
                            path = PORTABLE_SECRETS_ENTRY,
                            section = "secrets",
                            size = secretBytes.size.toLong(),
                            sha256 = sha256(secretBytes),
                        )
                        privateFiles++
                        privateBytes += secretBytes.size
                    } finally {
                        secretBytes.fill(0)
                    }

                    phase = "manifest"
                    onPhase(phase)
                    progress(true)
                    val manifest = createManifest(
                        context = appContext,
                        logical = logical,
                        entries = entries,
                        recordCounts = recordCounts,
                        encrypted = secret != null,
                        links = links,
                        directories = directories,
                        configurationOnly = !includeAppFiles,
                        selectedFileScopes = selectedFileScopes,
                        preserveNotepad = includeAppFiles && !includeNotepad,
                        preserveLocalModels = includeAppFiles && !includeLocalModelFiles,
                    )
                    validateFileMetadata(manifest)
                    NexoBackupMigration.validate(manifest)
                    val manifestBytes = json.encodeToString(manifest).toByteArray(Charsets.UTF_8)
                    if (manifestBytes.size > MAX_MANIFEST_BYTES) throw NexoBackupException("备份清单超过大小限制")
                    if (manifest.totalBytes > MAX_ARCHIVE_BYTES - manifestBytes.size) throw NexoBackupException("备份内容超过 8 GiB 限制")
                    zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
                    zip.write(manifestBytes)
                    zip.closeEntry()
                    zip.finish()
                    zip.flush()
                }
                if (sink is NexoBackupEncryptedOutputStream) sink.finish()
                output.flush()
                progress(true)
                logical.copy(
                    privateFileCount = privateFiles,
                    privateBytes = privateBytes,
                    encrypted = secret != null,
                    fullArchive = true,
                    sourceApplicationId = context.packageName,
                    sourceVersionName = io.github.mangi.nexo.BuildConfig.VERSION_NAME,
                    migrationSchemaVersion = io.github.zhh_lgtm.nexo.kernel.api.NexoProduct.DATA_SCHEMA_VERSION,
                )
            } finally {
                jsonFile.delete()
            }
        } catch (failure: Throwable) {
            logFailure("export", phase, failure)
            throw failure
        }
    }

    /** Re-encrypt portable credentials with this device's Android Keystore after a swap restore. */
    suspend fun restorePortableSecretsAfterStartup(context: Context) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val file = File(appContext.noBackupFilesDir, "nexo-portable-secrets.json")
        if (!file.isFile) return@withContext
        if (file.length() > MAX_STAGED_SECRETS_BYTES) {
            throw NexoBackupException("迁移凭据条目超过大小限制")
        }
        val secrets = json.decodeFromString<NexoPortableSecrets>(file.readText(Charsets.UTF_8))
        val providerStorage = EncryptedProviderCredentialStorage(appContext)
        val mcpStorage = McpSecretStore(appContext)
        val packageEnvironment = io.github.mangi.nexo.agent.packages.PackageEnvironmentStore(appContext)
        val connectorConfig = io.github.mangi.nexo.agent.connector.ConnectorConfigStore(appContext)
        val connectorIds = connectorConfig.load().map { it.id }.toSet()
        val a2aStorage = A2ASecretStore(appContext)
        val failures = PortableSecretsRestore.run(listOf(
            "providers" to { secrets.providerCredentials.forEach(providerStorage::write) },
            "provider_api_keys" to {
                check(secrets.providerApiKeys.isEmpty())
                if (secrets.restoredProviderApiKeyCiphertexts.isNotEmpty()) {
                    val database = NexoDatabase.get(appContext)
                    database.withTransaction {
                        secrets.restoredProviderApiKeyCiphertexts.forEach { (id, ciphertext) ->
                            database.providerDao().setApiKeyCiphertext(id, ciphertext)
                        }
                    }
                }
            },
            "mcp" to { secrets.mcpBearerTokens.forEach(mcpStorage::setBearerToken) },
            "api_connectors" to {
                ApiConnectorCredentialTransfer.restore(
                    context = appContext,
                    credentials = secrets.apiConnectorCredentials,
                    storage = mcpStorage,
                )
            },
            "package_environments" to { secrets.packageEnvironments.forEach(packageEnvironment::restore) },
            "connectors" to {
                secrets.connectorCredentials.filterKeys { it in connectorIds }
                    .forEach { (id, credential) -> connectorConfig.updateToken(id, credential) }
            },
            "a2a" to {
                secrets.a2aBearerTokens.forEach { (alias, token) ->
                    if (token.isNotBlank()) a2aStorage.save(alias, token)
                }
                secrets.a2aInboundToken?.takeIf(String::isNotBlank)?.let { token ->
                    a2aStorage.save("a2a-inbound-v1", token)
                }
            },
            "speech" to {
                secrets.speechCredentials?.takeIf { NexoPortableSecrets(speechCredentials = it).hasCredentials() }
                    ?.let { SpeechSettingsRepository.saveCredentials(appContext, it) }
            },
            "cloud_tools" to {
                secrets.cloudToolsCredentials?.takeIf { NexoPortableSecrets(cloudToolsCredentials = it).hasCredentials() }
                    ?.let { CloudToolsSettingsRepository.saveCredentials(appContext, it) }
            },
        ))
        if (failures.isNotEmpty()) {
            failures.forEach { failure ->
                AndroidAgentLogger.warn(
                    "Nexo portable credential section failed: section=${failure.section} type=${failure.error.safeLogType()}",
                )
            }
            throw IOException("备份凭据尚未完整恢复：${failures.joinToString { it.section }}")
        }
        if (!file.delete()) throw IOException("迁移凭据已恢复，但临时文件清理失败")
        AndroidAgentLogger.info("Nexo portable backup credentials restored")
    }

    /**
     * Import either a legacy JSON document or a new full archive. Full archives are validated and
     * staged; they are applied on the next process start before Room and DataStore are initialized.
     */
    suspend fun import(
        context: Context,
        input: InputStream,
        password: String? = null,
        onCommitted: () -> Unit = {},
        forgetCredentials: (String) -> Unit = ProviderCredentialRepository::forget,
        onPhase: (String) -> Unit = {},
        providerKeyCipher: ProviderApiKeyCipher = ProviderApiKeyCipher(context),
    ): NexoBackupSummary = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val probe = PushbackInputStream(BufferedInputStream(input), 64)
        val prefix = readPrefix(probe, 64)
        probe.unread(prefix)
        when {
            isRetiredBackupContainer(prefix) -> throw NexoBackupException(
                "此备份格式不受支持；没有导入或更改现有数据。请使用 Nexo 导出的备份。",
            )
            isJson(prefix) -> NexoBackupRepository.import(
                context = appContext,
                input = probe,
                onCommitted = onCommitted,
                forgetCredentials = forgetCredentials,
                onPhase = onPhase,
                providerKeyCipher = providerKeyCipher,
            )
            NexoBackupEncryptedInputStream.hasMagic(prefix) -> {
                val secret = password?.takeIf(String::isNotEmpty)
                    ?: throw NexoBackupException("此备份已加密，请输入备份密码")
                NexoBackupEncryptedInputStream(probe, secret).use { decrypted ->
                    val decoded = PushbackInputStream(BufferedInputStream(decrypted), 64)
                    val header = readPrefix(decoded, 64)
                    decoded.unread(header)
                    if (isJson(header)) NexoBackupRepository.import(
                        appContext, decoded, onCommitted, forgetCredentials, onPhase, providerKeyCipher,
                    ).copy(encrypted = true)
                    else stage(appContext, decoded, encrypted = true, safetyPassword = secret, onPhase = onPhase, providerKeyCipher = providerKeyCipher)
                }
            }
            isZip(prefix) -> stage(
                appContext, probe, encrypted = false, safetyPassword = password?.takeIf(String::isNotEmpty),
                onPhase = onPhase, providerKeyCipher = providerKeyCipher,
            )
            else -> throw NexoBackupException("无法识别备份格式")
        }
    }

    suspend fun inspect(
        context: Context,
        input: InputStream,
        password: String? = null,
        onPhase: (String) -> Unit = {},
    ): NexoBackupSummary = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        onPhase("verify_file")
        val probe = PushbackInputStream(BufferedInputStream(input), 64)
        val prefix = readPrefix(probe, 64)
        probe.unread(prefix)
        when {
            isRetiredBackupContainer(prefix) -> throw NexoBackupException(
                "此备份格式不受支持；现有数据未更改。请使用 Nexo 导出的备份。",
            )
            isJson(prefix) -> NexoBackupRepository.inspect(appContext, probe).also {
                onPhase("inspect_complete")
            }
            NexoBackupEncryptedInputStream.hasMagic(prefix) -> {
                val secret = password?.takeIf(String::isNotEmpty)
                    ?: throw NexoBackupException("此备份已加密，请输入备份密码")
                NexoBackupEncryptedInputStream(probe, secret).use { decrypted ->
                    val decoded = PushbackInputStream(BufferedInputStream(decrypted), 64)
                    val header = readPrefix(decoded, 64)
                    decoded.unread(header)
                    if (isJson(header)) NexoBackupRepository.inspect(appContext, decoded).copy(encrypted = true).also {
                        onPhase("inspect_complete")
                    } else {
                        inspectArchive(appContext, decoded, encrypted = true, onPhase = onPhase)
                    }
                }
            }
            isZip(prefix) -> inspectArchive(appContext, probe, encrypted = false, onPhase = onPhase)
            else -> throw NexoBackupException("无法识别备份格式")
        }
    }

    fun hasPendingRestore(context: Context): Boolean =
        readControl(File(context.applicationContext.dataDir, "$CONTROL_DIR/state"))?.trim() in setOf("pending", "applying")

    fun restoreResult(context: Context): String? =
        File(context.applicationContext.dataDir, "$CONTROL_DIR/result").takeIf { it.isFile }?.readText()

    /** Must be called from Application.onCreate before any Room/DataStore consumer is initialized. */
    fun applyPendingRestore(context: Context): Boolean {
        val appContext = context.applicationContext
        val control = File(appContext.dataDir, CONTROL_DIR)
        val stateFile = File(control, "state")
        val staged = File(control, "staged")
        val rollback = File(control, "rollback")
        val state = readControl(stateFile)?.trim()
        if (state == "applying") {
            return runCatching {
                ApprovalAuditJournal.closeForRestore()
                restoreRoots(appContext, rollback)
                NexoBackupFileTree.delete(staged)
                NexoBackupFileTree.delete(rollback)
                deleteControl(stateFile)
                deleteControl(File(control, "rollback-roots.json"))
                File(control, "result").writeText("上次恢复被中断，已回退到恢复前的数据")
                false
            }.getOrElse {
                AndroidAgentLogger.error("Interrupted full restore could not roll back: type=${it.safeLogType()}\n${it.safeStackTrace()}")
                false
            }
        }
        if (state == "committed") {
            syncControlDirectory(control.toPath())
            NexoBackupFileTree.delete(staged)
            NexoBackupFileTree.delete(rollback)
            deleteControl(stateFile)
            deleteControl(File(control, "rollback-roots.json"))
            File(control, "result").writeText("完整备份已恢复")
            return true
        }
        if (state != "pending") return false

        val stagedManifest = runCatching { readAndVerifyManifest(staged, expectedEncrypted = null).also { it.requireCurrentIdentity() } }
            .getOrElse { failure ->
                NexoBackupFileTree.delete(staged)
                deleteControl(stateFile)
                File(control, "result").writeText("备份校验未通过，现有数据已保留")
                AndroidAgentLogger.error(
                    "Pending full restore failed validation: type=${failure.safeLogType()}",
                )
                return false
            }

        var mutationStarted = false
        var preparingJournal = false
        var commitPublished = false
        return try {
            // Read the old device's denials without opening a preference store before the swap.
            val localApprovalBlockers = io.github.mangi.nexo.agent.approval.ApprovalPreferenceBackupTransfer
                .localBlockersBeforeFullRestore(appContext)
            validateRestorableDatabases(staged, stagedManifest, appContext.cacheDir)
            val portableApprovalEvidence = File(staged, JSON_ENTRY).inputStream().use { input ->
                kotlinx.coroutines.runBlocking {
                    NexoBackupJsonStreams.stage(appContext, input).use { document ->
                        NexoBackupValidation.validate(document)
                        document.header.approvalPreferences
                    }
                }
            }
            NexoBackupFileTree.delete(rollback)
            check(rollback.mkdirs()) { "无法创建恢复快照目录" }
            val selectedRoots = activationUnits(appContext.dataDir, staged, stagedManifest)
            selectedRoots.forEach { NexoBackupFileTree.requireSafeParents(appContext.dataDir, File(appContext.dataDir, it).toPath()) }
            ApprovalAuditJournal.closeForRestore()
            preparingJournal = true
            writeControl(File(control, "rollback-roots.json"), org.json.JSONObject().put("version", if (stagedManifest.preserveLocalModels) 2 else 1)
                .put("selected", org.json.JSONArray(selectedRoots))
                .put("original", org.json.JSONArray(selectedRoots.filter { Files.exists(File(appContext.dataDir, it).toPath(), NOFOLLOW_LINKS) })).toString())
            writeControl(stateFile, "applying")
            preparingJournal = false
            mutationStarted = true
            if (stagedManifest.preserveNotepad && !stagedManifest.preserveLocalModels) copyPreservedNotepad(appContext, staged)
            selectedRoots.forEach { root ->
                val source = File(appContext.dataDir, root)
                if (Files.exists(source.toPath(), NOFOLLOW_LINKS)) movePath(source, File(rollback, root))
            }
            selectedRoots.forEach { root ->
                val source = File(staged, DATA_PREFIX + root)
                if (Files.exists(source.toPath(), NOFOLLOW_LINKS)) movePath(source, File(appContext.dataDir, root))
            }
            restoreFileMetadata(appContext, stagedManifest)
            // A private archive may contain the raw old preferences. Reclassify every positive
            // row as historical evidence, retain revocations/expiry, and never restore a live permit.
            val approvalStore = io.github.mangi.nexo.agent.approval.ApprovalLearningStore(appContext)
            approvalStore.restoreEvidence(portableApprovalEvidence ?: approvalStore.exportEvidence(),
                clearRuntimeState = true, localBlockers = localApprovalBlockers)
            io.github.mangi.nexo.agent.control.SettingsGrantStore(appContext).invalidateAfterBackupRestore()
            quarantineImportedInputOutbox(appContext)
            NexoBackupFileTree.delete(File(appContext.noBackupFilesDir, "mcp-continuations"))
            // WorkManager jobs belong to this installation. Rebuild schedules from restored settings.
            listOf(appContext.noBackupFilesDir, File(appContext.dataDir, "databases")).forEach { parent ->
                listOf("", "-wal", "-shm", "-journal").forEach { suffix ->
                    Files.deleteIfExists(File(parent, "androidx.work.workdb$suffix").toPath())
                }
            }
            writeControl(stateFile, "committed") { commitPublished = true }
            // A cleanup failure after commit must never roll back the restored data.
            runCatching {
                NexoBackupFileTree.delete(staged)
                NexoBackupFileTree.delete(rollback)
                deleteControl(stateFile)
                deleteControl(File(control, "rollback-roots.json"))
            }
            AndroidAgentLogger.info("Nexo full backup restore applied before database initialization")
            runCatching { File(control, "result").writeText("完整备份已恢复") }
            true
        } catch (failure: Throwable) {
            // Before any root moves, pending can retry (or applying can roll back). After
            // committed is visible, only cleanup may run, even if directory sync failed.
            if (preparingJournal || commitPublished) throw failure
            ApprovalAuditJournal.closeForRestore()
            val rolledBack = !mutationStarted || runCatching { restoreRoots(appContext, rollback) }.onFailure(failure::addSuppressed).isSuccess
            if (rolledBack) {
                NexoBackupFileTree.delete(staged)
                deleteControl(stateFile)
                deleteControl(File(control, "rollback-roots.json"))
            }
            AndroidAgentLogger.error("Nexo full backup restore failed: type=${failure.safeLogType()}\n${failure.safeStackTrace()}")
            runCatching { File(control, "result").writeText("恢复失败，已尝试回退，请检查数据或使用恢复前快照") }
            throw failure
        }
    }

    private suspend fun stage(
        context: Context,
        input: InputStream,
        encrypted: Boolean,
        safetyPassword: String?,
        onPhase: (String) -> Unit,
        providerKeyCipher: ProviderApiKeyCipher,
    ): NexoBackupSummary = stagingMutex.withLock {
        val control = File(context.dataDir, CONTROL_DIR)
        val stateFile = File(control, "state")
        if (readControl(stateFile) != null) throw NexoBackupException("有待应用的恢复，请先重启完成恢复")
        val staged = File(control, "staged")
        val safetyTemp = File(control, "pre-restore.tmp")
        var publishing = false
        try {
            // Startup reads staged only after the atomic pending marker is published.
            NexoBackupFileTree.delete(staged)
            if (!staged.mkdirs()) throw IOException("无法创建恢复暂存目录")
            onPhase("extract")
            val portablePayloads = extract(input, staged)
            val manifest = try {
                onPhase("verify_manifest")
                val source = readAndVerifyManifest(staged, encrypted, portablePayloads).also { it.requireCurrentIdentity() }
                stagePortablePayloads(staged, source, portablePayloads, providerKeyCipher)
            } finally {
                portablePayloads.values.forEach { it.fill(0) }
            }
            validateRestorableDatabases(staged, manifest, context.cacheDir)
            onPhase("validate_database")
            val jsonEntry = File(staged, manifest.logicalEntry)
            if (!jsonEntry.isFile) throw NexoBackupException("完整备份缺少逻辑数据")
            onPhase("validate_logical_data")
            val logical = jsonEntry.inputStream().use { input ->
                NexoBackupJsonStreams.stage(context, input).use { NexoBackupValidation.validate(it) }
            }

            onPhase("safety_snapshot")
            val safety = File(control, "pre-restore${SUFFIX}")
            Files.deleteIfExists(safetyTemp.toPath())
            val selectedRoots = manifest.roots.filter { it.present }.map { it.name }.ifEmpty { roots }
            safetyTemp.outputStream().buffered().use {
                export(
                    context = context,
                    output = it,
                    password = safetyPassword,
                    includeAppFiles = manifest.fileScopes == null && "files" in selectedRoots,
                    includeNotepad = !manifest.preserveNotepad && (manifest.fileScopes?.contains(NOTEPAD_SCOPE) != false),
                    includeLocalModelFiles = !manifest.preserveLocalModels &&
                        (LOCAL_MODELS_SCOPE in manifest.fileScopes.orEmpty() || manifest.fileScopes == null && "files" in selectedRoots),
                    compression = NexoBackupCompression.FAST,
                    providerKeyCipher = providerKeyCipher,
                )
            }
            onPhase("stage_restore")
            currentCoroutineContext().ensureActive()
            movePath(safetyTemp, safety)
            // Keep validated data if marker publication has an indeterminate outcome.
            publishing = true
            writeControl(stateFile, "pending")
            // A previous successful restore must not be shown as the result of this staged restore.
            File(control, "result").delete()
            AndroidAgentLogger.info(
                "Nexo full backup staged: sections=${manifest.sections.size} entries=${manifest.entries.size}",
            )
            logical.copy(
                privateFileCount = manifest.entries.count { it.path.startsWith(DATA_PREFIX) } + manifest.links.size,
                privateBytes = manifest.entries.sumOf { it.size },
                encrypted = encrypted,
                restartRequired = true,
                fullArchive = true,
                inspectionOnly = !manifest.canReplaceFiles(),
                legacySource = !manifest.canReplaceFiles(),
                sourceApplicationId = manifest.sourceApplicationId,
                sourceVersionName = manifest.appVersion.takeIf(String::isNotBlank),
                migrationSchemaVersion = manifest.migrationSchemaVersion,
            )
        } catch (failure: Throwable) {
            if (failure is CancellationException || failure is Error) throw failure
            if (failure is NexoBackupException) throw failure
            throw NexoBackupException("完整备份导入失败，现有数据未替换", failure)
        } finally {
            if (!publishing) NexoBackupFileTree.delete(staged)
            Files.deleteIfExists(safetyTemp.toPath())
        }
    }

    private suspend fun inspectArchive(
        context: Context,
        input: InputStream,
        encrypted: Boolean,
        onPhase: (String) -> Unit,
    ): NexoBackupSummary {
        val temp = File(context.cacheDir, "nexo-full-inspect-${UUID.randomUUID()}").apply {
            if (!mkdirs()) throw IOException("无法创建备份校验目录")
        }
        try {
            onPhase("extract")
            val portablePayloads = extract(input, temp)
            val manifest = try {
                onPhase("verify_manifest")
                readAndVerifyManifest(temp, encrypted, portablePayloads)
            } finally {
                portablePayloads.values.forEach { it.fill(0) }
            }
            onPhase("validate_database")
            validateRestorableDatabases(temp, manifest, context.cacheDir)
            onPhase("validate_logical_data")
            val jsonEntry = File(temp, manifest.logicalEntry)
            val summary = jsonEntry.inputStream().use { input ->
                NexoBackupJsonStreams.stage(context, input).use { NexoBackupValidation.validate(it) }
            }
            return summary.copy(
                privateFileCount = manifest.entries.count { it.path != manifest.logicalEntry } + manifest.links.size,
                privateBytes = manifest.entries.sumOf { it.size },
                encrypted = encrypted,
                fullArchive = true,
                inspectionOnly = !manifest.canReplaceFiles(),
                legacySource = !manifest.canReplaceFiles(),
                sourceApplicationId = manifest.sourceApplicationId,
                sourceVersionName = manifest.appVersion.takeIf(String::isNotBlank),
                migrationSchemaVersion = manifest.migrationSchemaVersion,
            ).also { onPhase("inspect_complete") }
        } finally {
            NexoBackupFileTree.delete(temp)
        }
    }

    private fun validateRestorableDatabases(directory: File, manifest: NexoFullBackupManifest, cacheDir: File) {
        val inventory = NexoMigrationPlan.entries
        inventory.forEach { entry ->
            val file = File(directory, "data/databases/${entry.databaseName}")
            if (!file.isFile) return@forEach
            // Native SQLite appends sidecar suffixes; keep its path short even for deeply staged restores.
            val validation = Files.createTempDirectory(cacheDir.toPath(), "v").toFile()
            try {
                val copy = file.copyTo(File(validation, "db"))
                for (suffix in listOf("-wal", "-shm")) {
                    val sidecar = File(file.parentFile, file.name + suffix)
                    if (sidecar.isFile) sidecar.copyTo(File(validation, copy.name + suffix))
                }
                SQLiteDatabase.openDatabase(copy.absolutePath, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { database ->
                    if (manifest.schemaVersion >= 4 && manifest.databaseVersions[entry.databaseName] != database.version) {
                        throw NexoBackupException("${entry.name} 数据库版本与清单不一致")
                    }
                    if (database.version > entry.currentVersion || database.version < 1) {
                        throw NexoBackupException("${entry.name} 数据库版本不兼容，请使用同版或更新版 Nexo 恢复")
                    }
                    database.rawQuery("PRAGMA quick_check", null).use { result ->
                        if (!result.moveToFirst() || result.getString(0) != "ok") throw NexoBackupException("${entry.name} 数据库完整性校验失败")
                    }
                }
            } catch (failure: Exception) {
                if (failure is NexoBackupException) throw failure
                throw NexoBackupException("${entry.name} 数据库无法读取，现有数据未替换", failure)
            } finally { NexoBackupFileTree.delete(validation) }
        }
    }

    private suspend fun checkpointDatabases(context: Context) {
        NexoExecutionStore.get(context).checkpointForBackup()
        val inputOutbox = context.getDatabasePath("nexo_run_input_outbox.db")
        if (inputOutbox.isFile) {
            SQLiteDatabase.openDatabase(inputOutbox.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { database ->
                database.rawQuery("PRAGMA wal_checkpoint(FULL)", null).use { cursor ->
                    if (!cursor.moveToFirst() || cursor.getInt(0) != 0) throw NexoBackupException("追问恢复仍有活动写入，请稍后备份")
                }
            }
        }
        ConversationDraftRepository.get(context).flush()
        ConversationAttachmentDrafts.get(context).flush()
        AgentRunMetricsStore.flush()
        listOf(
            NexoDatabase.get(context),
            MeetingDatabase.get(context),
            ConversationExtensionDatabase.get(context),
            LearningDatabase.get(context),
            AgentTaskDatabase.get(context),
            A2ADatabase.get(context),
            ProjectDatabase.get(context),
            AgentMetricsDatabase.get(context),
        ).forEach { database ->
            currentCoroutineContext().ensureActive()
            database.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)").use { cursor ->
                if (!cursor.moveToFirst()) {
                    throw NexoBackupException("数据库快照未返回检查点状态")
                }
                if (cursor.getInt(0) != 0) {
                    throw NexoBackupException("数据库仍有活动写入，请稍后重试完整备份")
                }
            }
        }
    }

    private fun collectRecordCounts(context: Context): Map<String, Int> {
        val counts = SECTION_NAMES.associateWithTo(linkedMapOf()) { 0 }
        counts["runtime"] = NexoExecutionStore.get(context).recordCount()
        countTables(NexoDatabase.get(context)) { table ->
            when {
                table.startsWith("runtime_") -> "runtime"
                table == "mcp_servers" || table.startsWith("skill_") -> "mcp_skills"
                else -> "core"
            }
        }.forEach { (section, count) ->
            counts[section] = counts.getValue(section) + count
        }
        listOf<Pair<String, RoomDatabase>>(
            "meeting" to MeetingDatabase.get(context),
            "conversation_extensions" to ConversationExtensionDatabase.get(context),
            "learning" to LearningDatabase.get(context),
            "tasks" to AgentTaskDatabase.get(context),
            "a2a" to A2ADatabase.get(context),
            "projects" to ProjectDatabase.get(context),
            "runtime" to AgentMetricsDatabase.get(context),
        ).forEach { (section, database) ->
            countTables(database) { section }.forEach { (_, count) ->
                counts[section] = counts.getValue(section) + count
            }
        }
        val notificationPath = context.getDatabasePath("nexo_notification_history.db")
        val outboxPath = context.getDatabasePath("nexo_run_input_outbox.db")
        if (outboxPath.isFile) SQLiteDatabase.openDatabase(outboxPath.path, null,
            SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { database ->
            database.rawQuery("SELECT COUNT(*) FROM input_outbox", null).use { cursor ->
                if (cursor.moveToFirst()) counts["runtime"] = counts.getValue("runtime") + cursor.getInt(0)
            }
        }
        if (notificationPath.isFile) {
            counts["notifications"] = runCatching<Int> {
                SQLiteDatabase.openDatabase(
                    notificationPath.path,
                    null,
                    SQLiteDatabase.OPEN_READONLY,
                ).use { database ->
                    database.rawQuery("SELECT COUNT(*) FROM notification_history", null).use { cursor ->
                        if (cursor.moveToFirst()) cursor.getInt(0) else 0
                    }
                }
            }.getOrDefault(0)
        }
        return counts
    }

    private fun countTables(
        database: RoomDatabase,
        sectionForTable: (String) -> String,
    ): Map<String, Int> {
        val counts = mutableMapOf<String, Int>()
        val sqlite = database.openHelper.readableDatabase
        val tables = mutableListOf<String>()
        sqlite.query(
            "SELECT name FROM sqlite_master WHERE type = 'table' " +
                "AND name NOT LIKE 'sqlite_%' AND name != 'room_master_table'",
        ).use { cursor ->
            while (cursor.moveToNext()) tables += cursor.getString(0)
        }
        tables.forEach { table ->
            val escaped = table.replace("\"", "\"\"")
            val count = sqlite.query("SELECT COUNT(*) FROM \"$escaped\"").use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else 0
            }
            val section = sectionForTable(table)
            counts[section] = counts.getOrDefault(section, 0) + count
        }
        return counts
    }

    /**
     * Android Keystore keys do not travel with app data. Capture the decrypted values in a temporary
     * migration payload so [restorePortableSecretsAfterStartup] can re-encrypt them with the key of
     * the destination device. The payload is only stored inside the backup container and is never
     * scanned from the live data roots.
     */
    private suspend fun capturePortableSecrets(
        context: Context,
        providerKeyCipher: ProviderApiKeyCipher = ProviderApiKeyCipher(context),
    ): NexoPortableSecrets {
        val providerApiKeys = linkedMapOf<String, String>()
        val providerCredentials = linkedMapOf<String, ProviderCredential>()
        val providerStorage = EncryptedProviderCredentialStorage(context)
        var unreadableProviderCredentials = 0
        NexoDatabase.get(context).providerDao().providers().forEach { record ->
            val providerId = record.provider.id
            if (record.provider.authMode == ProviderAuthModes.API_KEY && record.provider.apiKeyCiphertext.isNotEmpty()) {
                // A full archive must never silently carry an unusable source-device ciphertext.
                providerApiKeys[providerId] = providerKeyCipher.decrypt(providerId, record.provider.apiKeyCiphertext)
            }
            runCatching { providerStorage.read(providerId) }
                .onSuccess { credential ->
                    if (credential != null) providerCredentials[providerId] = credential
                }
                .onFailure { unreadableProviderCredentials++ }
        }

        val mcpStorage = McpSecretStore(context)
        val apiCredentials = ApiConnectorCredentialTransfer.capture(context, mcpStorage)
        val packageEnvironments = linkedMapOf<String, String>()
        val environmentStore = io.github.mangi.nexo.agent.packages.PackageEnvironmentStore(context)
        io.github.mangi.nexo.agent.packages.CapabilityPackageStore(context).list().forEach { record ->
            environmentStore.portable(record.id)?.let { packageEnvironments[record.id] = it }
        }
        val unreadableApiTokens = apiCredentials.unreadable

        val a2aBearerTokens = linkedMapOf<String, String>()
        val a2aStorage = A2ASecretStore(context)
        var unreadableA2ATokens = 0
        A2ADatabase.get(context).openHelper.readableDatabase.query(
            "SELECT authSecretAlias FROM a2a_agents WHERE authSecretAlias IS NOT NULL",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val alias = cursor.getString(0)
                runCatching { a2aStorage.load(alias) }
                    .onSuccess { token ->
                        if (!token.isNullOrBlank()) a2aBearerTokens[alias] = token
                    }
                    .onFailure { unreadableA2ATokens++ }
            }
        }

        val speechCredentials = runCatching { SpeechSettingsRepository.credentials(context) }
            .onFailure {
                AndroidAgentLogger.warn(
                    "Nexo backup skipped unreadable speech credentials: type=${it.safeLogType()}",
                )
            }
            .getOrNull()

        if (unreadableProviderCredentials > 0 || unreadableA2ATokens > 0 || unreadableApiTokens > 0) {
            AndroidAgentLogger.warn(
                "Nexo backup skipped unreadable portable credentials: " +
                    "providers=$unreadableProviderCredentials a2a=$unreadableA2ATokens " +
                    "api=$unreadableApiTokens",
            )
        }
        return NexoPortableSecrets(
            providerCredentials = providerCredentials,
            providerApiKeys = providerApiKeys,
            apiConnectorCredentials = apiCredentials.credentials,
            packageEnvironments = packageEnvironments,
            connectorCredentials = io.github.mangi.nexo.agent.connector.ConnectorConfigStore(context).exportCredentials(),
            a2aBearerTokens = a2aBearerTokens,
            a2aInboundToken = A2AInboundConfigStore(context).loadToken(),
            speechCredentials = speechCredentials?.takeIf { NexoPortableSecrets(speechCredentials = it).hasCredentials() },
            cloudToolsCredentials = CloudToolsSettingsRepository.credentials(context)
                .takeIf { NexoPortableSecrets(cloudToolsCredentials = it).hasCredentials() },
        )
    }

    private suspend fun containsCredentials(context: Context, secrets: NexoPortableSecrets): Boolean {
        val raw = context.getSharedPreferences("nexo_agent_preferences", Context.MODE_PRIVATE)
            .getString(io.github.mangi.nexo.config.Prefs.Keys.AGENT_RUNTIME_CONFIG_JSON, "").orEmpty()
        if (raw.isNotBlank() && runCatching { org.json.JSONObject(raw).optString("apiKey").isNotBlank() }.getOrDefault(true)) return true
        return secrets.hasCredentials()
    }

    private suspend fun hasProviderApiKeys(context: Context): Boolean =
        NexoDatabase.get(context).providerDao().providers().any {
            it.provider.authMode == ProviderAuthModes.API_KEY && it.provider.apiKeyCiphertext.isNotEmpty()
        }

    private fun stagePortablePayloads(
        directory: File,
        source: NexoFullBackupManifest,
        payloads: Map<String, ByteArray>,
        providerKeyCipher: ProviderApiKeyCipher,
    ): NexoFullBackupManifest {
        var changed = false
        val entries = source.entries.map { entry ->
            val raw = payloads[normalizeEntry(entry.path)] ?: return@map entry
            val file = File(directory, entry.path)
            val portable = json.decodeFromString<NexoPortableSecrets>(raw.toString(Charsets.UTF_8))
            if (portable.providerApiKeys.isEmpty()) {
                file.writeBytes(raw)
                return@map entry
            }
            val secured = portable.copy(
                providerApiKeys = emptyMap(),
                restoredProviderApiKeyCiphertexts = portable.providerApiKeys.mapValues { (id, key) -> providerKeyCipher.encrypt(id, key) },
            )
            val bytes = json.encodeToString(secured).toByteArray(Charsets.UTF_8)
            try {
                if (bytes.size > MAX_STAGED_SECRETS_BYTES) throw NexoBackupException("迁移凭据条目超过大小限制")
                file.writeBytes(bytes)
                changed = true
                entry.copy(size = bytes.size.toLong(), sha256 = sha256(bytes))
            } finally {
                bytes.fill(0)
            }
        }
        if (!changed) return source
        val sections = source.sections.map { section ->
            val members = entries.filter { it.section == section.name }
            section.copy(bytes = members.sumOf { it.size }, sha256 = sectionSha256(members))
        }
        val staged = source.copy(entries = entries, sections = sections, totalBytes = entries.sumOf { it.size })
        val manifestBytes = json.encodeToString(staged).toByteArray(Charsets.UTF_8)
        if (manifestBytes.size > MAX_MANIFEST_BYTES || staged.totalBytes > MAX_ARCHIVE_BYTES - manifestBytes.size) {
            throw NexoBackupException("备份内容超过大小限制")
        }
        writeControl(File(directory, MANIFEST_ENTRY), manifestBytes.toString(Charsets.UTF_8))
        return staged
    }

    private suspend fun writeFileEntry(
        zip: ZipOutputStream,
        archivePath: String,
        file: File,
        section: String,
        recordCount: Int = 0,
        maxBytes: Long = MAX_ARCHIVE_BYTES,
        onBytes: (Int) -> Unit = {},
    ): NexoBackupEntryManifest {
        zip.putNextEntry(ZipEntry(archivePath).apply { time = file.lastModified() })
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        Files.newInputStream(file.toPath(), NOFOLLOW_LINKS).buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 4)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                if (count > maxBytes - size) throw NexoBackupException("备份期间文件大小发生变化，请稍后重试")
                zip.write(buffer, 0, count)
                digest.update(buffer, 0, count)
                size += count
                onBytes(count)
            }
        }
        zip.closeEntry()
        return NexoBackupEntryManifest(
            path = archivePath,
            section = section,
            size = size,
            sha256 = digest.digest().hex(),
            recordCount = recordCount,
            mode = NexoBackupFileTree.mode(file.toPath()),
        )
    }

    private fun createManifest(
        context: Context,
        logical: NexoBackupSummary,
        entries: List<NexoBackupEntryManifest>,
        recordCounts: Map<String, Int>,
        encrypted: Boolean,
        links: List<NexoBackupLinkManifest>,
        directories: List<NexoBackupDirectoryManifest>,
        configurationOnly: Boolean,
        selectedFileScopes: List<String>,
        preserveNotepad: Boolean,
        preserveLocalModels: Boolean,
    ): NexoFullBackupManifest {
        val sectionNames = SECTION_NAMES
        val categorized = entries.map { it.copy(category = NexoBackupMigration.category(it.path, it.section, encrypted).name) }
        val sections = sectionNames.map { name ->
            val sectionEntries = entries.filter { it.section == name }
            NexoBackupSectionManifest(
                name = name,
                present = sectionEntries.isNotEmpty() || (recordCounts[name] ?: 0) > 0,
                entryCount = sectionEntries.size,
                files = sectionEntries.size,
                bytes = sectionEntries.sumOf { it.size },
                sha256 = sectionSha256(sectionEntries),
                recordCount = recordCounts[name] ?: 0,
            )
        }
        val archivedPaths = entries.mapTo(mutableSetOf()) { normalizeEntry(it.path) }
            .apply {
                addAll(directories.map { normalizeEntry(it.path) })
                addAll(links.map { normalizeEntry(it.path) })
            }
        return NexoFullBackupManifest(
            format = FORMAT,
            schemaVersion = SCHEMA_VERSION,
            exportedAt = System.currentTimeMillis(),
            appVersion = io.github.mangi.nexo.BuildConfig.VERSION_NAME,
            encrypted = encrypted,
            roots = roots.map { name ->
                NexoBackupRootManifest(name, archivedPaths.any { it == DATA_PREFIX + name || it.startsWith("$DATA_PREFIX$name/") })
            },
            fileScopes = selectedFileScopes.takeIf { configurationOnly },
            preserveNotepad = preserveNotepad,
            preserveLocalModels = preserveLocalModels,
            sections = sections,
            entries = categorized,
            sourceApplicationId = context.packageName,
            migrationSchemaVersion = io.github.zhh_lgtm.nexo.kernel.api.NexoProduct.DATA_SCHEMA_VERSION,
            databaseVersions = NexoMigrationPlan.entries.distinctBy { it.databaseName }.mapNotNull { entry ->
                val database = context.getDatabasePath(entry.databaseName)
                if (!database.isFile) null else SQLiteDatabase.openDatabase(database.path, null,
                    SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { entry.databaseName to it.version }
            }.toMap(),
            links = links,
            directories = directories,
            totalEntries = entries.size,
            totalBytes = entries.sumOf { it.size },
            providerCount = logical.providerCount,
            modelCount = logical.modelCount,
            conversationCount = logical.conversationCount,
            messageCount = logical.messageCount,
        )
    }

    private suspend fun extract(input: InputStream, target: File): Map<String, ByteArray> {
        val seen = mutableSetOf<String>()
        val portablePayloads = linkedMapOf<String, ByteArray>()
        var total = 0L
        var count = 0
        // ZIP parsing stops at the central directory, not at the authenticated container EOF.
        ZipInputStream(object : java.io.FilterInputStream(input) { override fun close() = Unit }).use { zip ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val entry = zip.nextEntry ?: break
                count++
                if (count > MAX_ENTRIES) throw NexoBackupException("备份条目过多")
                val path = normalizeEntry(if (entry.isDirectory) entry.name.trimEnd('/') else entry.name)
                rejectRetiredArchivePath(path)
                if (!seen.add(path)) throw NexoBackupException("备份包含重复条目")
                if (entry.isDirectory) {
                    val directory = File(target, path)
                    check(directory.canonicalFile.toPath().startsWith(target.canonicalFile.toPath())) {
                        "备份条目路径无效"
                    }
                    check(directory.mkdirs() || directory.isDirectory) { "无法创建备份目录" }
                    zip.closeEntry()
                    continue
                }
                if (path != JSON_ENTRY && path != MANIFEST_ENTRY && !path.startsWith(DATA_PREFIX)) {
                    throw NexoBackupException("备份格式或条目不受支持；现有数据未更改。请使用 Nexo 导出的备份。")
                }
                val output = File(target, path)
                check(output.canonicalFile.toPath().startsWith(target.canonicalFile.toPath())) {
                    "备份条目路径无效"
                }
                output.parentFile?.mkdirs()
                val limit = if (path == MANIFEST_ENTRY) MAX_MANIFEST_BYTES else MAX_ARCHIVE_BYTES
                val portable = if (path == PORTABLE_SECRETS_ENTRY) ByteArrayOutputStream() else null
                (portable ?: output.outputStream()).use { out ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 4)
                    var entryBytes = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = zip.read(buffer)
                        if (read < 0) break
                        entryBytes += read
                        total += read
                        if (entryBytes > limit || total > MAX_ARCHIVE_BYTES ||
                            (portable != null && entryBytes > MAX_PORTABLE_SECRETS_BYTES)) {
                            throw NexoBackupException("备份解压后超过大小限制")
                        }
                        out.write(buffer, 0, read)
                    }
                }
                if (portable != null) portablePayloads[path] = portable.toByteArray()
                zip.closeEntry()
            }
        }
        val buffer = ByteArray(64 * 1024)
        var tailBytes = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            tailBytes += count
            if (tailBytes > MAX_ARCHIVE_BYTES) throw NexoBackupException("备份尾部超过大小限制")
        }
        return portablePayloads
    }

    private fun readAndVerifyManifest(
        directory: File,
        expectedEncrypted: Boolean?,
        portablePayloads: Map<String, ByteArray> = emptyMap(),
    ): NexoFullBackupManifest {
        val file = File(directory, MANIFEST_ENTRY)
        if (!file.isFile || file.length() > MAX_MANIFEST_BYTES) {
            throw NexoBackupException("完整备份缺少有效清单")
        }
        val manifest = runCatching {
            json.decodeFromString<NexoFullBackupManifest>(file.readText(Charsets.UTF_8))
        }.getOrElse { throw NexoBackupException("完整备份清单格式无效", it) }
        if (manifest.format != FORMAT || manifest.schemaVersion !in 1..SCHEMA_VERSION) {
            throw NexoBackupException("此完整备份格式不受支持；现有数据未更改。")
        }
        if (manifest.entries.count { it.path == manifest.logicalEntry } != 1) throw NexoBackupException("完整备份缺少匹配的逻辑数据条目")
        if (manifest.preserveNotepad) {
            val paths = manifest.entries.map { it.path } + manifest.directories.map { it.path } + manifest.links.map { it.path }
            if (manifest.schemaVersion < 8 || manifest.fileScopes != null || paths.any {
                    it == "data/files/independent-notepad" || it.startsWith("data/files/independent-notepad/")
                }) throw NexoBackupException("记事本恢复范围无效")
        }
        if (manifest.preserveLocalModels) {
            val path = DATA_PREFIX + LOCAL_MODELS_SCOPE
            if (manifest.schemaVersion < 9 || manifest.fileScopes != null ||
                manifest.entries.any { it.path == "data/files" || it.path == path || it.path.startsWith("$path/") } ||
                manifest.directories.any { it.path == path || it.path.startsWith("$path/") } ||
                manifest.links.any { it.path == "data/files" || it.path == path || it.path.startsWith("$path/") }
            ) throw NexoBackupException("本地模型恢复范围无效")
        }
        manifest.fileScopes?.let { scopes ->
            val acceptedScopes = when {
                manifest.schemaVersion >= 6 -> configurationFileScopes
                manifest.schemaVersion == 5 -> legacyConfigurationFileScopesV5
                else -> legacyConfigurationFileScopesV4
            }
            // Compare historical configuration names only for inspection; enforce original paths below.
            val validScopes = scopes == acceptedScopes || manifest.schemaVersion >= 7 && scopes == legacyConfigurationFileScopesV5 ||
                manifest.schemaVersion >= 9 && (scopes == configurationScopes(true, true) || scopes == configurationScopes(false, true))
            if (!validScopes || manifest.schemaVersion < 4) throw NexoBackupException("配置文件恢复范围无效")
            val filePaths = manifest.entries.map { it.path } + manifest.directories.map { it.path } + manifest.links.map { it.path }
            if (filePaths.any { path -> path.startsWith("data/files/") && scopes.none { path == DATA_PREFIX + it || path.startsWith("$DATA_PREFIX$it/") } }) {
                throw NexoBackupException("配置备份包含恢复范围之外的文件")
            }
        }
        validateFileMetadata(manifest)
        NexoBackupMigration.validate(manifest)
        if (expectedEncrypted != null && manifest.encrypted != expectedEncrypted) {
            throw NexoBackupException("备份加密状态与清单不一致")
        }
        if (manifest.entries.map { normalizeEntry(it.path) }.toSet().size != manifest.entries.size) {
            throw NexoBackupException("备份清单包含重复条目")
        }
        if (manifest.sections.map { it.name }.toSet() != SECTION_NAMES.toSet() ||
            manifest.sections.size != SECTION_NAMES.size
        ) {
            throw NexoBackupException("备份清单缺少必要分区")
        }
        if (manifest.roots.map { it.name }.toSet() != roots.toSet() ||
            manifest.roots.size != roots.size
        ) {
            throw NexoBackupException("备份清单缺少必要数据根目录")
        }
        manifest.roots.forEach { root ->
            val present = Files.exists(
                File(directory, DATA_PREFIX + root.name).toPath(),
                NOFOLLOW_LINKS,
            )
            if (root.present != present) {
                throw NexoBackupException("备份数据根目录状态不一致：${root.name}")
            }
        }
        if (manifest.entries.any { it.section !in SECTION_NAMES || it.recordCount < 0 }) {
            throw NexoBackupException("备份清单包含无效分区")
        }
        if (manifest.schemaVersion >= 2 &&
            (manifest.totalEntries != manifest.entries.size ||
                manifest.totalBytes != manifest.entries.sumOf { it.size })
        ) {
            throw NexoBackupException("备份清单总计数校验失败")
        }
        manifest.entries.forEach { entry ->
            val path = normalizeEntry(entry.path)
            if (path != manifest.logicalEntry && !path.startsWith(DATA_PREFIX)) {
                throw NexoBackupException("备份清单包含不支持的文件")
            }
            if (path.startsWith("data/files/capability-packages/") && path.removePrefix(DATA_PREFIX) in excludedPaths) {
                throw NexoBackupException("备份不能恢复本机组件编号或待执行的插件通知")
            }
            val target = File(directory, path)
            val portable = portablePayloads[path]
            if (portable == null && !Files.isRegularFile(target.toPath(), NOFOLLOW_LINKS)) {
                throw NexoBackupException("备份文件缺少 ${entry.path}")
            }
            if ((portable?.size?.toLong() ?: target.length()) != entry.size) throw NexoBackupException("备份文件大小校验失败")
            if ((portable?.let(::sha256) ?: sha256(target)) != entry.sha256) throw NexoBackupException("备份文件哈希校验失败")
            if (path == PORTABLE_SECRETS_ENTRY) {
                val secrets = json.decodeFromString<NexoPortableSecrets>(portable?.toString(Charsets.UTF_8) ?: target.readText(Charsets.UTF_8))
                if ((manifest.schemaVersion >= 4 && !manifest.encrypted && secrets.hasCredentials()) ||
                    (secrets.providerApiKeys.isNotEmpty() && (path != PORTABLE_SECRETS_ENTRY || expectedEncrypted != true)) ||
                    (secrets.restoredProviderApiKeyCiphertexts.isNotEmpty() &&
                        (path != PORTABLE_SECRETS_ENTRY || expectedEncrypted != null || !manifest.encrypted))) {
                    throw NexoBackupException("迁移凭据必须保存在加密备份中")
                }
            }
        }
        val listed = manifest.entries.mapTo(mutableSetOf()) { normalizeEntry(it.path) }
        if (!listed.containsAll(portablePayloads.keys)) throw NexoBackupException("备份包含清单外文件或链接")
        val expectedDirectories = if (manifest.schemaVersion >= 3) expectedArchiveDirectories(manifest) else emptySet()
        Files.walkFileTree(directory.toPath(), object : java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
            override fun preVisitDirectory(dir: java.nio.file.Path, attrs: java.nio.file.attribute.BasicFileAttributes): java.nio.file.FileVisitResult {
                if (manifest.schemaVersion >= 3 && dir != directory.toPath()) {
                    val relative = directory.toPath().relativize(dir).toString().replace(File.separatorChar, '/')
                    if (relative !in expectedDirectories) throw NexoBackupException("备份包含清单外目录")
                }
                return java.nio.file.FileVisitResult.CONTINUE
            }
            override fun visitFile(file: java.nio.file.Path, attrs: java.nio.file.attribute.BasicFileAttributes): java.nio.file.FileVisitResult {
                val relative = directory.toPath().relativize(file).toString().replace(File.separatorChar, '/')
                if (!attrs.isRegularFile || (relative != MANIFEST_ENTRY && relative !in listed)) {
                    throw NexoBackupException("备份包含清单外文件或链接")
                }
                return java.nio.file.FileVisitResult.CONTINUE
            }
        })
        manifest.directories.forEach {
            if (!Files.isDirectory(File(directory, it.path).toPath(), NOFOLLOW_LINKS)) throw NexoBackupException("备份缺少目录")
        }
        manifest.links.forEach {
            if (Files.exists(File(directory, it.path).toPath(), NOFOLLOW_LINKS)) throw NexoBackupException("备份链接与已有文件冲突")
            if (!Files.isDirectory(File(directory, it.path).parentFile!!.toPath(), NOFOLLOW_LINKS)) throw NexoBackupException("备份链接缺少父目录")
        }
        validateSections(directory, manifest)
        return manifest
    }

    private fun expectedArchiveDirectories(manifest: NexoFullBackupManifest): Set<String> {
        val expected = linkedSetOf("data")
        fun addParents(path: String) {
            var parent = path.substringBeforeLast('/', "")
            while (parent.isNotEmpty()) {
                expected += parent
                parent = parent.substringBeforeLast('/', "")
            }
        }
        manifest.directories.forEach { expected += normalizeEntry(it.path) }
        manifest.entries.filter { it.path.startsWith(DATA_PREFIX) }.forEach { addParents(it.path) }
        manifest.links.forEach { addParents(it.path) }
        return expected
    }

    private fun validateSections(directory: File, manifest: NexoFullBackupManifest) {
        manifest.sections.forEach { section ->
            val entries = manifest.entries.filter { it.section == section.name }
            if (section.present != (entries.isNotEmpty() || section.recordCount > 0)) {
                throw NexoBackupException("备份分区存在状态无效")
            }
            if (section.files != entries.size || section.bytes != entries.sumOf { it.size }) {
                throw NexoBackupException("备份分区计数校验失败")
            }
            if (section.recordCount < 0 || section.entryCount != entries.size) {
                throw NexoBackupException("备份分区记录计数无效")
            }
            if (sectionSha256(entries) != section.sha256) throw NexoBackupException("备份分区哈希校验失败")
        }
    }

    private fun sectionSha256(entries: List<NexoBackupEntryManifest>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        entries.sortedBy { it.path }.forEach { entry ->
            digest.update(entry.path.toByteArray(Charsets.UTF_8))
            digest.update(0)
            digest.update(entry.sha256.toByteArray(Charsets.US_ASCII))
            digest.update('\n'.code.toByte())
        }
        return digest.digest().hex()
    }

    private fun validateFileMetadata(manifest: NexoFullBackupManifest) {
        if (manifest.schemaVersion < 3 && (manifest.links.isNotEmpty() || manifest.directories.isNotEmpty())) {
            throw NexoBackupException("旧版本清单不能包含链接元数据")
        }
        val paths = hashSetOf<String>()
        val linkPaths = manifest.links.mapTo(hashSetOf()) { it.path }
        val filePaths = manifest.entries.mapTo(hashSetOf()) { it.path }
        fun validatePath(path: String, directory: Boolean = false) {
            normalizeEntry(path)
            rejectRetiredArchivePath(path)
            if (!paths.add(path)) throw NexoBackupException("备份文件、目录与链接路径冲突")
            if (path != manifest.logicalEntry) {
                val relative = path.removePrefix(DATA_PREFIX)
                if (noMcpCredentialFiles.any { relative == it || relative.startsWith("$it/") }) {
                    throw NexoBackupException("备份不能恢复 MCP 本机凭据")
                }
                if (localAuthorizationFiles.any { relative == it || relative.startsWith("$it/") }) {
                    throw NexoBackupException("备份不能恢复本机插件批准")
                }
                if (!path.startsWith(DATA_PREFIX) || relative.substringBefore('/') !in roots ||
                    (!directory && '/' !in relative)
                ) throw NexoBackupException("备份元数据路径无效")
            }
            var parent = path.substringBeforeLast('/', "")
            while (parent.isNotEmpty()) {
                if (parent in linkPaths || parent in filePaths) throw NexoBackupException("备份条目不能位于文件或链接之下")
                parent = parent.substringBeforeLast('/', "")
            }
        }
        manifest.entries.forEach {
            validatePath(it.path)
            if (it.size < 0 || (it.mode != null && it.mode !in 0..511)) throw NexoBackupException("备份文件元数据无效")
        }
        manifest.directories.forEach {
            validatePath(it.path, directory = true)
            if (it.path == manifest.logicalEntry || (it.mode != null && it.mode !in 0..511)) throw NexoBackupException("备份目录元数据无效")
        }
        manifest.links.forEach { link ->
            validatePath(link.path)
            if (!link.path.startsWith("data/files/") || link.target.isEmpty() || link.target.length > 4096 || '\u0000' in link.target) {
                throw NexoBackupException("备份链接元数据无效")
            }
            val guestLink = guestLinkPath.matches(link.path)
            if (!guestLink) {
                val target = File(link.target).toPath()
                val resolved = File(link.path).toPath().parent.resolve(target).normalize()
                if (target.isAbsolute || '\\' in link.target || drivePrefix.containsMatchIn(link.target) ||
                    !resolved.startsWith(File("data/files").toPath())
                ) throw NexoBackupException("工作区链接指向备份范围之外")
            }
        }
        if (paths.size.toLong() + 1 > MAX_ENTRIES) throw NexoBackupException("备份条目过多")
    }

    /** Link creation is deferred until validation is complete and all regular files have moved. */
    private fun restoreFileMetadata(context: Context, manifest: NexoFullBackupManifest) {
        fun live(path: String) = File(context.dataDir, path.removePrefix(DATA_PREFIX)).toPath()
        manifest.links.forEach { link ->
            val destination = live(link.path)
            Files.createSymbolicLink(destination, File(link.target).toPath())
        }
        manifest.entries.filter { it.path.startsWith(DATA_PREFIX) }.forEach {
            NexoBackupFileTree.setMode(live(it.path), it.mode)
        }
        manifest.directories.sortedByDescending { it.path.count { char -> char == '/' } }.forEach {
            if (!manifest.preserveLocalModels || it.path != "data/files") NexoBackupFileTree.setMode(live(it.path), it.mode)
        }
    }

    private fun restoreRoots(context: Context, rollback: File) {
        val journal = readControl(File(rollback.parentFile, "rollback-roots.json"))?.let { org.json.JSONObject(it) }
        val selected = journal?.getJSONArray("selected")?.let { values -> (0 until values.length()).map(values::getString) } ?: roots
        val original = journal?.getJSONArray("original")?.let { values -> (0 until values.length()).map(values::getString).toSet() }
        val version = journal?.getInt("version") ?: 1
        val selectedSet = selected.toSet()
        require(journal == null || (version == 1 || version == 2 && "files" !in selectedSet) && selectedSet.size == selected.size &&
            selected.all { path ->
                if (version == 1) path in roots || path in configurationFileScopes || path == LOCAL_MODELS_SCOPE
                else path in roots || isFileChildUnit(path) && path != LOCAL_MODELS_SCOPE
            } && original!!.all { it in selectedSet } && (version == 2 ||
                selected.none { parent -> selected.any { it.startsWith("$parent/") } })
        ) { "RESTORE_JOURNAL_INVALID" }
        selected.forEach { NexoBackupFileTree.requireSafeParents(context.dataDir, File(context.dataDir, it).toPath()) }
        selected.forEach { root ->
            val target = File(context.dataDir, root)
            val previous = File(rollback, root)
            // A crash may happen before a root has been moved. Leave that original root intact.
            if (Files.exists(previous.toPath(), NOFOLLOW_LINKS)) {
                NexoBackupFileTree.delete(target)
                movePath(previous, target)
            } else if (original != null && root !in original) {
                NexoBackupFileTree.delete(target)
            }
        }
    }

    private fun configurationScopes(includeNotepad: Boolean, includeLocalModels: Boolean): List<String> =
        configurationFileScopes.filter { includeNotepad || it != NOTEPAD_SCOPE }.map {
            if (includeLocalModels && it == LOCAL_MODEL_INDEX) LOCAL_MODELS_SCOPE else it
        }

    private fun isFileChildUnit(path: String): Boolean = path.startsWith("files/") &&
        path.count { it == '/' } == 1 && runCatching { normalizeEntry(path) == path }.getOrDefault(false)

    private fun activationUnits(dataDir: File, staged: File, manifest: NexoFullBackupManifest): List<String> {
        val selected = manifest.roots.filter { it.present }.map { it.name }
        manifest.fileScopes?.let { return (selected - "files") + it }
        val wholeRoots = if (manifest.preserveNotepad) (selected + "files").distinct() else selected.ifEmpty { roots }
        if (!manifest.preserveLocalModels || "files" !in wholeRoots) return wholeRoots
        // Replace sibling subtrees individually so the model library is never copied, moved, or rolled back.
        fun children(files: File): List<String> {
            if (!Files.exists(files.toPath(), NOFOLLOW_LINKS)) return emptyList()
            if (!Files.isDirectory(files.toPath(), NOFOLLOW_LINKS)) throw NexoBackupException("应用文件目录无效")
            return Files.newDirectoryStream(files.toPath()).use { stream -> stream.map { "files/${it.fileName}" } }
        }
        val units = (children(File(dataDir, "files")) + children(File(staged, "data/files")))
            .filterNot { it == LOCAL_MODELS_SCOPE || manifest.preserveNotepad && it == NOTEPAD_SCOPE }
            .distinct().sorted()
        if (units.size > MAX_ENTRIES || units.any { !isFileChildUnit(it) }) throw NexoBackupException("应用文件恢复范围无效")
        return (wholeRoots - "files") + units
    }

    private fun copyPreservedNotepad(context: Context, staged: File) {
        val files = File(context.dataDir, "files").toPath()
        if (Files.isSymbolicLink(files)) throw NexoBackupException("无法从链接目录保留记事本")
        val source = files.resolve("independent-notepad")
        if (!Files.exists(source, NOFOLLOW_LINKS)) return
        val destination = File(staged, "data/files/independent-notepad").toPath()
        Files.createDirectories(destination.parent)
        Files.walkFileTree(source, object : java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
            override fun preVisitDirectory(dir: java.nio.file.Path, attrs: java.nio.file.attribute.BasicFileAttributes): java.nio.file.FileVisitResult {
                Files.copy(dir, destination.resolve(source.relativize(dir)), StandardCopyOption.COPY_ATTRIBUTES, NOFOLLOW_LINKS)
                return java.nio.file.FileVisitResult.CONTINUE
            }
            override fun visitFile(file: java.nio.file.Path, attrs: java.nio.file.attribute.BasicFileAttributes): java.nio.file.FileVisitResult {
                Files.copy(file, destination.resolve(source.relativize(file)), StandardCopyOption.COPY_ATTRIBUTES, NOFOLLOW_LINKS)
                return java.nio.file.FileVisitResult.CONTINUE
            }
        })
    }

    @Synchronized
    private fun readControl(file: File): String? {
        fun read(path: Path): String? = try {
            String(Files.readAllBytes(path), Charsets.UTF_8)
        } catch (_: NoSuchFileException) {
            null
        }
        // Older AtomicFile writers left .bak as the last committed version on interruption.
        return read(File(file.path + ".bak").toPath()) ?: read(file.toPath())
    }

    @Synchronized
    private fun writeControl(file: File, text: String, onPublished: () -> Unit = {}) {
        val target = file.toPath()
        val backup = File(file.path + ".bak").toPath()
        if (Files.exists(backup, NOFOLLOW_LINKS)) {
            Files.move(backup, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            syncControlDirectory(target.parent)
        }
        val temporary = File(file.path + ".writing")
        val output = temporary.outputStream()
        try {
            output.use { stream ->
                stream.write(text.toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            Files.move(temporary.toPath(), target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            onPublished()
            syncControlDirectory(target.parent)
        } finally {
            Files.deleteIfExists(temporary.toPath())
        }
    }

    @Synchronized
    private fun deleteControl(file: File) {
        for (suffix in listOf(".new", ".writing", "", ".bak")) Files.deleteIfExists(File(file.path + suffix).toPath())
        syncControlDirectory(file.toPath().parent)
    }

    private fun syncControlDirectory(directory: Path) {
        // Android/Linux can fsync directory entries. Windows NIO cannot open a directory channel.
        if (File.separatorChar == '/') FileChannel.open(directory).use { it.force(true) }
    }

    private fun movePath(source: File, target: File) {
        target.parentFile?.mkdirs()
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (unsupported: AtomicMoveNotSupportedException) {
            // A non-atomic replace may unlink the last safety copy before the move fails.
            if (Files.exists(target.toPath(), NOFOLLOW_LINKS)) throw unsupported
            Files.move(source.toPath(), target.toPath())
        }
    }

    private fun sectionFor(relative: String): String = when {
        relative.startsWith("databases/nexo_run_input_outbox.db") -> "runtime"
        relative.startsWith("databases/nexo_meeting.db") -> "meeting"
        relative.startsWith("databases/nexo_fork.db") -> "conversation_extensions"
        relative.startsWith("databases/nexo_learning.db") -> "learning"
        relative.startsWith("databases/nexo_task.db") -> "tasks"
        relative.startsWith("databases/nexo_a2a.db") -> "a2a"
        relative.startsWith("databases/nexo_projects.db") -> "projects"
        relative.startsWith("databases/nexo.db") -> "core"
        relative.startsWith("databases/nexo_notification_history.db") -> "notifications"
        relative.startsWith("databases/") -> "runtime"
        relative.startsWith("shared_prefs/nexo_mcp") || relative.startsWith("shared_prefs/nexo_a2a") ||
            relative.startsWith("shared_prefs/nexo_speech_secrets") || relative.startsWith("no_backup/provider_credentials") -> "secrets"
        relative.startsWith("files/datastore/") || relative.startsWith("shared_prefs/") -> "settings"
        relative.startsWith("files/meeting") -> "meeting_artifacts"
        relative.startsWith("files/learning/") -> "learning"
        relative.startsWith("files/capability-center/") || relative.startsWith("files/capability-packages/") ||
            relative.contains("skill", ignoreCase = true) || relative.contains("mcp", ignoreCase = true) -> "mcp_skills"
        else -> "workspace"
    }

    private fun quarantineImportedInputOutbox(context: Context) {
        val file = context.getDatabasePath("nexo_run_input_outbox.db")
        if (!file.isFile) return
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { database ->
            database.execSQL("UPDATE input_outbox SET state='imported_review_required' WHERE state IN ('claimed','running')")
            database.rawQuery("PRAGMA wal_checkpoint(FULL)", null).use { cursor ->
                if (!cursor.moveToFirst() || cursor.getInt(0) != 0) throw NexoBackupException("导入的追问续答状态未安全保存")
            }
        }
    }

    private fun rejectRetiredArchivePath(path: String) {
        val retired = DATA_PREFIX + RETIRED_PORTABLE_SECRETS_PATH
        if (path == retired || path.startsWith("$retired/")) {
            throw NexoBackupException("不支持旧版备份的凭据条目；现有数据未更改。请使用 Nexo 导出的备份。")
        }
    }

    private fun normalizeEntry(raw: String): String {
        val path = raw
        if (path.isBlank() || path.startsWith('/') || '\\' in path || path.contains('\u0000') ||
            drivePrefix.containsMatchIn(path) || path.split('/').any { it.isEmpty() || it == ".." || it == "." }
        ) {
            throw NexoBackupException("备份条目路径无效")
        }
        return path
    }

    private fun readPrefix(input: InputStream, limit: Int): ByteArray {
        val bytes = ByteArray(limit)
        var count = 0
        while (count < limit) {
            val read = input.read(bytes, count, limit - count)
            if (read < 0) break
            count += read
        }
        return bytes.copyOf(count)
    }

    private fun isJson(prefix: ByteArray): Boolean = prefix
        .dropWhile { it == ' '.code.toByte() || it == '\n'.code.toByte() || it == '\r'.code.toByte() || it == '\t'.code.toByte() }
        .firstOrNull() == '{'.code.toByte()

    private fun isZip(prefix: ByteArray): Boolean = prefix.size >= 4 &&
        prefix[0] == 'P'.code.toByte() && prefix[1] == 'K'.code.toByte()

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 4)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().hex()
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).hex()

    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun logFailure(operation: String, phase: String, failure: Throwable) {
        if (failure is CancellationException) return
        AndroidAgentLogger.error(
            "Nexo full backup failed: operation=$operation phase=$phase type=${failure.safeLogType()}\n" +
                failure.safeStackTrace(),
        )
    }

    private val SECTION_NAMES = listOf(
        "core",
        "runtime",
        "meeting",
        "meeting_artifacts",
        "conversation_extensions",
        "learning",
        "tasks",
        "a2a",
        "projects",
        "notifications",
        "mcp_skills",
        "settings",
        "secrets",
        "workspace",
    )
}

@Serializable
internal data class NexoFullBackupManifest(
    val format: String,
    val schemaVersion: Int,
    val exportedAt: Long,
    val appVersion: String,
    val encrypted: Boolean,
    val roots: List<NexoBackupRootManifest>,
    val sections: List<NexoBackupSectionManifest>,
    val entries: List<NexoBackupEntryManifest>,
    val links: List<NexoBackupLinkManifest> = emptyList(),
    val directories: List<NexoBackupDirectoryManifest> = emptyList(),
    val totalEntries: Int = 0,
    val totalBytes: Long = 0,
    val providerCount: Int,
    val modelCount: Int,
    val conversationCount: Int,
    val messageCount: Int,
    val sourceApplicationId: String? = null,
    val migrationSchemaVersion: Int? = null,
    val databaseVersions: Map<String, Int> = emptyMap(),
    val fileScopes: List<String>? = null,
    val preserveNotepad: Boolean = false,
    val preserveLocalModels: Boolean = false,
)

@Serializable
internal data class NexoBackupRootManifest(val name: String, val present: Boolean)

@Serializable
internal data class NexoBackupSectionManifest(
    val name: String,
    val present: Boolean,
    val entryCount: Int,
    val files: Int,
    val bytes: Long,
    val sha256: String,
    val recordCount: Int = 0,
)

@Serializable
internal data class NexoBackupEntryManifest(
    val path: String,
    val section: String,
    val size: Long,
    val sha256: String,
    val recordCount: Int = 0,
    val mode: Int? = null,
    val category: String? = null,
)

/** Portable Provider API keys are serialized only inside a password-protected archive. */
@Serializable
internal data class NexoPortableSecrets(
    val providerCredentials: Map<String, ProviderCredential> = emptyMap(),
    val mcpBearerTokens: Map<String, String> = emptyMap(),
    val apiConnectorCredentials: Map<String, String> = emptyMap(),
    val a2aBearerTokens: Map<String, String> = emptyMap(),
    val a2aInboundToken: String? = null,
    val speechCredentials: SpeechCredentials? = null,
    val cloudToolsCredentials: io.github.mangi.nexo.data.model.CloudToolsCredentials? = null,
    val packageEnvironments: Map<String, String> = emptyMap(),
    val connectorCredentials: Map<String, String> = emptyMap(),
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val providerApiKeys: Map<String, String> = emptyMap(),
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val restoredProviderApiKeyCiphertexts: Map<String, String> = emptyMap(),
) {
    fun hasCredentials(): Boolean = providerApiKeys.isNotEmpty() || restoredProviderApiKeyCiphertexts.isNotEmpty() ||
        providerCredentials.values.any { it.accessToken.isNotBlank() || it.refreshToken.isNotBlank() || it.idToken.isNotBlank() } ||
        mcpBearerTokens.isNotEmpty() || apiConnectorCredentials.isNotEmpty() || packageEnvironments.isNotEmpty() || connectorCredentials.isNotEmpty() || a2aBearerTokens.isNotEmpty() || !a2aInboundToken.isNullOrBlank() ||
        cloudToolsCredentials?.let { cloud -> listOf(cloud.onlineImageApiKey, cloud.deepSeekApiKey, cloud.bailianApiKey,
            cloud.baiduApiKey, cloud.baiduSecretKey, cloud.tencentSecretId, cloud.tencentSecretKey).any(String::isNotBlank) } == true ||
        speechCredentials?.let { listOf(it.qwenAsr, it.qwenTts, it.doubaoAsr, it.doubaoTts,
            it.geminiTts, it.minimaxTts, it.azureAsr, it.azureTts,
            it.baiduAsrApiKey, it.baiduAsrSecretKey, it.baiduTtsApiKey, it.baiduTtsSecretKey,
            it.iflytekAsrApiKey, it.iflytekAsrApiSecret, it.iflytekTtsApiKey, it.iflytekTtsApiSecret,
            it.tencentAsrSecretId, it.tencentAsrSecretKey, it.tencentTtsSecretId, it.tencentTtsSecretKey,
            it.xiaomiAsr, it.xiaomiTts, it.deepSeekAsr, it.deepSeekTts,
            it.ossAccessKeyId, it.ossAccessKeySecret).any(String::isNotBlank) } == true
}

private val NEXO_ENCRYPTED_MAGIC = "NEXOBAK1".toByteArray(Charsets.US_ASCII)
private val RETIRED_ENCRYPTED_MAGIC = byteArrayOf(0x45, 0x54, 0x41, 0x42, 0x41, 0x4b, 0x31, 0x00)
private fun isRetiredBackupContainer(prefix: ByteArray): Boolean =
    prefix.size >= RETIRED_ENCRYPTED_MAGIC.size && RETIRED_ENCRYPTED_MAGIC.indices.all { prefix[it] == RETIRED_ENCRYPTED_MAGIC[it] }

/** Streaming AES-256-GCM container. Each frame is independently authenticated. */
internal class NexoBackupEncryptedOutputStream(
    output: OutputStream,
    password: String,
) : FilterOutputStream(output) {
    private val random = SecureRandom()
    private val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
    private val noncePrefix = ByteArray(NONCE_PREFIX_BYTES).also(random::nextBytes)
    private val key: ByteArray
    private var frame = 0
    private var finished = false
    private val pending = ByteArray(FRAME_BYTES)
    private var pendingBytes = 0

    init {
        val header = ByteBuffer.allocate(MAGIC.size + 4 + 4 + 1 + salt.size + noncePrefix.size)
            .order(ByteOrder.BIG_ENDIAN)
        header.put(MAGIC)
        header.putInt(VERSION)
        header.putInt(ITERATIONS)
        header.put(salt.size.toByte())
        header.put(salt)
        header.put(noncePrefix)
        out.write(header.array())
        key = deriveKey(password, salt, ITERATIONS)
    }

    override fun write(value: Int) {
        check(!finished) { "Encrypted backup stream is finished" }
        pending[pendingBytes++] = value.toByte()
        if (pendingBytes == pending.size) flushFrame()
    }

    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        check(!finished) { "Encrypted backup stream is finished" }
        require(offset >= 0 && length >= 0 && offset <= buffer.size - length)
        var consumed = 0
        while (consumed < length) {
            val count = minOf(pending.size - pendingBytes, length - consumed)
            buffer.copyInto(pending, pendingBytes, offset + consumed, offset + consumed + count)
            pendingBytes += count
            consumed += count
            if (pendingBytes == pending.size) flushFrame()
        }
    }

    private fun flushFrame() {
        if (pendingBytes == 0) return
        writeFrame(pending.copyOf(pendingBytes), final = false)
        pending.fill(0, 0, pendingBytes)
        pendingBytes = 0
    }

    override fun flush() {
        if (!finished) flushFrame()
        out.flush()
    }

    fun finish() {
        if (finished) return
        flushFrame()
        writeFrame(ByteArray(0), final = true)
        out.writeInt(END_MARKER)
        out.flush()
        key.fill(0)
        finished = true
    }

    override fun close() {
        finish()
        // Deliberately do not close the caller-owned output stream.
    }

    private fun writeFrame(plain: ByteArray, final: Boolean) {
        val iv = frameIv(frame++)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, 0, KEY_BYTES, "AES"), GCMParameterSpec(TAG_BITS, iv))
        val framed = ByteArray(plain.size + 1).also {
            it[0] = if (final) 1 else 0
            plain.copyInto(it, destinationOffset = 1)
        }
        val encrypted = cipher.doFinal(framed)
        out.writeInt(encrypted.size)
        out.write(encrypted)
        framed.fill(0)
        plain.fill(0)
    }

    private fun frameIv(frame: Int): ByteArray = ByteBuffer.allocate(IV_BYTES)
        .order(ByteOrder.BIG_ENDIAN)
        .put(noncePrefix)
        .putInt(frame)
        .array()

    private companion object {
        val MAGIC = NEXO_ENCRYPTED_MAGIC
        const val VERSION = 2
        const val ITERATIONS = 180_000
        const val SALT_BYTES = 16
        const val NONCE_PREFIX_BYTES = 8
        const val IV_BYTES = 12
        const val KEY_BYTES = 32
        const val TAG_BITS = 128
        const val FRAME_BYTES = 1024 * 1024
        const val END_MARKER = -1
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

internal class NexoBackupEncryptedInputStream(
    input: InputStream,
    password: String,
) : InputStream() {
    private val source = input
    private val key: ByteArray
    private val noncePrefix: ByteArray
    private var frame = 0
    private var current = ByteArray(0)
    private var currentOffset = 0
    private var finalFrameSeen = false
    private var ended = false

    init {
        val magic = source.readExact(MAGIC.size)
        if (!hasMagic(magic)) throw NexoBackupException("加密备份文件头无效")
        val version = source.readInt()
        val iterations: Int
        val salt: ByteArray
        when (version) {
            LEGACY_VERSION -> {
                // v1 wrote the low 16 bits of 180_000, then salt before its length. Its key always
                // used the real iteration count, so recover archived v1 files with that value.
                source.readUnsignedShort()
                salt = source.readExact(LEGACY_SALT_BYTES)
                if (source.readUnsignedByte() != LEGACY_SALT_BYTES) {
                    throw NexoBackupException("加密备份盐值无效")
                }
                iterations = LEGACY_ITERATIONS
            }
            VERSION -> {
                iterations = source.readInt()
                if (iterations !in 1_000..1_000_000) throw NexoBackupException("加密备份参数无效")
                val saltLength = source.readUnsignedByte()
                if (saltLength !in 8..64) throw NexoBackupException("加密备份盐值无效")
                salt = source.readExact(saltLength)
            }
            else -> throw NexoBackupException("不支持的加密备份版本")
        }
        noncePrefix = source.readExact(NONCE_PREFIX_BYTES)
        key = deriveKey(password, salt, iterations)
    }

    override fun read(): Int {
        val buffer = ByteArray(1)
        return if (read(buffer, 0, 1) > 0) buffer[0].toInt() and 0xff else -1
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        while (currentOffset >= current.size) {
            if (ended) return -1
            loadFrame()
            if (ended) return -1
        }
        val count = minOf(length, current.size - currentOffset)
        current.copyInto(buffer, offset, currentOffset, currentOffset + count)
        currentOffset += count
        return count
    }

    private fun loadFrame() {
        val encryptedSize = try {
            source.readInt()
        } catch (failure: IOException) {
            throw NexoBackupException("加密备份不完整", failure)
        }
        if (encryptedSize == END_MARKER) {
            if (!finalFrameSeen) throw NexoBackupException("加密备份缺少结束帧")
            if (source.read() != -1) throw NexoBackupException("加密备份结束标记后存在额外数据")
            ended = true
            return
        }
        if (finalFrameSeen) throw NexoBackupException("加密备份结束帧后存在额外数据")
        if (encryptedSize <= TAG_BITS / 8 || encryptedSize > FRAME_BYTES + TAG_BITS / 8 + 1) {
            throw NexoBackupException("加密备份帧长度无效")
        }
        val encrypted = source.readExact(encryptedSize)
        val iv = ByteBuffer.allocate(IV_BYTES).order(ByteOrder.BIG_ENDIAN).put(noncePrefix).putInt(frame++).array()
        val final = try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, 0, KEY_BYTES, "AES"), GCMParameterSpec(TAG_BITS, iv))
            val plain = cipher.doFinal(encrypted)
            val final = plain.firstOrNull() == 1.toByte()
            if (final && plain.size != 1) throw NexoBackupException("加密备份结束帧无效")
            current = if (plain.isEmpty()) ByteArray(0) else plain.copyOfRange(1, plain.size)
            currentOffset = 0
            final
        } catch (failure: Throwable) {
            throw NexoBackupException("备份密码错误或文件已损坏", failure)
        }
        finalFrameSeen = final
    }

    override fun close() {
        key.fill(0)
        source.close()
    }

    companion object {
        private val MAGIC = NEXO_ENCRYPTED_MAGIC
        private const val LEGACY_VERSION = 1
        private const val VERSION = 2
        private const val LEGACY_ITERATIONS = 180_000
        private const val LEGACY_SALT_BYTES = 16
        private const val NONCE_PREFIX_BYTES = 8
        private const val IV_BYTES = 12
        private const val KEY_BYTES = 32
        private const val TAG_BITS = 128
        private const val FRAME_BYTES = 1024 * 1024
        private const val END_MARKER = -1
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        fun hasMagic(prefix: ByteArray): Boolean = prefix.size >= MAGIC.size &&
            MAGIC.indices.all { prefix[it] == MAGIC[it] }
    }
}

private fun deriveKey(password: String, salt: ByteArray, iterations: Int): ByteArray {
    val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
    return try {
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    } finally {
        spec.clearPassword()
    }
}

private fun InputStream.readExact(size: Int): ByteArray {
    if (size < 0 || size > 16 * 1024 * 1024) throw NexoBackupException("加密备份长度无效")
    val output = ByteArray(size)
    var offset = 0
    while (offset < size) {
        val count = read(output, offset, size - offset)
        if (count < 0) throw NexoBackupException("加密备份不完整")
        offset += count
    }
    return output
}

private fun InputStream.readInt(): Int = ByteBuffer.wrap(readExact(4)).order(ByteOrder.BIG_ENDIAN).int
private fun InputStream.readUnsignedShort(): Int = ByteBuffer.wrap(readExact(2)).order(ByteOrder.BIG_ENDIAN).short.toInt() and 0xffff
private fun InputStream.readUnsignedByte(): Int = readExact(1)[0].toInt() and 0xff
private fun OutputStream.writeInt(value: Int) = write(
    ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(value).array(),
)

