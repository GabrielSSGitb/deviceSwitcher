package br.edu.deviceswitcher.agent

import br.edu.deviceswitcher.core.model.protocol.AgentProtocol
import java.net.DatagramPacket
import java.net.DatagramSocket
import kotlinx.serialization.json.Json

class DiscoveryResponder(
    private val identity: SystemIdentity,
    private val store: PairingStore,
    private val commandPort: Int,
    private val discoveryPort: Int,
    private val requirePairing: Boolean,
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

            val beacon = BeaconFactory.build(
                identity = identity,
                commandPort = commandPort,
                requirePairing = requirePairing,
                alreadyPaired = store.pairedDevices().isNotEmpty(),
            )
            val payload = json.encodeToString(beacon).toByteArray(Charsets.UTF_8)
            runCatching {
                udpSocket.send(DatagramPacket(payload, payload.size, packet.address, packet.port))
            }.onFailure { println("Falha ao responder descoberta: ${it.message}") }
        }
    }

    private companion object {
        const val BUFFER_BYTES = 512
    }
}
