package br.edu.deviceswitcher.core.model

import br.edu.deviceswitcher.core.model.protocol.AgentProtocol
import br.edu.deviceswitcher.core.model.protocol.HmacSigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O app assina e o agente verifica usando esta mesma classe. Se estes testes passarem,
 * os dois lados concordam - e esse acordo e o que impede um comando "desligar" forjado.
 */
class HmacSignerTest {

    private val secret = "4f3c9a1b2d8e7f60a5b4c3d2e1f00918273645ab"

    @Test
    fun `a mesma entrada produz sempre a mesma assinatura`() {
        val payload = AgentProtocol.signingPayload("POST", "/v1/command", 1_700_000_000L, "abc", "{}")

        assertEquals(HmacSigner.sign(secret, payload), HmacSigner.sign(secret, payload))
    }

    @Test
    fun `trocar um unico byte do corpo invalida a assinatura`() {
        val timestamp = 1_700_000_000L
        val original = AgentProtocol.signingPayload(
            "POST", "/v1/command", timestamp, "abc", """{"capability":"SLEEP"}""",
        )
        val adulterado = AgentProtocol.signingPayload(
            "POST", "/v1/command", timestamp, "abc", """{"capability":"POWER_OFF"}""",
        )

        assertFalse(HmacSigner.verify(secret, adulterado, HmacSigner.sign(secret, original)))
    }

    @Test
    fun `reaproveitar a assinatura com outro timestamp falha`() {
        val assinada = AgentProtocol.signingPayload("POST", "/v1/command", 1_700_000_000L, "abc", "{}")
        val repetida = AgentProtocol.signingPayload("POST", "/v1/command", 1_700_000_900L, "abc", "{}")

        assertFalse(HmacSigner.verify(secret, repetida, HmacSigner.sign(secret, assinada)))
    }

    @Test
    fun `segredo diferente produz assinatura diferente`() {
        val payload = AgentProtocol.signingPayload("POST", "/v1/command", 1L, "n", "{}")

        assertNotEquals(HmacSigner.sign(secret, payload), HmacSigner.sign("outro-segredo", payload))
    }

    @Test
    fun `assinatura correta e aceita`() {
        val payload = AgentProtocol.signingPayload("POST", "/v1/command", 42L, "nonce", "corpo")

        assertTrue(HmacSigner.verify(secret, payload, HmacSigner.sign(secret, payload)))
    }

    @Test
    fun `assinatura de tamanho diferente e rejeitada sem comparar conteudo`() {
        val payload = AgentProtocol.signingPayload("POST", "/v1/command", 42L, "nonce", "corpo")

        assertFalse(HmacSigner.verify(secret, payload, "abc"))
    }

    @Test
    fun `a ordem dos campos faz parte do contrato de assinatura`() {
        // Se um lado montasse "caminho|metodo|..." em vez de "metodo|caminho|...",
        // tudo compilaria e nada funcionaria. Este teste congela a ordem.
        val payload = AgentProtocol.signingPayload("POST", "/v1/command", 7L, "n1", "b")

        assertEquals("POST|/v1/command|7|n1|b", payload)
    }
}
