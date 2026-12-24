package br.edu.deviceswitcher.core.model

import br.edu.deviceswitcher.core.model.fingerprint.DeviceAggregator
import br.edu.deviceswitcher.core.model.fingerprint.KnownPorts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceAggregatorTest {
    private val aggregator = DeviceAggregator()

    private fun evidence(
        source: DeviceSource,
        transport: Transport = Transport.WIFI,
        build: DeviceEvidence.() -> DeviceEvidence = { this },
    ) = DeviceEvidence(source = source, transport = transport, observedAtEpochMs = 1_000L).build()

    @Test
    fun `evidencias ligadas transitivamente viram um unico dispositivo`() {
        val devices = aggregator.aggregate(
            listOf(
                evidence(DeviceSource.ARP) { copy(macAddress = "A4:83:E7:11:22:33", ipAddress = "192.168.0.10") },
                evidence(DeviceSource.PORT_SCAN) { copy(ipAddress = "192.168.0.10", openPorts = setOf(KnownPorts.SMB)) },
                evidence(DeviceSource.BLE_ADVERTISING, Transport.BLE) {
                    copy(macAddress = "A4:83:E7:11:22:33", rssiDbm = -55)
                },
            ),
        )

        assertEquals(1, devices.size)
        assertEquals(3, devices.single().sources.size)
    }

    @Test
    fun `dispositivos distintos nao sao fundidos`() {
        val devices = aggregator.aggregate(
            listOf(
                evidence(DeviceSource.ARP) { copy(macAddress = "AA:BB:CC:00:00:01", ipAddress = "192.168.0.10") },
                evidence(DeviceSource.ARP) { copy(macAddress = "AA:BB:CC:00:00:02", ipAddress = "192.168.0.11") },
            ),
        )

        assertEquals(2, devices.size)
    }

    @Test
    fun `MAC em maiuscula e minuscula referem o mesmo aparelho`() {
        val devices = aggregator.aggregate(
            listOf(
                evidence(DeviceSource.ARP) { copy(macAddress = "AA:BB:CC:00:00:01") },
                evidence(DeviceSource.BLUETOOTH_CLASSIC, Transport.BLUETOOTH_CLASSIC) {
                    copy(macAddress = "aa:bb:cc:00:00:01", rssiDbm = -70)
                },
            ),
        )

        assertEquals(1, devices.size)
    }

    @Test
    fun `dispositivo so com IP fica em mesma rede e sem distancia em metros`() {
        val device = aggregator.aggregate(
            listOf(evidence(DeviceSource.PORT_SCAN) { copy(ipAddress = "192.168.0.50") }),
        ).single()

        assertEquals(ProximityBand.SAME_NETWORK, device.signal.proximity)
        assertEquals(null, device.signal.estimatedDistanceMeters)
    }

    @Test
    fun `RSSI mais forte do grupo e o que define a distancia`() {
        val device = aggregator.aggregate(
            listOf(
                evidence(DeviceSource.BLE_ADVERTISING, Transport.BLE) {
                    copy(macAddress = "AA:BB:CC:00:00:01", rssiDbm = -90)
                },
                evidence(DeviceSource.BLE_ADVERTISING, Transport.BLE) {
                    copy(macAddress = "AA:BB:CC:00:00:01", rssiDbm = -45)
                },
            ),
        ).single()

        assertEquals(-45, device.signal.rssiDbm)
        assertEquals(ProximityBand.IMMEDIATE, device.signal.proximity)
    }

    @Test
    fun `nome amigavel do mDNS vence o IP como titulo`() {
        val device = aggregator.aggregate(
            listOf(
                evidence(DeviceSource.MDNS) {
                    copy(ipAddress = "192.168.0.77", txtRecords = mapOf("fn" to "TV da Sala"))
                },
            ),
        ).single()

        assertEquals("TV da Sala", device.displayName)
    }

    @Test
    fun `agente em modo aberto permite desligar sem parear`() {
        val device = aggregator.aggregate(
            listOf(
                evidence(DeviceSource.COMPANION_AGENT) {
                    copy(
                        ipAddress = "192.168.0.20",
                        reportedOs = "Windows 11",
                        agentPort = KnownPorts.DEVICE_SWITCHER_AGENT,
                        agentRequiresPairing = false,
                    )
                },
            ),
        ).single()

        assertTrue(ControlCapability.POWER_OFF in device.capabilities)
        assertTrue(
            "modo aberto: o endpoint nao deveria exigir pareamento",
            device.canExecuteNow(ControlCapability.POWER_OFF),
        )
    }

    @Test
    fun `agente em modo seguro continua exigindo pareamento`() {
        val device = aggregator.aggregate(
            listOf(
                evidence(DeviceSource.COMPANION_AGENT) {
                    copy(
                        ipAddress = "192.168.0.21",
                        reportedOs = "Windows 11",
                        agentPort = KnownPorts.DEVICE_SWITCHER_AGENT,
                        agentRequiresPairing = true,
                    )
                },
            ),
        ).single()

        assertTrue(ControlCapability.POWER_OFF in device.capabilities)
        assertFalse(device.canExecuteNow(ControlCapability.POWER_OFF))
    }

    @Test
    fun `enderecos do ipconfig reportados pelo agente aparecem no dispositivo`() {
        val device = aggregator.aggregate(
            listOf(
                evidence(DeviceSource.COMPANION_AGENT) {
                    copy(
                        ipAddress = "192.168.0.22",
                        reportedOs = "Windows 11",
                        reportedNetworkAddresses = setOf("192.168.0.22", "172.17.0.1"),
                        reportedGateway = "192.168.0.1",
                        agentRequiresPairing = false,
                    )
                },
            ),
        ).single()

        assertTrue("192.168.0.22" in device.networkAddresses)
        assertTrue("172.17.0.1" in device.networkAddresses)
        assertEquals("192.168.0.1", device.gateway)
    }

    @Test
    fun `Roku ganha endpoint de desligar sem exigir pareamento`() {
        val device = aggregator.aggregate(
            listOf(
                evidence(DeviceSource.PORT_SCAN) {
                    copy(ipAddress = "192.168.0.31", openPorts = setOf(KnownPorts.ROKU_ECP))
                },
            ),
        ).single()

        assertTrue(ControlCapability.POWER_OFF in device.capabilities)
        assertTrue(device.canExecuteNow(ControlCapability.POWER_OFF))
    }

    @Test
    fun `TV LG expoe desligar mas marcado como pendente de pareamento`() {
        val device = aggregator.aggregate(
            listOf(
                evidence(DeviceSource.PORT_SCAN) {
                    copy(ipAddress = "192.168.0.32", openPorts = setOf(KnownPorts.WEBOS_SSAP))
                },
            ),
        ).single()

        assertTrue(ControlCapability.POWER_OFF in device.capabilities)
        assertFalse(
            "webOS exige confirmacao na TV antes do primeiro comando",
            device.canExecuteNow(ControlCapability.POWER_OFF),
        )
    }

    @Test
    fun `dispositivo sem caminho de controle conhecido nao oferece acao alguma`() {
        val device = aggregator.aggregate(
            listOf(evidence(DeviceSource.PORT_SCAN) { copy(ipAddress = "192.168.0.90") }),
        ).single()

        assertFalse(device.isControllable)
    }

    @Test
    fun `celular nao recebe endpoint de Wake-on-LAN`() {
        val device = aggregator.aggregate(
            listOf(
                evidence(DeviceSource.PORT_SCAN) {
                    copy(
                        ipAddress = "192.168.0.40",
                        macAddress = "AA:BB:CC:00:00:09",
                        openPorts = setOf(KnownPorts.IOS_LOCKDOWN),
                    )
                },
            ),
        ).single()

        assertEquals(DeviceKind.PHONE, device.identity.kind)
        assertFalse(ControlCapability.WAKE_ON_LAN in device.capabilities)
    }

    @Test
    fun `o id sobrevive entre varreduras quando o MAC e conhecido`() {
        val first = aggregator.aggregate(
            listOf(evidence(DeviceSource.ARP) { copy(macAddress = "AA:BB:CC:00:00:05", ipAddress = "192.168.0.5") }),
        ).single()
        val second = aggregator.aggregate(
            listOf(evidence(DeviceSource.ARP) { copy(macAddress = "AA:BB:CC:00:00:05", ipAddress = "192.168.0.99") }),
        ).single()

        assertEquals(first.id, second.id)
    }
}
