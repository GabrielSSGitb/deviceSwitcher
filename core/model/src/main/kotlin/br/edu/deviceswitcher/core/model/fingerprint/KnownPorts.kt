package br.edu.deviceswitcher.core.model.fingerprint

/**
 * Portas TCP que valem a pena sondar e o que cada uma denuncia.
 *
 * A lista e curta de proposito: cada porta custa uma conexao por host, e sondar 1024
 * portas em 254 hosts transformaria o app num scanner agressivo. Estas 24 portas cobrem
 * identificacao de plataforma e descoberta de endpoints de controle.
 */
object KnownPorts {

    const val SSH = 22
    const val DNS = 53
    const val HTTP = 80
    const val NETBIOS_SSN = 139
    const val MSRPC = 135
    const val SMB = 445
    const val IPP = 631
    const val HTTPS = 443
    const val AFP = 548
    const val WEBOS_SSAP = 3000
    const val WEBOS_SSAP_TLS = 3001
    const val RDP = 3389
    const val AIRPLAY = 7000
    const val SAMSUNG_WS = 8001
    const val SAMSUNG_WSS = 8002
    const val CAST_HTTP = 8008
    const val CAST_TLS = 8009
    const val ROKU_ECP = 8060
    const val PRINTER_RAW = 9100
    const val SAMSUNG_LEGACY = 9197
    const val ADB = 5555
    const val VNC = 5900
    const val IOS_LOCKDOWN = 62078
    const val DEVICE_SWITCHER_AGENT = 48915

    /** Ordem importa: o scanner sonda as mais informativas primeiro e pode parar cedo. */
    val probeList: List<Int> = listOf(
        DEVICE_SWITCHER_AGENT, SMB, RDP, SSH, IOS_LOCKDOWN, ADB,
        ROKU_ECP, CAST_HTTP, CAST_TLS, SAMSUNG_WS, SAMSUNG_WSS, WEBOS_SSAP,
        AIRPLAY, IPP, PRINTER_RAW, HTTP, HTTPS, DNS,
        NETBIOS_SSN, MSRPC, AFP, VNC, WEBOS_SSAP_TLS, SAMSUNG_LEGACY,
    )

    private val descriptions = mapOf(
        SSH to "SSH", DNS to "DNS", HTTP to "HTTP", HTTPS to "HTTPS",
        NETBIOS_SSN to "NetBIOS", MSRPC to "MS-RPC", SMB to "SMB (compartilhamento Windows)",
        IPP to "IPP (impressao)", AFP to "AFP (Apple File Protocol)",
        WEBOS_SSAP to "webOS SSAP", WEBOS_SSAP_TLS to "webOS SSAP (TLS)",
        RDP to "Area de Trabalho Remota", AIRPLAY to "AirPlay",
        SAMSUNG_WS to "Samsung Remote API", SAMSUNG_WSS to "Samsung Remote API (TLS)",
        CAST_HTTP to "Google Cast", CAST_TLS to "Google Cast (TLS)",
        ROKU_ECP to "Roku ECP", PRINTER_RAW to "Impressao RAW",
        SAMSUNG_LEGACY to "Samsung Legacy Remote", ADB to "ADB sobre Wi-Fi",
        VNC to "VNC", IOS_LOCKDOWN to "iOS lockdownd",
        DEVICE_SWITCHER_AGENT to "Agente DeviceSwitcher",
    )

    fun describe(port: Int): String = descriptions[port] ?: "Porta $port"
}
