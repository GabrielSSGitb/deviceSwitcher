package br.edu.deviceswitcher.core.model

import kotlinx.serialization.Serializable

@Serializable
data class ControlEndpoint(
    val controllerId: String,
    val host: String,
    val port: Int,
    val capabilities: Set<ControlCapability>,

    val requiresPairing: Boolean = false,
)
