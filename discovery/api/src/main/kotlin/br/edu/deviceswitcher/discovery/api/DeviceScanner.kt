package br.edu.deviceswitcher.discovery.api

import br.edu.deviceswitcher.core.model.DeviceEvidence
import br.edu.deviceswitcher.core.model.Transport
import kotlinx.coroutines.flow.Flow

/**
 * Uma tecnica de descoberta.
 *
 * Cada implementacao conhece exatamente um jeito de achar aparelhos (mDNS, SSDP, BLE,
 * varredura ARP...) e nao sabe que as outras existem. Quem combina tudo e o
 * `ScanOrchestrator`, em `:core:data`.
 *
 * ## Contrato
 * - [scan] emite [DeviceEvidence] conforme encontra, **sem acumular**: quem consome
 *   decide o que fazer com observacoes repetidas.
 * - O Flow termina sozinho quando [ScanConfig.durationMillis] se esgota.
 * - Cancelar a corrotina que coleta deve liberar sockets, locks de multicast e o radio.
 * - Um scanner indisponivel (hardware desligado, permissao negada) nao lanca excecao:
 *   devolve o motivo em [availability] e um Flow vazio.
 */
interface DeviceScanner {

    /** Identificador estavel usado em log e nas preferencias ("mdns", "ble", "arp-sweep"). */
    val id: String

    /** Nome exibido na tela de varredura. */
    val displayName: String

    val transport: Transport

    /** Checado antes de cada varredura: hardware ligado, permissoes concedidas. */
    fun availability(): ScannerAvailability

    fun scan(config: ScanConfig): Flow<DeviceEvidence>
}

/** Por que um scanner pode nao rodar - cada caso vira uma mensagem acionavel na UI. */
sealed interface ScannerAvailability {

    data object Ready : ScannerAvailability

    /** Falta permissao em tempo de execucao; [permissions] alimenta o pedido ao sistema. */
    data class MissingPermission(val permissions: List<String>) : ScannerAvailability

    /** O radio existe mas esta desligado (Bluetooth off, Wi-Fi off). */
    data class HardwareDisabled(val reason: String) : ScannerAvailability

    /** O aparelho nao tem esse hardware. */
    data class Unsupported(val reason: String) : ScannerAvailability

    val isReady: Boolean get() = this is Ready
}
