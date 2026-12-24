package br.edu.deviceswitcher.agent

import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.protocol.AgentBeacon
import br.edu.deviceswitcher.core.model.protocol.AgentProtocol
import java.net.DatagramPacket
import java.net.DatagramSocket
import kotlinx.serialization.json.Json

/**
 * Responde ao broadcast de descoberta do app.
 *
 * O app manda um datagrama UDP com [AgentProtocol.DISCOVERY_PROBE] para o broadcast da
 * rede; esta classe responde com um [AgentBeacon] contendo sistema operacional, versao,
 * modelo e MAC exatos.
 *
 * ## Por que UDP broadcast e nao mDNS
 * mDNS seria mais "padrao", mas exigiria uma biblioteca inteira (jmDNS) no agente, que
 * se quer o menor possivel. Broadcast resolve o mesmo problema em trinta linhas usando
 * so a biblioteca padrao. O preco e nao funcionar entre sub-redes - e o app tambem nao
 * varre fora da propria sub-rede, entao nao se perde nada.
 *
 * ## O que o beacon revela
 * Nome da maquina, sistema, modelo e MAC. Qualquer um na mesma rede recebe isso ao
 * mandar o probe. E informacao semelhante a que um PC com Windows ja publica por SSDP
 * e NetBIOS. Nenhum segredo sai daqui: o beacon nao leva token, e [alreadyPaired]
 * apenas informa se **algum** celular ja foi pareado, sem dizer qual.
 */
class DiscoveryResponder(
    private val identity: SystemIdentity,
    private val store: PairingStore,
    private val commandPort: Int,
    private val discoveryPort: Int,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {

    @Volatile
    private var running = false
    private var socket: DatagramSocket? = null
    private var thread: Thread? = null

    fun start() {
        running = true
        thread = Thread(::listen, "deviceswitcher-discovery").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        runCatching { socket?.close() }
        thread = null
    }

    private fun listen() {
        val udpSocket = runCatching {
            DatagramSocket(discoveryPort).apply { broadcast = true }
        }.getOrElse { error ->
            println("Nao foi possivel escutar a porta UDP $discoveryPort: ${error.message}")
            return
        }
        socket = udpSocket

        val buffer = ByteArray(BUFFER_BYTES)
        while (running) {
            val packet = DatagramPacket(buffer, buffer.size)
            val received = runCatching { udpSocket.receive(packet); true }.getOrDefault(false)
            if (!received) continue

            val probe = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
            if (probe != AgentProtocol.DISCOVERY_PROBE) continue

            val payload = json.encodeToString(buildBeacon()).toByteArray(Charsets.UTF_8)
            runCatching {
                udpSocket.send(DatagramPacket(payload, payload.size, packet.address, packet.port))
            }.onFailure { println("Falha ao responder descoberta: ${it.message}") }
        }
    }

    private fun buildBeacon() = AgentBeacon(
        agentId = identity.hostname,
        hostname = identity.hostname,
        os = identity.os,
        osVersion = identity.osVersion,
        architecture = identity.architecture,
        model = identity.model,
        manufacturer = identity.manufacturer,
        macAddress = identity.macAddress,
        commandPort = commandPort,
        capabilities = supportedCapabilities().map { it.name },
        alreadyPaired = store.pairedDevices().isNotEmpty(),
    )

    /**
     * Declara so o que este sistema realmente faz. Anunciar uma capacidade que depois
     * falha e pior do que nao anunciar: o app mostraria um botao que nao funciona.
     */
    private fun supportedCapabilities(): List<ControlCapability> = buildList {
        add(ControlCapability.POWER_OFF)
        add(ControlCapability.REBOOT)
        add(ControlCapability.SLEEP)
        // No macOS "bloquear" so apaga a tela; no Windows e Linux bloqueia a sessao.
        if (!identity.isMac) add(ControlCapability.LOCK)
    }

    private companion object {
        const val BUFFER_BYTES = 512
    }
}
