package br.edu.deviceswitcher.core.data

import br.edu.deviceswitcher.core.model.ControlCommand
import br.edu.deviceswitcher.core.model.ControlResult
import br.edu.deviceswitcher.core.model.DiscoveredDevice
import br.edu.deviceswitcher.discovery.api.ScanConfig
import kotlinx.coroutines.flow.StateFlow

/**
 * Fronteira entre a UI e tudo que e rede.
 *
 * As telas dependem desta interface, nunca de scanners ou controladores. Em teste de
 * ViewModel basta trocar por uma implementacao falsa - sem Wi-Fi, sem Bluetooth e sem
 * emulador.
 */
interface DeviceRepository {

    /** Lista consolidada, atualizada durante a varredura conforme chegam evidencias. */
    val devices: StateFlow<List<DiscoveredDevice>>

    val scanState: StateFlow<ScanState>

    val scannerStatuses: StateFlow<List<ScannerStatus>>

    /** Reavalia permissoes e hardware. Chamado ao abrir a tela e ao voltar do sistema. */
    fun refreshScannerStatuses()

    /** Roda uma varredura completa. Suspende ate o fim ou ate ser cancelada. */
    suspend fun scan(config: ScanConfig)

    fun clear()

    suspend fun execute(device: DiscoveredDevice, command: ControlCommand): ControlResult

    /**
     * Inicia o pareamento com um dispositivo.
     *
     * @param secret codigo de 6 digitos, quando o protocolo usa um. Protocolos que
     *   confirmam na propria tela do aparelho ignoram.
     */
    suspend fun pair(device: DiscoveredDevice, secret: String?): PairingOutcome

    /**
     * Associa um MAC informado a mao a um dispositivo, habilitando Wake-on-LAN.
     *
     * Existe porque o Android 10+ impede o app de descobrir o MAC dos vizinhos; sem
     * uma entrada manual o Wake-on-LAN seria inalcancavel para quase todo mundo.
     */
    suspend fun setManualMacAddress(deviceId: String, macAddress: String?)
}

/** Resultado de um pareamento, ja traduzido para o que a UI precisa dizer. */
data class PairingOutcome(
    val success: Boolean,
    val message: String,
    val awaitingUserAction: Boolean = false,
)
