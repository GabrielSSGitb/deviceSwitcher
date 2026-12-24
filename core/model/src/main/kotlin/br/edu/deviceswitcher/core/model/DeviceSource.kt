package br.edu.deviceswitcher.core.model

enum class DeviceSource(val label: String, val trust: Int) {
    COMPANION_AGENT("Agente DeviceSwitcher", 100),

    MDNS("mDNS / Bonjour", 70),

    SSDP("SSDP / UPnP", 65),

    PORT_SCAN("Portas TCP", 45),

    ICMP_TTL("TTL ICMP", 25),

    ARP("ARP / OUI", 35),

    BLUETOOTH_CLASSIC("Bluetooth classico", 55),

    BLE_ADVERTISING("BLE advertising", 50),
}
