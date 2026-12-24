package br.edu.deviceswitcher.core.common

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * Descreve a rede local em que o celular esta, para os scanners saberem onde procurar.
 *
 * Toda a descoberta do app e restrita a esta sub-rede: e o que define, na pratica, o
 * "raio" de alcance pela internet/rede. Varrer fora disso seria escanear a rede de
 * outra pessoa.
 */
class NetworkEnvironment(private val context: Context) {

    data class LocalNetwork(
        val localAddress: String,
        val prefixLength: Int,
        val interfaceName: String,
    ) {
        /** Quantos hosts cabem na sub-rede, ja descontando rede e broadcast. */
        val hostCount: Int
            get() = if (prefixLength >= 31) 0 else (1 shl (32 - prefixLength)) - 2

        val isUsablyScoped: Boolean get() = prefixLength >= 16
    }

    /** true quando ha rede com acesso local (Wi-Fi ou Ethernet), excluindo dados moveis. */
    fun isOnLocalNetwork(): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    /**
     * Endereco IPv4 e mascara da interface ativa.
     *
     * Le direto de [NetworkInterface] em vez de `WifiManager.connectionInfo.ipAddress`
     * porque aquele campo foi descontinuado, nao cobre Ethernet (TV box, emulador) e
     * nao informa o tamanho do prefixo - sem o prefixo nao da para saber quais hosts
     * varrer.
     */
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

    /**
     * Enderecos a sondar, excluindo o proprio celular, a rede e o broadcast.
     *
     * @param limit teto de hosts. Uma /16 tem 65 534 hosts; sondar tudo levaria horas e
     *   pareceria um ataque. O limite mantem a varredura dentro de algo razoavel.
     */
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

    /**
     * Trava de multicast do Wi-Fi.
     *
     * Por economia de bateria o Android descarta pacotes multicast que nao sejam para o
     * proprio aparelho. mDNS (224.0.0.251) e SSDP (239.255.255.250) sao multicast - sem
     * esta trava a varredura simplesmente nao ve nada. Liberar e obrigatorio.
     */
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
