package br.edu.deviceswitcher.core.model.fingerprint

import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.ControlEndpoint
import br.edu.deviceswitcher.core.model.DeviceEvidence
import br.edu.deviceswitcher.core.model.DeviceSource
import br.edu.deviceswitcher.core.model.DiscoveredDevice
import br.edu.deviceswitcher.core.model.ProximityBand
import br.edu.deviceswitcher.core.model.SignalReading
import br.edu.deviceswitcher.core.model.Transport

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

    private fun groupByIdentity(evidence: List<DeviceEvidence>): List<List<DeviceEvidence>> {
        val parent = IntArray(evidence.size) { it }

        fun find(node: Int): Int {
            var root = node
            while (parent[root] != root) {
                parent[root] = parent[parent[root]]
                root = parent[root]
            }
            return root
        }

        fun union(a: Int, b: Int) {
            val rootA = find(a)
            val rootB = find(b)
            if (rootA != rootB) parent[rootB] = rootA
        }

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

    private fun normalizeHost(host: String): String =
        host.lowercase().removeSuffix(".").removeSuffix(".local")

    private fun buildDevice(group: List<DeviceEvidence>): DiscoveredDevice {
        val identity = OsFingerprinter.identify(group)

        val ip = group.firstNotNullOfOrNull { it.ipAddress }
        val mac = group.firstNotNullOfOrNull { it.macAddress }
        val bluetooth = group.firstNotNullOfOrNull { it.bluetoothAddress }
        val ports = group.flatMapTo(mutableSetOf()) { it.openPorts }
        val services = group.flatMapTo(mutableSetOf()) { it.serviceTypes }
        val agentEvidence = group.firstOrNull { it.source == DeviceSource.COMPANION_AGENT }

        // "ipconfig" do aparelho: todos os IPv4 que o agente reporta, mais o IP visto
        // na rede. Sem agente, so o IP descoberto - e o maximo que o Android deixa saber.
        val networkAddresses = buildSet {
            group.forEach { addAll(it.reportedNetworkAddresses) }
            ip?.let { add(it) }
        }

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
            networkAddresses = networkAddresses,
            gateway = group.firstNotNullOfOrNull { it.reportedGateway },
            dnsServers = group.flatMapTo(mutableSetOf()) { it.reportedDnsServers },
            signal = signalFor(group, hasIp = ip != null),
            endpoints = endpointResolver.resolve(
                ipAddress = ip,
                macAddress = mac,
                openPorts = ports,
                identity = identity,
                agentEvidence = agentEvidence,
            ),
            firstSeenEpochMs = group.minOf { it.observedAtEpochMs },
            lastSeenEpochMs = group.maxOf { it.observedAtEpochMs },
        )
    }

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

class ControlEndpointResolver {
    fun resolve(
        ipAddress: String?,
        macAddress: String?,
        openPorts: Set<Int>,
        identity: br.edu.deviceswitcher.core.model.DeviceIdentity,
        agentEvidence: DeviceEvidence?,
    ): List<ControlEndpoint> = buildList {
        val host = ipAddress

        if (agentEvidence != null && host != null) {
            add(
                ControlEndpoint(
                    controllerId = CONTROLLER_AGENT,
                    host = host,
                    port = agentEvidence.agentPort ?: KnownPorts.DEVICE_SWITCHER_AGENT,
                    capabilities = agentEvidence.reportedCapabilities.ifEmpty { AGENT_DEFAULT_CAPABILITIES },
                    // O proprio agente decide se exige pareamento. Em modo aberto ele
                    // anuncia requiresPairing=false e o app executa sem parear.
                    requiresPairing = agentEvidence.agentRequiresPairing,
                ),
            )
        } else if (host != null && KnownPorts.DEVICE_SWITCHER_AGENT in openPorts) {
            // Porta do agente aberta, mas sem beacon/status: nao sabemos o modo dele,
            // entao assumimos o mais seguro e pedimos pareamento.
            add(
                ControlEndpoint(
                    controllerId = CONTROLLER_AGENT,
                    host = host,
                    port = KnownPorts.DEVICE_SWITCHER_AGENT,
                    capabilities = AGENT_DEFAULT_CAPABILITIES,
                    requiresPairing = true,
                ),
            )
        }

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

        if (macAddress != null && identity.kind != br.edu.deviceswitcher.core.model.DeviceKind.PHONE) {
            add(
                ControlEndpoint(
                    controllerId = CONTROLLER_WOL,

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

        private val AGENT_DEFAULT_CAPABILITIES = setOf(
            ControlCapability.POWER_OFF,
            ControlCapability.REBOOT,
            ControlCapability.SLEEP,
            ControlCapability.LOCK,
        )
    }
}
