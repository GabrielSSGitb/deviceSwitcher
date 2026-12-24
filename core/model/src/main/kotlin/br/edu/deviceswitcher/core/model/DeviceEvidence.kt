package br.edu.deviceswitcher.core.model

/**
 * Observacao bruta produzida por *um* scanner, sobre *um* dispositivo, em *um* instante.
 *
 * Evidencia e deliberadamente burra: nao decide nada, so registra o que foi visto na rede
 * ou no ar. Toda a interpretacao acontece em
 * [br.edu.deviceswitcher.core.model.fingerprint.OsFingerprinter], que e uma funcao pura e
 * portanto testavel sem Android.
 */
data class DeviceEvidence(
    val source: DeviceSource,
    val transport: Transport,
    val observedAtEpochMs: Long,

    // --- Identificadores de rede ---
    val ipAddress: String? = null,
    val macAddress: String? = null,
    val bluetoothAddress: String? = null,
    val hostname: String? = null,

    // --- mDNS / DNS-SD ---
    /** Tipos de servico anunciados, ex.: "_googlecast._tcp", "_airplay._tcp". */
    val serviceTypes: Set<String> = emptySet(),
    /** Registros TXT do servico mDNS; Chromecast usa "md" (modelo) e "fn" (nome amigavel). */
    val txtRecords: Map<String, String> = emptyMap(),

    // --- SSDP / UPnP ---
    /** Conteudo do cabecalho SERVER, ex.: "Linux/4.1 UPnP/1.0 Roku/12.0.0". */
    val ssdpServer: String? = null,
    /** Conteudo do cabecalho ST/USN. */
    val ssdpSearchTarget: String? = null,

    // --- Camada IP ---
    val openPorts: Set<Int> = emptySet(),
    /** TTL observado na resposta ICMP: 128 ~ Windows, 64 ~ Unix-like, 255 ~ equipamento de rede. */
    val icmpTtl: Int? = null,
    val latencyMs: Long? = null,

    // --- Bluetooth ---
    /** Campo "major device class" do Class of Device (Bluetooth classico). */
    val bluetoothMajorClass: Int? = null,
    /** Company Identifier do Bluetooth SIG presente no advertising BLE. */
    val bleCompanyId: Int? = null,
    val rssiDbm: Int? = null,
    val txPowerDbm: Int? = null,

    // --- Agente companheiro (fonte exata) ---
    val reportedOs: String? = null,
    val reportedOsVersion: String? = null,
    val reportedModel: String? = null,
    val reportedManufacturer: String? = null,
    val reportedCapabilities: Set<ControlCapability> = emptySet(),
    val agentPort: Int? = null,
) {
    /**
     * Chave estavel usada para fundir evidencias do mesmo aparelho vindas de scanners
     * diferentes. A ordem de preferencia vai do identificador mais estavel para o menos.
     */
    val correlationKey: String
        get() = macAddress?.let { "mac:${it.lowercase()}" }
            ?: bluetoothAddress?.let { "bt:${it.lowercase()}" }
            ?: ipAddress?.let { "ip:$it" }
            ?: hostname?.let { "host:${it.lowercase()}" }
            ?: "anon:$source:$observedAtEpochMs"
}
