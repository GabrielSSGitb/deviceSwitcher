package br.edu.deviceswitcher.core.data

import br.edu.deviceswitcher.control.api.ControllerRegistry
import br.edu.deviceswitcher.control.api.PairingResult
import br.edu.deviceswitcher.core.common.AppDispatchers
import br.edu.deviceswitcher.core.common.Logger
import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.ControlCommand
import br.edu.deviceswitcher.core.model.ControlEndpoint
import br.edu.deviceswitcher.core.model.ControlResult
import br.edu.deviceswitcher.core.model.DeviceEvidence
import br.edu.deviceswitcher.core.model.DiscoveredDevice
import br.edu.deviceswitcher.core.model.OsFamily
import br.edu.deviceswitcher.core.model.fingerprint.DeviceAggregator
import br.edu.deviceswitcher.core.model.fingerprint.DistanceEstimator
import br.edu.deviceswitcher.discovery.api.DeviceScanner
import br.edu.deviceswitcher.discovery.api.ScanConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class DefaultDeviceRepository(
    private val scanners: List<DeviceScanner>,
    private val controllerRegistry: ControllerRegistry,
    private val overridesStore: DeviceOverridesStore,
    private val dispatchers: AppDispatchers,
    private val scope: CoroutineScope,
) : DeviceRepository {
    private val evidenceBuffer = mutableListOf<DeviceEvidence>()
    private val bufferLock = Mutex()

    private val _devices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    override val devices: StateFlow<List<DiscoveredDevice>> = _devices.asStateFlow()

    private val _scanState = MutableStateFlow<ScanState>(ScanState.Idle)
    override val scanState: StateFlow<ScanState> = _scanState.asStateFlow()

    private val _scannerStatuses = MutableStateFlow<List<ScannerStatus>>(emptyList())
    override val scannerStatuses: StateFlow<List<ScannerStatus>> = _scannerStatuses.asStateFlow()

    init {
        refreshScannerStatuses()
    }

    override fun refreshScannerStatuses() {
        _scannerStatuses.value = scanners.map { scanner ->
            ScannerStatus(
                scannerId = scanner.id,
                displayName = scanner.displayName,
                availability = scanner.availability(),
            )
        }
    }

    override suspend fun scan(config: ScanConfig) {
        refreshScannerStatuses()

        val usable = scanners.filter { config.isScannerEnabled(it.id) && it.availability().isReady }
        if (usable.isEmpty()) {
            _scanState.value = ScanState.Blocked(_scannerStatuses.value.filterNot { it.isReady })
            return
        }

        clearBuffer()
        _scanState.value = ScanState.Running(
            startedAtEpochMs = System.currentTimeMillis(),
            durationMillis = config.durationMillis,
            activeScanners = usable.map { it.displayName },
        )

        withTimeoutOrNull(config.durationMillis + GRACE_MILLIS) {
            coroutineScope {
                usable.forEach { scanner ->
                    launch(dispatchers.io) {
                        scanner.scan(config)
                            .catch { error ->

                                Logger.w(scanner.id, "Scanner falhou e foi ignorado", error)
                            }
                            .collect { evidence -> record(evidence) }
                    }
                }
            }
        }

        _scanState.value = ScanState.Finished(
            finishedAtEpochMs = System.currentTimeMillis(),
            deviceCount = _devices.value.size,
        )
    }

    override fun clear() {
        scope.launch {
            clearBuffer()
            _scanState.value = ScanState.Idle
        }
    }

    override suspend fun execute(
        device: DiscoveredDevice,
        command: ControlCommand,
    ): ControlResult = controllerRegistry.execute(device, command)

    override suspend fun pair(device: DiscoveredDevice, secret: String?): PairingOutcome {
        val endpoint = device.endpoints.firstOrNull { it.requiresPairing }
            ?: return PairingOutcome(true, "Este dispositivo nao precisa de pareamento.")

        val controller = controllerRegistry.controllerFor(endpoint)
            ?: return PairingOutcome(false, "Nenhum controlador conhece o protocolo deste aparelho.")

        return when (val result = controller.pair(endpoint, secret)) {
            is PairingResult.Success -> {
                reaggregate()
                PairingOutcome(true, result.message)
            }

            is PairingResult.AwaitingUserConfirmation ->
                PairingOutcome(false, result.instructions, awaitingUserAction = true)

            is PairingResult.Failed -> PairingOutcome(false, result.reason)
            PairingResult.NotRequired -> PairingOutcome(true, "Pareamento desnecessario.")
        }
    }

    override suspend fun setManualMacAddress(deviceId: String, macAddress: String?) {
        overridesStore.setMacAddress(deviceId, macAddress)
        reaggregate()
    }

    private suspend fun record(evidence: DeviceEvidence) {
        bufferLock.withLock { evidenceBuffer += evidence }
        reaggregate()
    }

    private suspend fun clearBuffer() {
        bufferLock.withLock { evidenceBuffer.clear() }
        _devices.value = emptyList()
    }

    private suspend fun reaggregate() {
        val snapshot = bufferLock.withLock { evidenceBuffer.toList() }
        val overrides = overridesStore.macAddresses()

        val aggregated = withContext(dispatchers.default) {
            val aggregator = DeviceAggregator(
                distanceEstimator = DistanceEstimator(),
            )
            withLanGateways(aggregator.aggregate(applyOverrides(snapshot, overrides)))
        }

        _devices.value = aggregated.map { controllerRegistry.withPairingState(it) }
    }

    /**
     * Cruza a lista inteira: um agente Windows rodando na rede pode desligar OUTROS PCs
     * Windows que nao tem agente proprio, via `shutdown /m`. Este passo liga os dois -
     * algo que o agregador, que olha cada aparelho isolado, nao teria como fazer.
     */
    private fun withLanGateways(devices: List<DiscoveredDevice>): List<DiscoveredDevice> {
        // Qualquer agente serve de gateway (adb roda em qualquer SO); so o `shutdown /m`
        // exige um agente Windows. Pegamos os dois tipos de ancora.
        val anyAgent = devices.firstNotNullOfOrNull { d ->
            d.endpoints.firstOrNull { it.controllerId == CONTROLLER_AGENT }
        } ?: return devices
        val windowsAgent = devices.firstOrNull {
            it.identity.osFamily == OsFamily.WINDOWS &&
                it.endpoints.any { e -> e.controllerId == CONTROLLER_AGENT }
        }?.endpoints?.firstOrNull { it.controllerId == CONTROLLER_AGENT }

        return devices.map { device ->
            val ip = device.ipAddress ?: return@map device
            val hasOwnAgent = device.endpoints.any { it.controllerId == CONTROLLER_AGENT }
            if (hasOwnAgent) return@map device

            val extra = when {
                // Outro PC Windows -> gateway via shutdown /m (precisa de agente Windows).
                device.identity.osFamily == OsFamily.WINDOWS && windowsAgent != null &&
                    ip != windowsAgent.host ->
                    ControlEndpoint(
                        controllerId = CONTROLLER_LAN_GATEWAY,
                        host = windowsAgent.host,
                        port = windowsAgent.port,
                        capabilities = setOf(ControlCapability.POWER_OFF, ControlCapability.REBOOT),
                        targetHost = ip,
                    )

                // Android com ADB alcancavel -> gateway via `adb reboot`.
                device.identity.osFamily == OsFamily.ANDROID && hasAdbReachable(device) ->
                    ControlEndpoint(
                        controllerId = CONTROLLER_ANDROID_GATEWAY,
                        host = anyAgent.host,
                        port = anyAgent.port,
                        capabilities = setOf(ControlCapability.POWER_OFF, ControlCapability.REBOOT),
                        targetHost = ip,
                    )

                else -> null
            }
            if (extra == null) device else device.copy(endpoints = device.endpoints + extra)
        }
    }

    private fun hasAdbReachable(device: DiscoveredDevice): Boolean =
        ADB_WIFI_PORT in device.openPorts ||
            device.services.any { it.contains("adb", ignoreCase = true) }

    private fun applyOverrides(
        evidence: List<DeviceEvidence>,
        overrides: Map<String, String>,
    ): List<DeviceEvidence> {
        if (overrides.isEmpty()) return evidence

        val extra = overrides.mapNotNull { (deviceId, mac) ->
            val anchor = deviceId.substringAfter(':', missingDelimiterValue = "")
            if (anchor.isBlank()) return@mapNotNull null
            DeviceEvidence(
                source = br.edu.deviceswitcher.core.model.DeviceSource.ARP,
                transport = br.edu.deviceswitcher.core.model.Transport.WIFI,
                observedAtEpochMs = System.currentTimeMillis(),
                ipAddress = anchor.takeIf { deviceId.startsWith("ip:") },
                macAddress = mac,
                bluetoothAddress = anchor.takeIf { deviceId.startsWith("bt:") },
            )
        }
        return evidence + extra
    }

    private companion object {
        const val GRACE_MILLIS = 2_000L
        const val CONTROLLER_AGENT = "companion-agent"
        const val CONTROLLER_LAN_GATEWAY = "lan-gateway"
        const val CONTROLLER_ANDROID_GATEWAY = "android-gateway"
        const val ADB_WIFI_PORT = 5555
    }
}
