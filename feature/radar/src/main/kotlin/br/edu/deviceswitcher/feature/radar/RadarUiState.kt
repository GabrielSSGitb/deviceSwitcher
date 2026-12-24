package br.edu.deviceswitcher.feature.radar

import br.edu.deviceswitcher.core.data.ScanState
import br.edu.deviceswitcher.core.data.ScannerStatus
import br.edu.deviceswitcher.core.model.DeviceKind
import br.edu.deviceswitcher.core.model.DiscoveredDevice

/**
 * Tudo que a tela de radar precisa desenhar, num unico objeto imutavel.
 *
 * Estado em um objeto so - em vez de varios `StateFlow` separados - garante que a UI
 * nunca renderize uma combinacao impossivel, como "varredura terminada" junto de uma
 * lista ainda vazia de um ciclo anterior.
 */
data class RadarUiState(
    val devices: List<DiscoveredDevice> = emptyList(),
    val scanState: ScanState = ScanState.Idle,
    val scannerStatuses: List<ScannerStatus> = emptyList(),
    val activeFilter: DeviceFilter = DeviceFilter.ALL,
    val searchQuery: String = "",
    val message: String? = null,
) {
    val isScanning: Boolean get() = scanState is ScanState.Running

    /** Permissoes que ainda faltam, juntas e sem repeticao, para um unico pedido ao sistema. */
    val missingPermissions: List<String>
        get() = scannerStatuses
            .mapNotNull {
                (it.availability as? br.edu.deviceswitcher.discovery.api.ScannerAvailability.MissingPermission)
                    ?.permissions
            }
            .flatten()
            .distinct()

    val visibleDevices: List<DiscoveredDevice>
        get() = devices
            .filter { activeFilter.matches(it) }
            .filter { device ->
                searchQuery.isBlank() ||
                    device.displayName.contains(searchQuery, ignoreCase = true) ||
                    device.ipAddress?.contains(searchQuery) == true ||
                    device.identity.summary.contains(searchQuery, ignoreCase = true)
            }

    val hasBlockingIssue: Boolean
        get() = scannerStatuses.isNotEmpty() && scannerStatuses.none { it.isReady }
}

/** Filtros da barra de chips. */
enum class DeviceFilter(val label: String) {
    ALL("Todos"),
    CONTROLLABLE("Controlaveis"),
    COMPUTERS("Computadores"),
    TVS("TVs e media players"),
    PHONES("Celulares e tablets"),
    OTHERS("Outros"),
    ;

    fun matches(device: DiscoveredDevice): Boolean = when (this) {
        ALL -> true
        CONTROLLABLE -> device.isControllable
        COMPUTERS -> device.identity.kind == DeviceKind.COMPUTER
        TVS -> device.identity.kind in setOf(DeviceKind.TV, DeviceKind.STREAMING_STICK)
        PHONES -> device.identity.kind in setOf(DeviceKind.PHONE, DeviceKind.TABLET)
        OTHERS -> device.identity.kind in setOf(
            DeviceKind.SPEAKER,
            DeviceKind.PRINTER,
            DeviceKind.ROUTER,
            DeviceKind.IOT,
            DeviceKind.WEARABLE,
            DeviceKind.UNKNOWN,
        )
    }
}
