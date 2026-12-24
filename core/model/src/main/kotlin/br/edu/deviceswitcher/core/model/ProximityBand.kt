package br.edu.deviceswitcher.core.model

enum class ProximityBand(val label: String) {
    IMMEDIATE("Ao alcance da mao"),

    NEAR("Perto (mesma sala)"),

    FAR("Longe (mesmo ambiente)"),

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
