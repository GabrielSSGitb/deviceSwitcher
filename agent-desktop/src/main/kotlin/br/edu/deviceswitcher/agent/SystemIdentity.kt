package br.edu.deviceswitcher.agent

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.TimeUnit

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

        private fun friendlyVersion(osName: String, osVersion: String): String {
            if (!osName.contains("windows", ignoreCase = true)) return osVersion

            val build = runCommand("cmd", "/c", "ver")
                ?.let { Regex("""\d+\.\d+\.(\d+)""").find(it)?.groupValues?.get(1)?.toIntOrNull() }
                ?: return osVersion

            val family = if (build >= WINDOWS_11_MIN_BUILD) "11" else "10"
            return "$family (build $build)"
        }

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

        private const val ROUTE_PROBE_HOST = "8.8.8.8"
        private const val ROUTE_PROBE_PORT = 53
    }
}
