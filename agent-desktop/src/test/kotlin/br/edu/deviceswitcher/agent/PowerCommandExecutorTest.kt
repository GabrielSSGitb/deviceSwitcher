package br.edu.deviceswitcher.agent

import br.edu.deviceswitcher.core.model.ControlCapability
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O executor em modo simulacao devolve o comando montado como texto, entao da para
 * travar o formato do `shutdown /m` sem desligar nada de verdade.
 */
class PowerCommandExecutorTest {

    private val windows = SystemIdentity(
        hostname = "PC", os = "Windows", osVersion = "11", architecture = "amd64",
        model = null, manufacturer = null, macAddress = null, localAddress = "192.168.1.6",
    )

    private val linux = windows.copy(os = "Linux")

    @Test
    fun `desligamento remoto monta shutdown barra m contra o alvo`() {
        val outcome = PowerCommandExecutor(dryRun = true).executeRemote(
            identity = windows,
            target = "192.168.1.50",
            capability = ControlCapability.POWER_OFF,
            graceSeconds = 30,
            force = false,
        )

        assertTrue(outcome.success)
        assertTrue(outcome.message.contains("shutdown /s /m \\\\192.168.1.50"))
        assertTrue(outcome.message.contains("/t 30"))
    }

    @Test
    fun `reiniciar remoto usa barra r`() {
        val outcome = PowerCommandExecutor(dryRun = true).executeRemote(
            identity = windows,
            target = "192.168.1.50",
            capability = ControlCapability.REBOOT,
            graceSeconds = 0,
            force = true,
        )

        assertTrue(outcome.message.contains("shutdown /r /m \\\\192.168.1.50"))
        assertTrue(outcome.message.contains("/f"))
    }

    @Test
    fun `gateway so funciona a partir de um agente Windows`() {
        val outcome = PowerCommandExecutor(dryRun = true).executeRemote(
            identity = linux,
            target = "192.168.1.50",
            capability = ControlCapability.POWER_OFF,
            graceSeconds = 0,
            force = false,
        )

        assertFalse(outcome.success)
    }


    @Test
    fun `reboot Android em simulacao monta adb shell reboot -p`() {
        val outcome = PowerCommandExecutor(dryRun = true).executeAndroidReboot(
            target = "192.168.1.30",
            capability = ControlCapability.POWER_OFF,
        )

        assertTrue(outcome.success)
        assertTrue(outcome.message.contains("reboot -p"))
    }

    @Test
    fun `reiniciar Android em simulacao usa adb reboot`() {
        val outcome = PowerCommandExecutor(dryRun = true).executeAndroidReboot(
            target = "192.168.1.30",
            capability = ControlCapability.REBOOT,
        )

        assertTrue(outcome.message.contains("192.168.1.30:5555"))
        assertTrue(outcome.message.contains("reboot"))
    }

    @Test
    fun `suspender nao e suportado remotamente`() {
        val outcome = PowerCommandExecutor(dryRun = true).executeRemote(
            identity = windows,
            target = "192.168.1.50",
            capability = ControlCapability.SLEEP,
            graceSeconds = 0,
            force = false,
        )

        assertFalse(outcome.success)
    }
}
