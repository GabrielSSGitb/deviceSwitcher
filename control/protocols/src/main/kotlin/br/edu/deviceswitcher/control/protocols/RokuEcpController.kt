package br.edu.deviceswitcher.control.protocols

import br.edu.deviceswitcher.control.api.DeviceController
import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.ControlCommand
import br.edu.deviceswitcher.core.model.ControlEndpoint
import br.edu.deviceswitcher.core.model.ControlResult
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Controla aparelhos Roku pelo ECP (External Control Protocol).
 *
 * ## O protocolo mais simples que existe aqui
 * Um POST HTTP sem corpo e sem autenticacao:
 * `POST http://<ip>:8060/keypress/PowerOff`. E isso. O Roku aceita de qualquer um na
 * mesma rede, por design - a Roku assume que estar na LAN ja e autorizacao suficiente.
 *
 * Por isso este e o unico controlador com `requiresPairing = false`, e tambem o motivo
 * de ele aparecer bem no topo da ordem de preferencia: quando ha um Roku, funciona.
 *
 * ## Detalhe de comportamento
 * `PowerOff` manda o aparelho para standby, nao corta a energia. Streaming sticks nao
 * tem desligamento real - a tomada continua alimentando. E o maximo que o protocolo faz,
 * e a UI diz isso na confirmacao.
 */
class RokuEcpController(
    private val ioDispatcher: CoroutineDispatcher,
    private val client: OkHttpClient = defaultClient(),
) : DeviceController {

    override val id: String = CONTROLLER_ID
    override val displayName: String = "Roku ECP"

    override fun describe(command: ControlCommand): String = when (command.capability) {
        ControlCapability.POWER_OFF ->
            "O Roku entra em standby. Streaming sticks nao desligam de fato: a energia continua."
        ControlCapability.MUTE -> "Alterna o mudo."
        ControlCapability.VOLUME_UP, ControlCapability.VOLUME_DOWN -> "Ajusta o volume em um passo."
        ControlCapability.MEDIA_PLAY_PAUSE -> "Alterna entre reproduzir e pausar."
        else -> "Envia a tecla equivalente pelo Roku ECP."
    }

    override suspend fun execute(endpoint: ControlEndpoint, command: ControlCommand): ControlResult {
        val key = KEY_BY_CAPABILITY[command.capability]
            ?: return ControlResult.Unsupported(
                "O Roku ECP nao tem tecla para \"${command.capability.label}\".",
            )

        val request = Request.Builder()
            .url("http://${endpoint.host}:${endpoint.port}/keypress/$key")
            .post(EMPTY_BODY)
            .build()

        return withContext(ioDispatcher) {
            runCatching {
                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        ControlResult.Accepted(id, "Tecla $key aceita pelo Roku.")
                    } else {
                        ControlResult.Rejected(id, "O Roku respondeu HTTP ${response.code}.")
                    }
                }
            }.getOrElse { error ->
                ControlResult.Failed(id, "Sem resposta do Roku em ${endpoint.host}.", error)
            }
        }
    }

    companion object {
        const val CONTROLLER_ID = "roku-ecp"

        private val EMPTY_BODY = ByteArray(0).toRequestBody(null)

        private val KEY_BY_CAPABILITY = mapOf(
            ControlCapability.POWER_OFF to "PowerOff",
            ControlCapability.VOLUME_UP to "VolumeUp",
            ControlCapability.VOLUME_DOWN to "VolumeDown",
            ControlCapability.MUTE to "VolumeMute",
            ControlCapability.MEDIA_PLAY_PAUSE to "Play",
        )

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .build()
    }
}
