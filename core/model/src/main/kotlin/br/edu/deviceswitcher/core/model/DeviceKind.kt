package br.edu.deviceswitcher.core.model

enum class DeviceKind(val label: String) {
    COMPUTER("Computador"),
    PHONE("Celular"),
    TABLET("Tablet"),
    TV("TV"),
    STREAMING_STICK("Media player"),
    SPEAKER("Caixa de som"),
    WEARABLE("Wearable"),
    PRINTER("Impressora"),
    ROUTER("Roteador"),
    IOT("Dispositivo IoT"),
    UNKNOWN("Desconhecido"),
}
