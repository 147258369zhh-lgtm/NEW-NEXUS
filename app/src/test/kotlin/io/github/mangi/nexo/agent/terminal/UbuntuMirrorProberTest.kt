package io.github.mangi.nexo.agent.terminal

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UbuntuMirrorProberTest {

    @Test
    fun parallelLatencySelectionRanksFastestReachableMirrorFirst() = runBlocking {
        val ranked = UbuntuMirrorProber.rankMirrors(
            candidates = UbuntuMirrorProber.BUILTIN_MIRRORS,
            abis = listOf("arm64-v8a"),
            probeTimeoutMs = 1_500L,
        ) { mirror, url ->
            assertTrue("arm64 should probe ubuntu-ports: $url", url.contains("/ubuntu-ports/dists/noble/InRelease"))
            val latency = when (mirror.id) {
                "tuna" -> 120L
                "ustc" -> 35L
                "aliyun" -> 80L
                "bfsu" -> 200L
                "official" -> 350L
                else -> 500L
            }
            UbuntuMirrorProbeResult(mirror = mirror, reachable = true, latencyMs = latency, statusCode = 200)
        }

        assertEquals(listOf("ustc", "aliyun", "tuna", "bfsu", "official"), ranked.map { it.id })
    }

    @Test
    fun timedOutAndUnreachableMirrorsFallBackToReachableAndOfficial() = runBlocking {
        val ranked = UbuntuMirrorProber.rankMirrors(
            candidates = UbuntuMirrorProber.BUILTIN_MIRRORS,
            abis = listOf("arm64-v8a"),
            probeTimeoutMs = 120L,
        ) { mirror, _ ->
            when (mirror.id) {
                "tuna" -> {
                    delay(500L) // times out
                    UbuntuMirrorProbeResult(mirror, reachable = true, latencyMs = 500L, statusCode = 200)
                }
                "ustc" -> UbuntuMirrorProbeResult(mirror, reachable = false, latencyMs = Long.MAX_VALUE, statusCode = 503)
                "aliyun" -> UbuntuMirrorProbeResult(mirror, reachable = true, latencyMs = 45L, statusCode = 200)
                "bfsu" -> UbuntuMirrorProbeResult(mirror, reachable = false, latencyMs = Long.MAX_VALUE)
                "official" -> UbuntuMirrorProbeResult(mirror, reachable = true, latencyMs = 180L, statusCode = 200)
                else -> UbuntuMirrorProbeResult(mirror, reachable = false, latencyMs = Long.MAX_VALUE)
            }
        }

        assertEquals(listOf("aliyun", "official", "tuna", "ustc", "bfsu"), ranked.map { it.id })
    }

    @Test
    fun x86AbiProbesMainUbuntuArchiveWhileArm64ProbesUbuntuPorts() {
        val tuna = UbuntuMirrorProber.BUILTIN_MIRRORS.first { it.id == "tuna" }
        assertEquals(
            "https://mirrors.tuna.tsinghua.edu.cn/ubuntu-ports/dists/noble/InRelease",
            UbuntuMirrorProber.probeUrlFor(tuna, listOf("arm64-v8a")),
        )
        assertEquals(
            "https://mirrors.tuna.tsinghua.edu.cn/ubuntu/dists/noble/InRelease",
            UbuntuMirrorProber.probeUrlFor(tuna, listOf("x86_64")),
        )
    }
}
