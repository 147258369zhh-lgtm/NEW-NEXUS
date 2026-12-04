package io.github.mangi.nexo.agent.device.wirelessadb

internal object WirelessAdbEndpointPolicy {
    fun serviceMatchesDeviceGuid(serviceName: String, guid: String): Boolean =
        serviceName == guid || serviceName.startsWith("$guid-")
}
