package io.github.mangi.nexo.data.repository

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal class LocalModelCatalogDisk(private val index: File, private val json: Json) {
    fun read(): LocalModelCatalog {
        val text = try {
            Files.newBufferedReader(index.toPath(), Charsets.UTF_8).use { it.readText() }
        } catch (_: NoSuchFileException) {
            return LocalModelCatalog()
        } catch (failure: IOException) {
            throw LocalModelException("无法读取本地模型索引，原文件已保留", cause = failure)
        }
        val catalog = try {
            json.decodeFromString<LocalModelCatalog>(text)
        } catch (failure: IllegalArgumentException) {
            throw LocalModelException("本地模型索引格式无效，原文件已保留", cause = failure)
        }
        if (catalog.version !in 1..2) throw LocalModelException("不支持此版本的本地模型索引，原文件已保留")
        return catalog
    }

    // The repository also holds a process-local monitor, since JVM file locks cannot overlap.
    fun <T> exclusiveWrite(action: () -> T): T = try {
        val lock = index.resolveSibling("${index.name}.lock")
        FileChannel.open(lock.toPath(), CREATE, WRITE).use { channel ->
            channel.lock().use { action() }
        }
    } catch (failure: IOException) {
        if (failure is LocalModelException) throw failure
        throw LocalModelException("无法更新本地模型索引", cause = failure)
    }

    fun write(catalog: LocalModelCatalog) {
        val target = index.toPath()
        try {
            val staged = Files.createTempFile(target.parent, "${index.name}.", ".new")
            try {
                val bytes = json.encodeToString(catalog).toByteArray(Charsets.UTF_8)
                FileOutputStream(staged.toFile()).use { stream ->
                    stream.write(bytes)
                    stream.fd.sync()
                }
                Files.move(staged, target, ATOMIC_MOVE, REPLACE_EXISTING)
            } finally {
                // A failed cleanup must not mask the write failure or trigger a non-atomic rewrite.
                try { Files.deleteIfExists(staged) } catch (_: IOException) { }
            }
        } catch (failure: IOException) {
            throw LocalModelException("无法保存本地模型索引，原索引已保留", cause = failure)
        }
    }
}
