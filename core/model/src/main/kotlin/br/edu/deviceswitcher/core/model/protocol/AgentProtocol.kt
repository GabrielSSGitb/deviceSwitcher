package br.edu.deviceswitcher.core.model.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

object AgentProtocol {
    const val VERSION = 1

    const val DEFAULT_COMMAND_PORT = 48915

    const val DEFAULT_DISCOVERY_PORT = 48916

    const val DISCOVERY_PROBE = "DEVICESWITCHER-DISCOVER/1"

    const val PATH_PAIR = "/v1/pair"
    const val PATH_COMMAND = "/v1/command"
    const val PATH_STATUS = "/v1/status"

    const val HEADER_TIMESTAMP = "X-DSW-Timestamp"
    const val HEADER_NONCE = "X-DSW-Nonce"
    const val HEADER_SIGNATURE = "X-DSW-Signature"
    const val HEADER_DEVICE_ID = "X-DSW-Device-Id"

    const val TIMESTAMP_TOLERANCE_SECONDS = 90L

    fun signingPayload(
        method: String,
        path: String,
        timestampSeconds: Long,
        nonce: String,
        body: String,
    ): String = "$method|$path|$timestampSeconds|$nonce|$body"
}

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
    @SerialName("requires_pairing") val requiresPairing: Boolean = true,
    @SerialName("ipv4") val ipv4Addresses: List<String> = emptyList(),
    @SerialName("gateway") val gateway: String? = null,
    @SerialName("dns") val dnsServers: List<String> = emptyList(),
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
