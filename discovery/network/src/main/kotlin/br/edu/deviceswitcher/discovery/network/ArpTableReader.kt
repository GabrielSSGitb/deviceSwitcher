package br.edu.deviceswitcher.discovery.network

import br.edu.deviceswitcher.core.common.Logger
import java.io.File

/**
 * Tenta ler a tabela ARP do kernel para mapear IP -> MAC.
 *
 * ## Aviso de realidade
 * Isto **nao funciona no Android 10 ou mais novo**. O acesso de apps aos arquivos de `/proc/net`
 * foi bloqueado deliberadamente, porque enderecos MAC de vizinhos permitem rastrear
 * uma pessoa entre redes. A leitura retorna vazio e o app segue sem MAC.
 *
 * A classe continua aqui por tres motivos:
 * 1. ainda funciona em emulador e em aparelhos antigos (minSdk 26);
 * 2. deixa o comportamento explicito e documentado, em vez de o MAC "sumir" sem
 *    explicacao;
 * 3. o custo e uma leitura de arquivo por varredura.
 *
 * Quando nao ha MAC, o Wake-on-LAN depende do usuario informar o endereco a mao ou do
 * agente companheiro, que reporta o proprio MAC.
 */
class ArpTableReader(private val arpFile: File = File("/proc/net/arp")) {

    /** @return mapa IP -> MAC; vazio quando a leitura nao e permitida. */
    fun read(): Map<String, String> {
        if (!arpFile.exists() || !arpFile.canRead()) {
            Logger.d(TAG, "Tabela ARP indisponivel (esperado no Android 10+).")
            return emptyMap()
        }
        return runCatching {
            arpFile.useLines { lines ->
                lines.drop(1) // cabecalho
                    .mapNotNull(::parseLine)
                    .toMap()
            }
        }.onFailure { Logger.d(TAG, "Falha ao ler tabela ARP: ${it.message}") }
            .getOrDefault(emptyMap())
    }

    /** Formato: `IP address  HW type  Flags  HW address  Mask  Device`. */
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
