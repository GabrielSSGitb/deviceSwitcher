package br.edu.deviceswitcher.agent

import br.edu.deviceswitcher.core.model.protocol.AgentProtocol
import br.edu.deviceswitcher.core.model.protocol.HmacSigner
import br.edu.deviceswitcher.core.model.protocol.PairResponse
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Teste de integracao do agente: sobe o servidor de verdade e conversa com ele por HTTP.
 *
 * Isto cobre a parte mais perigosa do projeto. Um erro de autenticacao aqui significaria
 * um servico na rede que desliga a maquina para qualquer um que peca. Cada caminho de
 * recusa - codigo errado, assinatura invalida, pedido repetido, relogio fora de hora -
 * tem um teste proprio.
 *
 * O executor roda em modo simulacao: os testes exercitam o protocolo inteiro sem
 * desligar a maquina que esta rodando o build.
 */
class AgentServerTest {

    private lateinit var server: AgentServer
    private lateinit var store: PairingStore
    private var port: Int = 0

    private val json = Json { ignoreUnknownKeys = true }
    private val client: HttpClient = HttpClient.newHttpClient()
    private val deviceId = "celular-de-teste"

    @Before
    fun setUp() {
        val file = Files.createTempFile("deviceswitcher-test", ".properties").toFile()
        file.deleteOnExit()
        store = PairingStore(file)
        port = freePort()

        server = AgentServer(
            identity = SystemIdentity.detect(),
            store = store,
            executor = PowerCommandExecutor(dryRun = true),
            commandPort = port,
        )
        server.start()
    }

    @After
    fun tearDown() {
        server.stop()
    }

    @Test
    fun `status responde sem exigir pareamento`() {
        val response = get(AgentProtocol.PATH_STATUS)

        assertEquals(200, response.statusCode())
    }

    @Test
    fun `pareamento com codigo errado e recusado`() {
        val response = post(
            AgentProtocol.PATH_PAIR,
            """{"device_id":"$deviceId","device_name":"Teste","code":"000000"}""",
        )

        assertEquals(401, response.statusCode())
        assertTrue(json.decodeFromString<PairResponse>(response.body()).secret == null)
    }

    @Test
    fun `pareamento com o codigo correto devolve um segredo`() {
        val secret = pair()

        assertNotNull(secret)
        assertEquals(SECRET_HEX_LENGTH, secret!!.length)
    }

    @Test
    fun `o codigo de pareamento nao vale duas vezes`() {
        val code = store.currentPairingCode()
        val primeira = post(
            AgentProtocol.PATH_PAIR,
            """{"device_id":"$deviceId","device_name":"Teste","code":"$code"}""",
        )
        val segunda = post(
            AgentProtocol.PATH_PAIR,
            """{"device_id":"outro-celular","device_name":"Outro","code":"$code"}""",
        )

        assertEquals(200, primeira.statusCode())
        assertEquals(401, segunda.statusCode())
    }

    @Test
    fun `comando assinado corretamente e aceito`() {
        val secret = pair()!!
        val response = sendCommand(secret, capability = "SLEEP")

        assertEquals(200, response.statusCode())
    }

    @Test
    fun `comando sem pareamento e recusado`() {
        val response = sendCommand("segredo-inventado", capability = "POWER_OFF")

        assertEquals(401, response.statusCode())
    }

    @Test
    fun `comando com assinatura adulterada e recusado`() {
        val secret = pair()!!
        val response = sendCommand(secret, capability = "POWER_OFF", corruptSignature = true)

        assertEquals(401, response.statusCode())
    }

    @Test
    fun `reenviar o mesmo pedido assinado e recusado pelo nonce`() {
        val secret = pair()!!
        val nonce = "nonce-fixo-para-o-teste"

        val primeira = sendCommand(secret, capability = "SLEEP", nonce = nonce)
        val repetida = sendCommand(secret, capability = "SLEEP", nonce = nonce)

        assertEquals(200, primeira.statusCode())
        assertEquals(401, repetida.statusCode())
    }

    @Test
    fun `pedido com timestamp antigo e recusado mesmo com assinatura valida`() {
        val secret = pair()!!
        val antigo = System.currentTimeMillis() / 1000 - AgentProtocol.TIMESTAMP_TOLERANCE_SECONDS - 10

        val response = sendCommand(secret, capability = "POWER_OFF", timestamp = antigo)

        assertEquals(401, response.statusCode())
    }

    @Test
    fun `capacidade desconhecida e recusada antes de chegar ao executor`() {
        val secret = pair()!!
        val response = sendCommand(secret, capability = "AUTODESTRUIR")

        assertEquals(400, response.statusCode())
    }

    // ----------------------------------------------------------------- apoio

    private fun pair(): String? {
        val code = store.currentPairingCode()
        val response = post(
            AgentProtocol.PATH_PAIR,
            """{"device_id":"$deviceId","device_name":"Teste","code":"$code"}""",
        )
        return json.decodeFromString<PairResponse>(response.body()).secret
    }

    private fun sendCommand(
        secret: String,
        capability: String,
        nonce: String = "nonce-" + System.nanoTime(),
        timestamp: Long = System.currentTimeMillis() / 1000,
        corruptSignature: Boolean = false,
    ): HttpResponse<String> {
        val body = """{"capability":"$capability","grace_seconds":0,"force":false}"""
        val payload = AgentProtocol.signingPayload(
            method = "POST",
            path = AgentProtocol.PATH_COMMAND,
            timestampSeconds = timestamp,
            nonce = nonce,
            body = body,
        )
        val signature = HmacSigner.sign(secret, payload)
            .let { if (corruptSignature) it.reversed() else it }

        val request = HttpRequest.newBuilder(uri(AgentProtocol.PATH_COMMAND))
            .header("Content-Type", "application/json")
            .header(AgentProtocol.HEADER_DEVICE_ID, deviceId)
            .header(AgentProtocol.HEADER_TIMESTAMP, timestamp.toString())
            .header(AgentProtocol.HEADER_NONCE, nonce)
            .header(AgentProtocol.HEADER_SIGNATURE, signature)
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()

        return client.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun get(path: String): HttpResponse<String> =
        client.send(
            HttpRequest.newBuilder(uri(path)).GET().build(),
            HttpResponse.BodyHandlers.ofString(),
        )

    private fun post(path: String, body: String): HttpResponse<String> =
        client.send(
            HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )

    private fun uri(path: String): URI = URI.create("http://127.0.0.1:$port$path")

    /** Porta efemera: rodar o teste em paralelo com o agente de verdade nao conflita. */
    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private companion object {
        const val SECRET_HEX_LENGTH = 64
    }
}
