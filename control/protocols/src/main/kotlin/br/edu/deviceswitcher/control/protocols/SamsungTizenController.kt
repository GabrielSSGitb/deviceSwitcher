package br.edu.deviceswitcher.control.protocols

import br.edu.deviceswitcher.control.api.DeviceController
import br.edu.deviceswitcher.control.api.PairingResult
import br.edu.deviceswitcher.control.api.PairingSecretStore
import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.ControlCommand
import br.edu.deviceswitcher.core.model.ControlEndpoint
import br.edu.deviceswitcher.core.model.ControlResult
import br.edu.deviceswitcher.core.model.fingerprint.KnownPorts
import java.util.Base64
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * Controla Smart TVs Samsung (Tizen) pela API de controle remoto embarcada.
 *
 * ## Fluxo
 * Abre um WebSocket em `/api/v2/channels/samsung.remote.control?name=<nome em Base64>`
 * e envia teclas no formato `KEY_POWER`, `KEY_VOLUP`, etc.
 *
 * Na primeira conexao a TV mostra "Permitir que este aparelho controle a TV?" e so
 * responde apos o dono aceitar. Aceito, ela devolve um **token** no primeiro quadro, e
 * esse token precisa acompanhar as conexoes seguintes - do contrario a TV pergunta de
 * novo toda vez.
 *
 * ## Porta 8001 contra 8002
 * Modelos de 2016 a 2019 usam 8001 em texto claro. De 2020 em diante a Samsung passou
 * a exigir 8002 com TLS - e o certificado e autoassinado, o que faz o OkHttp recusar a
 * conexao com a configuracao padrao.
 *
 * O app **nao** desliga a verificacao de certificado para contornar isso: aceitar
 * qualquer certificado abriria o app inteiro a interceptacao, e nao e aceitavel trocar
 * a seguranca de todo o trafego pela conveniencia de desligar uma TV. Quando so a 8002
 * estiver disponivel, o controlador reporta a limitacao em vez de burlar o TLS.
 *
 * ## KEY_POWER alterna, nao desliga
 * Na TV ligada, `KEY_POWER` desliga. Na TV em standby, liga. Nao existe comando
 * separado de "desligar" nesta API.
 */
class SamsungTizenController(
    private val secretStore: PairingSecretStore,
    private val deviceName: String,
    private val ioDispatcher: CoroutineDispatcher,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val client: OkHttpClient = defaultClient(),
) : DeviceController {

    override val id: String = CONTROLLER_ID
    override val displayName: String = "Samsung Tizen"

    override fun describe(command: ControlCommand): String = when (command.capability) {
        ControlCapability.POWER_OFF ->
            "Envia KEY_POWER. Em TVs Samsung esta tecla alterna: se a TV estiver em " +
                "standby, ela liga."
        else -> "Envia a tecla equivalente do controle remoto."
    }

    override suspend fun isPaired(endpoint: ControlEndpoint): Boolean =
        secretStore.secretFor(keyOf(endpoint)) != null

    override suspend fun pair(endpoint: ControlEndpoint, secret: String?): PairingResult {
        if (endpoint.port == KnownPorts.SAMSUNG_WSS) return tlsUnsupported()

        return withContext(ioDispatcher) {
            when (val outcome = openSession(endpoint, token = null)) {
                is SessionOutcome.Ready -> {
                    outcome.token?.let { secretStore.saveSecret(keyOf(endpoint), it) }
                    outcome.close()
                    if (outcome.token != null) {
                        PairingResult.Success("TV pareada; o token ficou salvo.")
                    } else {
                        PairingResult.AwaitingUserConfirmation(
                            "Aceite o pedido na tela da TV e tente parear novamente.",
                        )
                    }
                }

                is SessionOutcome.Failure -> PairingResult.Failed(outcome.reason)
            }
        }
    }

    override suspend fun execute(endpoint: ControlEndpoint, command: ControlCommand): ControlResult {
        val key = KEY_BY_CAPABILITY[command.capability]
            ?: return ControlResult.Unsupported(
                "A API da Samsung nao tem tecla para \"${command.capability.label}\".",
            )

        if (endpoint.port == KnownPorts.SAMSUNG_WSS) {
            return ControlResult.Rejected(
                id,
                "Esta TV so aceita conexao TLS na porta 8002 com certificado autoassinado. " +
                    "O app nao desativa a validacao de certificados para isso.",
            )
        }

        val token = secretStore.secretFor(keyOf(endpoint))

        return withContext(ioDispatcher) {
            when (val outcome = openSession(endpoint, token)) {
                is SessionOutcome.Failure -> ControlResult.Failed(id, outcome.reason)
                is SessionOutcome.Ready -> {
                    outcome.token?.takeIf { it != token }
                        ?.let { secretStore.saveSecret(keyOf(endpoint), it) }

                    val payload = json.encodeToString(
                        buildJsonObject {
                            put("method", "ms.remote.control")
                            put(
                                "params",
                                buildJsonObject {
                                    put("Cmd", "Click")
                                    put("DataOfCmd", key)
                                    put("Option", "false")
                                    put("TypeOfRemote", "SendRemoteKey")
                                },
                            )
                        },
                    )
                    val sent = outcome.socket.send(payload)
                    outcome.close()

                    if (sent) {
                        ControlResult.Accepted(id, "Tecla $key enviada para a TV.")
                    } else {
                        ControlResult.Failed(id, "O WebSocket da TV recusou o envio.")
                    }
                }
            }
        }
    }

    private fun openSession(endpoint: ControlEndpoint, token: String?): SessionOutcome {
        val encodedName = Base64.getEncoder().encodeToString(deviceName.toByteArray(Charsets.UTF_8))
        val url = buildString {
            append("ws://").append(endpoint.host).append(':').append(endpoint.port)
            append("/api/v2/channels/samsung.remote.control?name=").append(encodedName)
            if (token != null) append("&token=").append(token)
        }

        val messages = ArrayBlockingQueue<String>(MESSAGE_QUEUE_CAPACITY)
        val failures = ArrayBlockingQueue<String>(1)

        val socket = client.newWebSocket(
            Request.Builder().url(url).build(),
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    messages.offer(text)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    failures.offer(t.message ?: "conexao recusada")
                }
            },
        )

        // A TV manda um quadro "ms.channel.connect" assim que aceita; dentro dele vem o token.
        val handshake = messages.poll(HANDSHAKE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (handshake == null) {
            val reason = failures.poll() ?: "a TV nao respondeu ao handshake"
            runCatching { socket.close(NORMAL_CLOSURE, null) }
            return SessionOutcome.Failure("Nao foi possivel abrir a sessao: $reason.")
        }

        return SessionOutcome.Ready(socket = socket, token = extractToken(handshake))
    }

    private fun extractToken(message: String): String? = runCatching {
        json.parseToJsonElement(message)
            .jsonObject["data"]
            ?.jsonObject
            ?.get("token")
            ?.jsonPrimitive
            ?.content
    }.getOrNull()

    private fun tlsUnsupported() = PairingResult.Failed(
        "Esta TV expoe apenas a porta 8002 (TLS com certificado autoassinado), que o app " +
            "nao aceita por decisao de seguranca.",
    )

    private fun keyOf(endpoint: ControlEndpoint) = PairingSecretStore.keyOf(id, endpoint.host)

    private sealed interface SessionOutcome {
        data class Ready(val socket: WebSocket, val token: String?) : SessionOutcome {
            fun close() {
                runCatching { socket.close(NORMAL_CLOSURE, null) }
            }
        }

        data class Failure(val reason: String) : SessionOutcome
    }

    companion object {
        const val CONTROLLER_ID = "samsung-tizen"

        private const val MESSAGE_QUEUE_CAPACITY = 16
        private const val HANDSHAKE_TIMEOUT_SECONDS = 8L
        private const val NORMAL_CLOSURE = 1000

        private val KEY_BY_CAPABILITY = mapOf(
            ControlCapability.POWER_OFF to "KEY_POWER",
            ControlCapability.VOLUME_UP to "KEY_VOLUP",
            ControlCapability.VOLUME_DOWN to "KEY_VOLDOWN",
            ControlCapability.MUTE to "KEY_MUTE",
            ControlCapability.MEDIA_PLAY_PAUSE to "KEY_PLAY",
        )

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }
}
