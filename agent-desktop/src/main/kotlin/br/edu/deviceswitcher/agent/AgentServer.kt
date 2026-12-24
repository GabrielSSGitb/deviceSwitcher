package br.edu.deviceswitcher.agent

import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.protocol.AgentProtocol
import br.edu.deviceswitcher.core.model.protocol.CommandRequest
import br.edu.deviceswitcher.core.model.protocol.CommandResponse
import br.edu.deviceswitcher.core.model.protocol.HmacSigner
import br.edu.deviceswitcher.core.model.protocol.PairRequest
import br.edu.deviceswitcher.core.model.protocol.PairResponse
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.Collections
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlinx.serialization.json.Json

/**
 * Servidor HTTP que recebe os comandos do celular.
 *
 * Usa o [HttpServer] do proprio JDK - sem framework, sem dependencia externa. O agente
 * precisa ser um JAR pequeno que o usuario baixa e roda; arrastar Ktor ou Spring para
 * servir tres endpoints seria desproporcional.
 *
 * ## Camadas de verificacao, nesta ordem
 * 1. **Origem**: so aceita conexao vinda de IP privado. Se o roteador expuser a porta
 *    para a internet por engano, o agente ainda recusa.
 * 2. **Pareamento**: o `X-DSW-Device-Id` precisa ter segredo registrado.
 * 3. **Assinatura**: HMAC-SHA256 sobre metodo, caminho, timestamp, nonce e corpo.
 * 4. **Janela de tempo**: timestamp fora de
 *    [AgentProtocol.TIMESTAMP_TOLERANCE_SECONDS] e rejeitado.
 * 5. **Nonce**: cada nonce vale uma vez. Mesmo dentro da janela, um comando capturado
 *    nao pode ser reenviado.
 */
class AgentServer(
    private val identity: SystemIdentity,
    private val store: PairingStore,
    private val executor: PowerCommandExecutor,
    private val commandPort: Int,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {

    private var server: HttpServer? = null

    /**
     * Nonces ja usados. Um set sincronizado basta: o volume e de poucos comandos por
     * sessao, e a limpeza acontece por tamanho para a memoria nao crescer sem limite.
     */
    private val usedNonces = Collections.synchronizedSet(LinkedHashSet<String>())

    fun start() {
        val httpServer = HttpServer.create(InetSocketAddress(commandPort), BACKLOG)
        httpServer.executor = Executors.newFixedThreadPool(THREAD_POOL_SIZE)

        httpServer.createContext(AgentProtocol.PATH_STATUS) { exchange ->
            handle(exchange) { handleStatus(exchange) }
        }
        httpServer.createContext(AgentProtocol.PATH_PAIR) { exchange ->
            handle(exchange) { handlePair(exchange) }
        }
        httpServer.createContext(AgentProtocol.PATH_COMMAND) { exchange ->
            handle(exchange) { handleCommand(exchange) }
        }

        httpServer.start()
        server = httpServer
    }

    fun stop() {
        server?.stop(0)
        server = null
    }

    // ----------------------------------------------------------------- rotas

    private fun handleStatus(exchange: HttpExchange) {
        respond(
            exchange,
            HTTP_OK,
            json.encodeToString(
                CommandResponse(
                    ok = true,
                    message = "${identity.hostname} - ${identity.os} ${identity.osVersion}",
                    executedAtEpochSeconds = nowSeconds(),
                ),
            ),
        )
    }

    private fun handlePair(exchange: HttpExchange) {
        if (exchange.requestMethod != "POST") {
            respond(exchange, HTTP_METHOD_NOT_ALLOWED, "")
            return
        }

        val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
        val request = runCatching { json.decodeFromString<PairRequest>(body) }.getOrNull()
        if (request == null) {
            respondPair(exchange, HTTP_BAD_REQUEST, false, "Pedido de pareamento invalido.")
            return
        }

        val secret = store.pair(request.deviceId, request.deviceName, request.code)
        if (secret == null) {
            println("Pareamento recusado para ${request.deviceName}: codigo incorreto ou vencido.")
            respondPair(
                exchange,
                HTTP_UNAUTHORIZED,
                false,
                "Codigo incorreto ou vencido. Confira o codigo no terminal do computador.",
            )
            return
        }

        println("Celular pareado: ${request.deviceName}")
        respond(
            exchange,
            HTTP_OK,
            json.encodeToString(
                PairResponse(ok = true, secret = secret, message = "Pareado com ${identity.hostname}."),
            ),
        )
    }

    private fun handleCommand(exchange: HttpExchange) {
        if (exchange.requestMethod != "POST") {
            respond(exchange, HTTP_METHOD_NOT_ALLOWED, "")
            return
        }

        val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
        val headers = exchange.requestHeaders

        val deviceId = headers.getFirst(AgentProtocol.HEADER_DEVICE_ID)
        val timestamp = headers.getFirst(AgentProtocol.HEADER_TIMESTAMP)?.toLongOrNull()
        val nonce = headers.getFirst(AgentProtocol.HEADER_NONCE)
        val signature = headers.getFirst(AgentProtocol.HEADER_SIGNATURE)

        if (deviceId == null || timestamp == null || nonce == null || signature == null) {
            respondCommand(exchange, HTTP_BAD_REQUEST, false, "Cabecalhos de autenticacao ausentes.")
            return
        }

        val secret = store.secretFor(deviceId)
        if (secret == null) {
            respondCommand(exchange, HTTP_UNAUTHORIZED, false, "Este celular nao esta pareado.")
            return
        }

        if (abs(nowSeconds() - timestamp) > AgentProtocol.TIMESTAMP_TOLERANCE_SECONDS) {
            respondCommand(
                exchange,
                HTTP_UNAUTHORIZED,
                false,
                "Horario do pedido fora da janela aceita. Verifique o relogio dos aparelhos.",
            )
            return
        }

        if (!usedNonces.add(nonce)) {
            respondCommand(exchange, HTTP_UNAUTHORIZED, false, "Este pedido ja foi usado.")
            return
        }
        pruneNonces()

        val expectedPayload = AgentProtocol.signingPayload(
            method = "POST",
            path = AgentProtocol.PATH_COMMAND,
            timestampSeconds = timestamp,
            nonce = nonce,
            body = body,
        )
        if (!HmacSigner.verify(secret, expectedPayload, signature)) {
            respondCommand(exchange, HTTP_UNAUTHORIZED, false, "Assinatura invalida.")
            return
        }

        val request = runCatching { json.decodeFromString<CommandRequest>(body) }.getOrNull()
        val capability = request?.capability
            ?.let { name -> runCatching { ControlCapability.valueOf(name) }.getOrNull() }
        if (request == null || capability == null) {
            respondCommand(exchange, HTTP_BAD_REQUEST, false, "Comando desconhecido.")
            return
        }

        println("Comando recebido: ${capability.label} (aviso de ${request.graceSeconds}s)")
        val outcome = executor.execute(identity, capability, request.graceSeconds, request.force)
        respondCommand(
            exchange,
            if (outcome.success) HTTP_OK else HTTP_INTERNAL_ERROR,
            outcome.success,
            outcome.message,
        )
    }

    // ---------------------------------------------------------------- auxiliar

    private fun handle(exchange: HttpExchange, block: () -> Unit) {
        try {
            if (!isLocalNetwork(exchange)) {
                println("Conexao recusada de ${exchange.remoteAddress.address.hostAddress}: fora da rede local.")
                respond(exchange, HTTP_FORBIDDEN, "")
                return
            }
            block()
        } catch (error: Exception) {
            println("Erro ao tratar ${exchange.requestURI}: ${error.message}")
            runCatching { respond(exchange, HTTP_INTERNAL_ERROR, "") }
        } finally {
            exchange.close()
        }
    }

    /**
     * Aceita apenas as faixas privadas da RFC 1918, o link-local e o loopback.
     *
     * E uma defesa em profundidade: mesmo que alguem exponha a porta 48915 na internet
     * por engano de configuracao do roteador, o agente nao atende.
     */
    private fun isLocalNetwork(exchange: HttpExchange): Boolean {
        val address = exchange.remoteAddress.address
        return address.isLoopbackAddress ||
            address.isSiteLocalAddress ||
            address.isLinkLocalAddress
    }

    private fun pruneNonces() {
        if (usedNonces.size <= MAX_NONCES) return
        synchronized(usedNonces) {
            val iterator = usedNonces.iterator()
            while (usedNonces.size > MAX_NONCES / 2 && iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
    }

    private fun respondPair(exchange: HttpExchange, status: Int, ok: Boolean, message: String) {
        respond(exchange, status, json.encodeToString(PairResponse(ok = ok, message = message)))
    }

    private fun respondCommand(exchange: HttpExchange, status: Int, ok: Boolean, message: String) {
        respond(
            exchange,
            status,
            json.encodeToString(
                CommandResponse(ok = ok, message = message, executedAtEpochSeconds = nowSeconds()),
            ),
        )
    }

    private fun respond(exchange: HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun nowSeconds(): Long = System.currentTimeMillis() / MILLIS_PER_SECOND

    private companion object {
        const val BACKLOG = 4
        const val THREAD_POOL_SIZE = 4
        const val MAX_NONCES = 512
        const val MILLIS_PER_SECOND = 1000L

        const val HTTP_OK = 200
        const val HTTP_BAD_REQUEST = 400
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_FORBIDDEN = 403
        const val HTTP_METHOD_NOT_ALLOWED = 405
        const val HTTP_INTERNAL_ERROR = 500
    }
}
