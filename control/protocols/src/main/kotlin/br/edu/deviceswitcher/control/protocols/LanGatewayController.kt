package br.edu.deviceswitcher.control.protocols

import br.edu.deviceswitcher.control.api.DeviceController
import br.edu.deviceswitcher.core.common.Logger
import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.ControlCommand
import br.edu.deviceswitcher.core.model.ControlEndpoint
import br.edu.deviceswitcher.core.model.ControlResult
import br.edu.deviceswitcher.core.model.protocol.AgentProtocol
import br.edu.deviceswitcher.core.model.protocol.CommandResponse
import br.edu.deviceswitcher.core.model.protocol.RemoteCommandRequest
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Desliga/reinicia outro PC Windows da rede usando um agente como intermediario.
 *
 * ## O problema que resolve
 * Um segundo PC Windows, sem o agente instalado, nao expoe nenhum caminho de controle
 * proprio. Mas o Windows tem o comando nativo `shutdown /m \\host`, que desliga outra
 * maquina da rede. Este controlador manda o alvo para um agente Windows que **ja** esta
 * rodando ([ControlEndpoint.host]), e o agente executa o `shutdown /m` contra o
 * [ControlEndpoint.targetHost].
 *
 * ## Requisitos reais (e por que pode falhar)
 * O `shutdown /m` so funciona se o usuario que roda o agente tiver direitos de admin no
 * alvo e as portas RPC (135/445) estiverem abertas la. Quando nao da, o proprio Windows
 * devolve "Acesso negado" ou "Caminho de rede nao encontrado", e esse erro chega
 * limpo ate o app - sem fingir que funcionou.
 */
class LanGatewayController(
    override val id: String,
    private val method: String,
    private val ioDispatcher: CoroutineDispatcher,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val client: OkHttpClient = defaultClient(),
) : DeviceController {

    override val displayName: String = when (method) {
        RemoteCommandRequest.METHOD_ANDROID -> "Desligar Android via agente (ADB)"
        else -> "Desligar via agente (gateway)"
    }

    override fun describe(command: ControlCommand): String = when {
        method == RemoteCommandRequest.METHOD_ANDROID ->
            "Pede ao agente que desligue/reinicie este Android por ADB. Exige a Depuracao " +
                "sem fio ligada e autorizada no aparelho."
        command.capability == ControlCapability.POWER_OFF ->
            "Pede ao agente Windows que ele desligue este outro PC (shutdown /m). " +
                "Exige que voce tenha admin no destino."
        command.capability == ControlCapability.REBOOT ->
            "Pede ao agente que reinicie este outro PC pela rede."
        else -> "Encaminha o comando pelo agente."
    }

    override suspend fun execute(endpoint: ControlEndpoint, command: ControlCommand): ControlResult {
        val target = endpoint.targetHost
            ?: return ControlResult.Unsupported("Endpoint de gateway sem host de destino.")

        val body = json.encodeToString(
            RemoteCommandRequest(
                target = target,
                capability = command.capability.name,
                graceSeconds = command.graceSeconds,
                force = command.force,
                method = method,
            ),
        )
        val request = Request.Builder()
            .url("http://${endpoint.host}:${endpoint.port}${AgentProtocol.PATH_REMOTE}")
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return withContext(ioDispatcher) {
            runCatching {
                client.newCall(request).execute().use { response ->
                    val parsed = json.decodeFromString<CommandResponse>(response.body.string())
                    when {
                        parsed.ok -> ControlResult.Accepted(id, parsed.message)
                        // "Acesso negado", "Caminho de rede nao encontrado" etc. vem aqui.
                        else -> ControlResult.Rejected(id, parsed.message)
                    }
                }
            }.getOrElse { error ->
                if (error is IOException) {
                    ControlResult.Failed(id, "Sem resposta do agente em ${endpoint.host}.", error)
                } else {
                    Logger.w(id, "Resposta inesperada do gateway", error)
                    ControlResult.Failed(id, "Resposta do agente em formato inesperado.", error)
                }
            }
        }
    }

    companion object {
        const val CONTROLLER_WINDOWS = "lan-gateway"
        const val CONTROLLER_ANDROID = "android-gateway"

        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
}
