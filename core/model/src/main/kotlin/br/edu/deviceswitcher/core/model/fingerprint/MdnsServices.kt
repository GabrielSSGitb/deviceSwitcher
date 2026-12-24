package br.edu.deviceswitcher.core.model.fingerprint

/** Tipos de servico DNS-SD que o app procura e sabe interpretar. */
object MdnsServices {

    const val GOOGLE_CAST = "_googlecast._tcp"
    const val ANDROID_TV_REMOTE = "_androidtvremote2._tcp"
    const val ADB_TLS = "_adb-tls-connect._tcp"
    const val AIRPLAY = "_airplay._tcp"
    const val RAOP = "_raop._tcp"
    const val COMPANION_LINK = "_companion-link._tcp"
    const val DEVICE_INFO = "_device-info._tcp"
    const val SMB = "_smb._tcp"
    const val WORKSTATION = "_workstation._tcp"
    const val SFTP = "_sftp-ssh._tcp"
    const val IPP = "_ipp._tcp"
    const val PRINTER = "_printer._tcp"
    const val PDL = "_pdl-datastream._tcp"
    const val SPOTIFY_CONNECT = "_spotify-connect._tcp"
    const val SONOS = "_sonos._tcp"
    const val HOMEKIT = "_hap._tcp"
    const val ROKU = "_rsp._tcp"
    const val HTTP = "_http._tcp"
    const val DEVICE_SWITCHER = "_deviceswitcher._tcp"

    /** Conjunto registrado no NsdManager durante a varredura. */
    val discoverable: List<String> = listOf(
        DEVICE_SWITCHER, GOOGLE_CAST, ANDROID_TV_REMOTE, ADB_TLS, AIRPLAY, RAOP,
        COMPANION_LINK, DEVICE_INFO, SMB, WORKSTATION, SFTP, IPP, PRINTER, PDL,
        SPOTIFY_CONNECT, SONOS, HOMEKIT, ROKU, HTTP,
    )
}
