package br.edu.deviceswitcher.agent

import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.protocol.AgentBeacon
import br.edu.deviceswitcher.core.model.protocol.AgentProtocol
import java.net.DatagramPacket
import java.net.DatagramSocket
import kotlinx.serialization.json.Json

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

    private fun supportedCapabilities(): List<ControlCapability> = buildList {
        add(ControlCapability.POWER_OFF)
        add(ControlCapability.REBOOT)
        add(ControlCapability.SLEEP)

        if (!identity.isMac) add(ControlCapability.LOCK)
    }

    private companion object {
        const val BUFFER_BYTES = 512
    }
}
