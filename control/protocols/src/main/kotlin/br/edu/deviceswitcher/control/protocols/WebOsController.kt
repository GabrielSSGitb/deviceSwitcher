package br.edu.deviceswitcher.control.protocols

import br.edu.deviceswitcher.control.api.DeviceController
import br.edu.deviceswitcher.control.api.PairingResult
import br.edu.deviceswitcher.control.api.PairingSecretStore
import br.edu.deviceswitcher.core.common.Logger
import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.ControlCommand
import br.edu.deviceswitcher.core.model.ControlEndpoint
import br.edu.deviceswitcher.core.model.ControlResult
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient

class WebOsController(
    private val secretStore: PairingSecretStore,
    private val ioDispatcher: CoroutineDispatcher,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val client: OkHttpClient = defaultClient(),
) : DeviceController {
    override val id: String = CONTROLLER_ID
    override val displayName: String = "LG webOS"

    override fun describe(command: ControlCommand): String = when (command.capability) {
        ControlCapability.POWER_OFF ->
            "A TV entra em standby. O comando vai direto pela rede local, sem passar por nuvem."
        ControlCapability.MUTE -> "Alterna o mudo da TV."
        else -> "Envia o comando SSAP correspondente."
    }

    override suspend fun isPaired(endpoint: ControlEndpoint): Boolean =
        secretStore.secretFor(keyOf(endpoint)) != null

    override suspend fun pair(endpoint: ControlEndpoint, secret: String?): PairingResult =
        withContext(ioDispatcher) {
            runCatching {
                withTimeout(PAIRING_TIMEOUT_MILLIS) {
                    val session = WebOsSession(client, endpoint, json)
                    val clientKey = session.use { it.register(existingKey = null) }
                    if (clientKey != null) {
                        secretStore.saveSecret(keyOf(endpoint), clientKey)
                        PairingResult.Success("TV pareada. A chave ficou salva para as proximas vezes.")
                    } else {
                        PairingResult.Failed("A TV recusou o pareamento.")
                    }
                }
            }.getOrElse { error ->
                if (error is TimeoutCancellationException) {
                    PairingResult.AwaitingUserConfirmation(
                        "Aceite o pedido que apareceu na tela da TV usando o controle remoto " +
                            "e tente parear de novo.",
                    )
                } else {
                    Logger.w(CONTROLLER_ID, "Pareamento webOS falhou", error)
                    PairingResult.Failed("Nao foi possivel falar com a TV em ${endpoint.host}.", error)
                }
            }
        }

    override suspend fun execute(endpoint: ControlEndpoint, command: ControlCommand): ControlResult {
        val uri = URI_BY_CAPABILITY[command.capability]
            ?: return ControlResult.Unsupported(
                "O SSAP do webOS nao expoe \"${command.capability.label}\".",
            )

        val clientKey = secretStore.secretFor(keyOf(endpoint))
            ?: return ControlResult.PairingRequired(
                controllerId = id,
                instructions = "Pareie com a TV: ela vai mostrar um pedido de autorizacao na tela.",
            )

        return withContext(ioDispatcher) {
            runCatching {
                withTimeout(COMMAND_TIMEOUT_MILLIS) {
                    WebOsSession(client, endpoint, json).use { session ->
                        val registered = session.register(existingKey = clientKey)
                        if (registered == null) {
                            secretStore.forget(keyOf(endpoint))
                            return@use ControlResult.PairingRequired(
                                controllerId = id,
                                instructions = "A TV esqueceu este celular. Pareie novamente.",
                            )
                        }
                        session.request(uri)
                        ControlResult.Accepted(id, "Comando aceito pela TV.")
                    }
                }
            }.getOrElse { error ->
                ControlResult.Failed(id, "A TV em ${endpoint.host} nao respondeu a tempo.", error)
            }
        }
    }

    private fun keyOf(endpoint: ControlEndpoint) = PairingSecretStore.keyOf(id, endpoint.host)

    companion object {
        const val CONTROLLER_ID = "webos-ssap"

        private const val PAIRING_TIMEOUT_MILLIS = 30_000L
        private const val COMMAND_TIMEOUT_MILLIS = 8_000L

        private val URI_BY_CAPABILITY = mapOf(
            ControlCapability.POWER_OFF to "ssap://system/turnOff",
            ControlCapability.VOLUME_UP to "ssap://audio/volumeUp",
            ControlCapability.VOLUME_DOWN to "ssap://audio/volumeDown",
            ControlCapability.MUTE to "ssap://audio/setMute",
        )

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()

        internal fun registerPayload(clientKey: String?): JsonObject = buildJsonObject {
            put("type", "register")
            put("id", "register_0")
            put(
                "payload",
                buildJsonObject {
                    if (clientKey != null) put("client-key", clientKey)
                    put("forcePairing", false)
                    put("pairingType", "PROMPT")
                    put(
                        "manifest",
                        buildJsonObject {
                            put("manifestVersion", 1)
                            put("appVersion", "1.0")
                            put(
                                "permissions",
                                kotlinx.serialization.json.buildJsonArray {
                                    add(kotlinx.serialization.json.JsonPrimitive("CONTROL_POWER"))
                                    add(kotlinx.serialization.json.JsonPrimitive("CONTROL_AUDIO"))
                                    add(kotlinx.serialization.json.JsonPrimitive("READ_TV_CURRENT_CHANNEL"))
                                },
                            )
                        },
                    )
                },
            )
        }

        internal fun extractClientKey(message: String, json: Json): String? = runCatching {
            val root = json.parseToJsonElement(message).jsonObject
            if (root["type"]?.jsonPrimitive?.content != "registered") return null
            root["payload"]?.jsonObject?.get("client-key")?.jsonPrimitive?.content
        }.getOrNull()
    }
}
