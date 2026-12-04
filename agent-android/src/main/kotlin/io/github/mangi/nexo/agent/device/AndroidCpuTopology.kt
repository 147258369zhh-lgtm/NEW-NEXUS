package io.github.mangi.nexo.agent.device

import android.os.Build
import java.io.File

/**
 * Inspects Android big.LITTLE / Tri-cluster CPU topology so local inference engines pin worker
 * threads to prime/performance cores and enable ARM KleidiAI kernels when supported.
 */
object AndroidCpuTopology {
    private val coreMaxFreqKhz: List<Pair<Int, Long>> by lazy { readCoreFrequencies() }

    private val cpuFeatures: Set<String> by lazy {
        runCatching {
            val file = File("/proc/cpuinfo")
            if (!file.isFile) return@runCatching emptySet()
            file.useLines { lines ->
                lines.firstOrNull { it.startsWith("Features") }
                    ?.substringAfter(':')
                    ?.trim()
                    ?.split(' ', '\t')
                    ?.filter(String::isNotEmpty)
                    ?.toSet()
                    ?: emptySet()
            }
        }.getOrDefault(emptySet())
    }

    /** Returns indices of non-efficiency cores sorted fastest-first; empty on non-Linux hosts. */
    fun performanceCoreIds(): IntArray {
        return performanceCoreIds(coreMaxFreqKhz)
    }

    internal fun performanceCoreIds(entries: List<Pair<Int, Long>>): IntArray {
        if (entries.size < 4) return IntArray(0)
        val minFreq = entries.minOf { it.second }
        val maxFreq = entries.maxOf { it.second }
        if (maxFreq <= minFreq) return IntArray(0)
        val perf = entries.filter { it.second > minFreq }
            .sortedByDescending { it.second }
            .map { it.first }
        return if (perf.isNotEmpty() && perf.size < entries.size) {
            perf.toIntArray()
        } else {
            entries.sortedByDescending { it.second }
                .take((entries.size / 2).coerceIn(2, 6))
                .map { it.first }
                .toIntArray()
        }
    }

    fun recommendedInferenceThreads(): Int = recommendedInferenceThreads(coreMaxFreqKhz)

    internal fun recommendedInferenceThreads(entries: List<Pair<Int, Long>>): Int {
        val perf = performanceCoreIds(entries)
        return if (perf.isNotEmpty()) perf.size.coerceIn(2, 6) else 4
    }

    fun supportsKleidiAi(): Boolean {
        if ("i8mm" in cpuFeatures || "asimddp" in cpuFeatures || "bf16" in cpuFeatures) return true
        return Build.SUPPORTED_64_BIT_ABIS.any { it.equals("arm64-v8a", ignoreCase = true) } &&
            File("/sys/devices/system/cpu/cpu0").isDirectory
    }

    private fun readCoreFrequencies(): List<Pair<Int, Long>> = runCatching {
        val root = File("/sys/devices/system/cpu")
        if (!root.isDirectory) return@runCatching emptyList()
        val result = mutableListOf<Pair<Int, Long>>()
        for (cpuId in 0..31) {
            val freqFile = File(root, "cpu$cpuId/cpufreq/cpuinfo_max_freq")
            if (!freqFile.isFile) {
                if (cpuId >= 8) break else continue
            }
            val khz = freqFile.readText().trim().toLongOrNull() ?: continue
            if (khz > 0L) result += cpuId to khz
        }
        result
    }.getOrDefault(emptyList())
}
