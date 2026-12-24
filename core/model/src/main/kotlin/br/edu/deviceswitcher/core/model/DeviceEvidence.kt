package br.edu.deviceswitcher.core.model

data class DeviceEvidence(
    val source: DeviceSource,
    val transport: Transport,
    val observedAtEpochMs: Long,

    val ipAddress: String? = null,
    val macAddress: String? = null,
    val bluetoothAddress: String? = null,
    val hostname: String? = null,

    val serviceTypes: Set<String> = emptySet(),

    val txtRecords: Map<String, String> = emptyMap(),

    val ssdpServer: String? = null,

    val ssdpSearchTarget: String? = null,

    val openPorts: Set<Int> = emptySet(),

    val icmpTtl: Int? = null,
    val latencyMs: Long? = null,

    val bluetoothMajorClass: Int? = null,

    val bleCompanyId: Int? = null,
    val rssiDbm: Int? = null,
    val txPowerDbm: Int? = null,

    val bleServiceUuids: Set<String> = emptySet(),

    val appleContinuityType: Int? = null,

    val reportedOs: String? = null,
    val reportedOsVersion: String? = null,
    val reportedModel: String? = null,
    val reportedManufacturer: String? = null,
    val reportedCapabilities: Set<ControlCapability> = emptySet(),
    val reportedNetworkAddresses: Set<String> = emptySet(),
    val reportedGateway: String? = null,
    val reportedDnsServers: Set<String> = emptySet(),
    val agentPort: Int? = null,
    val agentRequiresPairing: Boolean = true,
) {
    val correlationKey: String
        get() = macAddress?.let { "mac:${it.lowercase()}" }
            ?: bluetoothAddress?.let { "bt:${it.lowercase()}" }
            ?: ipAddress?.let { "ip:$it" }
            ?: hostname?.let { "host:${it.lowercase()}" }
            ?: "anon:$source:$observedAtEpochMs"
}
