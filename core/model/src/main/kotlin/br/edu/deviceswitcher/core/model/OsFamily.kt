package br.edu.deviceswitcher.core.model

/**
 * Familia de sistema operacional inferida pelo [br.edu.deviceswitcher.core.model.fingerprint.OsFingerprinter].
 *
 * A inferencia e probabilistica: nenhum protocolo de descoberta publica o SO de forma
 * confiavel. A unica fonte exata e o agente companheiro (ver [DeviceSource.COMPANION_AGENT]).
 */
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
