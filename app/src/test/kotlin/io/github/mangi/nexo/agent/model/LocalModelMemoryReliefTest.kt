package io.github.mangi.nexo.agent.model

import android.content.ComponentCallbacks2
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LocalModelMemoryReliefTest {
    @Test fun releasingSpeechFirstKeepsTheTextModelWhenPressureHasCleared() = runBlocking {
        var low = true
        val order = mutableListOf<String>()
        val owner = LocalModelMemoryRelief({ level ->
            assertEquals(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, level)
            order += "speech"; low = false
        }, { order += "measure"; low }, { fail("Text must be preserved after speech release") })
        owner.relieve(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        assertEquals(listOf("speech", "measure"), order)
    }

    @Test fun criticalPressureReleasesTextLastOnlyIfMemoryIsStillLow() = runBlocking {
        val order = mutableListOf<String>()
        val owner = LocalModelMemoryRelief({ order += "speech" }, { order += "measure"; true }, { critical ->
            assertTrue(critical); order += "text"
        })
        owner.relieve(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertEquals(listOf("speech", "measure", "text"), order)
    }

    @Test fun lowerPriorityReleaseFailureCannotFallThroughToEvictThePrimaryModel() = runBlocking {
        val owner = LocalModelMemoryRelief({ error("fixture") }, { true }, { fail("Failed speech release must not evict primary") })
        assertTrue(runCatching { owner.relieve(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) }.isFailure)
    }

    @Test fun android14BackgroundTrimEvictsIdleTextEvenWhenLowMemoryBooleanIsFalse() = runBlocking {
        val order = mutableListOf<String>()
        var criticalSeen: Boolean? = null
        val owner = LocalModelMemoryRelief(
            releaseSpeech = { level ->
                assertEquals(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND, level)
                order += "speech"
            },
            stillLowMemory = { order += "measure"; false },
            releaseText = { critical -> criticalSeen = critical; order += "text" },
        )
        owner.relieve(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        assertEquals(listOf("speech", "measure", "text"), order)
        assertEquals(false, criticalSeen)
    }

    @Test fun uiHiddenTrimChecksRemainingPressureBeforeEvictingText() = runBlocking {
        var low = false
        val events = mutableListOf<String>()
        val owner = LocalModelMemoryRelief(
            releaseSpeech = { events += "speech:$it" },
            stillLowMemory = { events += "measure"; low },
            releaseText = { events += "text:$it" },
        )
        owner.relieve(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertEquals(listOf("speech:${ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN}", "measure"), events)

        events.clear()
        low = true
        owner.relieve(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertEquals(listOf("speech:${ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN}", "measure", "text:false"), events)
    }

    @Test fun largeRamLowMemoryRatioAndVoiceTrimMappingWorkForAndroid14To17Devices() {
        val gib = 1024L * 1024L * 1024L
        // 16GB device with 1.5 GiB available (<12% ratio) must be detected as low memory even when lowMemory == false.
        assertTrue(NexoLocalEngines.isLowMemoryInfo(lowMemory = false, availMem = 1_500L * 1024L * 1024L, totalMem = 16L * gib))
        assertFalse(NexoLocalEngines.isLowMemoryInfo(lowMemory = false, availMem = 4L * gib, totalMem = 16L * gib))
        assertFalse(NexoLocalEngines.isLowMemoryInfo(lowMemory = false, availMem = 0L, totalMem = 0L))

        assertEquals(
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW,
            NexoLocalEngines.mapVoiceReliefTrimLevel(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND, includeExclusive = false),
        )
        assertEquals(
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW,
            NexoLocalEngines.mapVoiceReliefTrimLevel(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, includeExclusive = false),
        )
        assertEquals(
            ComponentCallbacks2.TRIM_MEMORY_COMPLETE,
            NexoLocalEngines.mapVoiceReliefTrimLevel(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND, includeExclusive = true),
        )
    }
}
