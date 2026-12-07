package io.github.mangi.nexo.agent.network

import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NexoNetworkProxyProviderTest {

    @Before
    fun setUp() {
        NexoNetworkProxyProvider.resetForTesting()
    }

    @After
    fun tearDown() {
        NexoNetworkProxyProvider.resetForTesting()
    }

    @Test
    fun isTailnetHostMatchesCgnatIpv4TailscaleIpv6AndMagicDns() {
        assertTrue(NexoNetworkProxyProvider.isTailnetHost("100.64.0.1"))
        assertTrue(NexoNetworkProxyProvider.isTailnetHost("100.127.255.254"))
        assertFalse(NexoNetworkProxyProvider.isTailnetHost("100.63.255.255"))
        assertFalse(NexoNetworkProxyProvider.isTailnetHost("100.128.0.1"))

        assertTrue(NexoNetworkProxyProvider.isTailnetHost("fd7a:115c:a1e0::1"))
        assertTrue(NexoNetworkProxyProvider.isTailnetHost("[fd7a:115c:a1e0::ab12]"))
        assertFalse(NexoNetworkProxyProvider.isTailnetHost("fd7a:115c:a1e1::1"))

        assertTrue(NexoNetworkProxyProvider.isTailnetHost("home-pc.tail9a8b.ts.net"))
        assertTrue(NexoNetworkProxyProvider.isTailnetHost("HOME-PC.TAIL9A8B.TS.NET."))
        assertFalse(NexoNetworkProxyProvider.isTailnetHost("ts.net"))
        assertFalse(NexoNetworkProxyProvider.isTailnetHost("example.com"))
        assertFalse(NexoNetworkProxyProvider.isTailnetHost("127.0.0.1"))
    }

    @Test
    fun inactiveTailscaleReturnsNoProxyAndNullProxies() {
        assertFalse(NexoNetworkProxyProvider.isTailscaleActive())
        assertNull(NexoNetworkProxyProvider.socksProxy())
        assertNull(NexoNetworkProxyProvider.httpProxy())
        assertNull(NexoNetworkProxyProvider.currentTailnetIp())
        assertNull(NexoNetworkProxyProvider.currentMagicDnsName())
        assertEquals(Proxy.NO_PROXY, NexoNetworkProxyProvider.proxyForHost("100.64.0.10"))
        assertEquals(Proxy.NO_PROXY, NexoNetworkProxyProvider.proxyForHost("home-pc.tail123.ts.net"))
        assertFalse(NexoNetworkProxyProvider.shouldBypassLocalDns("100.64.0.10"))
    }

    @Test
    fun splitTunnelRoutesOnlyTailnetHostsAndBypassesLoopback() {
        NexoNetworkProxyProvider.updateRuntimeState(
            active = true,
            socksPort = 10550,
            httpPort = 10551,
            tailnetIp = "100.64.0.42",
            magicDnsName = "nexo-android.tail123.ts.net.",
        )
        NexoNetworkProxyProvider.updateRoutingPolicy(
            routeAllTraffic = false,
            routeModels = true,
            routeBrowser = true,
            routeConnectors = true,
            routeRemoteDev = true,
        )

        assertTrue(NexoNetworkProxyProvider.isTailscaleActive())
        assertEquals("100.64.0.42", NexoNetworkProxyProvider.currentTailnetIp())
        assertEquals("nexo-android.tail123.ts.net", NexoNetworkProxyProvider.currentMagicDnsName())

        val socks = NexoNetworkProxyProvider.socksProxy()
        assertNotNull(socks)
        assertEquals(Proxy.Type.SOCKS, socks!!.type())
        assertEquals(10550, (socks.address() as InetSocketAddress).port)

        val http = NexoNetworkProxyProvider.httpProxy()
        assertNotNull(http)
        assertEquals(Proxy.Type.HTTP, http!!.type())
        assertEquals(10551, (http.address() as InetSocketAddress).port)

        assertEquals(http, NexoNetworkProxyProvider.proxyForHost("100.64.0.10"))
        assertEquals(http, NexoNetworkProxyProvider.proxyForHost("ollama.tail123.ts.net"))
        assertEquals(Proxy.NO_PROXY, NexoNetworkProxyProvider.proxyForHost("api.openai.com"))
        assertEquals(Proxy.NO_PROXY, NexoNetworkProxyProvider.proxyForHost("127.0.0.1"))
        assertEquals(Proxy.NO_PROXY, NexoNetworkProxyProvider.proxyForHost("localhost"))
        assertEquals(Proxy.NO_PROXY, NexoNetworkProxyProvider.proxyForHost("app.miniapp.nexo.local"))
        assertTrue(NexoNetworkProxyProvider.shouldBypassLocalDns("ollama.tail123.ts.net"))
        assertTrue(NexoNetworkProxyProvider.shouldAllowTailnetCleartextHttp("100.64.0.10"))
    }

    @Test
    fun routeAllTrafficProtectsPublicHostsWithoutExitNodeAndRoutesWithExitNode() {
        NexoNetworkProxyProvider.updateRuntimeState(
            active = true,
            socksPort = 10550,
            httpPort = 10551,
            tailnetIp = "100.64.0.42",
            magicDnsName = "nexo-android.tail123.ts.net",
            exitNodeActive = false,
        )
        NexoNetworkProxyProvider.updateRoutingPolicy(
            routeAllTraffic = true,
            routeModels = true,
            routeBrowser = true,
            routeConnectors = true,
            routeRemoteDev = true,
        )

        // Without an Exit Node, public cloud model APIs must stay direct (NO_PROXY) to avoid 502 failures,
        // while private LAN subnets and tailnet hosts still route through Tailscale.
        assertEquals(Proxy.NO_PROXY, NexoNetworkProxyProvider.proxyForHost("api.deepseek.com", TailscaleTrafficScope.MODELS))
        assertEquals(Proxy.Type.HTTP, NexoNetworkProxyProvider.proxyForHost("192.168.1.50", TailscaleTrafficScope.MODELS).type())
        assertEquals(Proxy.Type.HTTP, NexoNetworkProxyProvider.proxyForHost("100.64.0.10", TailscaleTrafficScope.MODELS).type())

        // Once an Exit Node is online, routeAllTraffic routes public hosts through Tailscale while keeping direct fallback.
        NexoNetworkProxyProvider.updateRuntimeState(
            active = true,
            socksPort = 10550,
            httpPort = 10551,
            tailnetIp = "100.64.0.42",
            magicDnsName = "nexo-android.tail123.ts.net",
            exitNodeActive = true,
        )
        NexoNetworkProxyProvider.updateRoutingPolicy(
            routeAllTraffic = true,
            routeModels = false,
            routeBrowser = true,
            routeConnectors = true,
            routeRemoteDev = true,
        )

        val proxy = NexoNetworkProxyProvider.proxyForHost("example.com")
        assertEquals(Proxy.Type.HTTP, proxy.type())
        assertEquals(Proxy.NO_PROXY, NexoNetworkProxyProvider.proxyForHost("127.0.0.1"))
        assertEquals(Proxy.NO_PROXY, NexoNetworkProxyProvider.proxyForHost("foo.miniapp.nexo.local"))

        // Scope toggle disabled -> MODELS returns NO_PROXY even for tailnet hosts
        assertEquals(
            Proxy.NO_PROXY,
            NexoNetworkProxyProvider.proxyForHost("100.64.0.10", TailscaleTrafficScope.MODELS),
        )
        assertFalse(NexoNetworkProxyProvider.shouldAllowTailnetCleartextHttp("100.64.0.10", TailscaleTrafficScope.MODELS))

        // ProxySelector honors scope, keeps tailnet strict, and provides direct fallback for non-tailnet hosts
        val selector = NexoNetworkProxyProvider.proxySelector(TailscaleTrafficScope.CONNECTORS)
        assertEquals(listOf(proxy), selector.select(URI("https://mcp.tail123.ts.net/sse")))
        assertEquals(listOf(proxy, Proxy.NO_PROXY), selector.select(URI("https://example.com/v1")))
        assertEquals(listOf(Proxy.NO_PROXY), selector.select(URI("http://127.0.0.1:43121/health")))
    }

    @Test
    fun inboundForwardsRegisterUnregisterAndNotifyListeners() {
        val registered = mutableListOf<TailscaleInboundForwardSpec>()
        val removed = mutableListOf<String>()
        val listener = object : TailscaleInboundForwardListener {
            override fun onForwardRegistered(spec: TailscaleInboundForwardSpec) {
                registered += spec
            }

            override fun onForwardUnregistered(name: String) {
                removed += name
            }
        }
        NexoNetworkProxyProvider.addForwardListener(listener)

        NexoNetworkProxyProvider.registerInboundForward("a2a", 43121, 43121)
        NexoNetworkProxyProvider.registerInboundForward("remote-dev-ssh", 8022, 8022)

        assertEquals(2, NexoNetworkProxyProvider.registeredInboundForwards().size)
        assertEquals(2, registered.size)
        assertEquals("a2a", registered[0].name)

        NexoNetworkProxyProvider.unregisterInboundForward("a2a")
        assertEquals(1, NexoNetworkProxyProvider.registeredInboundForwards().size)
        assertEquals(listOf("a2a"), removed)

        NexoNetworkProxyProvider.removeForwardListener(listener)
    }

    @Test
    fun sanitizeHostnameAndControlUrlEnforceSafeDefaults() {
        assertEquals("nexo-android", TailscaleSettingsStore.sanitizeHostname("   "))
        assertEquals("my-phone-01", TailscaleSettingsStore.sanitizeHostname("My_Phone 01!"))
        assertEquals("https://hs.example.com", TailscaleSettingsStore.sanitizeControlUrl(" https://hs.example.com/ "))
        assertEquals("", TailscaleSettingsStore.sanitizeControlUrl("javascript:alert(1)"))
    }
}
