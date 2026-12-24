package br.edu.deviceswitcher.discovery.network

import br.edu.deviceswitcher.core.common.Logger
import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.DeviceEvidence
import br.edu.deviceswitcher.core.model.DeviceSource
import br.edu.deviceswitcher.core.model.Transport
import br.edu.deviceswitcher.core.model.protocol.AgentBeacon
import br.edu.deviceswitcher.core.model.protocol.AgentProtocol
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * Consulta o endpoint `/v1/status` de um agente e converte a resposta em evidencia.
 *
 * ## Por que isto existe, se ja ha o beacon UDP
 * O [AgentBeaconScanner] acha agentes por broadcast - o caminho normal numa rede Wi-Fi.
 * Mas broadcast nao atravessa a NAT do emulador, e tambem se perde em algumas redes
 * corporativas. Quando a varredura de portas encontra a porta do agente aberta, dá para
 * perguntar direto, por TCP: a NAT encaminha, e a resposta traz **SO, modelo, MAC e
 * todos os enderecos do ipconfig** - exatos, nao inferidos.
 *
 * `/v1/status` nao executa nada e nao exige autenticacao: e so leitura.
 *
 * Usa [HttpURLConnection] da biblioteca padrao em vez de OkHttp para nao arrastar a
 * dependencia inteira para o modulo de descoberta por uma unica requisicao GET.
 */
internal class AgentStatusQuery(
    private val ioDispatcher: CoroutineDispatcher,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {

    suspend fun fetch(host: String, port: Int): DeviceEvidence? = withContext(ioDispatcher) {
        val beacon = request(host, port) ?: return@withContext null
        if (beacon.protocolVersion != AgentProtocol.VERSION) {
            Logger.w(
                "agent-status",
                "Agente em $host fala a versao ${beacon.protocolVersion}; o app fala " +
                    "${AgentProtocol.VERSION}.",
            )
            return@withContext null
        }
        beacon.toEvidence(host)
    }

    private fun request(host: String, port: Int): AgentBeacon? = runCatching {
        val url = URL("http://$host:$port${AgentProtocol.PATH_STATUS}")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MILLIS
            readTimeout = TIMEOUT_MILLIS
        }
        try {
            if (connection.responseCode != HTTP_OK) return null
            val payload = connection.inputStream.bufferedReader().use { it.readText() }
            json.decodeFromString<AgentBeacon>(payload)
        } finally {
            connection.disconnect()
        }
    }.onFailure { Logger.d("agent-status", "Status de $host indisponivel: ${it.message}") }
        .getOrNull()

    private fun AgentBeacon.toEvidence(host: String) = DeviceEvidence(
        source = DeviceSource.COMPANION_AGENT,
        transport = Transport.WIFI,
        observedAtEpochMs = System.currentTimeMillis(),
        ipAddress = host,
        macAddress = macAddress,
        hostname = hostname,
        reportedOs = os,
        reportedOsVersion = osVersion,
        reportedModel = model,
        reportedManufacturer = manufacturer,
        reportedCapabilities = capabilities.mapNotNullTo(mutableSetOf()) { name ->
            runCatching { ControlCapability.valueOf(name) }.getOrNull()
        },
        reportedNetworkAddresses = ipv4Addresses.toSet(),
        reportedGateway = gateway,
        reportedDnsServers = dnsServers.toSet(),
        agentPort = commandPort,
        agentRequiresPairing = requiresPairing,
        openPorts = setOf(commandPort),
    )

    private companion object {
        const val TIMEOUT_MILLIS = 1_500
        const val HTTP_OK = 200
    }
}
