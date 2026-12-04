package io.github.mangi.nexo.fork.a2a

import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.InetAddress

class A2AUrlPolicyTest {
    @Test
    fun `manual private http endpoint is allowed only for its exact host`() {
        val policy = a2aPeerPolicyForManualEndpoint("http://192.168.1.20:43121/a2a")
        assertEquals("http://192.168.1.20:43121/a2a", policy.validateUrl("http://192.168.1.20:43121/a2a").toString())
        assertThrows(A2AProtocolException::class.java) {
            policy.validateUrl("http://192.168.1.21:43121/a2a")
        }
        assertThrows(A2AProtocolException::class.java) {
            a2aPeerPolicyForManualEndpoint("http://agents.example.com/a2a")
        }
        assertThrows(A2AProtocolException::class.java) {
            a2aPeerPolicyForManualEndpoint("http://169.254.169.254/latest/meta-data")
        }
    }

    @Test
    fun `requires https and exact or wildcard allowlist match`() {
        val policy = A2APeerPolicy(setOf("agents.example.com", "*.trusted.example"))
        assertEquals(
            "https://agents.example.com/rpc",
            policy.validateUrl("https://agents.example.com/rpc").toString(),
        )
        assertEquals(
            "api.trusted.example",
            policy.validateUrl("https://api.trusted.example/rpc").host,
        )
        assertThrows(A2AProtocolException::class.java) {
            policy.validateUrl("http://agents.example.com/rpc")
        }
        assertThrows(A2AProtocolException::class.java) {
            policy.validateUrl("https://evil.example/rpc")
        }
        assertThrows(A2AProtocolException::class.java) {
            policy.validateUrl("https://user:pass@agents.example.com/rpc")
        }
    }

    @Test
    fun `dns validation rejects private and metadata addresses`() {
        val policy = A2APeerPolicy(setOf("agents.example.com"))
        val dns = policy.secureDns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                listOf(InetAddress.getByName("169.254.169.254"))
        })
        assertThrows(A2AProtocolException::class.java) { dns.lookup("agents.example.com") }
    }

    @Test
    fun `dns validation accepts public address and never resolves off-list host`() {
        val policy = A2APeerPolicy(setOf("agents.example.com"))
        val delegate = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                listOf(InetAddress.getByName("8.8.8.8"))
        }
        val dns = policy.secureDns(delegate)
        assertEquals("8.8.8.8", dns.lookup("agents.example.com").single().hostAddress)
        assertThrows(A2AProtocolException::class.java) { dns.lookup("evil.example") }
    }

    @Test
    fun `A2A transport accepts only the approved origin and numeric loopback HTTP`() {
        val url = "https://agents.example.com:8443/card"
        val policy = a2aPeerPolicyForManualEndpoint(url)
        assertEquals("/rpc", policy.validateA2AUrl("https://agents.example.com:8443/rpc").encodedPath)
        listOf("http://agents.example.com:8443/rpc", "https://agents.example.com/rpc", "https://other.example.com:8443/rpc").forEach {
            assertThrows(A2AProtocolException::class.java) { policy.validateA2AUrl(it) }
        }
        listOf("http://192.168.1.20/rpc", "http://100.88.20.10/rpc", "http://localhost/rpc", "http://127.0.0.2/rpc").forEach {
            assertThrows(A2AProtocolException::class.java) { a2aPeerPolicyForManualEndpoint(it).validateA2AUrl(it) }
        }
        listOf("http://127.0.0.1:43121/rpc", "http://[::1]:43121/rpc").forEach {
            assertEquals(43121, a2aPeerPolicyForManualEndpoint(it).validateA2AUrl(it).port)
        }
    }

    @Test
    fun `A2A transport keeps DNS answers inside the approved address scope`() {
        fun lookup(host: String, vararg answers: String) = a2aPeerPolicyForManualEndpoint("https://$host/rpc")
            .a2aDns(object : Dns {
                override fun lookup(hostname: String) = answers.map { InetAddress.getByName(it) }
            }).lookup(host).map { it.hostAddress }

        assertEquals(listOf("8.8.8.8"), lookup("agents.example.com", "8.8.8.8"))
        assertEquals(listOf("192.168.1.20"), lookup("agents.local", "192.168.1.20"))
        assertEquals(listOf("100.88.20.10"), lookup("node.example.ts.net", "100.88.20.10"))
        assertThrows(A2AProtocolException::class.java) { lookup("agents.example.com", "8.8.8.8", "192.168.1.20") }
        assertThrows(A2AProtocolException::class.java) { lookup("agents.local", "169.254.169.254") }
        assertThrows(A2AProtocolException::class.java) { lookup("node.example.ts.net", "8.8.8.8") }
        val metadata = "https://169.254.169.254/rpc"
        assertThrows(A2AProtocolException::class.java) { a2aPeerPolicyForManualEndpoint(metadata).validateA2AUrl(metadata) }
    }

    @Test
    fun `remote card cannot change port or scheme and explicit port stays on the paired host`() {
        val card = "https://agents.example.com/card"
        val alternate = "https://agents.example.com:8443/rpc"
        assertThrows(A2AProtocolException::class.java) { resolveAgentEndpoint(card, alternate, null) }
        assertEquals(alternate, resolveAgentEndpoint(card, "https://agents.example.com/rpc", alternate))
        assertThrows(A2AProtocolException::class.java) { resolveAgentEndpoint(card, alternate, "https://other.example.com/rpc") }
        assertThrows(A2AProtocolException::class.java) { resolveAgentEndpoint(card, "http://agents.example.com/rpc", null) }
    }
}
