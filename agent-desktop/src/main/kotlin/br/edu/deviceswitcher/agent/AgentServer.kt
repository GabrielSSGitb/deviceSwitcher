package br.edu.deviceswitcher.agent

import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.protocol.AgentProtocol
import br.edu.deviceswitcher.core.model.protocol.CommandRequest
import br.edu.deviceswitcher.core.model.protocol.CommandResponse
import br.edu.deviceswitcher.core.model.protocol.HmacSigner
import br.edu.deviceswitcher.core.model.protocol.PairRequest
import br.edu.deviceswitcher.core.model.protocol.RemoteCommandRequest
import br.edu.deviceswitcher.core.model.protocol.PairResponse
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.Collections
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlinx.serialization.json.Json

class AgentServer(
    private val identity: SystemIdentity,
    private val store: PairingStore,
    private val executor: PowerCommandExecutor,
    private val commandPort: Int,
    // Modo aberto (padrao): aceita comandos de qualquer aparelho na rede local, sem
    // assinatura. Com requirePairing=true, exige pareamento + HMAC em cada comando.
    private val requirePairing: Boolean = false,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    private var server: HttpServer? = null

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
        httpServer.createContext(AgentProtocol.PATH_REMOTE) { exchange ->
            handle(exchange) { handleRemote(exchange) }
        }

        httpServer.start()
        server = httpServer
    }

    fun stop() {
        server?.stop(0)
        server = null
    }

    // Devolve o retrato completo da maquina (SO, modelo, MAC, enderecos ipconfig).
    // E por aqui que o app enriquece um host quando acha a porta do agente na varredura,
    // mesmo quando o beacon UDP nao chegou (ex.: atraves da NAT do emulador).
    private fun handleStatus(exchange: HttpExchange) {
        val beacon = BeaconFactory.build(
            identity = identity,
            commandPort = commandPort,
            requirePairing = requirePairing,
            alreadyPaired = store.pairedDevices().isNotEmpty(),
        )
        respond(exchange, HTTP_OK, json.encodeToString(beacon))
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

        // Em modo seguro, a autenticacao HMAC roda antes de qualquer coisa. Em modo
        // aberto, ela e pulada - a unica barreira e o filtro de rede local em handle().
        if (requirePairing) {
            val recusa = autenticar(exchange, body)
            if (recusa) return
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

    private fun handleRemote(exchange: HttpExchange) {
        if (exchange.requestMethod != "POST") {
            respond(exchange, HTTP_METHOD_NOT_ALLOWED, "")
            return
        }
        val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
        if (requirePairing && autenticar(exchange, body)) return

        val request = runCatching { json.decodeFromString<RemoteCommandRequest>(body) }.getOrNull()
        val capability = request?.capability
            ?.let { name -> runCatching { ControlCapability.valueOf(name) }.getOrNull() }
        if (request == null || capability == null || !isPrivateAddress(request.target)) {
            respondCommand(exchange, HTTP_BAD_REQUEST, false, "Pedido remoto invalido.")
            return
        }

        println("Comando remoto (${request.method}): ${capability.label} -> ${request.target}")
        val outcome = when (request.method) {
            RemoteCommandRequest.METHOD_ANDROID ->
                executor.executeAndroidReboot(request.target, capability)

            else ->
                executor.executeRemote(
                    identity, request.target, capability, request.graceSeconds, request.force,
                )
        }
        respondCommand(
            exchange,
            if (outcome.success) HTTP_OK else HTTP_INTERNAL_ERROR,
            outcome.success,
            outcome.message,
        )
    }

    /** O gateway so vale para a rede local - nunca encaminha para a internet. */
    private fun isPrivateAddress(host: String): Boolean = runCatching {
        java.net.InetAddress.getByName(host).let {
            it.isSiteLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress
        }
    }.getOrDefault(false)

    /**
     * Valida assinatura, janela de tempo e nonce (modo seguro).
     * @return true quando ja respondeu com recusa; o chamador deve parar.
     */
    private fun autenticar(exchange: HttpExchange, body: String): Boolean {
        val headers = exchange.requestHeaders
        val deviceId = headers.getFirst(AgentProtocol.HEADER_DEVICE_ID)
        val timestamp = headers.getFirst(AgentProtocol.HEADER_TIMESTAMP)?.toLongOrNull()
        val nonce = headers.getFirst(AgentProtocol.HEADER_NONCE)
        val signature = headers.getFirst(AgentProtocol.HEADER_SIGNATURE)

        if (deviceId == null || timestamp == null || nonce == null || signature == null) {
            respondCommand(exchange, HTTP_BAD_REQUEST, false, "Cabecalhos de autenticacao ausentes.")
            return true
        }

        val secret = store.secretFor(deviceId)
        if (secret == null) {
            respondCommand(exchange, HTTP_UNAUTHORIZED, false, "Este celular nao esta pareado.")
            return true
        }

        if (abs(nowSeconds() - timestamp) > AgentProtocol.TIMESTAMP_TOLERANCE_SECONDS) {
            respondCommand(
                exchange,
                HTTP_UNAUTHORIZED,
                false,
                "Horario do pedido fora da janela aceita. Verifique o relogio dos aparelhos.",
            )
            return true
        }

        if (!usedNonces.add(nonce)) {
            respondCommand(exchange, HTTP_UNAUTHORIZED, false, "Este pedido ja foi usado.")
            return true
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
            return true
        }
        return false
    }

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
