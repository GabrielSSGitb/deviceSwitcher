package br.edu.deviceswitcher.core.data

import br.edu.deviceswitcher.core.model.ControlCommand
import br.edu.deviceswitcher.core.model.ControlResult
import br.edu.deviceswitcher.core.model.DiscoveredDevice
import br.edu.deviceswitcher.discovery.api.ScanConfig
import kotlinx.coroutines.flow.StateFlow

interface DeviceRepository {
    val devices: StateFlow<List<DiscoveredDevice>>

    val scanState: StateFlow<ScanState>

    val scannerStatuses: StateFlow<List<ScannerStatus>>

    fun refreshScannerStatuses()

    suspend fun scan(config: ScanConfig)

    fun clear()

    suspend fun execute(device: DiscoveredDevice, command: ControlCommand): ControlResult

    suspend fun pair(device: DiscoveredDevice, secret: String?): PairingOutcome

    suspend fun setManualMacAddress(deviceId: String, macAddress: String?)
}

data class PairingOutcome(
    val success: Boolean,
    val message: String,
    val awaitingUserAction: Boolean = false,
)
