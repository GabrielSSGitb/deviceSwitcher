package br.edu.deviceswitcher.core.model.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Contrato entre o app Android e o agente companheiro instalado no computador.
 *
 * Este arquivo e compartilhado pelos dois lados (`:app` e `:agent-desktop` dependem de
 * `:core:model`), entao e impossivel um lado mudar o formato sem o outro quebrar em
 * tempo de compilacao - o jeito mais barato de manter protocolo em sincronia.
 *
 * ## Por que existe um agente
 * Nao ha protocolo universal para desligar um computador pela rede. Windows, macOS e
 * Linux nao expoem nada do tipo por padrao, e com razao: seria uma porta aberta para
 * qualquer um na mesma rede derrubar maquinas alheias. O agente e um servico que o
 * **dono da maquina** instala e autoriza explicitamente, dando o consentimento que o
 * sistema operacional nao da sozinho.
 *
 * ## Modelo de seguranca
 * 1. **Pareamento com codigo**: ao iniciar, o agente imprime um codigo de 6 digitos no
 *    terminal da maquina. So quem esta fisicamente na frente dela consegue ler.
 * 2. **Segredo compartilhado**: o pareamento devolve um segredo de 256 bits, guardado
 *    no app e no agente.
 * 3. **Assinatura HMAC-SHA256**: todo comando leva assinatura sobre
 *    `metodo|caminho|timestamp|nonce|corpo`. Sem o segredo nao da para forjar.
 * 4. **Janela de validade**: timestamps fora de [TIMESTAMP_TOLERANCE_SECONDS] sao
 *    rejeitados, o que impede repeticao de um comando capturado.
 * 5. **Somente rede local**: o agente recusa conexoes que nao venham de IP privado.
 */
object AgentProtocol {

    const val VERSION = 1

    /** Porta TCP do servidor HTTP de comandos. */
    const val DEFAULT_COMMAND_PORT = 48915

    /** Porta UDP que escuta o broadcast de descoberta. */
    const val DEFAULT_DISCOVERY_PORT = 48916

    /** Carga do broadcast enviado pelo app. Curta de proposito: cabe num datagrama minimo. */
    const val DISCOVERY_PROBE = "DEVICESWITCHER-DISCOVER/1"

    const val PATH_PAIR = "/v1/pair"
    const val PATH_COMMAND = "/v1/command"
    const val PATH_STATUS = "/v1/status"

    const val HEADER_TIMESTAMP = "X-DSW-Timestamp"
    const val HEADER_NONCE = "X-DSW-Nonce"
    const val HEADER_SIGNATURE = "X-DSW-Signature"
    const val HEADER_DEVICE_ID = "X-DSW-Device-Id"

    const val TIMESTAMP_TOLERANCE_SECONDS = 90L

    /** String assinada com HMAC-SHA256. A ordem dos campos faz parte do contrato. */
    fun signingPayload(
        method: String,
        path: String,
        timestampSeconds: Long,
        nonce: String,
        body: String,
    ): String = "$method|$path|$timestampSeconds|$nonce|$body"
}

/** Resposta do agente ao broadcast de descoberta. E o que da ao app o SO exato. */
@Serializable
data class AgentBeacon(
    @SerialName("protocol") val protocolVersion: Int = AgentProtocol.VERSION,
    @SerialName("agent_id") val agentId: String,
    @SerialName("hostname") val hostname: String,
    @SerialName("os") val os: String,
    @SerialName("os_version") val osVersion: String,
    @SerialName("arch") val architecture: String,
    @SerialName("model") val model: String? = null,
    @SerialName("manufacturer") val manufacturer: String? = null,
    @SerialName("mac") val macAddress: String? = null,
    @SerialName("command_port") val commandPort: Int = AgentProtocol.DEFAULT_COMMAND_PORT,
    @SerialName("capabilities") val capabilities: List<String> = emptyList(),
    @SerialName("paired") val alreadyPaired: Boolean = false,
)

@Serializable
data class PairRequest(
    @SerialName("device_id") val deviceId: String,
    @SerialName("device_name") val deviceName: String,
    @SerialName("code") val code: String,
)

@Serializable
data class PairResponse(
    @SerialName("ok") val ok: Boolean,
    @SerialName("secret") val secret: String? = null,
    @SerialName("message") val message: String,
)

@Serializable
data class CommandRequest(
    @SerialName("capability") val capability: String,
    @SerialName("grace_seconds") val graceSeconds: Int = 0,
    @SerialName("force") val force: Boolean = false,
)

@Serializable
data class CommandResponse(
    @SerialName("ok") val ok: Boolean,
    @SerialName("message") val message: String,
    @SerialName("executed_at") val executedAtEpochSeconds: Long = 0L,
)
