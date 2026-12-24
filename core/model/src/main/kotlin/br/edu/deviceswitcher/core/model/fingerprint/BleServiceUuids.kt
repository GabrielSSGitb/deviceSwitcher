package br.edu.deviceswitcher.core.model.fingerprint

/**
 * UUIDs de servico BLE (forma curta de 16 bits) que denunciam a plataforma.
 *
 * ## O lado Android da deteccao moderna
 * Assim como a Apple tem o Continuity, o Android anuncia servicos proprios por BLE:
 * Fast Pair (parear fones com um toque) e Nearby Share. Um aparelho que transmite esses
 * UUIDs e, com alta probabilidade, um Android recente - exatamente a faixa (16+) que o
 * app precisa pegar e que, por MAC aleatorio e portas fechadas, seria invisivel.
 *
 * Os UUIDs sao os identificadores de 16 bits atribuidos pelo Bluetooth SIG.
 */
object BleServiceUuids {

    const val GOOGLE_FAST_PAIR = "FE2C"
    const val GOOGLE_1 = "FEF3"
    const val GOOGLE_2 = "FE9F"
    const val SAMSUNG_SMARTTHINGS = "FD5A"
    const val SAMSUNG_1 = "FD59"
    const val MICROSOFT = "FDF0"
    const val TILE = "FEED"
    const val EXPOSURE_NOTIFICATION = "FD6F"

    private val androidServices = setOf(GOOGLE_FAST_PAIR, GOOGLE_1, GOOGLE_2)
    private val samsungServices = setOf(SAMSUNG_SMARTTHINGS, SAMSUNG_1)

    fun normalize(uuid: String): String {
        val upper = uuid.uppercase()
        // UUID completo do Bluetooth: 0000XXXX-0000-1000-8000-00805F9B34FB.
        // A parte que interessa sao os 4 digitos em XXXX.
        return if (upper.length >= 8 && upper[4] != '-') {
            upper.substring(4, 8)
        } else {
            upper.take(4)
        }
    }

    fun isAndroid(uuid: String): Boolean = normalize(uuid) in androidServices
    fun isSamsung(uuid: String): Boolean = normalize(uuid) in samsungServices
    fun isMicrosoft(uuid: String): Boolean = normalize(uuid) == MICROSOFT
}
