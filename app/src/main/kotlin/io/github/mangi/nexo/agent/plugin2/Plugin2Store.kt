package io.github.mangi.nexo.agent.plugin2

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.github.mangi.nexo.data.model.OpenAiCompatibleProviderSetting
import io.github.mangi.nexo.data.model.ProviderSourceTypes
import io.github.mangi.nexo.data.repository.ProviderRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class Plugin2Record(
    val id: String,
    val version: String,
    val enabled: Boolean,
    val approved: Boolean,
    val sourceKind: String, // "dev" | "zip"
    val sourcePath: String,
    val installDir: String,
    val installedAt: Long,
    val updatedAt: Long,
    val consecutiveFailures: Int = 0,
    val trippedReason: String? = null,
    val manifest: Plugin2Manifest,
) {
    fun isOperational(safeMode: Boolean): Boolean =
        !safeMode && enabled && trippedReason == null

    fun resolveInstallFile(relativePath: String): File {
        val root = File(installDir).canonicalFile
        val target = File(root, relativePath).canonicalFile
        require(target.path.startsWith(root.path)) { "非法插件文件路径：$relativePath" }
        return target
    }
}

internal data class Plugin2SlotEntry(
    val plugin: Plugin2Record,
    val entry: Plugin2UiEntryRef,
)

internal data class Plugin2CommandEntry(
    val plugin: Plugin2Record,
    val command: Plugin2CommandRef,
)

internal data class Plugin2ScreenEntry(
    val plugin: Plugin2Record,
    val screen: Plugin2ScreenRef,
)

internal data class Plugin2ToolEntry(
    val qualifiedName: String,
    val plugin: Plugin2Record,
    val tool: Plugin2ToolRef,
    val schemaJson: JSONObject,
)

/**
 * Manages Plugin 2.0 installation, hot-reload from dev/, version snapshots & rollback,
 * per-plugin data:// files, encrypted secrets, preferences, Safe Mode & Circuit Breaker.
 */
internal class Plugin2Store(context: Context) {
    private val appContext = context.applicationContext
    val rootDir: File = File(appContext.filesDir, "plugin2").apply { mkdirs() }
    val devRoot: File = File(rootDir, "dev").apply { mkdirs() }
    private val installedRoot: File = File(rootDir, "installed").apply { mkdirs() }
    private val snapshotsRoot: File = File(rootDir, "snapshots").apply { mkdirs() }
    private val dataRoot: File = File(rootDir, "data").apply { mkdirs() }
    private val registryFile: File = File(rootDir, "registry.json")
    private val statePrefs by lazy {
        appContext.getSharedPreferences("nexo_plugin2_state", Context.MODE_PRIVATE)
    }
    private val prefStore = Plugin2PreferenceStore(appContext)
    private val secretStore = Plugin2SecretStore(appContext)

    @Volatile
    private var cachedRecords: List<Plugin2Record>? = null

    fun revisionFlow(): StateFlow<Int> = sharedRevision.asStateFlow()

    fun isSafeMode(): Boolean = statePrefs.getBoolean(KEY_SAFE_MODE, false)

    fun setSafeMode(enabled: Boolean) {
        statePrefs.edit().putBoolean(KEY_SAFE_MODE, enabled).apply()
        notifyChanged()
    }

    fun dataDirFor(pluginId: String): File {
        val safe = pluginId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(dataRoot, safe).apply { mkdirs() }
    }

    fun resolveDataUri(pluginId: String, uri: String): File {
        require(uri.startsWith("data://")) { "仅允许访问 data:// 私有存储路径：$uri" }
        val rel = uri.removePrefix("data://").trimStart('/')
        require(!rel.contains("..")) { "非法存储路径：$uri" }
        val base = dataDirFor(pluginId).canonicalFile
        val resolved = if (rel.isEmpty()) base else File(base, rel).canonicalFile
        require(resolved.path == base.path || resolved.path.startsWith(base.path + File.separator)) {
            "路径越界：$uri"
        }
        return resolved
    }

    fun preferences(): Plugin2PreferenceStore = prefStore

    fun secrets(): Plugin2SecretStore = secretStore

    fun listRecords(): List<Plugin2Record> = synchronized(LOCK) {
        cachedRecords ?: loadRegistryLocked().also { cachedRecords = it }
    }

    fun findRecord(pluginId: String): Plugin2Record? =
        listRecords().firstOrNull { it.id == pluginId }

    fun listOperational(): List<Plugin2Record> {
        val safe = isSafeMode()
        return listRecords().filter { it.isOperational(safe) }
    }

    fun activeStyleTokens(): Plugin2StyleTokens? =
        mergePlugin2StyleTokens(listOperational().mapNotNull { it.manifest.contributes.styleTokens })

    fun activeSlots(slot: String): List<Plugin2SlotEntry> =
        listOperational().flatMap { p ->
            p.manifest.contributes.uiEntries.filter { it.slot == slot }.map { Plugin2SlotEntry(p, it) }
        }

    fun activeCommands(): List<Plugin2CommandEntry> =
        listOperational().flatMap { p ->
            p.manifest.contributes.commands.map { Plugin2CommandEntry(p, it) }
        }

    fun activeScreen(target: String): Plugin2ScreenEntry? =
        listOperational().firstNotNullOfOrNull { p ->
            p.manifest.contributes.screens.firstOrNull { it.target == target }?.let { Plugin2ScreenEntry(p, it) }
        }

    fun activeTools(): List<Plugin2ToolEntry> =
        listOperational().flatMap { p ->
            p.manifest.contributes.tools.mapNotNull { tool ->
                runCatching {
                    val schemaText = p.resolveInstallFile(tool.inputSchema).readText(Charsets.UTF_8)
                    Plugin2ToolEntry(
                        qualifiedName = qualifyToolName(p.id, tool.id),
                        plugin = p,
                        tool = tool,
                        schemaJson = JSONObject(schemaText),
                    )
                }.getOrNull()
            }
        }

    fun listDevDirectories(): List<File> =
        devRoot.listFiles()?.filter { it.isDirectory && File(it, "plugin.json").isFile }
            ?.sortedBy { it.name }
            ?: emptyList()

    fun listSnapshots(pluginId: String): List<String> {
        val dir = File(snapshotsRoot, safeFolderName(pluginId))
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles()?.filter { it.isFile && it.extension == "zip" }
            ?.map { it.nameWithoutExtension }
            ?.sortedDescending()
            ?: emptyList()
    }

    suspend fun installFromDirectory(
        sourceDir: File,
        sourceKind: String = "dev",
        approvePrivileged: Boolean = true,
    ): Plugin2Record {
        val report = Plugin2Validator.validateDirectory(sourceDir)
        require(report.ok && report.manifest != null) {
            "插件校验失败：\n" + report.errors.joinToString("\n")
        }
        val manifest = report.manifest
        val now = System.currentTimeMillis()
        val record = synchronized(LOCK) {
            val current = loadRegistryLocked().toMutableList()
            val prev = current.firstOrNull { it.id == manifest.id }
            if (prev != null && prev.version != manifest.version) {
                saveSnapshotLocked(prev)
            }
            val destDir = File(installedRoot, "${safeFolderName(manifest.id)}/${manifest.version}")
            if (destDir.exists()) destDir.deleteRecursively()
            destDir.mkdirs()
            copyDirectory(sourceDir, destDir)

            val updated = Plugin2Record(
                id = manifest.id,
                version = manifest.version,
                enabled = prev?.enabled ?: true,
                approved = approvePrivileged || (prev?.approved == true) || !manifest.requiresApprovalForUiOrPrivileged(),
                sourceKind = sourceKind,
                sourcePath = sourceDir.canonicalPath,
                installDir = destDir.canonicalPath,
                installedAt = prev?.installedAt ?: now,
                updatedAt = now,
                consecutiveFailures = 0,
                trippedReason = null,
                manifest = manifest,
            )
            current.removeAll { it.id == manifest.id }
            current.add(0, updated)
            persistRegistryLocked(current)
            updated
        }
        if (record.isOperational(isSafeMode())) {
            syncProviders(record, enable = true)
        }
        notifyChanged()
        return record
    }

    suspend fun installFromZipUri(uri: Uri, approvePrivileged: Boolean = true): Plugin2Record {
        val tmpDir = File(rootDir, "tmp_extract_${System.currentTimeMillis()}").apply { mkdirs() }
        return try {
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                unzipSafely(stream, tmpDir)
            } ?: error("无法读取选择的压缩包")
            val candidate = locateManifestRoot(tmpDir)
                ?: error("压缩包内未找到 plugin.json")
            installFromDirectory(candidate, sourceKind = "zip", approvePrivileged = approvePrivileged)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    suspend fun reload(pluginId: String): Plugin2Record {
        val existing = findRecord(pluginId) ?: error("未安装插件：$pluginId")
        val src = File(existing.sourcePath)
        require(src.isDirectory && File(src, "plugin.json").isFile) {
            "找不到原始开发目录：${existing.sourcePath}（仅 dev/ 目录支持热重载）"
        }
        return installFromDirectory(src, sourceKind = existing.sourceKind, approvePrivileged = existing.approved)
    }

    suspend fun rollback(pluginId: String, targetVersion: String? = null): Plugin2Record {
        val versions = listSnapshots(pluginId)
        val chosen = targetVersion ?: versions.firstOrNull()
            ?: error("插件 $pluginId 没有可回滚的历史版本快照")
        val zip = File(snapshotsRoot, "${safeFolderName(pluginId)}/$chosen.zip")
        require(zip.isFile) { "快照不存在：$chosen" }
        val tmpDir = File(rootDir, "tmp_rollback_${System.currentTimeMillis()}").apply { mkdirs() }
        return try {
            FileInputStream(zip).use { unzipSafely(it, tmpDir) }
            installFromDirectory(tmpDir, sourceKind = findRecord(pluginId)?.sourceKind ?: "dev", approvePrivileged = true)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    suspend fun setEnabled(pluginId: String, enabled: Boolean): Plugin2Record {
        val updated = synchronized(LOCK) {
            val current = loadRegistryLocked().toMutableList()
            val idx = current.indexOfFirst { it.id == pluginId }
            require(idx >= 0) { "未安装插件：$pluginId" }
            val next = current[idx].copy(
                enabled = enabled,
                consecutiveFailures = if (enabled) 0 else current[idx].consecutiveFailures,
                trippedReason = if (enabled) null else current[idx].trippedReason,
                updatedAt = System.currentTimeMillis(),
            )
            current[idx] = next
            persistRegistryLocked(current)
            next
        }
        syncProviders(updated, enable = updated.isOperational(isSafeMode()))
        notifyChanged()
        return updated
    }

    suspend fun uninstall(pluginId: String) {
        val removed = synchronized(LOCK) {
            val current = loadRegistryLocked().toMutableList()
            val prev = current.firstOrNull { it.id == pluginId }
            current.removeAll { it.id == pluginId }
            persistRegistryLocked(current)
            File(installedRoot, safeFolderName(pluginId)).deleteRecursively()
            File(snapshotsRoot, safeFolderName(pluginId)).deleteRecursively()
            prev
        }
        if (removed != null) {
            syncProviders(removed, enable = false)
        }
        notifyChanged()
    }

    fun recordSuccess(pluginId: String) {
        val rec = findRecord(pluginId) ?: return
        if (rec.consecutiveFailures == 0 && rec.trippedReason == null) return
        synchronized(LOCK) {
            val current = loadRegistryLocked().toMutableList()
            val idx = current.indexOfFirst { it.id == pluginId }
            if (idx >= 0) {
                current[idx] = current[idx].copy(consecutiveFailures = 0, trippedReason = null)
                persistRegistryLocked(current)
            }
        }
        notifyChanged()
    }

    fun recordFailure(pluginId: String, reason: String) {
        synchronized(LOCK) {
            val current = loadRegistryLocked().toMutableList()
            val idx = current.indexOfFirst { it.id == pluginId }
            if (idx >= 0) {
                val nextCount = current[idx].consecutiveFailures + 1
                val tripped = if (nextCount >= CIRCUIT_BREAKER_THRESHOLD) {
                    "连续失败 $nextCount 次已自动熔断：${reason.take(120)}"
                } else null
                current[idx] = current[idx].copy(
                    consecutiveFailures = nextCount,
                    trippedReason = tripped ?: current[idx].trippedReason,
                    enabled = if (tripped != null) false else current[idx].enabled,
                )
                persistRegistryLocked(current)
            }
        }
        notifyChanged()
    }

    private suspend fun syncProviders(record: Plugin2Record, enable: Boolean) {
        record.manifest.contributes.providers.forEach { p ->
            val storageId = providerStorageId(record.id, p.id)
            runCatching {
                val existing = ProviderRepository.providerById(storageId)
                if (enable) {
                    val next = OpenAiCompatibleProviderSetting(
                        id = storageId,
                        name = "${p.name.resolve()} (插件)",
                        baseUrl = p.baseUrl,
                        sourceType = ProviderSourceTypes.CUSTOM,
                        apiKey = "plugin-managed",
                        isEnabled = true,
                        isBuiltIn = false,
                        models = existing?.models ?: emptyList(),
                    )
                    if (existing == null) ProviderRepository.addProvider(next)
                    else ProviderRepository.updateProvider(next)
                } else if (existing != null) {
                    ProviderRepository.deleteProvider(storageId)
                }
            }
        }
    }

    private fun loadRegistryLocked(): List<Plugin2Record> {
        if (!registryFile.isFile) return emptyList()
        return runCatching {
            val root = JSONObject(registryFile.readText(Charsets.UTF_8))
            val arr = root.optJSONArray("plugins") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val installDir = obj.getString("installDir")
                    val manifestFile = File(installDir, "plugin.json")
                    if (!manifestFile.isFile) continue
                    val manifest = runCatching {
                        Plugin2ManifestParser.parse(manifestFile.readText(Charsets.UTF_8))
                    }.getOrNull() ?: continue
                    add(
                        Plugin2Record(
                            id = obj.getString("id"),
                            version = obj.getString("version"),
                            enabled = obj.optBoolean("enabled", true),
                            approved = obj.optBoolean("approved", true),
                            sourceKind = obj.optString("sourceKind", "dev"),
                            sourcePath = obj.optString("sourcePath", installDir),
                            installDir = installDir,
                            installedAt = obj.optLong("installedAt", 0L),
                            updatedAt = obj.optLong("updatedAt", 0L),
                            consecutiveFailures = obj.optInt("consecutiveFailures", 0),
                            trippedReason = obj.optString("trippedReason").takeIf { it.isNotBlank() },
                            manifest = manifest,
                        ),
                    )
                }
            }
        }.getOrElse { emptyList() }
    }

    private fun persistRegistryLocked(records: List<Plugin2Record>) {
        cachedRecords = records
        val arr = JSONArray()
        records.forEach { r ->
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("version", r.version)
                    .put("enabled", r.enabled)
                    .put("approved", r.approved)
                    .put("sourceKind", r.sourceKind)
                    .put("sourcePath", r.sourcePath)
                    .put("installDir", r.installDir)
                    .put("installedAt", r.installedAt)
                    .put("updatedAt", r.updatedAt)
                    .put("consecutiveFailures", r.consecutiveFailures)
                    .put("trippedReason", r.trippedReason ?: ""),
            )
        }
        registryFile.writeText(JSONObject().put("plugins", arr).toString(2), Charsets.UTF_8)
    }

    private fun saveSnapshotLocked(record: Plugin2Record) {
        val dir = File(record.installDir)
        if (!dir.isDirectory) return
        val snapDir = File(snapshotsRoot, safeFolderName(record.id)).apply { mkdirs() }
        val snapZip = File(snapDir, "${record.version}.zip")
        zipDirectory(dir, snapZip)
        // Retain at most 5 recent snapshots per plugin
        val old = snapDir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty().drop(5)
        old.forEach { it.delete() }
    }

    private fun notifyChanged() {
        sharedRevision.value = sharedRevision.value + 1
    }

    companion object {
        private const val KEY_SAFE_MODE = "safe_mode"
        private const val CIRCUIT_BREAKER_THRESHOLD = 3
        private val LOCK = Any()
        private val sharedRevision = MutableStateFlow(0)

        fun qualifyToolName(pluginId: String, toolId: String): String =
            "plugin__${pluginId.replace('.', '_')}__${toolId}"

        fun providerStorageId(pluginId: String, providerId: String): String =
            "plugin2_${pluginId.replace('.', '_')}_$providerId"

        private fun safeFolderName(id: String): String = id.replace(Regex("[^A-Za-z0-9._-]"), "_")

        private fun copyDirectory(src: File, dst: File) {
            src.walkTopDown().forEach { file ->
                val rel = file.relativeTo(src).invariantSeparatorsPath
                if (rel.isEmpty()) return@forEach
                val out = File(dst, rel)
                if (file.isDirectory) out.mkdirs()
                else {
                    out.parentFile?.mkdirs()
                    file.copyTo(out, overwrite = true)
                }
            }
        }

        private fun zipDirectory(src: File, outZip: File) {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(outZip))).use { zos ->
                src.walkTopDown().filter { it.isFile }.forEach { file ->
                    val entryName = file.relativeTo(src).invariantSeparatorsPath
                    zos.putNextEntry(ZipEntry(entryName))
                    FileInputStream(file).use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }

        private fun unzipSafely(input: java.io.InputStream, destDir: File) {
            val destCanonical = destDir.canonicalFile
            var entries = 0
            var totalBytes = 0L
            ZipInputStream(BufferedInputStream(input)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    entries++
                    require(entries <= 800) { "压缩包文件过多" }
                    val out = File(destDir, entry.name).canonicalFile
                    require(out.path.startsWith(destCanonical.path + File.separator)) {
                        "检测到非法 Zip 路径穿越：${entry.name}"
                    }
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        FileOutputStream(out).use { fos ->
                            val buf = ByteArray(8192)
                            while (true) {
                                val read = zis.read(buf)
                                if (read <= 0) break
                                totalBytes += read
                                require(totalBytes <= 32L * 1024L * 1024L) { "解压体积超过 32MB 上限" }
                                fos.write(buf, 0, read)
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }
        }

        private fun locateManifestRoot(extracted: File): File? {
            if (File(extracted, "plugin.json").isFile) return extracted
            val children = extracted.listFiles()?.filter { it.isDirectory }.orEmpty()
            if (children.size == 1 && File(children[0], "plugin.json").isFile) return children[0]
            return null
        }
    }
}

internal class Plugin2PreferenceStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("nexo_plugin2_prefs", Context.MODE_PRIVATE)

    fun get(pluginId: String, manifest: Plugin2Manifest, key: String): String? {
        val stored = prefs.getString("${pluginId}::$key", null)
        if (stored != null) return stored
        return manifest.contributes.preferences.firstOrNull { it.key == key }?.defaultValue
    }

    fun getAll(pluginId: String, manifest: Plugin2Manifest): JSONObject {
        val obj = JSONObject()
        manifest.contributes.preferences.forEach { def ->
            val v = get(pluginId, manifest, def.key)
            if (v != null) {
                when (def.type) {
                    "boolean" -> obj.put(def.key, v.toBooleanStrictOrNull() ?: false)
                    "number" -> obj.put(def.key, v.toDoubleOrNull() ?: 0.0)
                    else -> obj.put(def.key, v)
                }
            }
        }
        // Include extra dynamic keys written directly if any
        val prefix = "${pluginId}::"
        prefs.all.forEach { (k, v) ->
            if (k.startsWith(prefix)) {
                val shortKey = k.removePrefix(prefix)
                if (!obj.has(shortKey)) obj.put(shortKey, v ?: JSONObject.NULL)
            }
        }
        return obj
    }

    fun set(pluginId: String, key: String, value: String?) {
        val editor = prefs.edit()
        if (value == null) editor.remove("${pluginId}::$key")
        else editor.putString("${pluginId}::$key", value)
        editor.apply()
    }
}

internal class Plugin2SecretStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("nexo_plugin2_secrets", Context.MODE_PRIVATE)

    fun get(pluginId: String, key: String): String {
        val raw = prefs.getString("${pluginId}::$key", null) ?: return ""
        return if (raw.startsWith(ENC_PREFIX)) decrypt(raw.removePrefix(ENC_PREFIX)).orEmpty()
        else if (raw.startsWith(PLAIN_PREFIX)) String(Base64.decode(raw.removePrefix(PLAIN_PREFIX), Base64.NO_WRAP), Charsets.UTF_8)
        else raw
    }

    fun set(pluginId: String, key: String, value: String) {
        val fullKey = "${pluginId}::$key"
        if (value.isEmpty()) {
            prefs.edit().remove(fullKey).apply()
            return
        }
        val encoded = encrypt(value)?.let { ENC_PREFIX + it }
            ?: (PLAIN_PREFIX + Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
        prefs.edit().putString(fullKey, encoded).apply()
    }

    private fun getOrCreateKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey) ?: run {
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            gen.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            gen.generateKey()
        }
    }.getOrNull()

    private fun encrypt(plain: String): String? = runCatching {
        val key = getOrCreateKey() ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val enc = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val packed = ByteArray(1 + iv.size + enc.size)
        packed[0] = iv.size.toByte()
        System.arraycopy(iv, 0, packed, 1, iv.size)
        System.arraycopy(enc, 0, packed, 1 + iv.size, enc.size)
        Base64.encodeToString(packed, Base64.NO_WRAP)
    }.getOrNull()

    private fun decrypt(b64: String): String? = runCatching {
        val key = getOrCreateKey() ?: return null
        val packed = Base64.decode(b64, Base64.NO_WRAP)
        val ivLen = packed[0].toInt() and 0xFF
        val iv = packed.copyOfRange(1, 1 + ivLen)
        val enc = packed.copyOfRange(1 + ivLen, packed.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        String(cipher.doFinal(enc), Charsets.UTF_8)
    }.getOrNull()

    private companion object {
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val KEY_ALIAS = "nexo_plugin2_secrets_v1"
        const val ENC_PREFIX = "enc_v1:"
        const val PLAIN_PREFIX = "b64_v1:"
    }
}
