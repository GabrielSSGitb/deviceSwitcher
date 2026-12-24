package br.edu.deviceswitcher.core.model.fingerprint

/**
 * Company Identifiers do Bluetooth SIG que aparecem nos dados de fabricante de um
 * advertising BLE. E a pista mais barata de plataforma que o BLE oferece: um pacote com
 * company ID 0x004C quase sempre vem de um aparelho Apple.
 */
object BluetoothCompanyIds {

    const val APPLE = 0x004C
    const val MICROSOFT = 0x0006
    const val SAMSUNG = 0x0075
    const val GOOGLE = 0x00E0
    const val SONY = 0x012D
    const val LG = 0x01DA
    const val XIAOMI = 0x038F
    const val AMAZON = 0x0171
    const val BOSE = 0x009E
    const val INTEL = 0x0002

    private val names = mapOf(
        APPLE to "Apple",
        MICROSOFT to "Microsoft",
        SAMSUNG to "Samsung",
        GOOGLE to "Google",
        SONY to "Sony",
        LG to "LG Electronics",
        XIAOMI to "Xiaomi",
        AMAZON to "Amazon",
        BOSE to "Bose",
        INTEL to "Intel",
    )

    fun nameOf(companyId: Int?): String? = companyId?.let { names[it] }
}
