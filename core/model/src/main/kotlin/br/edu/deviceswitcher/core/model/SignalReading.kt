package br.edu.deviceswitcher.core.model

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
