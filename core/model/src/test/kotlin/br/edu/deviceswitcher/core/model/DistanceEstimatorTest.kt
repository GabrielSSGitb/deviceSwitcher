package br.edu.deviceswitcher.core.model

import br.edu.deviceswitcher.core.model.fingerprint.DistanceEstimator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DistanceEstimatorTest {

    private val estimator = DistanceEstimator()

    @Test
    fun `RSSI igual a potencia de referencia resulta em um metro`() {
        val meters = estimator.metersFrom(rssiDbm = DistanceEstimator.DEFAULT_TX_POWER_DBM)

        assertEquals(1.0, meters, 0.01)
    }

    @Test
    fun `sinal mais fraco significa distancia maior`() {
        val perto = estimator.metersFrom(-50)
        val longe = estimator.metersFrom(-85)

        assertTrue("$perto deveria ser menor que $longe", perto < longe)
    }

    @Test
    fun `RSSI ausente nao inventa distancia`() {
        val reading = estimator.estimate(rssiDbm = null)

        assertEquals(null, reading.estimatedDistanceMeters)
        assertEquals(ProximityBand.UNKNOWN, reading.proximity)
    }

    @Test
    fun `o valor sentinela 127 do Android e tratado como ausencia de leitura`() {
        val reading = estimator.estimate(rssiDbm = DistanceEstimator.RSSI_UNAVAILABLE)

        assertEquals(ProximityBand.UNKNOWN, reading.proximity)
    }

    @Test
    fun `faixas de proximidade seguem os limites de 1 e 5 metros`() {
        assertEquals(ProximityBand.IMMEDIATE, ProximityBand.fromMeters(0.4))
        assertEquals(ProximityBand.NEAR, ProximityBand.fromMeters(3.0))
        assertEquals(ProximityBand.FAR, ProximityBand.fromMeters(12.0))
    }

    @Test
    fun `expoente maior de perda encurta a distancia estimada para o mesmo RSSI`() {
        val espacoLivre = DistanceEstimator(pathLossExponent = 2.0).metersFrom(-80)
        val muitasParedes = DistanceEstimator(pathLossExponent = 4.0).metersFrom(-80)

        assertTrue(muitasParedes < espacoLivre)
    }

    @Test
    fun `filtro de raio aceita dispositivo sem leitura de sinal`() {
        // Sem RSSI nao da para afirmar que esta fora do raio; filtrar seria esconder
        // dispositivos reais achados por IP.
        assertTrue(estimator.isWithin(radiusMeters = 5.0, rssiDbm = null))
    }

    @Test
    fun `filtro de raio corta dispositivo com sinal muito fraco`() {
        assertTrue(estimator.isWithin(radiusMeters = 30.0, rssiDbm = -60))
        assertTrue(!estimator.isWithin(radiusMeters = 2.0, rssiDbm = -95))
    }

    @Test
    fun `potencia calibrada do advertising BLE tem precedencia sobre o padrao`() {
        val comCalibracao = estimator.estimate(rssiDbm = -70, txPowerDbm = -40)
        val semCalibracao = estimator.estimate(rssiDbm = -70)

        assertTrue(comCalibracao.estimatedDistanceMeters!! > semCalibracao.estimatedDistanceMeters!!)
    }
}
