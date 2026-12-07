package io.github.mangi.nexo.agent.terminal

import android.content.Context
import io.github.mangi.nexo.agent.control.*
import org.json.JSONObject

internal data class LinuxExecutionLimits(val cpuSeconds: Int = 300, val memoryMb: Int = 4096, val maxShells: Int = 4) {
    init { require(cpuSeconds in 1..3600 && memoryMb in 256..16384 && maxShells in 1..8) }
    /**
     * Per-process CPU limit is inherited by descendants. Virtual address space (ulimit -v) is
     * deliberately not capped on 64-bit ARM64 guests because OpenJDK, V8 (Node.js), Rust LLVM, and
     * Chromium reserve multi-gigabyte virtual mappings while using modest physical RSS.
     */
    fun command(command: String?, forDaemon: Boolean = false): String {
        if (forDaemon) return command ?: "exec /bin/sh"
        return "ulimit -t $cpuSeconds || exit 125; " +
            if (command == null) "exec /bin/sh" else command
    }
    fun json() = JSONObject().put("cpu_seconds", cpuSeconds).put("memory_mb", memoryMb).put("max_shells", maxShells)
}

internal object LinuxExecutionSettings {
    private const val PREFS = "nexo_linux_resources"
    fun read(context: Context): LinuxExecutionLimits {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return LinuxExecutionLimits(prefs.getInt("cpu_seconds", 300).coerceIn(1, 3600), prefs.getInt("memory_mb", 4096).coerceIn(256, 16384),
            prefs.getInt("max_shells", 4).coerceIn(1, 8))
    }
    fun save(context: Context, value: JSONObject) {
        val limits = LinuxExecutionLimits(value.getInt("cpu_seconds"), value.getInt("memory_mb"), value.getInt("max_shells"))
        check(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("cpu_seconds", limits.cpuSeconds)
            .putInt("memory_mb", limits.memoryMb).putInt("max_shells", limits.maxShells).commit()) { "Linux 资源设置未保存" }
    }
    fun memoryPressure(context: Context): Boolean {
        val info = android.app.ActivityManager.MemoryInfo()
        context.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(info)
        return info.totalMem > 0 && (info.lowMemory || info.availMem < maxOf(info.threshold, 256L * 1024 * 1024))
    }
}

internal object LinuxResourceControlProvider : NexoControlProvider {
    override val providerId = "linux-resources"
    override fun capabilities() = listOf(NexoControlRegistration(NexoControlCapabilityInfo("settings.linux.resources", "Linux 资源限制", "工具与设备",
        "配置 Agent Linux 的单进程 CPU 上限、内存策略阈值与每个执行器的活动 Shell 上限", NexoControlDanger.WRITE,
        JSONObject().put("type", "object").put("properties", JSONObject()
            .put("cpu_seconds", number(1, 3600)).put("memory_mb", number(256, 16384)).put("max_shells", number(1, 8)))
            .put("required", org.json.JSONArray(listOf("cpu_seconds", "memory_mb", "max_shells"))).put("additionalProperties", false), true),
        read = { LinuxExecutionSettings.read(it).json() }, snapshot = { context, _ -> LinuxExecutionSettings.read(context).json() },
        rollback = { context, before -> LinuxExecutionSettings.save(context, before); JSONObject() },
        execute = { context, parameters -> LinuxExecutionSettings.save(context, parameters); JSONObject() }))
    private fun number(minimum: Int, maximum: Int) = JSONObject().put("type", "integer").put("minimum", minimum).put("maximum", maximum)
}
