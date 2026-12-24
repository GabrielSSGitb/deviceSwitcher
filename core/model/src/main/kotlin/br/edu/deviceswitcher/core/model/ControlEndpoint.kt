package br.edu.deviceswitcher.core.model

import kotlinx.serialization.Serializable

@Serializable
data class ControlEndpoint(
    val controllerId: String,
    val host: String,
    val port: Int,
    val capabilities: Set<ControlCapability>,

    val requiresPairing: Boolean = false,

    /**
     * Quando o comando nao vai direto ao aparelho, mas passa por um intermediario.
     *
     * Caso de uso: desligar outro PC Windows que nao tem o agente. O comando e enviado
     * ao [host] (onde ha um agente), e o agente executa `shutdown /m \\targetHost`
     * contra o [targetHost]. Null para endpoints diretos (a maioria).
     */
    val targetHost: String? = null,
)
