package br.edu.deviceswitcher.core.common

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

class NetworkEnvironment(private val context: Context) {
    data class LocalNetwork(
        val localAddress: String,
        val prefixLength: Int,
        val interfaceName: String,
    ) {
        val hostCount: Int
            get() = if (prefixLength >= 31) 0 else (1 shl (32 - prefixLength)) - 2

        val isUsablyScoped: Boolean get() = prefixLength >= 16
    }

    fun isOnLocalNetwork(): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    fun currentNetwork(): LocalNetwork? {
        linkPropertiesNetwork()?.let { return it }
        return networkInterfaceFallback()
    }

    private fun linkPropertiesNetwork(): LocalNetwork? {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val active = manager.activeNetwork ?: return null
        val properties = manager.getLinkProperties(active) ?: return null
        val address: LinkAddress = properties.linkAddresses
            .firstOrNull { it.address is Inet4Address && !it.address.isLoopbackAddress }
            ?: return null
        return LocalNetwork(
            localAddress = address.address.hostAddress ?: return null,
            prefixLength = address.prefixLength,
            interfaceName = properties.interfaceName ?: "desconhecida",
        )
    }

    private fun networkInterfaceFallback(): LocalNetwork? =
        runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .asSequence()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { nic -> nic.interfaceAddresses.map { nic to it } }
                .firstOrNull { (_, addr) -> addr.address is Inet4Address }
                ?.let { (nic, addr) ->
                    LocalNetwork(
                        localAddress = addr.address.hostAddress ?: return@let null,
                        prefixLength = addr.networkPrefixLength.toInt(),
                        interfaceName = nic.name,
                    )
                }
        }.getOrNull()

    fun hostsToSweep(network: LocalNetwork, limit: Int): List<String> {
        if (!network.isUsablyScoped) return emptyList()

        val localInt = ipv4ToInt(network.localAddress) ?: return emptyList()
        val mask = if (network.prefixLength == 0) 0 else (-1 shl (32 - network.prefixLength))
        val networkAddress = localInt and mask
        val broadcast = networkAddress or mask.inv()

        val hosts = ArrayList<String>(minOf(limit, network.hostCount))
        var candidate = networkAddress + 1
        while (candidate < broadcast && hosts.size < limit) {
            if (candidate != localInt) hosts += intToIpv4(candidate)
            candidate++
        }
        return hosts
    }

    fun broadcastAddress(network: LocalNetwork): String {
        val localInt = ipv4ToInt(network.localAddress) ?: return "255.255.255.255"
        val mask = if (network.prefixLength == 0) 0 else (-1 shl (32 - network.prefixLength))
        return intToIpv4((localInt and mask) or mask.inv())
    }

    fun acquireMulticastLock(tag: String): WifiManager.MulticastLock? =
        runCatching {
            context.getSystemService(WifiManager::class.java)
                ?.createMulticastLock(tag)
                ?.apply {
                    setReferenceCounted(true)
                    acquire()
                }
        }.getOrNull()

    companion object {
        fun ipv4ToInt(address: String): Int? {
            val parts = address.split(".")
            if (parts.size != 4) return null
            var result = 0
            for (part in parts) {
                val octet = part.toIntOrNull() ?: return null
                if (octet !in 0..255) return null
                result = (result shl 8) or octet
            }
            return result
        }

        fun intToIpv4(value: Int): String = buildString {
            append((value ushr 24) and 0xFF).append('.')
            append((value ushr 16) and 0xFF).append('.')
            append((value ushr 8) and 0xFF).append('.')
            append(value and 0xFF)
        }

        fun hostAddressOf(address: InetAddress): String? = address.hostAddress
    }
}
