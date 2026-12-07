package io.github.mangi.nexo.agent.browser

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserDevToolsCollectorTest {
    @Test
    fun consoleRingBufferEvictsOldestAndTracksErrorCountAccurately() {
        val collector = BrowserDevToolsCollector(maxConsoleEntries = 4, maxNetworkEntries = 4)
        collector.recordConsole("ERROR", "first error", "https://app.test/a.js", 10)
        collector.recordConsole("WARN", "a warning", "https://app.test/a.js", 11)
        collector.recordConsole("INFO", "an info", "https://app.test/a.js", 12)
        collector.recordConsole("ERROR", "second error", "https://app.test/a.js", 13)
        assertEquals(4, collector.snapshotConsole().size)
        assertEquals(2, collector.consoleErrorCount)

        // Evicts "first error", reducing consoleErrorCount from 2 to 1.
        collector.recordConsole("LOG", "normal log", "https://app.test/a.js", 14)
        assertEquals(4, collector.snapshotConsole().size)
        assertEquals(1, collector.consoleErrorCount)
        assertEquals("a warning", collector.snapshotConsole().first().message)
        assertEquals(listOf("second error"), collector.snapshotConsole(errorsOnly = true).map { it.message })
    }

    @Test
    fun defaultRingBufferCapsAt200EntriesForConsoleAndNetwork() {
        val collector = BrowserDevToolsCollector()
        repeat(240) { i ->
            collector.recordConsole(if (i % 2 == 0) "LOG" else "ERROR", "msg-$i", "app.js", i)
            collector.recordNetwork(
                method = "GET",
                url = "http://127.0.0.1:3000/api/$i",
                resourceType = "fetch",
                isMainFrame = false,
                status = if (i % 5 == 0) 500 else 200,
                ok = i % 5 != 0,
            )
        }
        assertEquals(BrowserDevToolsCollector.MAX_ENTRIES, collector.snapshotConsole().size)
        assertEquals(100, collector.consoleErrorCount)
        assertEquals("msg-40", collector.snapshotConsole().first().message)
        assertEquals("msg-239", collector.snapshotConsole().last().message)

        assertEquals(BrowserDevToolsCollector.MAX_ENTRIES, collector.snapshotNetwork().size)
        assertEquals(40, collector.networkErrorCount)
        assertEquals("http://127.0.0.1:3000/api/40", collector.snapshotNetwork().first().url)
    }

    @Test
    fun drainJsEventsMergesAndDeduplicatesConsoleAndNetworkPayloads() {
        val collector = BrowserDevToolsCollector()
        val payload = JSONObject()
            .put(
                "console",
                JSONArray()
                    .put(JSONObject().put("seq", 1).put("kind", "onerror").put("level", "ERROR").put("message", "TypeError: x is null").put("source", "https://example.test/bundle.js").put("line", 42).put("ts", 1000L))
                    .put(JSONObject().put("seq", 2).put("kind", "unhandledrejection").put("level", "ERROR").put("message", "Unhandled rejection: boom").put("source", "https://example.test/").put("line", 0).put("ts", 1001L)),
            )
            .put(
                "network",
                JSONArray()
                    .put(JSONObject().put("seq", 3).put("method", "post").put("url", "http://127.0.0.1:8080/api/login").put("resourceType", "fetch").put("status", 401).put("ok", false).put("errorCode", "HTTP_401").put("durationMs", 35).put("initiator", "fetch").put("ts", 1002L))
                    .put(JSONObject().put("seq", 4).put("method", "GET").put("url", "http://127.0.0.1:8080/api/ok").put("resourceType", "xhr").put("status", 200).put("ok", true).put("durationMs", 12).put("initiator", "xhr").put("ts", 1003L)),
            )

        assertEquals(4, collector.drainJsEvents(payload.toString()))
        // Second identical drain must merge 0 duplicate events.
        assertEquals(0, collector.drainJsEvents(payload.toString()))
        assertEquals(2, collector.consoleErrorCount)
        assertEquals(1, collector.networkErrorCount)

        val console = collector.snapshotConsole()
        assertEquals(listOf("onerror", "unhandledrejection"), console.map { it.kind })
        assertEquals("bundle.js", console.first().source)

        val failedNet = collector.snapshotNetwork(errorsOnly = true)
        assertEquals(1, failedNet.size)
        assertEquals("POST", failedNet.first().method)
        assertEquals(401, failedNet.first().status)
        assertEquals("HTTP_401", failedNet.first().errorCode)
        assertFalse(failedNet.first().ok)
    }

    @Test
    fun webViewErrorHelpersRecordBothNetworkAndConsoleAndStripCredentials() {
        val collector = BrowserDevToolsCollector()
        collector.recordWebViewHttpError("GET", "https://user:pass@api.example.test/data", false, 503)
        collector.recordWebViewResourceError("GET", "http://localhost:5173/missing.js", false, -6, "ERR_CONNECTION_REFUSED")

        assertEquals(2, collector.consoleErrorCount)
        assertEquals(2, collector.networkErrorCount)
        val urls = collector.snapshotNetwork().map { it.url }
        assertTrue(urls.none { it.contains("user:pass") })
        assertTrue(urls.first().startsWith("https://api.example.test/data"))

        collector.clear()
        assertEquals(0, collector.consoleErrorCount)
        assertEquals(0, collector.networkErrorCount)
        assertTrue(collector.snapshotConsole().isEmpty())
        assertTrue(collector.snapshotNetwork().isEmpty())
    }
}
