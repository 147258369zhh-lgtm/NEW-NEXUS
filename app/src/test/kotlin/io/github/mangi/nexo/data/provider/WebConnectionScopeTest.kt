package io.github.mangi.nexo.data.provider

import io.github.mangi.nexo.data.model.CustomWebFetchConfig
import io.github.mangi.nexo.data.model.CustomWebSearchConfig
import io.github.mangi.nexo.data.model.WebToolsSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebConnectionScopeTest {
    @Test fun shareOnlySameFixedHttpsOriginAndBearerMode() {
        val settings = WebToolsSettings(
            customSearch = CustomWebSearchConfig(url = "https://example.com/search?q={{query}}"),
            customFetch = CustomWebFetchConfig(url = "https://example.com/read?url={{url}}"),
        )
        assertEquals("https://example.com/", webSearchReadSharedOrigin(settings))
        for (target in listOf("https://other.example/read", "http://example.com/read", "https://example.com:444/read",
                "https://{{url}}/read", "https://example.com@other.example/read", "https://example.com\\@other.example/read")) {
            assertNull(target, webSearchReadSharedOrigin(settings.copy(customFetch = settings.customFetch.copy(url = target))))
        }
        assertNull(webSearchReadSharedOrigin(settings.copy(customFetch = settings.customFetch.copy(headersText = "Authorization: separate"))))
    }
}
