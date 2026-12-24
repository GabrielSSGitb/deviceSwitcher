package br.edu.deviceswitcher.core.model

enum class OsFamily(val label: String) {
    WINDOWS("Windows"),
    MACOS("macOS"),
    LINUX("Linux"),
    ANDROID("Android"),
    ANDROID_TV("Android TV / Google TV"),
    IOS("iOS"),
    IPADOS("iPadOS"),
    TVOS("tvOS (Apple TV)"),
    TIZEN("Tizen (Samsung)"),
    WEBOS("webOS (LG)"),
    ROKU_OS("Roku OS"),
    CHROMECAST("Chromecast / Google Cast"),
    EMBEDDED("Firmware embarcado"),
    UNKNOWN("Desconhecido"),
}
