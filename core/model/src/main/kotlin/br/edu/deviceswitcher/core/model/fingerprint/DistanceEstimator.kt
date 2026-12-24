package br.edu.deviceswitcher.core.model.fingerprint

import br.edu.deviceswitcher.core.model.ProximityBand
import br.edu.deviceswitcher.core.model.SignalReading
import kotlin.math.pow

class DistanceEstimator(
    private val pathLossExponent: Double = DEFAULT_PATH_LOSS_EXPONENT,
    private val defaultTxPowerDbm: Int = DEFAULT_TX_POWER_DBM,
) {
    fun estimate(rssiDbm: Int?, txPowerDbm: Int? = null, latencyMs: Long? = null): SignalReading {
        if (rssiDbm == null || rssiDbm == RSSI_UNAVAILABLE) {
            return SignalReading(latencyMs = latencyMs, proximity = ProximityBand.UNKNOWN)
        }
        val reference = txPowerDbm ?: defaultTxPowerDbm
        val meters = metersFrom(rssiDbm, reference)
        return SignalReading(
            rssiDbm = rssiDbm,
            estimatedDistanceMeters = meters,
            proximity = ProximityBand.fromMeters(meters),
            latencyMs = latencyMs,
        )
    }

    fun metersFrom(rssiDbm: Int, txPowerDbm: Int = defaultTxPowerDbm): Double {
        val ratio = (txPowerDbm - rssiDbm) / (10.0 * pathLossExponent)
        return 10.0.pow(ratio).coerceIn(MIN_METERS, MAX_METERS)
    }

    fun isWithin(radiusMeters: Double, rssiDbm: Int?, txPowerDbm: Int? = null): Boolean {
        if (rssiDbm == null) return true
        return metersFrom(rssiDbm, txPowerDbm ?: defaultTxPowerDbm) <= radiusMeters
    }

    companion object {
        const val DEFAULT_PATH_LOSS_EXPONENT = 2.7
        const val DEFAULT_TX_POWER_DBM = -59
        const val RSSI_UNAVAILABLE = 127

        private const val MIN_METERS = 0.1
        private const val MAX_METERS = 120.0
    }
}
