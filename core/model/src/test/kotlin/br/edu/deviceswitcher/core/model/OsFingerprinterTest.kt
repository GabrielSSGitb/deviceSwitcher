package br.edu.deviceswitcher.core.model

import br.edu.deviceswitcher.core.model.fingerprint.KnownPorts
import br.edu.deviceswitcher.core.model.fingerprint.MdnsServices
import br.edu.deviceswitcher.core.model.fingerprint.OsFingerprinter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O motor de impressao digital e puro, entao da para testar cenarios de rede reais sem
 * emulador, sem Wi-Fi e sem Bluetooth. Cada teste abaixo descreve um aparelho concreto.
 */
class OsFingerprinterTest {

    private fun evidence(
        source: DeviceSource,
        transport: Transport = Transport.WIFI,
        build: DeviceEvidence.() -> DeviceEvidence = { this },
    ) = DeviceEvidence(source = source, transport = transport, observedAtEpochMs = 1_000L).build()

    @Test
    fun `desktop Windows identificado por SMB RDP e TTL 128`() {
        val identity = OsFingerprinter.identify(
            listOf(
                evidence(DeviceSource.PORT_SCAN) {
                    copy(openPorts = setOf(KnownPorts.SMB, KnownPorts.MSRPC, KnownPorts.RDP))
                },
                evidence(DeviceSource.ICMP_TTL) { copy(icmpTtl = 128) },
                evidence(DeviceSource.MDNS) { copy(hostname = "DESKTOP-9K2L1AB") },
            ),
        )

        assertEquals(OsFamily.WINDOWS, identity.osFamily)
        assertEquals(DeviceKind.COMPUTER, identity.kind)
        assertTrue("confianca deveria ser alta, veio ${identity.confidence}", identity.confidence > 0.8f)
    }

    @Test
    fun `iPhone identificado pela porta 62078 do lockdownd`() {
        val identity = OsFingerprinter.identify(
            listOf(
                evidence(DeviceSource.PORT_SCAN) { copy(openPorts = setOf(KnownPorts.IOS_LOCKDOWN)) },
                evidence(DeviceSource.MDNS) { copy(hostname = "iPhone-de-Gabriel.local") },
            ),
        )

        assertEquals(OsFamily.IOS, identity.osFamily)
        assertEquals(DeviceKind.PHONE, identity.kind)
        assertEquals("Apple", identity.manufacturer)
    }

    @Test
    fun `Apple TV identificada pelo registro TXT model do AirPlay`() {
        val identity = OsFingerprinter.identify(
            listOf(
                evidence(DeviceSource.MDNS) {
                    copy(
                        serviceTypes = setOf(MdnsServices.AIRPLAY, MdnsServices.RAOP),
                        txtRecords = mapOf("model" to "AppleTV6,2"),
                    )
                },
            ),
        )

        assertEquals(OsFamily.TVOS, identity.osFamily)
        assertEquals(DeviceKind.STREAMING_STICK, identity.kind)
        assertEquals("AppleTV6,2", identity.model)
    }

    @Test
    fun `TV Samsung com AirPlay 2 nao e confundida com aparelho Apple`() {
        // Caso real: a TV responde AirPlay (pista de Apple) mas e Tizen.
        val identity = OsFingerprinter.identify(
            listOf(
                evidence(DeviceSource.MDNS) {
                    copy(
                        serviceTypes = setOf(MdnsServices.AIRPLAY),
                        txtRecords = mapOf("manufacturer" to "Samsung Electronics"),
                    )
                },
                evidence(DeviceSource.PORT_SCAN) { copy(openPorts = setOf(KnownPorts.SAMSUNG_WSS)) },
            ),
        )

        assertEquals(OsFamily.TIZEN, identity.osFamily)
        assertEquals(DeviceKind.TV, identity.kind)
    }

    @Test
    fun `Chromecast identificado pelo registro TXT md`() {
        val identity = OsFingerprinter.identify(
            listOf(
                evidence(DeviceSource.MDNS) {
                    copy(
                        serviceTypes = setOf(MdnsServices.GOOGLE_CAST),
                        txtRecords = mapOf("md" to "Chromecast Ultra", "fn" to "TV da Sala"),
                    )
                },
            ),
        )

        assertEquals(OsFamily.CHROMECAST, identity.osFamily)
        assertEquals(DeviceKind.STREAMING_STICK, identity.kind)
        assertEquals("Chromecast Ultra", identity.model)
    }

    @Test
    fun `Roku entrega a versao do firmware no cabecalho SSDP`() {
        val identity = OsFingerprinter.identify(
            listOf(
                evidence(DeviceSource.SSDP) {
                    copy(ssdpServer = "Roku UPnP/1.0 Roku/12.5.0")
                },
            ),
        )

        assertEquals(OsFamily.ROKU_OS, identity.osFamily)
        assertEquals("12.5.0", identity.osVersion)
    }

    @Test
    fun `roteador identificado por InternetGatewayDevice e TTL alto`() {
        val identity = OsFingerprinter.identify(
            listOf(
                evidence(DeviceSource.SSDP) {
                    copy(ssdpSearchTarget = "urn:schemas-upnp-org:device:InternetGatewayDevice:1")
                },
                evidence(DeviceSource.PORT_SCAN) {
                    copy(openPorts = setOf(KnownPorts.DNS, KnownPorts.HTTP))
                },
                evidence(DeviceSource.ICMP_TTL) { copy(icmpTtl = 255) },
            ),
        )

        assertEquals(DeviceKind.ROUTER, identity.kind)
        assertEquals(OsFamily.EMBEDDED, identity.osFamily)
    }

    @Test
    fun `agente companheiro tem precedencia absoluta sobre qualquer deducao`() {
        val identity = OsFingerprinter.identify(
            listOf(
                // Evidencia enganosa: portas de Linux.
                evidence(DeviceSource.PORT_SCAN) { copy(openPorts = setOf(KnownPorts.SSH)) },
                evidence(DeviceSource.COMPANION_AGENT) {
                    copy(
                        reportedOs = "Windows 11",
                        reportedOsVersion = "11 (build 26100)",
                        reportedModel = "Dell OptiPlex 7090",
                        reportedManufacturer = "Dell Inc.",
                    )
                },
            ),
        )

        assertEquals(OsFamily.WINDOWS, identity.osFamily)
        assertEquals("Dell OptiPlex 7090", identity.model)
        assertEquals(1.0f, identity.confidence, 0.001f)
    }

    @Test
    fun `sem evidencia alguma devolve identidade desconhecida e nao explode`() {
        val identity = OsFingerprinter.identify(emptyList())

        assertEquals(OsFamily.UNKNOWN, identity.osFamily)
        assertEquals(DeviceKind.UNKNOWN, identity.kind)
        assertEquals(0f, identity.confidence, 0.001f)
    }

    @Test
    fun `uma unica pista fraca nao produz confianca alta`() {
        val identity = OsFingerprinter.identify(
            listOf(evidence(DeviceSource.ICMP_TTL) { copy(icmpTtl = 64) }),
        )

        assertTrue(
            "TTL 64 sozinho nao deveria passar de 0.6 de confianca, veio ${identity.confidence}",
            identity.confidence < 0.6f,
        )
    }

    @Test
    fun `justificativas sao preenchidas para a UI poder explicar a deducao`() {
        val identity = OsFingerprinter.identify(
            listOf(evidence(DeviceSource.PORT_SCAN) { copy(openPorts = setOf(KnownPorts.RDP)) }),
        )

        assertTrue(identity.rationale.isNotEmpty())
        assertTrue(identity.rationale.any { it.contains("3389") })
    }
}
