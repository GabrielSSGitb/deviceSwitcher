package br.edu.deviceswitcher.core.data

import br.edu.deviceswitcher.discovery.api.ScannerAvailability

sealed interface ScanState {
    data object Idle : ScanState

    data class Running(
        val startedAtEpochMs: Long,
        val durationMillis: Long,
        val activeScanners: List<String>,
    ) : ScanState

    data class Finished(
        val finishedAtEpochMs: Long,
        val deviceCount: Int,
    ) : ScanState

    data class Blocked(
        val reasons: List<ScannerStatus>,
    ) : ScanState
}

data class ScannerStatus(
    val scannerId: String,
    val displayName: String,
    val availability: ScannerAvailability,
) {
    val isReady: Boolean get() = availability.isReady

    val message: String
        get() = when (val state = availability) {
            is ScannerAvailability.Ready -> "Pronto"
            is ScannerAvailability.MissingPermission ->
                "Falta permissao: " + state.permissions.joinToString { it.substringAfterLast('.') }
            is ScannerAvailability.HardwareDisabled -> state.reason
            is ScannerAvailability.Unsupported -> state.reason
        }
}
