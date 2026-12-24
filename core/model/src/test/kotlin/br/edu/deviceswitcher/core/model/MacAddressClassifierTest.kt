package br.edu.deviceswitcher.core.model

import br.edu.deviceswitcher.core.model.fingerprint.MacAddressClassifier
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MacAddressClassifierTest {

    @Test
    fun `MAC de fabrica da Apple nao e localmente administrado`() {
        // A4 = 1010 0100: bit 0x02 desligado -> universal.
        assertFalse(MacAddressClassifier.isLocallyAdministered("A4:83:E7:11:22:33"))
        assertTrue(MacAddressClassifier.isUniversallyAdministered("A4:83:E7:11:22:33"))
    }

    @Test
    fun `MAC aleatorio de celular e detectado como localmente administrado`() {
        // Segundo digito 2, 6, A ou E liga o bit 0x02.
        assertTrue(MacAddressClassifier.isLocallyAdministered("A2:11:22:33:44:55"))
        assertTrue(MacAddressClassifier.isLocallyAdministered("7E:AB:CD:EF:00:11"))
        assertTrue(MacAddressClassifier.isLocallyAdministered("06:00:00:00:00:01"))
    }

    @Test
    fun `MAC aleatorio nao e classificado como de fabrica`() {
        assertFalse(MacAddressClassifier.isUniversallyAdministered("A2:11:22:33:44:55"))
    }

    @Test
    fun `MAC nulo ou curto nao quebra`() {
        assertFalse(MacAddressClassifier.isLocallyAdministered(null))
        assertFalse(MacAddressClassifier.isLocallyAdministered(""))
        assertFalse(MacAddressClassifier.isLocallyAdministered("A"))
    }

    @Test
    fun `aceita MAC sem separadores`() {
        assertTrue(MacAddressClassifier.isLocallyAdministered("a2112233445 5".replace(" ", "")))
    }
}
