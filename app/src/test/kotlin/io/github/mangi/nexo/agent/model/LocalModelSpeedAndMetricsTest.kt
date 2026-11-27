package io.github.mangi.nexo.agent.model

import io.github.mangi.nexo.agent.memory.AgentMemoryContext
import io.github.mangi.nexo.agent.prompt.ResolvedPromptInjection
import io.github.mangi.nexo.agent.skill.SkillContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalModelSpeedAndMetricsTest {
    @Test
    fun pureChatLocalPromptIsUltraCompact() {
        val config = AgentModelClient.ModelConfig(
            providerId = "nexo-local-model-runtime-gguf",
            providerName = "Gemma Local",
            baseUrl = "local://",
            apiKey = "",
            model = "gemma-3-1b",
            systemPrompt = "",
            supportsTools = false,
        )
        val initial = AgentPromptBuilder.buildInitialMessages(
            config = config,
            prompt = "你好",
            images = emptyList(),
            history = emptyList(),
            skillContext = SkillContext.EMPTY,
            memoryContext = AgentMemoryContext.DISABLED,
            roleplayContext = null,
            promptInjection = ResolvedPromptInjection(),
        )
        assertEquals(1, initial.systemCount)
        val systemContent = initial.messages.getJSONObject(0).getString("content")
        assertTrue("Expected compact prompt <= 80 chars, was ${systemContent.length}", systemContent.length <= 80)
    }

    @Test
    fun thinkingStreamSplitterHandlesPartialTagsAcrossChunks() {
        val reasoning = StringBuilder()
        val answer = StringBuilder()
        val splitter = LocalThinkingStreamSplitter { kind, delta ->
            when (kind) {
                AssistantBlockKind.THINKING -> reasoning.append(delta)
                else -> answer.append(delta)
            }
        }
        splitter.accept("你好 <thi")
        splitter.accept("nk>推理中")
        splitter.accept("…</think>正式回答！")
        splitter.finish()

        assertEquals("推理中…", reasoning.toString())
        assertEquals("你好 正式回答！", answer.toString())
    }

    @Test
    fun metricsEstimatorComputesTokensAndDecodeRateCleanly() {
        val estimated = LocalRuntimeMetricsEstimator.estimateTokens("量子计算利用量子比特的叠加态加速特定问题求解。")
        assertTrue("Estimated token count should be positive, was $estimated", estimated in 8..30)
        val rate = LocalRuntimeMetricsEstimator.computeRate(tokens = 60, durationMs = 2_000L)
        assertEquals(30.0, rate ?: 0.0, 0.01)
    }
}
