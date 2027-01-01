package dev.wuyx.opentts.server

import java.net.Inet4Address
import java.net.NetworkInterface

/** LAN address discovery for the "call me from other devices" hint. */
object Network {
    fun lanIpv4(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }
            ?.hostAddress
    }.getOrNull()

    fun lanUrl(port: Int): String = lanIpv4()?.let { "http://$it:$port" } ?: ""
}
