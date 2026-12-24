package br.edu.deviceswitcher.control.api

import br.edu.deviceswitcher.core.model.ControlCommand
import br.edu.deviceswitcher.core.model.ControlEndpoint
import br.edu.deviceswitcher.core.model.ControlResult

/**
 * Sabe falar **um** protocolo de controle.
 *
 * Adicionar suporte a uma marca nova de TV e escrever uma classe que implementa esta
 * interface e registra-la no [ControllerRegistry]. Nada mais no app muda - nem a UI,
 * nem a descoberta, nem o modelo.
 */
interface DeviceController {

    /** Deve bater com [ControlEndpoint.controllerId]. */
    val id: String

    val displayName: String

    /**
     * Texto curto mostrado na confirmacao, explicando o que vai acontecer de fato.
     * Ex.: "A TV entra em standby; o comando chega pela rede local, sem nuvem."
     */
    fun describe(command: ControlCommand): String

    suspend fun execute(endpoint: ControlEndpoint, command: ControlCommand): ControlResult

    /**
     * Executa o pareamento exigido pelo protocolo.
     *
     * @param secret codigo digitado pelo usuario, quando o protocolo usa um (agente
     *   companheiro). Protocolos que confirmam na propria tela do aparelho (webOS,
     *   Samsung) ignoram este parametro.
     */
    suspend fun pair(endpoint: ControlEndpoint, secret: String?): PairingResult =
        PairingResult.NotRequired

    /** true quando ja existe credencial salva e o endpoint pode ser usado direto. */
    suspend fun isPaired(endpoint: ControlEndpoint): Boolean = true
}

sealed interface PairingResult {

    data object NotRequired : PairingResult

    data class Success(val message: String) : PairingResult

    /** O aparelho mostrou um pedido de confirmacao e o app deve esperar o usuario aceitar. */
    data class AwaitingUserConfirmation(val instructions: String) : PairingResult

    data class Failed(val reason: String, val cause: Throwable? = null) : PairingResult
}
