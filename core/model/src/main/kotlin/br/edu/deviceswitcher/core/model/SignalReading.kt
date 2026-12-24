package br.edu.deviceswitcher.core.model

/**
 * Leitura de sinal convertida em distancia.
 *
 * @param estimatedDistanceMeters null quando nao ha RSSI - dispositivos achados so por IP
 *   nao tem distancia fisica estimavel, e o app diz isso em vez de inventar um numero.
 */
data class SignalReading(
    val rssiDbm: Int? = null,
    val estimatedDistanceMeters: Double? = null,
    val proximity: ProximityBand = ProximityBand.UNKNOWN,
    val latencyMs: Long? = null,
) {
    companion object {
        val Unknown = SignalReading()
        val SameNetwork = SignalReading(proximity = ProximityBand.SAME_NETWORK)
    }
}
