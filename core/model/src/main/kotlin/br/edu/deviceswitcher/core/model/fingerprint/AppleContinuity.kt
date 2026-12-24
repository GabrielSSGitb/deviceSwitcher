package br.edu.deviceswitcher.core.model.fingerprint

/**
 * Tipos de mensagem do protocolo Continuity da Apple, transmitidos por BLE.
 *
 * ## Por que isto resolve a deteccao de iPhone/iPad
 * Um iPhone fechado no bolso, sem nada aberto, ainda transmite dezenas de pacotes BLE
 * por minuto para AirDrop, Handoff, "Nearby" e localizacao. Todos levam o company ID
 * 0x004C (Apple), e o **primeiro byte** apos esse ID diz qual recurso e. Esse byte e o
 * que separa "algum aparelho Apple" de "um iPhone ativo rodando iOS".
 *
 * O "Nearby Info" (0x10) e o mais comum: iPhones e iPads o emitem constantemente. Sua
 * presenca e a prova mais confiavel, de rede, de que ha um aparelho iOS/iPadOS por perto
 * - mesmo com MAC aleatorio e todas as portas fechadas.
 *
 * Os bytes seguem a engenharia reversa publica do protocolo (nao documentado pela Apple).
 */
object AppleContinuity {

    const val IBEACON = 0x02
    const val AIRPRINT = 0x03
    const val AIRDROP = 0x05
    const val HOMEKIT = 0x06
    const val PROXIMITY_PAIRING = 0x07
    const val HEY_SIRI = 0x08
    const val AIRPLAY_TARGET = 0x09
    const val AIRPLAY_SOURCE = 0x0A
    const val MAGIC_SWITCH = 0x0B
    const val HANDOFF = 0x0C
    const val TETHERING_TARGET = 0x0D
    const val TETHERING_SOURCE = 0x0E
    const val NEARBY_ACTION = 0x0F
    const val NEARBY_INFO = 0x10
    const val FIND_MY = 0x12

    private val labels = mapOf(
        IBEACON to "iBeacon",
        AIRDROP to "AirDrop",
        PROXIMITY_PAIRING to "Pareamento de proximidade (AirPods)",
        AIRPLAY_TARGET to "AirPlay (destino)",
        AIRPLAY_SOURCE to "AirPlay (origem)",
        MAGIC_SWITCH to "Magic Switch (Apple Watch)",
        HANDOFF to "Handoff",
        TETHERING_TARGET to "Roteamento pessoal (destino)",
        TETHERING_SOURCE to "Roteamento pessoal (origem)",
        NEARBY_ACTION to "Nearby Action",
        NEARBY_INFO to "Nearby Info",
        FIND_MY to "Buscar (Find My)",
        HEY_SIRI to "Hey Siri",
    )

    fun describe(type: Int): String = labels[type] ?: "Continuity 0x%02X".format(type)

    /** true para os tipos que so um iPhone/iPad/Mac ativo emite (confirmam iOS/iPadOS/macOS). */
    fun impliesActiveAppleDevice(type: Int): Boolean = type in setOf(
        NEARBY_INFO, HANDOFF, NEARBY_ACTION, AIRDROP, TETHERING_SOURCE, TETHERING_TARGET,
    )

    /** Pistas de categoria quando o tipo e especifico de um acessorio. */
    fun accessoryHint(type: Int): AppleAccessory? = when (type) {
        PROXIMITY_PAIRING -> AppleAccessory.AUDIO
        MAGIC_SWITCH -> AppleAccessory.WATCH
        else -> null
    }

    enum class AppleAccessory { AUDIO, WATCH }
}
