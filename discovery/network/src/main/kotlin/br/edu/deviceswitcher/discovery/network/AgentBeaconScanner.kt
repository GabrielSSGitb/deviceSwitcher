package br.edu.deviceswitcher.discovery.network

import br.edu.deviceswitcher.core.common.Logger
import br.edu.deviceswitcher.core.common.NetworkEnvironment
import br.edu.deviceswitcher.core.common.PermissionChecker
import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.DeviceEvidence
import br.edu.deviceswitcher.core.model.DeviceSource
import br.edu.deviceswitcher.core.model.Transport
import br.edu.deviceswitcher.core.model.protocol.AgentBeacon
import br.edu.deviceswitcher.core.model.protocol.AgentProtocol
import br.edu.deviceswitcher.discovery.api.DeviceScanner
import br.edu.deviceswitcher.discovery.api.ScanConfig
import br.edu.deviceswitcher.discovery.api.ScannerAvailability
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json

class AgentBeaconScanner(
    private val networkEnvironment: NetworkEnvironment,
    private val permissionChecker: PermissionChecker,
    private val ioDispatcher: CoroutineDispatcher,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : DeviceScanner {
    override val id: String = SCANNER_ID
    override val displayName: String = "Agentes DeviceSwitcher"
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
        val network = networkEnvironment.currentNetwork() ?: return@flow
        val broadcastAddress = networkEnvironment.broadcastAddress(network)

        val socket = DatagramSocket().apply {
            broadcast = true
            soTimeout = SOCKET_TIMEOUT_MILLIS
        }

        try {
            val probe = AgentProtocol.DISCOVERY_PROBE.toByteArray(Charsets.UTF_8)

            listOf(broadcastAddress, GLOBAL_BROADCAST).distinct().forEach { address ->
                repeat(PROBE_ATTEMPTS) {
                    runCatching {
                        socket.send(
                            DatagramPacket(
                                probe,
                                probe.size,
                                InetAddress.getByName(address),
                                AgentProtocol.DEFAULT_DISCOVERY_PORT,
                            ),
                        )
                    }.onFailure { Logger.d(SCANNER_ID, "Broadcast para $address falhou: ${it.message}") }
                }
            }

            val deadline = System.currentTimeMillis() + minOf(config.durationMillis, MAX_LISTEN_MILLIS)
            val buffer = ByteArray(RECEIVE_BUFFER_BYTES)
            val answered = mutableSetOf<String>()

            while (System.currentTimeMillis() < deadline) {
                currentCoroutineContext().ensureActive()
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (timeout: SocketTimeoutException) {
                    continue
                }

                val host = packet.address?.hostAddress ?: continue
                if (!answered.add(host)) continue

                val payload = String(packet.data, 0, packet.length, Charsets.UTF_8)
                val beacon = runCatching { json.decodeFromString<AgentBeacon>(payload) }
                    .onFailure { Logger.d(SCANNER_ID, "Resposta invalida de $host") }
                    .getOrNull() ?: continue

                if (beacon.protocolVersion != AgentProtocol.VERSION) {
                    Logger.w(
                        SCANNER_ID,
                        "Agente em $host fala a versao ${beacon.protocolVersion}; o app fala " +
                            "${AgentProtocol.VERSION}. Atualize um dos lados.",
                    )
                    continue
                }

                emit(beacon.toEvidence(host))
            }
        } finally {
            runCatching { socket.close() }
        }
    }.flowOn(ioDispatcher)

    private fun AgentBeacon.toEvidence(host: String) = DeviceEvidence(
        source = DeviceSource.COMPANION_AGENT,
        transport = Transport.WIFI,
        observedAtEpochMs = System.currentTimeMillis(),
        ipAddress = host,
        macAddress = macAddress,
        hostname = hostname,
        reportedOs = os,
        reportedOsVersion = osVersion,
        reportedModel = model,
        reportedManufacturer = manufacturer,
        reportedCapabilities = capabilities.mapNotNullTo(mutableSetOf()) { name ->
            runCatching { ControlCapability.valueOf(name) }.getOrNull()
        },
        reportedNetworkAddresses = ipv4Addresses.toSet(),
        reportedGateway = gateway,
        reportedDnsServers = dnsServers.toSet(),
        agentPort = commandPort,
        agentRequiresPairing = requiresPairing,
        openPorts = setOf(commandPort),
    )

    companion object {
        const val SCANNER_ID = "agent-beacon"

        private const val GLOBAL_BROADCAST = "255.255.255.255"
        private const val PROBE_ATTEMPTS = 3
        private const val SOCKET_TIMEOUT_MILLIS = 500
        private const val RECEIVE_BUFFER_BYTES = 2048
        private const val MAX_LISTEN_MILLIS = 6_000L
    }
}
