package io.github.mangi.nexo.fork.a2a

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class A2AInboundEndpointTest {
    @Test fun lanDirectBindsAllInterfacesAndAutoAdvertisesWhileTailscaleBindsLoopback() {
        val direct = A2AInboundSnapshot(
            enabled = true,
            port = 8080,
            lanAddress = "192.168.1.8",
            advertisedEndpointUrl = null,
            token = "",
            lastError = null,
        )
        val mesh = direct.copy(transportMode = A2ATransportMode.TAILSCALE)

        assertEquals("0.0.0.0", direct.bindAddress)
        assertEquals("http://192.168.1.8:8080/a2a", direct.endpointUrl)
        assertEquals("http://192.168.1.8:8080/.well-known/agent-card.json", direct.agentCardUrl)

        assertEquals("127.0.0.1", mesh.bindAddress)
        assertNull(mesh.endpointUrl)
        assertEquals("http://100.64.0.8:8080/a2a", mesh.copy(tailscaleAddress = "100.64.0.8").endpointUrl)
        assertEquals(
            "http://100.64.0.8:8080/a2a",
            mesh.copy(advertisedEndpointUrl = "http://100.64.0.8:8080/a2a").endpointUrl,
        )
        assertEquals(
            "https://home.example/a2a",
            mesh.copy(advertisedEndpointUrl = "https://home.example/a2a").endpointUrl,
        )

        assertTrue(A2AInboundConfigStore.isValidAdvertisedEndpoint("http://192.168.1.8:43121/a2a"))
        assertTrue(A2AInboundConfigStore.isValidAdvertisedEndpoint("http://100.64.0.8:43121/a2a"))
        assertTrue(A2AInboundConfigStore.isValidAdvertisedEndpoint("http://phone.tailnet.ts.net:43121/a2a"))
        assertFalse(A2AInboundConfigStore.isValidAdvertisedEndpoint("http://home.example/a2a"))
        assertFalse(A2AInboundConfigStore.isValidAdvertisedEndpoint("http://169.254.169.254:43121/a2a"))
    }
}
