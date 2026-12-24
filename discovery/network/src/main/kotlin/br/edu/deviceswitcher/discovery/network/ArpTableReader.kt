package br.edu.deviceswitcher.discovery.network

import br.edu.deviceswitcher.core.common.Logger
import java.io.File

class ArpTableReader(private val arpFile: File = File("/proc/net/arp")) {
    fun read(): Map<String, String> {
        if (!arpFile.exists() || !arpFile.canRead()) {
            Logger.d(TAG, "Tabela ARP indisponivel (esperado no Android 10+).")
            return emptyMap()
        }
        return runCatching {
            arpFile.useLines { lines ->
                lines.drop(1)
                    .mapNotNull(::parseLine)
                    .toMap()
            }
        }.onFailure { Logger.d(TAG, "Falha ao ler tabela ARP: ${it.message}") }
            .getOrDefault(emptyMap())
    }

    private fun parseLine(line: String): Pair<String, String>? {
        val columns = line.trim().split(Regex("\\s+"))
        if (columns.size < 4) return null
        val ip = columns[0]
        val mac = columns[3]
        if (mac == INCOMPLETE_MAC || !MAC_PATTERN.matches(mac)) return null
        return ip to mac.uppercase()
    }

    private companion object {
        const val TAG = "arp"
        const val INCOMPLETE_MAC = "00:00:00:00:00:00"
        val MAC_PATTERN = Regex("([0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}")
    }
}
