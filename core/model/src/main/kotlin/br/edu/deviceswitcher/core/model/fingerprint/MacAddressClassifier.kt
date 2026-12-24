package br.edu.deviceswitcher.core.model.fingerprint

/**
 * Classifica um endereco MAC pela sua natureza, nao pelo fabricante.
 *
 * ## Por que isto importa para iOS e Android modernos
 * iPhones (iOS 14+) e Androids (10+, logo todo Android 16) usam **MAC aleatorio por
 * rede** por padrao: ao entrar num Wi-Fi, o aparelho inventa um MAC em vez de usar o de
 * fabrica. Isso quebra de proposito a identificacao por prefixo OUI - o prefixo passa a
 * ser aleatorio e nao pertence a fabricante nenhum.
 *
 * Mas o proprio fato de o MAC ser aleatorio e uma assinatura: o bit "localmente
 * administrado" fica ligado. Um MAC com esse bit e quase sempre um **celular ou tablet
 * moderno** se protegendo. O app usa esse sinal em dois sentidos:
 *  1. como pista de "aparelho movel recente", quando nao ha nada melhor;
 *  2. para **nao** tentar OUI num MAC aleatorio, que so daria lixo.
 *
 * ## O bit
 * No primeiro octeto do MAC, o segundo bit menos significativo (0x02) e o
 * "locally administered". Ligado + endereco unicast (bit 0x01 desligado) = MAC
 * aleatorio/privado. Os quatro segundos digitos hexadecimais que denunciam isso sao
 * 2, 6, A e E (ex.: `x2:..`, `xA:..`).
 */
object MacAddressClassifier {

    /** true quando o MAC e aleatorio/privado (localmente administrado, unicast). */
    fun isLocallyAdministered(mac: String?): Boolean {
        val firstOctet = firstOctet(mac) ?: return false
        val locallyAdministered = (firstOctet and 0x02) != 0
        val unicast = (firstOctet and 0x01) == 0
        return locallyAdministered && unicast
    }

    /** true quando o MAC parece de fabrica (globalmente unico), elegivel para OUI. */
    fun isUniversallyAdministered(mac: String?): Boolean {
        val firstOctet = firstOctet(mac) ?: return false
        return (firstOctet and 0x02) == 0 && (firstOctet and 0x01) == 0
    }

    private fun firstOctet(mac: String?): Int? {
        val hex = mac?.filter { it.isLetterOrDigit() } ?: return null
        if (hex.length < 2) return null
        return hex.substring(0, 2).toIntOrNull(HEX_RADIX)
    }

    private const val HEX_RADIX = 16
}
