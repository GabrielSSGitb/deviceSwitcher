package br.edu.deviceswitcher.discovery.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import br.edu.deviceswitcher.core.common.Logger
import br.edu.deviceswitcher.core.common.NetworkEnvironment
import br.edu.deviceswitcher.core.common.PermissionChecker
import br.edu.deviceswitcher.core.model.DeviceEvidence
import br.edu.deviceswitcher.core.model.DeviceSource
import br.edu.deviceswitcher.core.model.Transport
import br.edu.deviceswitcher.core.model.fingerprint.MdnsServices
import br.edu.deviceswitcher.discovery.api.DeviceScanner
import br.edu.deviceswitcher.discovery.api.ScanConfig
import br.edu.deviceswitcher.discovery.api.ScannerAvailability
import java.net.Inet4Address
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Descoberta por mDNS / DNS-SD (o mesmo protocolo que a Apple chama de Bonjour).
 *
 * ## Por que esta e a melhor fonte de informacao
 * Os outros scanners deduzem; o mDNS **pergunta**. Um Chromecast anuncia o proprio
 * modelo no registro TXT `md`, um Mac anuncia `AppleTV6,2` ou `MacBookPro18,3`, uma
 * impressora anuncia o modelo em `ty`. E a unica tecnica, fora o agente companheiro,
 * que entrega modelo exato sem adivinhacao.
 *
 * ## Detalhe de implementacao que custa caro esquecer
 * O resolver antigo ([NsdManager.resolveService]) so aguenta **uma** resolucao por vez:
 * duas chamadas concorrentes devolvem `FAILURE_ALREADY_ACTIVE`. Dai o [resolveLock].
 * No Android 14+ existe `registerServiceInfoCallback`, que nao tem essa limitacao - e o
 * caminho preferido quando disponivel.
 */
class MdnsScanner(
    private val context: Context,
    private val networkEnvironment: NetworkEnvironment,
    private val permissionChecker: PermissionChecker,
) : DeviceScanner {

    override val id: String = SCANNER_ID
    override val displayName: String = "mDNS / Bonjour"
    override val transport: Transport = Transport.WIFI

    private val resolveLock = Mutex()

    override fun availability(): ScannerAvailability {
        val missing = permissionChecker.missingFrom(permissionChecker.localNetworkPermissions())
        if (missing.isNotEmpty()) return ScannerAvailability.MissingPermission(missing)
        if (!networkEnvironment.isOnLocalNetwork()) {
            return ScannerAvailability.HardwareDisabled(
                "Conecte-se a uma rede Wi-Fi: dados moveis nao alcancam a rede local.",
            )
        }
        return ScannerAvailability.Ready
    }

    override fun scan(config: ScanConfig): Flow<DeviceEvidence> = callbackFlow {
        val nsdManager = context.getSystemService(NsdManager::class.java)
        if (nsdManager == null) {
            close()
            return@callbackFlow
        }

        // Sem a trava, o Wi-Fi do Android filtra o multicast e nada chega.
        val multicastLock = networkEnvironment.acquireMulticastLock("DeviceSwitcher-mdns")
        val listeners = mutableListOf<NsdManager.DiscoveryListener>()

        MdnsServices.discoverable.forEach { serviceType ->
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(type: String) = Unit

                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    // onServiceFound so traz nome e tipo; host, porta e TXT exigem resolver.
                    launch {
                        val resolved = withTimeoutOrNull(RESOLVE_TIMEOUT_MILLIS) {
                            resolveLock.withLock { resolve(nsdManager, serviceInfo) }
                        } ?: return@launch
                        trySend(toEvidence(resolved, serviceType))
                    }
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                    Logger.d(SCANNER_ID, "Servico sumiu: ${serviceInfo.serviceName}")
                }

                override fun onDiscoveryStopped(type: String) = Unit

                override fun onStartDiscoveryFailed(type: String, errorCode: Int) {
                    Logger.w(SCANNER_ID, "Falha ao iniciar descoberta de $type (codigo $errorCode)")
                }

                override fun onStopDiscoveryFailed(type: String, errorCode: Int) = Unit
            }

            runCatching {
                nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
                listeners += listener
            }.onFailure { Logger.w(SCANNER_ID, "Nao foi possivel registrar $serviceType", it) }
        }

        awaitClose {
            listeners.forEach { listener ->
                runCatching { nsdManager.stopServiceDiscovery(listener) }
                    .onFailure { Logger.d(SCANNER_ID, "stopServiceDiscovery ja encerrado") }
            }
            runCatching { multicastLock?.release() }
        }
    }

    private suspend fun resolve(nsdManager: NsdManager, serviceInfo: NsdServiceInfo): NsdServiceInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            MdnsResolvers.resolveWithCallback(nsdManager, serviceInfo)
        } else {
            MdnsResolvers.resolveLegacy(nsdManager, serviceInfo)
        }

    private fun toEvidence(info: NsdServiceInfo, serviceType: String): DeviceEvidence {
        val txt = info.attributes.orEmpty().mapNotNull { (key, value) ->
            val decoded = value?.toString(Charsets.UTF_8) ?: return@mapNotNull null
            key to decoded
        }.toMap()

        val isAgentService = serviceType.contains(AGENT_SERVICE_MARKER, ignoreCase = true)

        return DeviceEvidence(
            source = if (isAgentService) DeviceSource.COMPANION_AGENT else DeviceSource.MDNS,
            transport = Transport.WIFI,
            observedAtEpochMs = System.currentTimeMillis(),
            ipAddress = hostAddressOf(info),
            hostname = info.serviceName,
            serviceTypes = setOf(serviceType),
            txtRecords = txt,
            openPorts = if (info.port > 0) setOf(info.port) else emptySet(),
            reportedOs = txt["os"].takeIf { isAgentService },
            reportedOsVersion = txt["osver"].takeIf { isAgentService },
            reportedModel = txt["model"].takeIf { isAgentService },
            agentPort = info.port.takeIf { isAgentService && it > 0 },
        )
    }

    @Suppress("DEPRECATION")
    private fun hostAddressOf(info: NsdServiceInfo): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            info.hostAddresses.filterIsInstance<Inet4Address>().firstOrNull()?.hostAddress
        } else {
            (info.host as? Inet4Address)?.hostAddress
        }

    companion object {
        const val SCANNER_ID = "mdns"
        private const val RESOLVE_TIMEOUT_MILLIS = 4_000L
        private const val AGENT_SERVICE_MARKER = "deviceswitcher"
    }
}
