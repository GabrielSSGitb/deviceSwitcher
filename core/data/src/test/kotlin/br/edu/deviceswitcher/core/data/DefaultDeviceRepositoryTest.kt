package br.edu.deviceswitcher.core.data

import app.cash.turbine.test
import br.edu.deviceswitcher.control.api.ControllerRegistry
import br.edu.deviceswitcher.core.common.AppDispatchers
import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.ControlCommand
import br.edu.deviceswitcher.core.model.ControlResult
import br.edu.deviceswitcher.core.model.DeviceEvidence
import br.edu.deviceswitcher.core.model.DeviceSource
import br.edu.deviceswitcher.core.model.Transport
import br.edu.deviceswitcher.core.model.fingerprint.KnownPorts
import br.edu.deviceswitcher.discovery.api.DeviceScanner
import br.edu.deviceswitcher.discovery.api.ScanConfig
import br.edu.deviceswitcher.discovery.api.ScannerAvailability
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultDeviceRepositoryTest {
    private class FakeScanner(
        override val id: String,
        private val availability: ScannerAvailability = ScannerAvailability.Ready,
        private val evidence: List<DeviceEvidence> = emptyList(),
        private val failWith: Throwable? = null,
    ) : DeviceScanner {
        override val displayName: String = id
        override val transport: Transport = Transport.WIFI

        override fun availability(): ScannerAvailability = availability

        override fun scan(config: ScanConfig): Flow<DeviceEvidence> = flow {
            failWith?.let { throw it }
            evidence.forEach { emit(it) }
        }
    }

    private class FakeOverridesStore(
        private var macs: MutableMap<String, String> = mutableMapOf(),
    ) : DeviceOverridesStore {
        override suspend fun macAddresses(): Map<String, String> = macs.toMap()

        override suspend fun setMacAddress(deviceId: String, macAddress: String?) {
            if (macAddress == null) macs.remove(deviceId) else macs[deviceId] = macAddress
        }
    }

    private fun evidence(ip: String, port: Int? = null, mac: String? = null) = DeviceEvidence(
        source = DeviceSource.PORT_SCAN,
        transport = Transport.WIFI,
        observedAtEpochMs = 1_000L,
        ipAddress = ip,
        macAddress = mac,
        openPorts = port?.let { setOf(it) } ?: emptySet(),
    )

    private fun repository(
        scanners: List<DeviceScanner>,
        scheduler: TestScope,
        overrides: DeviceOverridesStore = FakeOverridesStore(),
        registry: ControllerRegistry = ControllerRegistry(emptyList()),
    ): DefaultDeviceRepository {
        val dispatcher = StandardTestDispatcher(scheduler.testScheduler)
        return DefaultDeviceRepository(
            scanners = scanners,
            controllerRegistry = registry,
            overridesStore = overrides,
            dispatchers = AppDispatchers(main = dispatcher, default = dispatcher, io = dispatcher),
            scope = scheduler,
        )
    }

    private val shortScan = ScanConfig(durationMillis = 500L)

    @Test
    fun `evidencias de scanners diferentes sobre o mesmo IP viram um unico dispositivo`() = runTest {
        val repo = repository(
            listOf(
                FakeScanner("a", evidence = listOf(evidence("192.168.0.10", KnownPorts.SMB))),
                FakeScanner("b", evidence = listOf(evidence("192.168.0.10", KnownPorts.RDP))),
            ),
            this,
        )

        repo.scan(shortScan)

        assertEquals(1, repo.devices.value.size)
        assertEquals(
            setOf(KnownPorts.SMB, KnownPorts.RDP),
            repo.devices.value.single().openPorts,
        )
    }

    @Test
    fun `um scanner que falha nao impede os outros de entregar resultado`() = runTest {
        val repo = repository(
            listOf(
                FakeScanner("quebrado", failWith = IllegalStateException("radio morreu")),
                FakeScanner("bom", evidence = listOf(evidence("192.168.0.20"))),
            ),
            this,
        )

        repo.scan(shortScan)

        assertEquals(1, repo.devices.value.size)
        assertTrue(repo.scanState.value is ScanState.Finished)
    }

    @Test
    fun `scanners indisponiveis sao ignorados na selecao`() = runTest {
        val repo = repository(
            listOf(
                FakeScanner(
                    "sem-permissao",
                    availability = ScannerAvailability.MissingPermission(listOf("X")),
                    evidence = listOf(evidence("192.168.0.30")),
                ),
                FakeScanner("ok", evidence = listOf(evidence("192.168.0.31"))),
            ),
            this,
        )

        repo.scan(shortScan)

        assertEquals(listOf("192.168.0.31"), repo.devices.value.map { it.ipAddress })
    }

    @Test
    fun `sem nenhum scanner disponivel a varredura fica bloqueada em vez de parecer vazia`() = runTest {
        val repo = repository(
            listOf(
                FakeScanner(
                    "bluetooth",
                    availability = ScannerAvailability.HardwareDisabled("Bluetooth desligado"),
                ),
            ),
            this,
        )

        repo.scan(shortScan)

        val state = repo.scanState.value
        assertTrue(state is ScanState.Blocked)
        assertEquals(1, (state as ScanState.Blocked).reasons.size)
    }

    @Test
    fun `uma nova varredura descarta o resultado da anterior`() = runTest {
        val repo = repository(
            listOf(FakeScanner("a", evidence = listOf(evidence("192.168.0.40")))),
            this,
        )

        repo.scan(shortScan)
        assertEquals(1, repo.devices.value.size)

        val vazio = repository(emptyList(), this)
        vazio.scan(shortScan)
        assertEquals(0, vazio.devices.value.size)
    }

    @Test
    fun `MAC informado a mao habilita o endpoint de Wake-on-LAN`() = runTest {
        val overrides = FakeOverridesStore()
        val repo = repository(
            listOf(FakeScanner("a", evidence = listOf(evidence("192.168.0.50", KnownPorts.SMB)))),
            this,
            overrides = overrides,
        )

        repo.scan(shortScan)
        val antes = repo.devices.value.single()
        assertTrue(ControlCapability.WAKE_ON_LAN !in antes.capabilities)

        repo.setManualMacAddress(antes.id, "A4:83:E7:11:22:33")

        val depois = repo.devices.value.single()
        assertTrue(ControlCapability.WAKE_ON_LAN in depois.capabilities)
        assertEquals("A4:83:E7:11:22:33", depois.macAddress)
    }

    @Test
    fun `a lista e publicada enquanto a varredura acontece, nao so no fim`() = runTest {
        val repo = repository(
            listOf(
                FakeScanner(
                    "a",
                    evidence = listOf(evidence("192.168.0.60"), evidence("192.168.0.61")),
                ),
            ),
            this,
        )

        repo.devices.test {
            assertEquals(0, awaitItem().size)
            repo.scan(shortScan)

            assertTrue(awaitItem().isNotEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }


    @Test
    fun `agente Windows vira gateway para desligar outro PC Windows sem agente`() = runTest {
        val agentEvidence = DeviceEvidence(
            source = DeviceSource.COMPANION_AGENT,
            transport = Transport.WIFI,
            observedAtEpochMs = 1_000L,
            ipAddress = "192.168.1.6",
            reportedOs = "Windows 11",
            agentPort = KnownPorts.DEVICE_SWITCHER_AGENT,
            agentRequiresPairing = false,
        )
        val outroWindows = evidence("192.168.1.50", KnownPorts.SMB)
            .copy(openPorts = setOf(KnownPorts.SMB, KnownPorts.MSRPC, KnownPorts.RDP))

        val repo = repository(
            listOf(FakeScanner("a", evidence = listOf(agentEvidence, outroWindows))),
            this,
        )
        repo.scan(shortScan)

        val alvo = repo.devices.value.single { it.ipAddress == "192.168.1.50" }
        val gateway = alvo.endpoints.firstOrNull { it.controllerId == "lan-gateway" }
        assertTrue("o outro Windows deveria ganhar endpoint de gateway", gateway != null)
        assertEquals("192.168.1.6", gateway!!.host)
        assertEquals("192.168.1.50", gateway.targetHost)
        assertTrue(ControlCapability.POWER_OFF in alvo.capabilities)
    }

    @Test
    fun `sem agente na rede, outro Windows nao ganha gateway`() = runTest {
        val outroWindows = evidence("192.168.1.50", KnownPorts.SMB)
            .copy(openPorts = setOf(KnownPorts.SMB, KnownPorts.MSRPC))

        val repo = repository(
            listOf(FakeScanner("a", evidence = listOf(outroWindows))),
            this,
        )
        repo.scan(shortScan)

        val alvo = repo.devices.value.single()
        assertTrue(alvo.endpoints.none { it.controllerId == "lan-gateway" })
    }


    @Test
    fun `Android com ADB aberto ganha gateway via agente`() = runTest {
        val agentEvidence = DeviceEvidence(
            source = DeviceSource.COMPANION_AGENT,
            transport = Transport.WIFI,
            observedAtEpochMs = 1_000L,
            ipAddress = "192.168.1.6",
            reportedOs = "Windows 11",
            agentPort = KnownPorts.DEVICE_SWITCHER_AGENT,
            agentRequiresPairing = false,
        )
        val android = evidence("192.168.1.30", KnownPorts.ADB)
            .copy(openPorts = setOf(KnownPorts.ADB))

        val repo = repository(
            listOf(FakeScanner("a", evidence = listOf(agentEvidence, android))),
            this,
        )
        repo.scan(shortScan)

        val alvo = repo.devices.value.single { it.ipAddress == "192.168.1.30" }
        val gw = alvo.endpoints.firstOrNull { it.controllerId == "android-gateway" }
        assertTrue("Android com ADB deveria ganhar gateway", gw != null)
        assertEquals("192.168.1.6", gw!!.host)
        assertEquals("192.168.1.30", gw.targetHost)
    }

    @Test
    fun `Android sem ADB alcancavel nao ganha gateway`() = runTest {
        val agentEvidence = DeviceEvidence(
            source = DeviceSource.COMPANION_AGENT,
            transport = Transport.WIFI,
            observedAtEpochMs = 1_000L,
            ipAddress = "192.168.1.6",
            reportedOs = "Windows 11",
            agentPort = KnownPorts.DEVICE_SWITCHER_AGENT,
            agentRequiresPairing = false,
        )
        // Android identificado por hostname, sem porta ADB.
        val android = evidence("192.168.1.31").copy(hostname = "Galaxy-android")

        val repo = repository(
            listOf(FakeScanner("a", evidence = listOf(agentEvidence, android))),
            this,
        )
        repo.scan(shortScan)

        val alvo = repo.devices.value.single { it.ipAddress == "192.168.1.31" }
        assertTrue(alvo.endpoints.none { it.controllerId == "android-gateway" })
    }

    @Test
    fun `comandos sao delegados ao registro de controladores`() = runTest {
        val repo = repository(
            listOf(FakeScanner("a", evidence = listOf(evidence("192.168.0.70", KnownPorts.ROKU_ECP)))),
            this,
        )
        repo.scan(shortScan)

        val result = repo.execute(
            repo.devices.value.single(),
            ControlCommand(ControlCapability.POWER_OFF),
        )

        assertTrue(result is ControlResult.Unsupported)
    }
}
