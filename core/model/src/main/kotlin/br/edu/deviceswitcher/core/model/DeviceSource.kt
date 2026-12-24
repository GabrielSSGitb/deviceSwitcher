package br.edu.deviceswitcher.core.model

/**
 * Tecnica de descoberta que produziu a evidencia.
 *
 * Serve para o usuario entender *por que* o app acha que aquele dispositivo e o que diz ser,
 * e para o algoritmo de fusao decidir qual evidencia tem precedencia.
 */
enum class DeviceSource(val label: String, val trust: Int) {
    /** Agente companheiro instalado no desktop: responde com SO, versao e modelo exatos. */
    COMPANION_AGENT("Agente DeviceSwitcher", 100),

    /** mDNS / DNS-SD (Bonjour): nomes de servico e registros TXT. */
    MDNS("mDNS / Bonjour", 70),

    /** SSDP / UPnP: cabecalho SERVER do M-SEARCH. */
    SSDP("SSDP / UPnP", 65),

    /** Impressao digital por portas TCP abertas. */
    PORT_SCAN("Portas TCP", 45),

    /** TTL do pacote ICMP de resposta. */
    ICMP_TTL("TTL ICMP", 25),

    /** Tabela ARP + prefixo OUI do MAC. */
    ARP("ARP / OUI", 35),

    /** Bluetooth classico: nome + Class of Device. */
    BLUETOOTH_CLASSIC("Bluetooth classico", 55),

    /** BLE: advertising, company ID do fabricante. */
    BLE_ADVERTISING("BLE advertising", 50),
}
