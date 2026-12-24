package br.edu.deviceswitcher.core.model

/**
 * Meio fisico pelo qual o dispositivo foi encontrado.
 *
 * Um mesmo dispositivo pode ser visto por mais de um transporte ao mesmo tempo
 * (ex.: um notebook aparece no Wi-Fi via mDNS e no Bluetooth classico).
 */
enum class Transport {
    /** Rede local (Wi-Fi / Ethernet): mDNS, SSDP, varredura ARP/ICMP. */
    WIFI,

    /** Bluetooth classico (BR/EDR) - descoberta por inquiry. */
    BLUETOOTH_CLASSIC,

    /** Bluetooth Low Energy - descoberta por advertising. */
    BLE,
}
