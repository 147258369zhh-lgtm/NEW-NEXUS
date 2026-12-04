package io.github.mangi.nexo.agent.device.wirelessadb

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WirelessAdbSpake2Test {
    @Test
    fun connectServiceMustBelongToThePairedDeviceGuid() {
        assertTrue(WirelessAdbEndpointPolicy.serviceMatchesDeviceGuid("adb-0123456789ABCD-XyZ", "adb-0123456789ABCD"))
        assertTrue(WirelessAdbEndpointPolicy.serviceMatchesDeviceGuid("adb-0123456789ABCD", "adb-0123456789ABCD"))
        assertFalse(WirelessAdbEndpointPolicy.serviceMatchesDeviceGuid("adb-0123456789ABCDXyZ", "adb-0123456789ABCD"))
        assertFalse(WirelessAdbEndpointPolicy.serviceMatchesDeviceGuid("adb-FFFF-Other", "adb-0123456789ABCD"))
    }

    @Test
    fun matchingPairingCodesDeriveMatchingSessionKeys() {
        val password = "123456".toByteArray(StandardCharsets.US_ASCII)
        val client = Spake2.newClient()
        val server = Spake2.newServer()

        val clientMessage = client.generateMsg(password)
        val serverMessage = server.generateMsg(password)
        val clientKey = client.processMsg(serverMessage, 64)
        val serverKey = server.processMsg(clientMessage, 64)

        assertTrue(MessageDigest.isEqual(clientKey, serverKey))
        client.destroy()
        server.destroy()
    }

    @Test
    fun differentPairingCodesDoNotDeriveTheSameSessionKey() {
        val client = Spake2.newClient()
        val server = Spake2.newServer()
        val clientMessage = client.generateMsg("123456".toByteArray(StandardCharsets.US_ASCII))
        val serverMessage = server.generateMsg("654321".toByteArray(StandardCharsets.US_ASCII))

        val clientKey = client.processMsg(serverMessage, 64)
        val serverKey = server.processMsg(clientMessage, 64)

        assertFalse(MessageDigest.isEqual(clientKey, serverKey))
        client.destroy()
        server.destroy()
    }
}
