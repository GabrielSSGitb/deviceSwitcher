package br.edu.deviceswitcher.control.protocols

import br.edu.deviceswitcher.control.api.DeviceController
import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.ControlCommand
import br.edu.deviceswitcher.core.model.ControlEndpoint
import br.edu.deviceswitcher.core.model.ControlResult
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Liga computadores por Wake-on-LAN.
 *
 * ## O que e o pacote magico
 * Seis bytes 0xFF seguidos do endereco MAC repetido 16 vezes - 102 bytes no total,
 * mandados em broadcast UDP. A placa de rede, mesmo com a maquina desligada, fica
 * ouvindo por esse padrao e aciona a fonte. Nao ha resposta: o protocolo e de mao
 * unica e nao confirma nada.
 *
 * ## Por que WoL **nao** desliga
 * Ele nasceu para ligar. Desligar exige software rodando no sistema, o que e
 * exatamente o papel do [CompanionAgentController]. Um app que prometa "desligar por
 * Wake-on-LAN" esta prometendo o que o protocolo nao faz.
 *
 * ## Pre-requisitos no computador alvo
 * 1. "Wake on Magic Packet" habilitado na BIOS/UEFI;
 * 2. a mesma opcao habilitada no driver da placa de rede;
 * 3. no Windows, inicializacao rapida desligada - com ela ativa o desligamento e na
 *    verdade uma hibernacao e a placa fica sem energia.
 *
 * O app nao consegue verificar nada disso remotamente, entao o resultado e sempre
 * "pacote enviado", nunca "ligou".
 */
class WakeOnLanController(
    private val ioDispatcher: CoroutineDispatcher,
) : DeviceController {

    override val id: String = CONTROLLER_ID
    override val displayName: String = "Wake-on-LAN"

    override fun describe(command: ControlCommand): String =
        "Envia o pacote magico em broadcast. O protocolo nao devolve confirmacao: se o " +
            "Wake-on-LAN estiver desabilitado na BIOS ou no driver, nada acontece e o app " +
            "nao tem como saber."

    override suspend fun execute(endpoint: ControlEndpoint, command: ControlCommand): ControlResult {
        if (command.capability != ControlCapability.WAKE_ON_LAN) {
            return ControlResult.Unsupported("Wake-on-LAN so sabe ligar aparelhos.")
        }

        val macBytes = parseMac(endpoint.host)
            ?: return ControlResult.Rejected(
                id,
                "Endereco MAC ausente ou invalido. O Android 10+ nao deixa o app descobrir o " +
                    "MAC dos vizinhos - informe-o na tela de detalhe do dispositivo.",
            )

        return withContext(ioDispatcher) {
            runCatching {
                val payload = buildMagicPacket(macBytes)
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    BROADCAST_TARGETS.forEach { target ->
                        runCatching {
                            socket.send(
                                DatagramPacket(
                                    payload,
                                    payload.size,
                                    InetAddress.getByName(target),
                                    endpoint.port,
                                ),
                            )
                        }
                    }
                }
                ControlResult.Accepted(id, "Pacote magico enviado em broadcast.")
            }.getOrElse { error ->
                ControlResult.Failed(id, "Falha ao enviar o pacote magico.", error)
            }
        }
    }

    /**
     * O endpoint de Wake-on-LAN carrega o MAC no campo [ControlEndpoint.host], porque
     * o pacote vai para o broadcast da rede, nao para um IP especifico - a maquina
     * esta desligada e nao tem IP.
     */
    private fun parseMac(raw: String): ByteArray? {
        val hex = raw.filter { it.isLetterOrDigit() }
        if (hex.length != MAC_HEX_LENGTH) return null
        return runCatching {
            ByteArray(MAC_BYTES) { index ->
                hex.substring(index * 2, index * 2 + 2).toInt(HEX_RADIX).toByte()
            }
        }.getOrNull()
    }

    private fun buildMagicPacket(mac: ByteArray): ByteArray {
        val packet = ByteArray(SYNC_BYTES + MAC_BYTES * MAC_REPETITIONS)
        for (index in 0 until SYNC_BYTES) packet[index] = SYNC_BYTE
        for (repetition in 0 until MAC_REPETITIONS) {
            mac.copyInto(packet, SYNC_BYTES + repetition * MAC_BYTES)
        }
        return packet
    }

    companion object {
        const val CONTROLLER_ID = "wake-on-lan"

        private const val SYNC_BYTES = 6
        private const val SYNC_BYTE = 0xFF.toByte()
        private const val MAC_BYTES = 6
        private const val MAC_REPETITIONS = 16
        private const val MAC_HEX_LENGTH = 12
        private const val HEX_RADIX = 16

        /** Porta 9 (discard) e a convencao; 7 (echo) tambem e aceita por algumas placas. */
        private val BROADCAST_TARGETS = listOf("255.255.255.255")
    }
}
