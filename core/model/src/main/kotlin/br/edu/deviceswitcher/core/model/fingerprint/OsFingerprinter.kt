package br.edu.deviceswitcher.core.model.fingerprint

import br.edu.deviceswitcher.core.model.DeviceEvidence
import br.edu.deviceswitcher.core.model.DeviceIdentity
import br.edu.deviceswitcher.core.model.DeviceKind
import br.edu.deviceswitcher.core.model.DeviceSource
import br.edu.deviceswitcher.core.model.OsFamily

object OsFingerprinter {
    private const val RATIONALE_LIMIT = 8

    fun identify(evidence: List<DeviceEvidence>): DeviceIdentity {
        if (evidence.isEmpty()) return DeviceIdentity()

        evidence.firstOrNull { it.source == DeviceSource.COMPANION_AGENT && it.reportedOs != null }
            ?.let { return fromAgent(it) }

        val ballot = Ballot()
        evidence.forEach { e ->
            scoreMdns(e, ballot)
            scoreSsdp(e, ballot)
            scorePorts(e, ballot)
            scoreTtl(e, ballot)
            scoreBluetooth(e, ballot)
            scoreVendor(e, ballot)
            scoreMacRandomization(e, ballot)
            scoreHostname(e, ballot)
        }

        val os = ballot.topOs()
        val kind = ballot.topKind() ?: inferKindFromOs(os)

        return DeviceIdentity(
            osFamily = os ?: OsFamily.UNKNOWN,
            osVersion = ballot.osVersion,
            kind = kind,
            manufacturer = ballot.manufacturer,
            model = ballot.model,
            confidence = ballot.confidence(),
            rationale = ballot.rationale.distinct().take(RATIONALE_LIMIT),
        )
    }

    private fun fromAgent(e: DeviceEvidence): DeviceIdentity {
        val reported = e.reportedOs.orEmpty()
        val os = when {
            reported.contains("windows", ignoreCase = true) -> OsFamily.WINDOWS
            reported.contains("mac", ignoreCase = true) -> OsFamily.MACOS
            reported.contains("darwin", ignoreCase = true) -> OsFamily.MACOS
            reported.contains("linux", ignoreCase = true) -> OsFamily.LINUX
            else -> OsFamily.UNKNOWN
        }
        return DeviceIdentity(
            osFamily = os,
            osVersion = e.reportedOsVersion,
            kind = DeviceKind.COMPUTER,
            manufacturer = e.reportedManufacturer,
            model = e.reportedModel,
            confidence = 1.0f,
            rationale = listOf(
                "O agente DeviceSwitcher instalado no aparelho informou SO e modelo diretamente.",
            ),
        )
    }

    private fun scoreMdns(e: DeviceEvidence, b: Ballot) {
        if (e.serviceTypes.isEmpty()) return
        val services = e.serviceTypes.map { it.lowercase().trimEnd('.') }.toSet()
        fun has(type: String) = services.any { it.contains(type.lowercase()) }

        if (has(MdnsServices.GOOGLE_CAST)) {
            val md = e.txtRecords["md"].orEmpty()
            b.model(md.ifBlank { null })
            b.manufacturer("Google")
            when {
                md.contains("Android TV", true) || md.contains("Google TV", true) -> {
                    b.os(OsFamily.ANDROID_TV, 40, "Anuncia Google Cast com modelo \"$md\" (Android TV).")
                    b.kind(DeviceKind.TV, 40)
                }

                md.contains("Chromecast", true) -> {
                    b.os(OsFamily.CHROMECAST, 40, "Anuncia Google Cast como \"$md\".")
                    b.kind(DeviceKind.STREAMING_STICK, 40)
                }

                md.contains("Speaker", true) || md.contains("Home", true) || md.contains("Nest", true) -> {
                    b.os(OsFamily.CHROMECAST, 35, "Dispositivo Google Cast de audio (\"$md\").")
                    b.kind(DeviceKind.SPEAKER, 40)
                }

                else -> {
                    b.os(OsFamily.CHROMECAST, 30, "Responde ao servico mDNS _googlecast._tcp.")
                    b.kind(DeviceKind.TV, 20)
                }
            }
        }

        if (has(MdnsServices.ANDROID_TV_REMOTE)) {
            b.os(OsFamily.ANDROID_TV, 45, "Expoe o controle remoto do Android TV (_androidtvremote2._tcp).")
            b.kind(DeviceKind.TV, 40)
        }

        if (has(MdnsServices.ADB_TLS)) {
            b.os(OsFamily.ANDROID, 35, "Anuncia depuracao ADB sem fio, exclusiva do Android.")
        }

        if (has(MdnsServices.AIRPLAY) || has(MdnsServices.RAOP)) {
            val model = e.txtRecords["model"] ?: e.txtRecords["am"]
            val manufacturer = e.txtRecords["manufacturer"]
            when {
                manufacturer?.contains("Samsung", true) == true -> {
                    b.os(OsFamily.TIZEN, 30, "AirPlay anunciado por fabricante Samsung - TV Tizen.")
                    b.kind(DeviceKind.TV, 30)
                }

                manufacturer?.contains("LG", true) == true -> {
                    b.os(OsFamily.WEBOS, 30, "AirPlay anunciado por fabricante LG - TV webOS.")
                    b.kind(DeviceKind.TV, 30)
                }

                model != null -> b.applyAppleModel(model)

                else -> {
                    b.os(OsFamily.MACOS, 15, "Responde AirPlay/RAOP, tipico do ecossistema Apple.")
                    b.manufacturer("Apple")
                }
            }
        }

        if (has(MdnsServices.COMPANION_LINK)) {
            b.manufacturer("Apple")
            b.os(OsFamily.IOS, 20, "Anuncia _companion-link._tcp (Continuidade da Apple).")
        }

        if (has(MdnsServices.RDLINK) || has(MdnsServices.APPLE_MOBDEV) || has(MdnsServices.AIRDROP)) {
            b.manufacturer("Apple")
            b.os(OsFamily.IOS, 30, "Anuncia servico de sincronizacao movel da Apple (iPhone/iPad).")
            b.kind(DeviceKind.PHONE, 25)
        }

        if (has(MdnsServices.ADB_TLS_PAIRING)) {
            b.os(OsFamily.ANDROID, 35, "Anuncia pareamento ADB sem fio - exclusivo do Android.")
            b.kind(DeviceKind.PHONE, 20)
        }

        if (has(MdnsServices.DEVICE_INFO)) {
            e.txtRecords["model"]?.let { b.applyAppleModel(it) }
        }
        e.txtRecords["osxvers"]?.toIntOrNull()?.let { vers ->
            b.os(OsFamily.MACOS, 35, "Registro TXT osxvers=$vers identifica um Mac.")
            b.osVersion = "10." + (vers - 4)
        }

        if (has(MdnsServices.WORKSTATION) && !has(MdnsServices.AIRPLAY)) {
            b.os(OsFamily.LINUX, 25, "Anuncia _workstation._tcp, publicado pelo Avahi em Linux.")
            b.kind(DeviceKind.COMPUTER, 25)
        }

        if (has(MdnsServices.SMB) && !has(MdnsServices.AIRPLAY)) {
            b.os(OsFamily.WINDOWS, 15, "Compartilhamento SMB anunciado por mDNS.")
            b.kind(DeviceKind.COMPUTER, 20)
        }

        if (has(MdnsServices.IPP) || has(MdnsServices.PRINTER) || has(MdnsServices.PDL)) {
            b.kind(DeviceKind.PRINTER, 50)
            b.os(OsFamily.EMBEDDED, 25, "Anuncia servicos de impressao (IPP/PDL).")
            e.txtRecords["ty"]?.let { b.model(it) }
        }

        if (has(MdnsServices.SONOS)) {
            b.kind(DeviceKind.SPEAKER, 45)
            b.manufacturer("Sonos")
            b.os(OsFamily.EMBEDDED, 20, "Dispositivo Sonos identificado por mDNS.")
        }

        if (has(MdnsServices.SPOTIFY_CONNECT)) b.kind(DeviceKind.SPEAKER, 15)

        if (has(MdnsServices.HOMEKIT)) {
            b.kind(DeviceKind.IOT, 25)
            b.os(OsFamily.EMBEDDED, 15, "Acessorio HomeKit (_hap._tcp).")
        }

        if (has(MdnsServices.ROKU)) {
            b.os(OsFamily.ROKU_OS, 40, "Anuncia o servico mDNS da Roku.")
            b.kind(DeviceKind.STREAMING_STICK, 35)
        }
    }

    private fun scoreSsdp(e: DeviceEvidence, b: Ballot) {
        val server = e.ssdpServer ?: return

        WINDOWS_SSDP.find(server)?.let { match ->
            val version = match.groupValues[1]
            b.os(OsFamily.WINDOWS, 45, "Cabecalho SSDP SERVER declara Microsoft-Windows/$version.")
            b.osVersion = if (version.startsWith("10.")) "10 ou 11" else version
            b.kind(DeviceKind.COMPUTER, 30)
        }
        ROKU_SSDP.find(server)?.let { match ->
            val version = match.groupValues[1]
            b.os(OsFamily.ROKU_OS, 50, "Cabecalho SSDP SERVER declara Roku/$version.")
            b.osVersion = version
            b.manufacturer("Roku")
            b.kind(DeviceKind.STREAMING_STICK, 40)
        }
        if (server.contains("webos", true) || server.contains("LG ", true)) {
            b.os(OsFamily.WEBOS, 45, "Cabecalho SSDP SERVER identifica webOS / LG.")
            b.manufacturer("LG Electronics")
            b.kind(DeviceKind.TV, 45)
        }
        if (server.contains("Tizen", true) || server.contains("Samsung", true)) {
            b.os(OsFamily.TIZEN, 45, "Cabecalho SSDP SERVER identifica Samsung / Tizen.")
            b.manufacturer("Samsung")
            b.kind(DeviceKind.TV, 45)
        }
        if (server.contains("Darwin", true)) {
            b.os(OsFamily.MACOS, 30, "Cabecalho SSDP SERVER declara Darwin (kernel da Apple).")
        }

        val target = e.ssdpSearchTarget
        if (target?.contains("InternetGatewayDevice", true) == true) {
            b.kind(DeviceKind.ROUTER, 55)
            b.os(OsFamily.EMBEDDED, 30, "Responde como InternetGatewayDevice (UPnP) - e o roteador.")
        }
        if (target?.contains("MediaRenderer", true) == true) b.kind(DeviceKind.TV, 20)
    }

    private fun scorePorts(e: DeviceEvidence, b: Ballot) {
        val ports = e.openPorts
        if (ports.isEmpty()) return

        if (KnownPorts.SMB in ports || KnownPorts.MSRPC in ports || KnownPorts.NETBIOS_SSN in ports) {
            b.os(OsFamily.WINDOWS, 30, "Portas SMB/RPC abertas (135/139/445) - assinatura de Windows.")
            b.kind(DeviceKind.COMPUTER, 25)
        }
        if (KnownPorts.RDP in ports) {
            b.os(OsFamily.WINDOWS, 30, "Porta 3389 (Area de Trabalho Remota) aberta.")
            b.kind(DeviceKind.COMPUTER, 25)
        }
        if (KnownPorts.IOS_LOCKDOWN in ports) {
            b.os(OsFamily.IOS, 45, "Porta 62078 (lockdownd) aberta - exclusiva de iPhone/iPad.")
            b.kind(DeviceKind.PHONE, 30)
            b.manufacturer("Apple")
        }
        if (KnownPorts.ADB in ports) {
            b.os(OsFamily.ANDROID, 30, "Porta 5555 (ADB sobre Wi-Fi) aberta.")
        }
        if (KnownPorts.ROKU_ECP in ports) {
            b.os(OsFamily.ROKU_OS, 45, "Porta 8060 (Roku ECP) aberta.")
            b.kind(DeviceKind.STREAMING_STICK, 35)
        }
        if (KnownPorts.CAST_HTTP in ports || KnownPorts.CAST_TLS in ports) {
            b.os(OsFamily.CHROMECAST, 30, "Portas 8008/8009 (Google Cast) abertas.")
        }
        if (KnownPorts.SAMSUNG_WS in ports || KnownPorts.SAMSUNG_WSS in ports || KnownPorts.SAMSUNG_LEGACY in ports) {
            b.os(OsFamily.TIZEN, 40, "Porta da API de controle remoto Samsung aberta.")
            b.kind(DeviceKind.TV, 40)
            b.manufacturer("Samsung")
        }
        if (KnownPorts.WEBOS_SSAP in ports || KnownPorts.WEBOS_SSAP_TLS in ports) {
            b.os(OsFamily.WEBOS, 40, "Porta 3000/3001 (webOS SSAP) aberta.")
            b.kind(DeviceKind.TV, 40)
            b.manufacturer("LG Electronics")
        }
        if (KnownPorts.AFP in ports) {
            b.os(OsFamily.MACOS, 25, "Porta 548 (AFP) aberta - servidor de arquivos da Apple.")
        }
        if (KnownPorts.IPP in ports || KnownPorts.PRINTER_RAW in ports) {
            b.kind(DeviceKind.PRINTER, 45)
            b.os(OsFamily.EMBEDDED, 20, "Portas de impressao (631/9100) abertas.")
        }
        if (KnownPorts.SSH in ports && KnownPorts.SMB !in ports && KnownPorts.RDP !in ports) {
            b.os(OsFamily.LINUX, 20, "SSH aberto sem portas Windows - provavel Linux/Unix.")
            b.kind(DeviceKind.COMPUTER, 15)
        }
        if (KnownPorts.DNS in ports && (KnownPorts.HTTP in ports || KnownPorts.HTTPS in ports)) {
            b.kind(DeviceKind.ROUTER, 30)
            b.os(OsFamily.EMBEDDED, 20, "Serve DNS e interface web - comportamento de roteador.")
        }
    }

    private fun scoreTtl(e: DeviceEvidence, b: Ballot) {
        val ttl = e.icmpTtl ?: return
        when (ttl) {
            in 113..128 -> b.os(OsFamily.WINDOWS, 12, "TTL $ttl na resposta ICMP (Windows parte de 128).")
            in 49..64 -> {
                b.os(OsFamily.LINUX, 6, "TTL $ttl na resposta ICMP (sistemas Unix-like partem de 64).")
                b.os(OsFamily.ANDROID, 4, "TTL $ttl tambem e compativel com Android.")
                b.os(OsFamily.MACOS, 4, "TTL $ttl tambem e compativel com macOS/iOS.")
            }

            in 240..255 -> {
                b.os(OsFamily.EMBEDDED, 10, "TTL $ttl e tipico de firmware de equipamento de rede.")
                b.kind(DeviceKind.ROUTER, 15)
            }
        }
    }

    private fun scoreBluetooth(e: DeviceEvidence, b: Ballot) {
        when (e.bluetoothMajorClass) {
            MAJOR_COMPUTER -> {
                b.kind(DeviceKind.COMPUTER, 40)
                b.note("Class of Device do Bluetooth classifica o aparelho como computador.")
            }

            MAJOR_PHONE -> {
                b.kind(DeviceKind.PHONE, 40)
                b.note("Class of Device do Bluetooth classifica o aparelho como telefone.")
            }

            MAJOR_AUDIO_VIDEO -> {
                b.kind(DeviceKind.SPEAKER, 30)
                b.note("Class of Device do Bluetooth classifica o aparelho como audio/video.")
            }

            MAJOR_IMAGING -> b.kind(DeviceKind.PRINTER, 25)
            MAJOR_WEARABLE -> b.kind(DeviceKind.WEARABLE, 40)
        }

        // Continuity da Apple: iPhones/iPads transmitem esses pacotes o tempo todo.
        // O tipo (primeiro byte) separa "aparelho Apple" de "iPhone ativo rodando iOS".
        e.appleContinuityType?.let { type ->
            b.manufacturer("Apple")
            when (AppleContinuity.accessoryHint(type)) {
                AppleContinuity.AppleAccessory.AUDIO -> {
                    b.kind(DeviceKind.SPEAKER, 30)
                    b.note("BLE Continuity: pareamento de proximidade (AirPods/Beats).")
                }

                AppleContinuity.AppleAccessory.WATCH -> {
                    b.kind(DeviceKind.WEARABLE, 40)
                    b.os(OsFamily.TVOS, 10, "BLE Continuity: Magic Switch (Apple Watch).")
                }

                null ->
                    if (AppleContinuity.impliesActiveAppleDevice(type)) {
                        b.os(OsFamily.IOS, 38, "BLE Continuity \"${AppleContinuity.describe(type)}\" - iPhone/iPad ativo.")
                        b.kind(DeviceKind.PHONE, 30)
                    } else {
                        b.os(OsFamily.IOS, 20, "BLE Continuity \"${AppleContinuity.describe(type)}\" (ecossistema Apple).")
                    }
            }
        }

        // UUIDs de servico BLE: Fast Pair / Nearby = Android recente.
        e.bleServiceUuids.forEach { uuid ->
            when {
                BleServiceUuids.isAndroid(uuid) -> {
                    b.os(OsFamily.ANDROID, 30, "Anuncia Google Fast Pair / Nearby por BLE - Android recente.")
                    b.kind(DeviceKind.PHONE, 25)
                }

                BleServiceUuids.isSamsung(uuid) -> {
                    b.manufacturer("Samsung")
                    b.os(OsFamily.ANDROID, 22, "Anuncia servico BLE da Samsung (SmartThings).")
                    b.kind(DeviceKind.PHONE, 15)
                }

                BleServiceUuids.isMicrosoft(uuid) -> {
                    b.manufacturer("Microsoft")
                    b.os(OsFamily.WINDOWS, 18, "Anuncia Swift Pair da Microsoft por BLE.")
                }
            }
        }

        when (e.bleCompanyId) {
            null -> Unit
            BluetoothCompanyIds.APPLE -> {
                b.manufacturer("Apple")
                b.os(OsFamily.IOS, 18, "Advertising BLE com company ID 0x004C (Apple).")
            }

            BluetoothCompanyIds.MICROSOFT -> {
                b.manufacturer("Microsoft")
                b.os(OsFamily.WINDOWS, 18, "Advertising BLE com company ID 0x0006 (Microsoft).")
            }

            BluetoothCompanyIds.SAMSUNG -> {
                b.manufacturer("Samsung")
                b.os(OsFamily.ANDROID, 14, "Advertising BLE com company ID 0x0075 (Samsung).")
            }

            BluetoothCompanyIds.GOOGLE -> {
                b.manufacturer("Google")
                b.os(OsFamily.ANDROID, 14, "Advertising BLE com company ID 0x00E0 (Google).")
            }

            BluetoothCompanyIds.XIAOMI -> {
                b.manufacturer("Xiaomi")
                b.os(OsFamily.ANDROID, 12, "Advertising BLE com company ID 0x038F (Xiaomi).")
            }

            BluetoothCompanyIds.LG -> {
                b.manufacturer("LG Electronics")
                b.kind(DeviceKind.TV, 10)
            }

            else -> BluetoothCompanyIds.nameOf(e.bleCompanyId)?.let { b.manufacturer(it) }
        }
    }

    private fun scoreVendor(e: DeviceEvidence, b: Ballot) {
        // OUI num MAC aleatorio so daria lixo - o prefixo nao pertence a fabricante nenhum.
        if (MacAddressClassifier.isLocallyAdministered(e.macAddress)) return
        val vendor = OuiVendorTable.lookup(e.macAddress) ?: return
        b.manufacturer(vendor)
        b.note("Prefixo MAC pertence a $vendor.")
        when {
            vendor.startsWith("Apple") -> b.os(OsFamily.MACOS, 8, "Fabricante Apple pelo prefixo MAC.")
            vendor.startsWith("Microsoft") -> b.os(OsFamily.WINDOWS, 8, "Fabricante Microsoft pelo prefixo MAC.")
            vendor.startsWith("Roku") -> b.os(OsFamily.ROKU_OS, 20, "Fabricante Roku pelo prefixo MAC.")
            vendor.startsWith("Raspberry") -> b.os(OsFamily.LINUX, 25, "Raspberry Pi identificado pelo prefixo MAC.")
            vendor.startsWith("LG") -> b.kind(DeviceKind.TV, 12)
            vendor.startsWith("Espressif") -> b.kind(DeviceKind.IOT, 30)
            vendor.startsWith("TP-Link") -> b.kind(DeviceKind.ROUTER, 15)
            vendor.startsWith("Hewlett") -> b.kind(DeviceKind.PRINTER, 15)
        }
    }

    /**
     * MAC aleatorio e, por si so, assinatura de celular/tablet moderno (iOS 14+ ou
     * Android 10+). Nao diz qual dos dois - essa separacao vem do BLE/mDNS - mas firma a
     * categoria "aparelho movel recente", que de outro jeito ficaria em branco.
     */
    private fun scoreMacRandomization(e: DeviceEvidence, b: Ballot) {
        val mac = e.macAddress ?: e.bluetoothAddress ?: return
        if (!MacAddressClassifier.isLocallyAdministered(mac)) return
        b.kind(DeviceKind.PHONE, 12)
        b.note("MAC aleatorio (localmente administrado): celular/tablet moderno protegendo a privacidade.")
    }

    private fun scoreHostname(e: DeviceEvidence, b: Ballot) {
        val name = (e.hostname ?: return).lowercase()
        when {
            name.contains("iphone") -> {
                b.os(OsFamily.IOS, 30, "Nome do host contem \"iPhone\".")
                b.kind(DeviceKind.PHONE, 35)
            }

            name.contains("ipad") -> {
                b.os(OsFamily.IPADOS, 30, "Nome do host contem \"iPad\".")
                b.kind(DeviceKind.TABLET, 35)
            }

            name.contains("macbook") || name.contains("imac") || name.contains("macmini") -> {
                b.os(OsFamily.MACOS, 30, "Nome do host identifica um Mac.")
                b.kind(DeviceKind.COMPUTER, 35)
            }

            name.contains("apple-tv") || name.contains("appletv") -> {
                b.os(OsFamily.TVOS, 35, "Nome do host identifica uma Apple TV.")
                b.kind(DeviceKind.STREAMING_STICK, 35)
            }

            name.startsWith("desktop-") || name.startsWith("laptop-") -> {
                b.os(OsFamily.WINDOWS, 20, "Padrao de nome DESKTOP-/LAPTOP- e gerado pelo Windows.")
                b.kind(DeviceKind.COMPUTER, 25)
            }

            name.contains("android") -> b.os(OsFamily.ANDROID, 20, "Nome do host contem \"android\".")
        }
    }

    private fun inferKindFromOs(os: OsFamily?): DeviceKind = when (os) {
        OsFamily.WINDOWS, OsFamily.MACOS, OsFamily.LINUX -> DeviceKind.COMPUTER
        OsFamily.ANDROID, OsFamily.IOS -> DeviceKind.PHONE
        OsFamily.IPADOS -> DeviceKind.TABLET
        OsFamily.ANDROID_TV, OsFamily.TIZEN, OsFamily.WEBOS -> DeviceKind.TV
        OsFamily.TVOS, OsFamily.ROKU_OS, OsFamily.CHROMECAST -> DeviceKind.STREAMING_STICK
        else -> DeviceKind.UNKNOWN
    }

    private val WINDOWS_SSDP = Regex("Microsoft-Windows(?:-NT)?/([0-9.]+)")
    private val ROKU_SSDP = Regex("Roku/([0-9.]+)")

    private const val MAJOR_COMPUTER = 0x01
    private const val MAJOR_PHONE = 0x02
    private const val MAJOR_AUDIO_VIDEO = 0x04
    private const val MAJOR_IMAGING = 0x06
    private const val MAJOR_WEARABLE = 0x07

    private class Ballot {
        private val osScores = mutableMapOf<OsFamily, Int>()
        private val kindScores = mutableMapOf<DeviceKind, Int>()
        private val reasons = mutableListOf<String>()
        private var manufacturerValue: String? = null
        private var modelValue: String? = null

        var osVersion: String? = null

        val rationale: List<String> get() = reasons
        val manufacturer: String? get() = manufacturerValue
        val model: String? get() = modelValue

        fun os(family: OsFamily, points: Int, why: String) {
            osScores.merge(family, points, Int::plus)
            reasons += why
        }

        fun kind(kind: DeviceKind, points: Int) {
            kindScores.merge(kind, points, Int::plus)
        }

        fun note(why: String) {
            reasons += why
        }

        fun manufacturer(value: String?) {
            if (!value.isNullOrBlank() && manufacturerValue == null) manufacturerValue = value
        }

        fun model(value: String?) {
            if (!value.isNullOrBlank() && modelValue == null) modelValue = value
        }

        fun topOs(): OsFamily? = osScores.maxByOrNull { it.value }?.key

        fun topKind(): DeviceKind? = kindScores.maxByOrNull { it.value }?.key

        fun confidence(): Float {
            val total = osScores.values.sum()
            if (total == 0) return 0f
            val share = osScores.values.max().toFloat() / total
            val volume = (total / 60f).coerceAtMost(1f)
            return (share * 0.7f + volume * 0.3f).coerceIn(0f, 1f)
        }

        fun applyAppleModel(raw: String) {
            manufacturer("Apple")
            model(raw)
            when {
                raw.startsWith("AppleTV", true) -> {
                    os(OsFamily.TVOS, 40, "Modelo Apple \"$raw\" corresponde a uma Apple TV.")
                    kind(DeviceKind.STREAMING_STICK, 40)
                }

                raw.startsWith("iPhone", true) -> {
                    os(OsFamily.IOS, 40, "Modelo Apple \"$raw\" corresponde a um iPhone.")
                    kind(DeviceKind.PHONE, 40)
                }

                raw.startsWith("iPad", true) -> {
                    os(OsFamily.IPADOS, 40, "Modelo Apple \"$raw\" corresponde a um iPad.")
                    kind(DeviceKind.TABLET, 40)
                }

                raw.startsWith("Watch", true) -> kind(DeviceKind.WEARABLE, 40)

                raw.startsWith("AudioAccessory", true) -> {
                    os(OsFamily.TVOS, 20, "Modelo Apple \"$raw\" corresponde a um HomePod.")
                    kind(DeviceKind.SPEAKER, 40)
                }

                else -> {
                    os(OsFamily.MACOS, 40, "Modelo Apple \"$raw\" corresponde a um Mac.")
                    kind(DeviceKind.COMPUTER, 40)
                }
            }
        }
    }
}
