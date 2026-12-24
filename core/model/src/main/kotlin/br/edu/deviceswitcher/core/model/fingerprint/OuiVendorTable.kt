package br.edu.deviceswitcher.core.model.fingerprint

/**
 * Tabela reduzida de prefixos OUI (os 3 primeiros octetos de um MAC) para fabricante.
 *
 * O registro completo da IEEE tem ~35 mil entradas e ~5 MB; embarcar tudo num app de
 * faculdade nao se paga. Esta tabela cobre os fabricantes que aparecem em rede domestica,
 * e [lookup] devolve null silenciosamente para o resto - o fabricante e so mais uma
 * evidencia, nunca a unica.
 */
object OuiVendorTable {

    private val prefixes: Map<String, String> = mapOf(
        // Apple
        "00:1B:63" to "Apple", "00:25:00" to "Apple", "3C:15:C2" to "Apple",
        "A4:83:E7" to "Apple", "F0:18:98" to "Apple", "DC:A9:04" to "Apple",
        "AC:BC:32" to "Apple", "90:B0:ED" to "Apple", "F4:0F:24" to "Apple",
        // Samsung
        "00:12:FB" to "Samsung", "5C:0A:5B" to "Samsung", "78:1F:DB" to "Samsung",
        "8C:77:12" to "Samsung", "C8:BA:94" to "Samsung", "E8:50:8B" to "Samsung",
        // Google
        "00:1A:11" to "Google", "54:60:09" to "Google", "F4:F5:D8" to "Google",
        "A4:77:33" to "Google", "6C:AD:F8" to "Google (Chromecast)",
        // LG
        "00:1C:62" to "LG Electronics", "2C:54:CF" to "LG Electronics",
        "A8:16:B2" to "LG Electronics", "CC:2D:8C" to "LG Electronics",
        // Microsoft
        "00:15:5D" to "Microsoft (Hyper-V)", "28:18:78" to "Microsoft",
        "7C:1E:52" to "Microsoft", "50:1A:C5" to "Microsoft",
        // Intel (placas Wi-Fi de notebooks Windows/Linux)
        "00:1B:77" to "Intel", "34:02:86" to "Intel", "94:65:9C" to "Intel",
        "A0:A8:CD" to "Intel", "E4:A7:A0" to "Intel",
        // Roku
        "00:0D:4B" to "Roku", "B0:A7:37" to "Roku", "CC:6D:A0" to "Roku",
        // Sony
        "00:13:A9" to "Sony", "FC:F1:52" to "Sony",
        // TP-Link / roteadores
        "50:C7:BF" to "TP-Link", "C0:25:E9" to "TP-Link", "F4:F2:6D" to "TP-Link",
        "00:1D:0F" to "TP-Link",
        // Xiaomi
        "64:09:80" to "Xiaomi", "F8:A4:5F" to "Xiaomi", "28:6C:07" to "Xiaomi",
        // Motorola
        "00:0A:28" to "Motorola", "40:78:6A" to "Motorola",
        // Amazon
        "44:65:0D" to "Amazon", "F0:D2:F1" to "Amazon", "68:54:FD" to "Amazon",
        // Raspberry Pi
        "B8:27:EB" to "Raspberry Pi", "DC:A6:32" to "Raspberry Pi", "E4:5F:01" to "Raspberry Pi",
        // Espressif (IoT)
        "24:0A:C4" to "Espressif (IoT)", "A4:CF:12" to "Espressif (IoT)",
        // HP / impressoras
        "00:1F:29" to "Hewlett-Packard", "3C:D9:2B" to "Hewlett-Packard",
        "9C:B6:54" to "Hewlett-Packard",
    )

    fun lookup(macAddress: String?): String? {
        val normalized = normalize(macAddress) ?: return null
        return prefixes[normalized.take(8)]
    }

    private fun normalize(mac: String?): String? {
        if (mac.isNullOrBlank()) return null
        val hex = mac.filter { it.isLetterOrDigit() }.uppercase()
        if (hex.length < 6) return null
        return hex.chunked(2).joinToString(":")
    }
}
