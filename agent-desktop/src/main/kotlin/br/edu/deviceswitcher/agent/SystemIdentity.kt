package br.edu.deviceswitcher.agent

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.TimeUnit

/**
 * O que esta maquina e, descoberto localmente.
 *
 * Esta classe e a razao de o agente valer a pena para a identificacao, nao so para o
 * controle: ela le o sistema operacional, a versao e o modelo **de dentro**, onde a
 * informacao e exata. Nenhuma varredura de rede chega perto disso - a inferencia por
 * portas e TTL acerta a familia do SO e erra a versao com frequencia.
 */
data class SystemIdentity(
    val hostname: String,
    val os: String,
    val osVersion: String,
    val architecture: String,
    val model: String?,
    val manufacturer: String?,
    val macAddress: String?,
    val localAddress: String,
) {
    val isWindows: Boolean get() = os.contains("windows", ignoreCase = true)
    val isMac: Boolean get() = os.contains("mac", ignoreCase = true)
    val isLinux: Boolean get() = os.contains("linux", ignoreCase = true)

    companion object {

        fun detect(): SystemIdentity {
            val osName = System.getProperty("os.name") ?: "Desconhecido"
            val osVersion = System.getProperty("os.version") ?: "?"
            val arch = System.getProperty("os.arch") ?: "?"
            val address = primaryAddress()

            return SystemIdentity(
                hostname = hostname(),
                // "Windows 11" + versao "11 (build 26300)" imprimiria o 11 duas vezes.
                // A familia fica so no nome; o numero, so na versao.
                os = normalizeOsName(osName),
                osVersion = friendlyVersion(osName, osVersion),
                architecture = arch,
                model = hardwareModel(osName),
                manufacturer = hardwareManufacturer(osName),
                macAddress = macOf(address),
                localAddress = address?.hostAddress ?: "127.0.0.1",
            )
        }

        private fun hostname(): String =
            System.getenv("COMPUTERNAME")
                ?: System.getenv("HOSTNAME")
                ?: runCatching { InetAddress.getLocalHost().hostName }.getOrNull()
                ?: "desconhecido"

        private fun normalizeOsName(osName: String): String = when {
            osName.startsWith("Windows", ignoreCase = true) -> "Windows"
            osName.startsWith("Mac", ignoreCase = true) -> "macOS"
            else -> osName
        }

        /**
         * O Java reporta Windows 11 como "Windows 10" / versao 10.0 - a Microsoft nunca
         * mexeu no numero interno. A distincao real esta no numero de build: 22000 ou
         * maior e Windows 11.
         */
        private fun friendlyVersion(osName: String, osVersion: String): String {
            if (!osName.contains("windows", ignoreCase = true)) return osVersion

            val build = runCommand("cmd", "/c", "ver")
                ?.let { Regex("""\d+\.\d+\.(\d+)""").find(it)?.groupValues?.get(1)?.toIntOrNull() }
                ?: return osVersion

            val family = if (build >= WINDOWS_11_MIN_BUILD) "11" else "10"
            return "$family (build $build)"
        }

        /**
         * Modelo do hardware. Cada sistema guarda isso num lugar diferente, e nenhum
         * dos comandos e garantido - maquina virtual, container ou firmware incompleto
         * devolvem vazio. Por isso o retorno e anulavel e o app trata a ausencia.
         */
        private fun hardwareModel(osName: String): String? = when {
            osName.contains("windows", ignoreCase = true) ->
                runCommand(
                    "powershell", "-NoProfile", "-Command",
                    "(Get-CimInstance Win32_ComputerSystem).Model",
                )

            osName.contains("mac", ignoreCase = true) ->
                runCommand("sysctl", "-n", "hw.model")

            else ->
                runCatching { java.io.File("/sys/devices/virtual/dmi/id/product_name").readText() }
                    .getOrNull()
        }?.trim()?.takeIf { it.isNotBlank() }

        private fun hardwareManufacturer(osName: String): String? = when {
            osName.contains("windows", ignoreCase = true) ->
                runCommand(
                    "powershell", "-NoProfile", "-Command",
                    "(Get-CimInstance Win32_ComputerSystem).Manufacturer",
                )

            osName.contains("mac", ignoreCase = true) -> "Apple"

            else ->
                runCatching { java.io.File("/sys/devices/virtual/dmi/id/sys_vendor").readText() }
                    .getOrNull()
        }?.trim()?.takeIf { it.isNotBlank() }

        /**
         * Endereco da interface que o sistema usaria para sair da rede.
         *
         * Pegar "o primeiro IPv4 nao-loopback" erra feio em maquina de
         * desenvolvimento: adaptadores do VirtualBox, WSL, Docker e VPN costumam vir
         * antes da placa de rede real, e o agente anunciaria um IP de rede virtual que
         * o celular nunca alcanca.
         *
         * O truque do `connect` num socket UDP resolve: UDP nao tem handshake, entao
         * **nenhum pacote e enviado** - o sistema apenas consulta a tabela de rotas
         * para escolher o endereco de origem, e e exatamente esse que queremos. A
         * enumeracao de interfaces fica como plano B para maquinas sem rota padrao.
         */
        private fun primaryAddress(): Inet4Address? =
            routedAddress() ?: firstNonVirtualAddress()

        private fun routedAddress(): Inet4Address? = runCatching {
            java.net.DatagramSocket().use { socket ->
                socket.connect(InetAddress.getByName(ROUTE_PROBE_HOST), ROUTE_PROBE_PORT)
                socket.localAddress as? Inet4Address
            }?.takeIf { !it.isAnyLocalAddress && !it.isLoopbackAddress }
        }.getOrNull()

        private fun firstNonVirtualAddress(): Inet4Address? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !it.isVirtual }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLinkLocalAddress }
        }.getOrNull()

        /**
         * MAC da interface que atende [address].
         *
         * E justamente o dado que o app nao consegue descobrir sozinho no Android 10+.
         * Entregando-o aqui, o Wake-on-LAN passa a funcionar sem o usuario precisar
         * digitar nada.
         */
        private fun macOf(address: Inet4Address?): String? = runCatching {
            val nic = address?.let { NetworkInterface.getByInetAddress(it) } ?: return null
            nic.hardwareAddress?.joinToString(":") { "%02X".format(it) }
        }.getOrNull()

        private fun runCommand(vararg command: String): String? = runCatching {
            val process = ProcessBuilder(*command)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().readText()
            if (!process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return null
            }
            output
        }.getOrNull()

        private const val COMMAND_TIMEOUT_SECONDS = 5L
        private const val WINDOWS_11_MIN_BUILD = 22_000

        /** Alvo so da consulta de rota: nada e enviado para este endereco. */
        private const val ROUTE_PROBE_HOST = "8.8.8.8"
        private const val ROUTE_PROBE_PORT = 53
    }
}
