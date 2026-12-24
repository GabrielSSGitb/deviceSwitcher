package br.edu.deviceswitcher.core.model.fingerprint

import br.edu.deviceswitcher.core.model.ProximityBand
import br.edu.deviceswitcher.core.model.SignalReading
import kotlin.math.pow

/**
 * Converte RSSI em distancia aproximada pelo modelo log-distance path loss:
 *
 * ```
 * RSSI = txPower - 10 * n * log10(d)   =>   d = 10 ^ ((txPower - RSSI) / (10 * n))
 * ```
 *
 * ## Limites honestos deste calculo
 * RSSI nao mede distancia, mede potencia recebida. Parede, corpo humano, orientacao da
 * antena e interferencia de 2,4 GHz mexem no valor sem o aparelho ter saido do lugar.
 * Na pratica o erro fica entre 20% e 100%. Por isso o app mostra uma **faixa**
 * ([ProximityBand]) com destaque, e o numero em metros so como informacao secundaria.
 *
 * Para distancia confiavel seria preciso Wi-Fi RTT (802.11mc / IEEE 802.11az), que mede
 * tempo de voo - mas pouquissimos aparelhos domesticos respondem a isso hoje.
 *
 * @param pathLossExponent `n` do modelo. 2.0 = espaco livre, 2.7-3.5 = ambiente interno
 *   com paredes, 4.0 = muitos obstaculos. O padrao 2.7 assume uma casa ou sala de aula.
 */
class DistanceEstimator(
    private val pathLossExponent: Double = DEFAULT_PATH_LOSS_EXPONENT,
    private val defaultTxPowerDbm: Int = DEFAULT_TX_POWER_DBM,
) {

    /**
     * @param rssiDbm potencia recebida, tipicamente entre -30 (colado) e -100 (limite).
     * @param txPowerDbm potencia calibrada a 1 m, quando o advertising BLE a publica.
     */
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

    /** true quando o dispositivo esta dentro do raio configurado pelo usuario. */
    fun isWithin(radiusMeters: Double, rssiDbm: Int?, txPowerDbm: Int? = null): Boolean {
        if (rssiDbm == null) return true // sem medida, nao filtra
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
