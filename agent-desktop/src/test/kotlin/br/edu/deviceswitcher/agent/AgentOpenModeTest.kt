package br.edu.deviceswitcher.agent

import br.edu.deviceswitcher.core.model.protocol.AgentBeacon
import br.edu.deviceswitcher.core.model.protocol.AgentProtocol
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Modo aberto: o agente aceita comandos sem pareamento nem assinatura, desde que venham
 * da rede local. Estes testes travam esse contrato - inclusive o fato de que o status
 * anuncia `requires_pairing=false` para o app saber que pode mandar comando direto.
 */
class AgentOpenModeTest {

    private lateinit var server: AgentServer
    private var port: Int = 0
    private val json = Json { ignoreUnknownKeys = true }
    private val client: HttpClient = HttpClient.newHttpClient()

    @Before
    fun setUp() {
        val file = Files.createTempFile("deviceswitcher-open", ".properties").toFile()
        file.deleteOnExit()
        port = ServerSocket(0).use { it.localPort }

        server = AgentServer(
            identity = SystemIdentity.detect(),
            store = PairingStore(file),
            executor = PowerCommandExecutor(dryRun = true),
            commandPort = port,
            requirePairing = false,
        )
        server.start()
    }

    @After
    fun tearDown() {
        server.stop()
    }

    @Test
    fun `comando sem autenticacao e aceito em modo aberto`() {
        val response = command("""{"capability":"SLEEP","grace_seconds":0,"force":false}""")

        assertEquals(200, response.statusCode())
    }

    @Test
    fun `status anuncia que nao exige pareamento`() {
        val beacon = json.decodeFromString<AgentBeacon>(get(AgentProtocol.PATH_STATUS).body())

        assertFalse(beacon.requiresPairing)
    }

    @Test
    fun `status reporta os enderecos do ipconfig`() {
        val beacon = json.decodeFromString<AgentBeacon>(get(AgentProtocol.PATH_STATUS).body())

        // A maquina que roda o teste tem ao menos um IPv4 nao-loopback.
        assertTrue(
            "o status deveria listar enderecos IPv4, veio ${beacon.ipv4Addresses}",
            beacon.ipv4Addresses.isNotEmpty(),
        )
    }

    @Test
    fun `capacidade desconhecida ainda e recusada em modo aberto`() {
        val response = command("""{"capability":"AUTODESTRUIR","grace_seconds":0,"force":false}""")

        assertEquals(400, response.statusCode())
    }

    private fun command(body: String): HttpResponse<String> =
        client.send(
            HttpRequest.newBuilder(uri(AgentProtocol.PATH_COMMAND))
                .header("Content-Type", "application/json")
                .header(AgentProtocol.HEADER_DEVICE_ID, "celular-de-teste")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )

    private fun get(path: String): HttpResponse<String> =
        client.send(
            HttpRequest.newBuilder(uri(path)).GET().build(),
            HttpResponse.BodyHandlers.ofString(),
        )

    private fun uri(path: String): URI = URI.create("http://127.0.0.1:$port$path")
}
