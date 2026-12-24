package br.edu.deviceswitcher.discovery.api

import br.edu.deviceswitcher.core.model.DeviceEvidence
import br.edu.deviceswitcher.core.model.Transport
import kotlinx.coroutines.flow.Flow

interface DeviceScanner {
    val id: String

    val displayName: String

    val transport: Transport

    fun availability(): ScannerAvailability

    fun scan(config: ScanConfig): Flow<DeviceEvidence>
}

sealed interface ScannerAvailability {
    data object Ready : ScannerAvailability

    data class MissingPermission(val permissions: List<String>) : ScannerAvailability

    data class HardwareDisabled(val reason: String) : ScannerAvailability

    data class Unsupported(val reason: String) : ScannerAvailability

    val isReady: Boolean get() = this is Ready
}
