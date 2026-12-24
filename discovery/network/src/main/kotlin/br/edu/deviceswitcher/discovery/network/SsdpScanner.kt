package br.edu.deviceswitcher.discovery.network

import br.edu.deviceswitcher.core.common.Logger
import br.edu.deviceswitcher.core.common.NetworkEnvironment
import br.edu.deviceswitcher.core.common.PermissionChecker
import br.edu.deviceswitcher.core.model.DeviceEvidence
import br.edu.deviceswitcher.core.model.DeviceSource
import br.edu.deviceswitcher.core.model.Transport
import br.edu.deviceswitcher.discovery.api.DeviceScanner
import br.edu.deviceswitcher.discovery.api.ScanConfig
import br.edu.deviceswitcher.discovery.api.ScannerAvailability
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.currentCoroutineContext

/**
 * Descoberta por SSDP (Simple Service Discovery Protocol), a camada de descoberta do UPnP.
 *
 * ## O que o SSDP entrega que o mDNS nao entrega
 * Smart TVs, consoles, roteadores e PCs com Windows respondem SSDP, e a resposta traz o
 * cabecalho `SERVER:` - uma string livre onde o fabricante costuma escrever o sistema e
 * a versao, literalmente:
 *
 * ```
 * SERVER: Linux/4.1 UPnP/1.0 Roku/12.5.0
 * SERVER: Microsoft-Windows/10.0 UPnP/1.0 UPnP-Device-Host/1.0
 * ```
 *
 * ## Mecanica
 * Manda um M-SEARCH em multicast para 239.255.255.250:1900 e escuta as respostas
 * unicast que voltam para a porta efemera do socket. O envio e repetido
 * [SEARCH_ATTEMPTS] vezes porque UDP multicast se perde com facilidade em Wi-Fi.
 */
class SsdpScanner(
    private val networkEnvironment: NetworkEnvironment,
    private val permissionChecker: PermissionChecker,
    private val ioDispatcher: CoroutineDispatcher,
) : DeviceScanner {

    override val id: String = SCANNER_ID
    override val displayName: String = "SSDP / UPnP"
    override val transport: Transport = Transport.WIFI

    override fun availability(): ScannerAvailability {
        val missing = permissionChecker.missingFrom(permissionChecker.localNetworkPermissions())
        if (missing.isNotEmpty()) return ScannerAvailability.MissingPermission(missing)
        if (!networkEnvironment.isOnLocalNetwork()) {
            return ScannerAvailability.HardwareDisabled("Sem rede local ativa.")
        }
        return ScannerAvailability.Ready
    }

    override fun scan(config: ScanConfig): Flow<DeviceEvidence> = flow {
        val multicastLock = networkEnvironment.acquireMulticastLock("DeviceSwitcher-ssdp")
        val socket = DatagramSocket(null).apply {
            reuseAddress = true
            broadcast = true
            soTimeout = SOCKET_TIMEOUT_MILLIS
            bind(InetSocketAddress(0))
        }

        val alreadySeen = mutableSetOf<String>()
        try {
            val target = InetAddress.getByName(SSDP_ADDRESS)
            SEARCH_TARGETS.forEach { searchTarget ->
                repeat(SEARCH_ATTEMPTS) {
                    val payload = buildMSearch(searchTarget).toByteArray(Charsets.US_ASCII)
                    runCatching {
                        socket.send(DatagramPacket(payload, payload.size, target, SSDP_PORT))
                    }.onFailure { Logger.w(SCANNER_ID, "Falha ao enviar M-SEARCH", it) }
                }
            }

            val deadline = System.currentTimeMillis() + config.durationMillis
            val buffer = ByteArray(RECEIVE_BUFFER_BYTES)
            while (System.currentTimeMillis() < deadline) {
                currentCoroutineContext().ensureActive()
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (timeout: SocketTimeoutException) {
                    continue
                }

                val host = packet.address?.hostAddress ?: continue
                val response = String(packet.data, 0, packet.length, Charsets.UTF_8)
                val headers = parseHeaders(response)

                // Um mesmo aparelho responde uma vez por search target; interessa a primeira.
                val fingerprint = host + "|" + headers["server"].orEmpty()
                if (!alreadySeen.add(fingerprint)) continue

                emit(
                    DeviceEvidence(
                        source = DeviceSource.SSDP,
                        transport = Transport.WIFI,
                        observedAtEpochMs = System.currentTimeMillis(),
                        ipAddress = host,
                        ssdpServer = headers["server"],
                        ssdpSearchTarget = headers["st"] ?: headers["nt"],
                        hostname = headers["friendlyname"],
                    ),
                )
            }
        } finally {
            runCatching { socket.close() }
            runCatching { multicastLock?.release() }
        }
    }.flowOn(ioDispatcher)

    /**
     * MX e o tempo maximo, em segundos, que o aparelho pode esperar antes de responder.
     * Ele existe para espalhar as respostas e evitar tempestade de broadcast; um valor
     * pequeno deixa a varredura rapida sem atropelar a rede.
     */
    private fun buildMSearch(searchTarget: String): String = buildString {
        append("M-SEARCH * HTTP/1.1\r\n")
        append("HOST: ").append(SSDP_ADDRESS).append(':').append(SSDP_PORT).append("\r\n")
        append("MAN: \"ssdp:discover\"\r\n")
        append("MX: ").append(MX_SECONDS).append("\r\n")
        append("ST: ").append(searchTarget).append("\r\n")
        append("USER-AGENT: Android/UPnP/1.0 DeviceSwitcher/1.0\r\n")
        append("\r\n")
    }

    private fun parseHeaders(response: String): Map<String, String> =
        response.lineSequence()
            .drop(1) // a primeira linha e "HTTP/1.1 200 OK"
            .mapNotNull { line ->
                val separator = line.indexOf(':')
                if (separator <= 0) return@mapNotNull null
                val key = line.substring(0, separator).trim().lowercase()
                val value = line.substring(separator + 1).trim()
                if (value.isEmpty()) null else key to value
            }
            .toMap()

    companion object {
        const val SCANNER_ID = "ssdp"

        private const val SSDP_ADDRESS = "239.255.255.250"
        private const val SSDP_PORT = 1900
        private const val MX_SECONDS = 2
        private const val SEARCH_ATTEMPTS = 2
        private const val SOCKET_TIMEOUT_MILLIS = 800
        private const val RECEIVE_BUFFER_BYTES = 4096

        /**
         * `ssdp:all` traz tudo, mas alguns aparelhos so respondem a um alvo especifico -
         * dai os alvos extras para roteador e renderizador de midia.
         */
        private val SEARCH_TARGETS = listOf(
            "ssdp:all",
            "upnp:rootdevice",
            "urn:schemas-upnp-org:device:MediaRenderer:1",
            "urn:schemas-upnp-org:device:InternetGatewayDevice:1",
            "urn:dial-multiscreen-org:service:dial:1",
        )
    }
}
