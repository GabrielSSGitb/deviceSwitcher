package br.edu.deviceswitcher.core.model

/**
 * Faixa de proximidade apresentada ao usuario.
 *
 * Distancia em metros so e estimavel por RSSI (Bluetooth/BLE) ou Wi-Fi RTT (802.11mc).
 * Dispositivos achados apenas por IP ficam em [SAME_NETWORK]: estao na mesma rede,
 * mas o raio fisico e desconhecido.
 */
enum class ProximityBand(val label: String) {
    /** Menos de ~1 m. */
    IMMEDIATE("Ao alcance da mao"),

    /** ~1 m a ~5 m - mesma sala. */
    NEAR("Perto (mesma sala)"),

    /** ~5 m a ~30 m - mesmo andar. */
    FAR("Longe (mesmo ambiente)"),

    /** Alcancavel por IP, sem medida de distancia. */
    SAME_NETWORK("Mesma rede"),

    UNKNOWN("Indeterminado"),
    ;

    companion object {
        fun fromMeters(meters: Double): ProximityBand = when {
            meters < 1.0 -> IMMEDIATE
            meters < 5.0 -> NEAR
            else -> FAR
        }
    }
}
