package br.edu.deviceswitcher.core.model

/**
 * Dispositivo consolidado: o resultado de fundir todas as [DeviceEvidence] que apontam
 * para o mesmo aparelho e passar o conjunto pelo motor de impressao digital.
 *
 * Esta e a entidade que a UI consome. Ela nao conhece Android, rede nem Compose.
 */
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
    val signal: SignalReading = SignalReading.Unknown,
    val endpoints: List<ControlEndpoint> = emptyList(),
    val firstSeenEpochMs: Long = 0L,
    val lastSeenEpochMs: Long = 0L,
) {
    /** Uniao das capacidades de todos os endpoints ja confirmados. */
    val capabilities: Set<ControlCapability>
        get() = endpoints.flatMapTo(mutableSetOf()) { it.capabilities }

    val isControllable: Boolean get() = capabilities.isNotEmpty()

    /** true quando ha endpoint utilizavel sem pareamento pendente. */
    fun canExecuteNow(capability: ControlCapability): Boolean =
        endpoints.any { capability in it.capabilities && !it.requiresPairing }

    fun endpointsFor(capability: ControlCapability): List<ControlEndpoint> =
        endpoints.filter { capability in it.capabilities }
}
