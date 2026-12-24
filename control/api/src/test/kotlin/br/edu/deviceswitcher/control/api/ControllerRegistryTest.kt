package br.edu.deviceswitcher.control.api

import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.ControlCommand
import br.edu.deviceswitcher.core.model.ControlEndpoint
import br.edu.deviceswitcher.core.model.ControlResult
import br.edu.deviceswitcher.core.model.DeviceIdentity
import br.edu.deviceswitcher.core.model.DiscoveredDevice
import br.edu.deviceswitcher.core.model.Transport
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllerRegistryTest {
    private class FakeController(
        override val id: String,
        private val result: ControlResult,
        private val paired: Boolean = true,
    ) : DeviceController {
        override val displayName: String = id
        var executions = 0
            private set

        override fun describe(command: ControlCommand): String = "teste"

        override suspend fun isPaired(endpoint: ControlEndpoint): Boolean = paired

        override suspend fun execute(
            endpoint: ControlEndpoint,
            command: ControlCommand,
        ): ControlResult {
            executions++
            return result
        }
    }

    private fun device(vararg endpoints: ControlEndpoint) = DiscoveredDevice(
        id = "teste",
        displayName = "Dispositivo de teste",
        identity = DeviceIdentity(),
        transports = setOf(Transport.WIFI),
        sources = emptySet(),
        endpoints = endpoints.toList(),
    )

    private fun endpoint(
        controllerId: String,
        requiresPairing: Boolean = false,
        capability: ControlCapability = ControlCapability.POWER_OFF,
    ) = ControlEndpoint(
        controllerId = controllerId,
        host = "192.168.0.10",
        port = 1,
        capabilities = setOf(capability),
        requiresPairing = requiresPairing,
    )

    @Test
    fun `sem controlador registrado para o protocolo a acao e reportada como nao suportada`() = runTest {
        val registry = ControllerRegistry(emptyList())

        val result = registry.execute(
            device(endpoint("protocolo-exotico")),
            ControlCommand(ControlCapability.POWER_OFF),
        )

        assertTrue(result is ControlResult.Unsupported)
    }

    @Test
    fun `endpoint ja pareado tem precedencia sobre endpoint que exige pareamento`() = runTest {
        val pareado = FakeController("roku-ecp", ControlResult.Accepted("roku-ecp", "ok"))
        val naoPareado = FakeController(
            "companion-agent",
            ControlResult.Accepted("companion-agent", "ok"),
            paired = false,
        )
        val registry = ControllerRegistry(listOf(naoPareado, pareado))

        val result = registry.execute(
            device(
                endpoint("companion-agent", requiresPairing = true),
                endpoint("roku-ecp"),
            ),
            ControlCommand(ControlCapability.POWER_OFF),
        )

        assertTrue(result is ControlResult.Accepted)
        assertEquals(1, pareado.executions)
        assertEquals(0, naoPareado.executions)
    }

    @Test
    fun `quando o endpoint preferido falha o registro tenta o proximo`() = runTest {
        val falha = FakeController(
            "companion-agent",
            ControlResult.Failed("companion-agent", "timeout"),
        )
        val sucesso = FakeController("roku-ecp", ControlResult.Accepted("roku-ecp", "ok"))
        val registry = ControllerRegistry(listOf(falha, sucesso))

        val result = registry.execute(
            device(endpoint("companion-agent"), endpoint("roku-ecp")),
            ControlCommand(ControlCapability.POWER_OFF),
        )

        assertTrue(result is ControlResult.Accepted)
        assertEquals(1, falha.executions)
        assertEquals(1, sucesso.executions)
    }

    @Test
    fun `se todos falharem o ultimo erro e devolvido em vez de um sucesso silencioso`() = runTest {
        val registry = ControllerRegistry(
            listOf(FakeController("roku-ecp", ControlResult.Failed("roku-ecp", "sem rota"))),
        )

        val result = registry.execute(
            device(endpoint("roku-ecp")),
            ControlCommand(ControlCapability.POWER_OFF),
        )

        assertTrue(result is ControlResult.Failed)
    }

    @Test
    fun `endpoint pendente de pareamento nao e executado e vira pedido de pareamento`() = runTest {
        val controller = FakeController(
            "companion-agent",
            ControlResult.Accepted("companion-agent", "ok"),
            paired = false,
        )
        val registry = ControllerRegistry(listOf(controller))

        val result = registry.execute(
            device(endpoint("companion-agent", requiresPairing = true)),
            ControlCommand(ControlCapability.POWER_OFF),
        )

        assertTrue(result is ControlResult.PairingRequired)
        assertEquals(0, controller.executions)
    }

    @Test
    fun `endpoint pareado deixa de ser marcado como pendente`() = runTest {
        val registry = ControllerRegistry(
            listOf(
                FakeController(
                    "companion-agent",
                    ControlResult.Accepted("companion-agent", "ok"),
                    paired = true,
                ),
            ),
        )

        val resolved = registry.withPairingState(
            device(endpoint("companion-agent", requiresPairing = true)),
        )

        assertTrue(resolved.canExecuteNow(ControlCapability.POWER_OFF))
    }

    @Test
    fun `endpoint ainda nao pareado continua pendente`() = runTest {
        val registry = ControllerRegistry(
            listOf(
                FakeController(
                    "companion-agent",
                    ControlResult.Accepted("companion-agent", "ok"),
                    paired = false,
                ),
            ),
        )

        val resolved = registry.withPairingState(
            device(endpoint("companion-agent", requiresPairing = true)),
        )

        assertFalse(resolved.canExecuteNow(ControlCapability.POWER_OFF))
    }

    @Test
    fun `capacidades suportadas excluem endpoints sem controlador registrado`() {
        val registry = ControllerRegistry(
            listOf(FakeController("roku-ecp", ControlResult.Accepted("roku-ecp", "ok"))),
        )

        val supported = registry.supportedCapabilities(
            device(
                endpoint("roku-ecp", capability = ControlCapability.POWER_OFF),
                endpoint("protocolo-exotico", capability = ControlCapability.REBOOT),
            ),
        )

        assertEquals(setOf(ControlCapability.POWER_OFF), supported)
    }
}
