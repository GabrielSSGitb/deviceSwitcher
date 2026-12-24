package br.edu.deviceswitcher.discovery.network

import br.edu.deviceswitcher.core.common.Logger
import br.edu.deviceswitcher.core.common.NetworkEnvironment
import br.edu.deviceswitcher.core.common.PermissionChecker
import br.edu.deviceswitcher.core.model.DeviceEvidence
import br.edu.deviceswitcher.core.model.DeviceSource
import br.edu.deviceswitcher.core.model.Transport
import br.edu.deviceswitcher.core.model.fingerprint.KnownPorts
import br.edu.deviceswitcher.discovery.api.DeviceScanner
import br.edu.deviceswitcher.discovery.api.ScanConfig
import br.edu.deviceswitcher.discovery.api.ScannerAvailability
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class SubnetSweepScanner(
    private val networkEnvironment: NetworkEnvironment,
    private val permissionChecker: PermissionChecker,
    private val ioDispatcher: CoroutineDispatcher,
    private val arpTableReader: ArpTableReader = ArpTableReader(),
) : DeviceScanner {
    override val id: String = SCANNER_ID
    override val displayName: String = "Varredura da sub-rede"
    override val transport: Transport = Transport.WIFI

    private val socketDispatcher = ioDispatcher.limitedParallelism(SOCKET_PARALLELISM)
    private val agentStatus = AgentStatusQuery(socketDispatcher)

    override fun availability(): ScannerAvailability {
        val missing = permissionChecker.missingFrom(permissionChecker.localNetworkPermissions())
        if (missing.isNotEmpty()) return ScannerAvailability.MissingPermission(missing)
        val network = networkEnvironment.currentNetwork()
            ?: return ScannerAvailability.HardwareDisabled("Sem endereco IPv4 em nenhuma interface.")
        if (!network.isUsablyScoped) {
            return ScannerAvailability.Unsupported(
                "A sub-rede /${network.prefixLength} e grande demais para varrer com seguranca.",
            )
        }
        return ScannerAvailability.Ready
    }

    override fun scan(config: ScanConfig): Flow<DeviceEvidence> = channelFlow {
        val network = networkEnvironment.currentNetwork() ?: return@channelFlow
        val hosts = networkEnvironment.hostsToSweep(network, config.maxHostsToSweep)
        if (hosts.isEmpty()) return@channelFlow

        Logger.d(SCANNER_ID, "Varrendo ${hosts.size} hosts em ${network.interfaceName}")

        val arpCache = arpTableReader.read()

        coroutineScope {
            hosts.forEach { host ->
                launch {
                    val liveness = checkLiveness(host, config) ?: return@launch

                    send(liveness.toEvidence(host, arpCache[host], hostname = null))

                    val fullPorts = if (config.probePorts) {
                        scanPorts(host, KnownPorts.probeList - liveness.probedPorts, config) +
                            liveness.openPorts
                    } else {
                        liveness.openPorts
                    }

                    send(
                        liveness.copy(openPorts = fullPorts)
                            .toEvidence(host, arpCache[host], hostname = resolveHostname(host)),
                    )

                    // Porta do agente aberta: pergunta direto a ele quem e. Traz SO,
                    // modelo, MAC e todos os enderecos do ipconfig - inclusive quando o
                    // beacon UDP nao chegou (ex.: atraves da NAT do emulador).
                    if (KnownPorts.DEVICE_SWITCHER_AGENT in fullPorts) {
                        agentStatus.fetch(host, KnownPorts.DEVICE_SWITCHER_AGENT)?.let { send(it) }
                    }
                }
            }
        }
    }.flowOn(ioDispatcher)

    private suspend fun checkLiveness(host: String, config: ScanConfig): Liveness? = coroutineScope {
        val pingAsync = async { pingLatency(host, config.portConnectTimeoutMillis) }
        val openAsync = async { scanPorts(host, LIVENESS_PORTS, config) }

        val latency = pingAsync.await()
        val open = openAsync.await()

        if (latency == null && open.isEmpty()) {
            null
        } else {
            Liveness(latencyMs = latency, openPorts = open, probedPorts = LIVENESS_PORTS)
        }
    }

    private suspend fun pingLatency(host: String, timeoutMillis: Int): Long? =
        withContext(socketDispatcher) {
            val startedAt = System.currentTimeMillis()
            val reachable = runCatching {
                InetAddress.getByName(host).isReachable(timeoutMillis)
            }.getOrDefault(false)
            if (reachable) System.currentTimeMillis() - startedAt else null
        }

    private suspend fun scanPorts(host: String, ports: List<Int>, config: ScanConfig): Set<Int> {
        if (ports.isEmpty()) return emptySet()
        return coroutineScope {
            ports.map { port ->
                async { port.takeIf { isPortOpen(host, port, config.portConnectTimeoutMillis) } }
            }.awaitAll().filterNotNullTo(mutableSetOf())
        }
    }

    private suspend fun isPortOpen(host: String, port: Int, timeoutMillis: Int): Boolean =
        withContext(socketDispatcher) {
            runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), timeoutMillis)
                    true
                }
            }.getOrDefault(false)
        }

    private suspend fun resolveHostname(host: String): String? =
        withTimeoutOrNull(HOSTNAME_TIMEOUT_MILLIS) {
            withContext(socketDispatcher) {
                runCatching {
                    InetAddress.getByName(host).canonicalHostName.takeIf {
                        it != host && it.isNotBlank()
                    }
                }.getOrNull()
            }
        }

    private data class Liveness(
        val latencyMs: Long?,
        val openPorts: Set<Int>,
        val probedPorts: List<Int>,
    ) {
        fun toEvidence(host: String, mac: String?, hostname: String?) = DeviceEvidence(
            source = if (openPorts.isEmpty()) DeviceSource.ICMP_TTL else DeviceSource.PORT_SCAN,
            transport = Transport.WIFI,
            observedAtEpochMs = System.currentTimeMillis(),
            ipAddress = host,
            macAddress = mac,
            hostname = hostname,
            openPorts = openPorts,
            latencyMs = latencyMs,
            agentPort = KnownPorts.DEVICE_SWITCHER_AGENT.takeIf {
                KnownPorts.DEVICE_SWITCHER_AGENT in openPorts
            },
        )
    }

    companion object {
        const val SCANNER_ID = "subnet-sweep"

        private val LIVENESS_PORTS = listOf(
            KnownPorts.DEVICE_SWITCHER_AGENT,
            KnownPorts.SMB,
            KnownPorts.RDP,
            KnownPorts.SSH,
            KnownPorts.HTTP,
            KnownPorts.HTTPS,
            KnownPorts.ROKU_ECP,
            KnownPorts.CAST_TLS,
        )

        private const val SOCKET_PARALLELISM = 256
        private const val HOSTNAME_TIMEOUT_MILLIS = 1_500L
    }
}
