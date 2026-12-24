package br.edu.deviceswitcher.control.protocols

import br.edu.deviceswitcher.control.api.DeviceController
import br.edu.deviceswitcher.control.api.PairingResult
import br.edu.deviceswitcher.control.api.PairingSecretStore
import br.edu.deviceswitcher.core.common.Logger
import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.ControlCommand
import br.edu.deviceswitcher.core.model.ControlEndpoint
import br.edu.deviceswitcher.core.model.ControlResult
import br.edu.deviceswitcher.core.model.protocol.AgentProtocol
import br.edu.deviceswitcher.core.model.protocol.CommandRequest
import br.edu.deviceswitcher.core.model.protocol.HmacSigner
import br.edu.deviceswitcher.core.model.protocol.CommandResponse
import br.edu.deviceswitcher.core.model.protocol.PairRequest
import br.edu.deviceswitcher.core.model.protocol.PairResponse
import java.io.IOException
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Desliga, reinicia, suspende e bloqueia computadores que rodam o agente companheiro.
 *
 * ## Por que este e o unico caminho real para desktops
 * Windows, macOS e Linux nao aceitam "desligue-se" vindo da rede. Nao e limitacao de
 * API do Android: simplesmente nao existe esse servico ligado por padrao em nenhum dos
 * tres. O que existe sao solucoes que exigem configuracao do dono da maquina - conta de
 * dominio com WMI/RPC no Windows, SSH no Linux e no macOS. O agente e a versao
 * explicita e minima dessa mesma ideia: um servico que o dono instala e autoriza.
 *
 * ## Como o comando e autenticado
 * Cada requisicao leva `timestamp`, `nonce` e uma assinatura HMAC-SHA256 do conjunto
 * `metodo|caminho|timestamp|nonce|corpo`, usando o segredo trocado no pareamento.
 * Quem capturar o trafego nao consegue reenviar o comando depois da janela de
 * [AgentProtocol.TIMESTAMP_TOLERANCE_SECONDS], nem forjar um novo sem o segredo.
 */
class CompanionAgentController(
    private val secretStore: PairingSecretStore,
    private val deviceId: String,
    private val deviceName: String,
    private val ioDispatcher: CoroutineDispatcher,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val client: OkHttpClient = defaultClient(),
) : DeviceController {

    override val id: String = CONTROLLER_ID
    override val displayName: String = "Agente DeviceSwitcher"

    override fun describe(command: ControlCommand): String = when (command.capability) {
        ControlCapability.POWER_OFF ->
            "O computador vai desligar de verdade" +
                if (command.graceSeconds > 0) ", apos ${command.graceSeconds}s de aviso na tela." else "."
        ControlCapability.REBOOT -> "O computador vai reiniciar."
        ControlCapability.SLEEP -> "O computador vai entrar em suspensao."
        ControlCapability.LOCK -> "A sessao do usuario sera bloqueada; nada e fechado."
        else -> "Comando enviado ao agente instalado no computador."
    }

    override suspend fun isPaired(endpoint: ControlEndpoint): Boolean =
        secretStore.secretFor(keyOf(endpoint)) != null

    override suspend fun pair(endpoint: ControlEndpoint, secret: String?): PairingResult {
        val code = secret?.trim()
        if (code.isNullOrEmpty()) {
            return PairingResult.Failed(
                "Digite o codigo de 6 digitos que o agente mostrou no terminal do computador.",
            )
        }

        val body = json.encodeToString(
            PairRequest(deviceId = deviceId, deviceName = deviceName, code = code),
        )
        val request = Request.Builder()
            .url(urlFor(endpoint, AgentProtocol.PATH_PAIR))
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return withContext(ioDispatcher) {
            runCatching {
                client.newCall(request).execute().use { response ->
                    val payload = response.body?.string().orEmpty()
                    val parsed = json.decodeFromString<PairResponse>(payload)
                    val issuedSecret = parsed.secret
                    if (parsed.ok && issuedSecret != null) {
                        secretStore.saveSecret(keyOf(endpoint), issuedSecret)
                        PairingResult.Success(parsed.message)
                    } else {
                        PairingResult.Failed(parsed.message)
                    }
                }
            }.getOrElse { error ->
                Logger.w(CONTROLLER_ID, "Pareamento com ${endpoint.host} falhou", error)
                PairingResult.Failed(
                    "Nao foi possivel falar com o agente em ${endpoint.host}:${endpoint.port}.",
                    error,
                )
            }
        }
    }

    override suspend fun execute(endpoint: ControlEndpoint, command: ControlCommand): ControlResult {
        val secret = secretStore.secretFor(keyOf(endpoint))
            ?: return ControlResult.PairingRequired(
                controllerId = id,
                instructions = "Pareie com este computador: rode o agente nele e digite aqui o " +
                    "codigo de 6 digitos que aparecer no terminal.",
            )

        val body = json.encodeToString(
            CommandRequest(
                capability = command.capability.name,
                graceSeconds = command.graceSeconds,
                force = command.force,
            ),
        )

        val timestamp = System.currentTimeMillis() / MILLIS_PER_SECOND
        val nonce = newNonce()
        val signature = HmacSigner.sign(
            secret = secret,
            payload = AgentProtocol.signingPayload(
                method = "POST",
                path = AgentProtocol.PATH_COMMAND,
                timestampSeconds = timestamp,
                nonce = nonce,
                body = body,
            ),
        )

        val request = Request.Builder()
            .url(urlFor(endpoint, AgentProtocol.PATH_COMMAND))
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .header(AgentProtocol.HEADER_DEVICE_ID, deviceId)
            .header(AgentProtocol.HEADER_TIMESTAMP, timestamp.toString())
            .header(AgentProtocol.HEADER_NONCE, nonce)
            .header(AgentProtocol.HEADER_SIGNATURE, signature)
            .build()

        return withContext(ioDispatcher) {
            runCatching {
                client.newCall(request).execute().use { response ->
                    val payload = response.body?.string().orEmpty()
                    when {
                        response.code == HTTP_UNAUTHORIZED -> {
                            // O agente foi reinstalado ou o pareamento foi revogado la.
                            secretStore.forget(keyOf(endpoint))
                            ControlResult.PairingRequired(
                                controllerId = id,
                                instructions = "O agente nao reconhece mais este celular. Pareie de novo.",
                            )
                        }

                        response.isSuccessful -> {
                            val parsed = json.decodeFromString<CommandResponse>(payload)
                            if (parsed.ok) {
                                ControlResult.Accepted(id, parsed.message)
                            } else {
                                ControlResult.Rejected(id, parsed.message)
                            }
                        }

                        else -> ControlResult.Rejected(id, "O agente respondeu HTTP ${response.code}.")
                    }
                }
            }.getOrElse { error ->
                if (error is IOException) {
                    ControlResult.Failed(
                        id,
                        "Sem resposta do agente em ${endpoint.host}:${endpoint.port}. " +
                            "Ele ainda esta rodando?",
                        error,
                    )
                } else {
                    ControlResult.Failed(id, "Resposta do agente em formato inesperado.", error)
                }
            }
        }
    }

    private fun keyOf(endpoint: ControlEndpoint) = PairingSecretStore.keyOf(id, endpoint.host)

    private fun urlFor(endpoint: ControlEndpoint, path: String) =
        "http://${endpoint.host}:${endpoint.port}$path"

    private fun newNonce(): String {
        val bytes = ByteArray(NONCE_BYTES)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val CONTROLLER_ID = "companion-agent"

        private const val HTTP_UNAUTHORIZED = 401
        private const val NONCE_BYTES = 12
        private const val MILLIS_PER_SECOND = 1000L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        /**
         * Timeouts curtos de proposito: o agente esta na mesma LAN, a poucos
         * milissegundos. Esperar 30 s por um host que nao responde so trava a UI.
         */
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
}
