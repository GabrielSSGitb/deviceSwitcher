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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Varre a sub-rede local host a host: quem responde, e quais portas tem abertas.
 *
 * ## Papel no conjunto
 * mDNS e SSDP so acham quem **quer** ser achado. Um PC com Windows sem servicos UPnP,
 * um servidor Linux, um notebook corporativo - nenhum deles se anuncia. Esta varredura
 * e o que garante cobertura: todo aparelho com pilha IP ativa aparece aqui.
 *
 * ## Por que o resultado nao traz endereco MAC
 * Ate o Android 9 dava para ler `/proc/net/arp` e obter o MAC de cada vizinho. Do
 * Android 10 em diante o acesso foi bloqueado para apps comuns, como medida de
 * privacidade. Nao existe API publica substituta.
 *
 * Consequencia pratica: **Wake-on-LAN nao funciona por descoberta automatica**, porque
 * o pacote magico precisa do MAC. O app obtem MAC de duas formas honestas: o agente
 * companheiro informa o proprio, ou o usuario digita o MAC na tela de detalhe. A
 * leitura de `/proc/net/arp` continua sendo tentada em [ArpTableReader] e simplesmente
 * nao devolve nada nas versoes modernas.
 *
 * ## Intensidade
 * Hosts sao sondados em paralelo limitado por [ScanConfig.parallelism]. Sem o limite,
 * 254 hosts x 24 portas abririam mais de 6 000 sockets simultaneos e o Android mataria
 * o processo por esgotar descritores.
 */
class SubnetSweepScanner(
    private val networkEnvironment: NetworkEnvironment,
    private val permissionChecker: PermissionChecker,
    private val ioDispatcher: CoroutineDispatcher,
    private val arpTableReader: ArpTableReader = ArpTableReader(),
) : DeviceScanner {

    override val id: String = SCANNER_ID
    override val displayName: String = "Varredura da sub-rede"
    override val transport: Transport = Transport.WIFI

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
        val gate = Semaphore(config.parallelism)

        coroutineScope {
            hosts.map { host ->
                async {
                    gate.withPermit {
                        probeHost(host, config, arpCache[host])?.let { send(it) }
                    }
                }
            }.awaitAll()
        }
    }.flowOn(ioDispatcher)

    private suspend fun probeHost(
        host: String,
        config: ScanConfig,
        knownMac: String?,
    ): DeviceEvidence? {
        val startedAt = System.currentTimeMillis()
        val reachable = isReachable(host, config.portConnectTimeoutMillis)
        val latency = System.currentTimeMillis() - startedAt

        val openPorts = if (config.probePorts) scanPorts(host, config) else emptySet()

        // Um host que nao responde ICMP mas tem porta aberta existe do mesmo jeito -
        // muitos firewalls (Windows, por padrao) descartam ping e aceitam TCP.
        if (!reachable && openPorts.isEmpty()) return null

        return DeviceEvidence(
            source = if (openPorts.isEmpty()) DeviceSource.ICMP_TTL else DeviceSource.PORT_SCAN,
            transport = Transport.WIFI,
            observedAtEpochMs = System.currentTimeMillis(),
            ipAddress = host,
            macAddress = knownMac,
            hostname = resolveHostname(host),
            openPorts = openPorts,
            latencyMs = latency.takeIf { reachable },
            agentPort = KnownPorts.DEVICE_SWITCHER_AGENT.takeIf {
                KnownPorts.DEVICE_SWITCHER_AGENT in openPorts
            },
        )
    }

    /**
     * [InetAddress.isReachable] tenta ICMP echo e, se o sistema nao permitir socket
     * ICMP sem privilegio, cai para uma conexao TCP na porta 7. No Android o caminho
     * ICMP costuma funcionar.
     */
    private suspend fun isReachable(host: String, timeoutMillis: Int): Boolean =
        withContext(ioDispatcher) {
            runCatching { InetAddress.getByName(host).isReachable(timeoutMillis) }.getOrDefault(false)
        }

    private suspend fun scanPorts(host: String, config: ScanConfig): Set<Int> = coroutineScope {
        val results = Channel<Int>(Channel.UNLIMITED)
        KnownPorts.probeList.map { port ->
            async(ioDispatcher) {
                if (isPortOpen(host, port, config.portConnectTimeoutMillis)) results.send(port)
            }
        }.awaitAll()
        results.close()
        buildSet { for (port in results) add(port) }
    }

    private fun isPortOpen(host: String, port: Int, timeoutMillis: Int): Boolean =
        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMillis)
                true
            }
        }.getOrDefault(false)

    /**
     * DNS reverso pode travar por segundos quando nao ha servidor que responda, e a
     * JVM nao expoe timeout para ele. O chamador ja esta em [ioDispatcher], e o custo
     * vale a pena: e assim que aparecem nomes como "DESKTOP-9K2L1AB".
     */
    private fun resolveHostname(host: String): String? = runCatching {
        val resolved = InetAddress.getByName(host).canonicalHostName
        resolved.takeIf { it != host && it.isNotBlank() }
    }.getOrNull()

    companion object {
        const val SCANNER_ID = "subnet-sweep"
    }
}
