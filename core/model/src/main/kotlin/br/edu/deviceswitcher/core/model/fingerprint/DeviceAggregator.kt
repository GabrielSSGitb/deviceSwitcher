package br.edu.deviceswitcher.core.model.fingerprint

import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.ControlEndpoint
import br.edu.deviceswitcher.core.model.DeviceEvidence
import br.edu.deviceswitcher.core.model.DeviceSource
import br.edu.deviceswitcher.core.model.DiscoveredDevice
import br.edu.deviceswitcher.core.model.ProximityBand
import br.edu.deviceswitcher.core.model.SignalReading
import br.edu.deviceswitcher.core.model.Transport

/**
 * Funde evidencias soltas em dispositivos unicos.
 *
 * ## O problema que isto resolve
 * Um notebook Windows ligado no Wi-Fi e com Bluetooth ativo gera, numa varredura, algo
 * como cinco observacoes independentes: mDNS (_smb._tcp), SSDP (Microsoft-Windows/10.0),
 * resposta ICMP com TTL 128, entrada na tabela ARP e um advertising BLE. Sem fusao, a
 * lista mostraria cinco "dispositivos".
 *
 * ## Como funde
 * Cada evidencia carrega ate quatro identificadores (MAC, endereco Bluetooth, IP,
 * hostname). Duas evidencias pertencem ao mesmo aparelho se compartilham qualquer um
 * deles. Isso e exatamente o problema de componentes conexos, resolvido aqui com
 * union-find - necessario porque a relacao e transitiva: a evidencia A tem MAC+IP, a B
 * tem so o IP, a C tem so o MAC; as tres sao o mesmo aparelho mesmo que B e C nao
 * compartilhem nada entre si.
 */
class DeviceAggregator(
    private val distanceEstimator: DistanceEstimator = DistanceEstimator(),
    private val endpointResolver: ControlEndpointResolver = ControlEndpointResolver(),
) {

    fun aggregate(evidence: List<DeviceEvidence>): List<DiscoveredDevice> {
        if (evidence.isEmpty()) return emptyList()

        val groups = groupByIdentity(evidence)
        return groups.map { group -> buildDevice(group) }
            .sortedWith(
                compareBy<DiscoveredDevice> { it.signal.proximity.ordinal }
                    .thenByDescending { it.identity.confidence }
                    .thenBy { it.displayName.lowercase() },
            )
    }

    // ------------------------------------------------------------ union-find

    private fun groupByIdentity(evidence: List<DeviceEvidence>): List<List<DeviceEvidence>> {
        val parent = IntArray(evidence.size) { it }

        fun find(node: Int): Int {
            var root = node
            while (parent[root] != root) {
                parent[root] = parent[parent[root]] // compressao de caminho
                root = parent[root]
            }
            return root
        }

        fun union(a: Int, b: Int) {
            val rootA = find(a)
            val rootB = find(b)
            if (rootA != rootB) parent[rootB] = rootA
        }

        // Para cada identificador, liga todas as evidencias que o mencionam.
        val byToken = mutableMapOf<String, Int>()
        evidence.forEachIndexed { index, e ->
            identityTokens(e).forEach { token ->
                val previous = byToken.putIfAbsent(token, index)
                if (previous != null) union(previous, index)
            }
        }

        return evidence.indices
            .groupBy { find(it) }
            .values
            .map { indices -> indices.map { evidence[it] } }
    }

    private fun identityTokens(e: DeviceEvidence): List<String> = buildList {
        e.macAddress?.takeIf { it.isNotBlank() }?.let { add("mac:" + it.lowercase()) }
        e.bluetoothAddress?.takeIf { it.isNotBlank() }?.let { add("bt:" + it.lowercase()) }
        e.ipAddress?.takeIf { it.isNotBlank() }?.let { add("ip:$it") }
        e.hostname?.takeIf { it.isNotBlank() }?.let { add("host:" + normalizeHost(it)) }
        if (isEmpty()) add(e.correlationKey)
    }

    /** "Sala-TV.local." e "sala-tv" devem casar. */
    private fun normalizeHost(host: String): String =
        host.lowercase().removeSuffix(".").removeSuffix(".local")

    // ------------------------------------------------------- montagem final

    private fun buildDevice(group: List<DeviceEvidence>): DiscoveredDevice {
        val identity = OsFingerprinter.identify(group)

        val ip = group.firstNotNullOfOrNull { it.ipAddress }
        val mac = group.firstNotNullOfOrNull { it.macAddress }
        val bluetooth = group.firstNotNullOfOrNull { it.bluetoothAddress }
        val ports = group.flatMapTo(mutableSetOf()) { it.openPorts }
        val services = group.flatMapTo(mutableSetOf()) { it.serviceTypes }

        return DiscoveredDevice(
            id = stableIdFor(mac, bluetooth, ip, group),
            displayName = displayNameFor(group, identity.model, identity.manufacturer, ip),
            identity = identity,
            transports = group.mapTo(mutableSetOf()) { it.transport },
            sources = group.mapTo(mutableSetOf()) { it.source },
            ipAddress = ip,
            macAddress = mac,
            bluetoothAddress = bluetooth,
            openPorts = ports,
            services = services,
            signal = signalFor(group, hasIp = ip != null),
            endpoints = endpointResolver.resolve(
                ipAddress = ip,
                macAddress = mac,
                openPorts = ports,
                identity = identity,
                agentEvidence = group.firstOrNull { it.source == DeviceSource.COMPANION_AGENT },
            ),
            firstSeenEpochMs = group.minOf { it.observedAtEpochMs },
            lastSeenEpochMs = group.maxOf { it.observedAtEpochMs },
        )
    }

    /**
     * O id precisa sobreviver entre varreduras para a UI nao piscar a lista inteira.
     * MAC e o mais estavel; IP muda com DHCP; o fallback so entra quando nada mais existe.
     */
    private fun stableIdFor(
        mac: String?,
        bluetooth: String?,
        ip: String?,
        group: List<DeviceEvidence>,
    ): String = when {
        mac != null -> "mac:" + mac.lowercase()
        bluetooth != null -> "bt:" + bluetooth.lowercase()
        ip != null -> "ip:$ip"
        else -> group.first().correlationKey
    }

    private fun displayNameFor(
        group: List<DeviceEvidence>,
        model: String?,
        manufacturer: String?,
        ip: String?,
    ): String {
        // Nome amigavel publicado pelo proprio aparelho e sempre a melhor opcao.
        group.firstNotNullOfOrNull { it.txtRecords["fn"]?.takeIf(String::isNotBlank) }
            ?.let { return it }
        group.firstNotNullOfOrNull { it.hostname?.takeIf(String::isNotBlank) }
            ?.let { return it.removeSuffix(".").removeSuffix(".local") }
        group.firstNotNullOfOrNull { it.reportedModel?.takeIf(String::isNotBlank) }
            ?.let { return it }
        if (model != null) return listOfNotNull(manufacturer, model).joinToString(" ")
        if (manufacturer != null) return "$manufacturer (sem nome)"
        return ip ?: "Dispositivo desconhecido"
    }

    /**
     * Prefere a leitura de radio mais forte do grupo: o mesmo aparelho pode ter sido
     * visto tres vezes com RSSI diferente, e a mais forte e a menos atenuada.
     */
    private fun signalFor(group: List<DeviceEvidence>, hasIp: Boolean): SignalReading {
        val best = group
            .filter { it.rssiDbm != null && it.rssiDbm != DistanceEstimator.RSSI_UNAVAILABLE }
            .maxByOrNull { it.rssiDbm ?: Int.MIN_VALUE }

        val latency = group.firstNotNullOfOrNull { it.latencyMs }

        if (best == null) {
            return if (hasIp) {
                SignalReading(proximity = ProximityBand.SAME_NETWORK, latencyMs = latency)
            } else {
                SignalReading(latencyMs = latency)
            }
        }
        return distanceEstimator.estimate(best.rssiDbm, best.txPowerDbm, latency)
    }
}

/**
 * Traduz "o que foi encontrado" em "o que da para fazer".
 *
 * Separado do agregador porque a politica de capacidades muda com frequencia (um
 * protocolo novo, uma TV que passou a aceitar outro comando) enquanto a fusao de
 * evidencias e estavel.
 */
class ControlEndpointResolver {

    fun resolve(
        ipAddress: String?,
        macAddress: String?,
        openPorts: Set<Int>,
        identity: br.edu.deviceswitcher.core.model.DeviceIdentity,
        agentEvidence: DeviceEvidence?,
    ): List<ControlEndpoint> = buildList {
        val host = ipAddress

        // 1. Agente companheiro: o unico caminho real para desligar um desktop.
        if (agentEvidence != null && host != null) {
            add(
                ControlEndpoint(
                    controllerId = CONTROLLER_AGENT,
                    host = host,
                    port = agentEvidence.agentPort ?: KnownPorts.DEVICE_SWITCHER_AGENT,
                    capabilities = agentEvidence.reportedCapabilities.ifEmpty {
                        setOf(
                            ControlCapability.POWER_OFF,
                            ControlCapability.REBOOT,
                            ControlCapability.SLEEP,
                            ControlCapability.LOCK,
                        )
                    },
                    requiresPairing = true,
                ),
            )
        } else if (host != null && KnownPorts.DEVICE_SWITCHER_AGENT in openPorts) {
            add(
                ControlEndpoint(
                    controllerId = CONTROLLER_AGENT,
                    host = host,
                    port = KnownPorts.DEVICE_SWITCHER_AGENT,
                    capabilities = setOf(
                        ControlCapability.POWER_OFF,
                        ControlCapability.REBOOT,
                        ControlCapability.SLEEP,
                        ControlCapability.LOCK,
                    ),
                    requiresPairing = true,
                ),
            )
        }

        // 2. Roku ECP: HTTP simples, sem autenticacao, sem pareamento.
        if (host != null && KnownPorts.ROKU_ECP in openPorts) {
            add(
                ControlEndpoint(
                    controllerId = CONTROLLER_ROKU,
                    host = host,
                    port = KnownPorts.ROKU_ECP,
                    capabilities = setOf(
                        ControlCapability.POWER_OFF,
                        ControlCapability.VOLUME_UP,
                        ControlCapability.VOLUME_DOWN,
                        ControlCapability.MUTE,
                        ControlCapability.MEDIA_PLAY_PAUSE,
                    ),
                ),
            )
        }

        // 3. LG webOS: WebSocket SSAP, exige pareamento com confirmacao na TV.
        if (host != null && KnownPorts.WEBOS_SSAP in openPorts) {
            add(
                ControlEndpoint(
                    controllerId = CONTROLLER_WEBOS,
                    host = host,
                    port = KnownPorts.WEBOS_SSAP,
                    capabilities = setOf(
                        ControlCapability.POWER_OFF,
                        ControlCapability.VOLUME_UP,
                        ControlCapability.VOLUME_DOWN,
                        ControlCapability.MUTE,
                    ),
                    requiresPairing = true,
                ),
            )
        }

        // 4. Samsung Tizen: WebSocket, exige autorizacao na primeira conexao.
        val samsungPort = listOf(KnownPorts.SAMSUNG_WSS, KnownPorts.SAMSUNG_WS)
            .firstOrNull { it in openPorts }
        if (host != null && samsungPort != null) {
            add(
                ControlEndpoint(
                    controllerId = CONTROLLER_SAMSUNG,
                    host = host,
                    port = samsungPort,
                    capabilities = setOf(
                        ControlCapability.POWER_OFF,
                        ControlCapability.VOLUME_UP,
                        ControlCapability.VOLUME_DOWN,
                        ControlCapability.MUTE,
                        ControlCapability.MEDIA_PLAY_PAUSE,
                    ),
                    requiresPairing = true,
                ),
            )
        }

        // 5. Wake-on-LAN: so precisa do MAC, e so liga - nunca desliga.
        if (macAddress != null && identity.kind != br.edu.deviceswitcher.core.model.DeviceKind.PHONE) {
            add(
                ControlEndpoint(
                    controllerId = CONTROLLER_WOL,
                    // O pacote magico viaja em broadcast e e enderecado pelo MAC: a
                    // maquina esta desligada e nao tem IP para receber nada.
                    host = macAddress,
                    port = WOL_PORT,
                    capabilities = setOf(ControlCapability.WAKE_ON_LAN),
                ),
            )
        }
    }

    companion object {
        const val CONTROLLER_AGENT = "companion-agent"
        const val CONTROLLER_ROKU = "roku-ecp"
        const val CONTROLLER_WEBOS = "webos-ssap"
        const val CONTROLLER_SAMSUNG = "samsung-tizen"
        const val CONTROLLER_WOL = "wake-on-lan"

        const val WOL_PORT = 9
    }
}
