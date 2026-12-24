package br.edu.deviceswitcher.core.model

data class DiscoveredDevice(
    val id: String,
    val displayName: String,
    val identity: DeviceIdentity,
    val transports: Set<Transport>,
    val sources: Set<DeviceSource>,
    val ipAddress: String? = null,
    val macAddress: String? = null,
    val bluetoothAddress: String? = null,
    val openPorts: Set<Int> = emptySet(),
    val services: Set<String> = emptySet(),
    val networkAddresses: Set<String> = emptySet(),
    val gateway: String? = null,
    val dnsServers: Set<String> = emptySet(),
    val signal: SignalReading = SignalReading.Unknown,
    val endpoints: List<ControlEndpoint> = emptyList(),
    val firstSeenEpochMs: Long = 0L,
    val lastSeenEpochMs: Long = 0L,
) {
    val capabilities: Set<ControlCapability>
        get() = endpoints.flatMapTo(mutableSetOf()) { it.capabilities }

    val isControllable: Boolean get() = capabilities.isNotEmpty()

    fun canExecuteNow(capability: ControlCapability): Boolean =
        endpoints.any { capability in it.capabilities && !it.requiresPairing }

    fun endpointsFor(capability: ControlCapability): List<ControlEndpoint> =
        endpoints.filter { capability in it.capabilities }
}
