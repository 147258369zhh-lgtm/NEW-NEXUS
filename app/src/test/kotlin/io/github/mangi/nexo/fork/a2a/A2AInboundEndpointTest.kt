package io.github.mangi.nexo.fork.a2a

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class A2AInboundEndpointTest {
    @Test fun bothTransportsAdvertiseOnlyExplicitHttpsAndBindLoopback() {
        val direct = A2AInboundSnapshot(enabled = true, port = 8080, lanAddress = "192.168.1.8",
            advertisedEndpointUrl = null, token = "", lastError = null)
        val mesh = direct.copy(transportMode = A2ATransportMode.TAILSCALE)
        assertNull(direct.endpointUrl)
        assertNull(mesh.copy(tailscaleAddress = "100.64.0.8").endpointUrl)
        assertNull(mesh.endpointUrl)
        assertNull(mesh.copy(advertisedEndpointUrl = "http://100.64.0.8:8080/a2a").endpointUrl)
        assertEquals("127.0.0.1", direct.bindAddress)
        assertEquals("127.0.0.1", mesh.bindAddress)
        assertEquals("https://home.example/a2a", mesh.copy(advertisedEndpointUrl = "https://home.example/a2a").endpointUrl)
    }
}
