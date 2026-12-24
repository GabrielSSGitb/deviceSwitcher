package br.edu.deviceswitcher.core.data

import br.edu.deviceswitcher.discovery.api.ScannerAvailability

/** Estado da varredura, consumido direto pela UI. */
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

    /**
     * Nenhum scanner pode rodar. Guarda o motivo de cada um para a UI oferecer a acao
     * certa - pedir permissao, ligar o Bluetooth ou conectar no Wi-Fi.
     */
    data class Blocked(
        val reasons: List<ScannerStatus>,
    ) : ScanState
}

/** Situacao de um scanner individual, para a UI mostrar o que esta ou nao participando. */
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
