package br.edu.deviceswitcher.core.data

import br.edu.deviceswitcher.control.api.ControllerRegistry
import br.edu.deviceswitcher.control.api.PairingResult
import br.edu.deviceswitcher.core.common.AppDispatchers
import br.edu.deviceswitcher.core.common.Logger
import br.edu.deviceswitcher.core.model.ControlCommand
import br.edu.deviceswitcher.core.model.ControlResult
import br.edu.deviceswitcher.core.model.DeviceEvidence
import br.edu.deviceswitcher.core.model.DiscoveredDevice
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

/**
 * Orquestra os scanners, funde os resultados e expoe uma lista unica para a UI.
 *
 * ## Desenho do fluxo
 * Cada scanner e um `Flow<DeviceEvidence>` independente. Todos rodam **em paralelo**
 * dentro de uma janela de tempo. Cada evidencia que chega entra num buffer, o
 * [DeviceAggregator] refaz a fusao e a lista e republicada.
 *
 * ## Por que reagregar tudo a cada evidencia, em vez de atualizar incrementalmente
 * Porque a fusao e transitiva e **retroativa**: a quinta evidencia pode revelar que o
 * que parecia dois aparelhos sempre foi um so. Atualizacao incremental exigiria desfazer
 * agrupamentos antigos. Com algumas dezenas de evidencias, refazer tudo custa
 * microssegundos - complexidade a mais aqui nao se pagaria.
 *
 * O trabalho acontece em [AppDispatchers.default] para nao segurar a thread principal.
 */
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

        // withTimeoutOrNull encerra a janela sem transformar o fim normal em erro:
        // atingir o tempo limite e o caminho esperado, nao uma falha. O coroutineScope
        // interno garante que o estouro do tempo cancele todos os scanners - se eles
        // fossem lancados em `scope`, continuariam rodando depois da janela.
        withTimeoutOrNull(config.durationMillis + GRACE_MILLIS) {
            coroutineScope {
                usable.forEach { scanner ->
                    launch(dispatchers.io) {
                        scanner.scan(config)
                            .catch { error ->
                                // Um scanner que quebra nao pode derrubar os outros: se o
                                // Bluetooth falhar, a varredura de rede ainda tem valor.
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
                reaggregate() // o dispositivo deixa de exigir pareamento na UI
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

    // ------------------------------------------------------------------ interno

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

        _devices.value = withContext(dispatchers.default) {
            val aggregator = DeviceAggregator(
                distanceEstimator = DistanceEstimator(),
            )
            aggregator.aggregate(applyOverrides(snapshot, overrides))
        }
    }

    /**
     * Injeta os MACs digitados pelo usuario como se fossem evidencia descoberta.
     *
     * Entrar pela porta da frente - virando [DeviceEvidence] antes da agregacao - faz o
     * MAC manual participar da fusao, da identificacao por OUI e da criacao do endpoint
     * de Wake-on-LAN exatamente como um MAC descoberto participaria. Enxertar depois da
     * agregacao exigiria duplicar toda essa logica.
     */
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
        /** Folga para os scanners fecharem sockets depois da janela principal. */
        const val GRACE_MILLIS = 2_000L
    }
}
