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

    /** Comando contra OUTRO PC da rede, com o agente como intermediario (gateway). */
    const val PATH_REMOTE = "/v1/remote"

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
    // true quando este agente sabe desligar OUTROS PCs Windows da rede (via shutdown /m).
    @SerialName("can_gateway") val canGateway: Boolean = false,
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

/**
 * Comando que o agente executa contra OUTRO host da rede (gateway).
 *
 * @param method como o agente alcanca o alvo: "windows" usa `shutdown /m`;
 *   "android" usa `adb reboot` sobre a depuracao sem fio.
 */
@Serializable
data class RemoteCommandRequest(
    @SerialName("target") val target: String,
    @SerialName("capability") val capability: String,
    @SerialName("grace_seconds") val graceSeconds: Int = 0,
    @SerialName("force") val force: Boolean = false,
    @SerialName("method") val method: String = METHOD_WINDOWS,
) {
    companion object {
        const val METHOD_WINDOWS = "windows"
        const val METHOD_ANDROID = "android"
    }
}

@Serializable
data class CommandResponse(
    @SerialName("ok") val ok: Boolean,
    @SerialName("message") val message: String,
    @SerialName("executed_at") val executedAtEpochSeconds: Long = 0L,
)
