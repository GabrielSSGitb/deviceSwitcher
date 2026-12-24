package br.edu.deviceswitcher.core.model

import kotlinx.serialization.Serializable

/**
 * Caminho concreto de controle descoberto para um dispositivo.
 *
 * Um dispositivo pode ter varios: uma Smart TV LG pode expor Wake-on-LAN (MAC conhecido)
 * e webOS SSAP (porta 3000) ao mesmo tempo.
 */
@Serializable
data class ControlEndpoint(
    /** Identificador do controlador que sabe usar este endpoint (ex.: "webos-ssap"). */
    val controllerId: String,
    val host: String,
    val port: Int,
    val capabilities: Set<ControlCapability>,
    /** true quando o endpoint exige pareamento e ele ainda nao foi concluido. */
    val requiresPairing: Boolean = false,
)
