package br.edu.deviceswitcher.agent

import br.edu.deviceswitcher.core.model.ControlCapability

/**
 * Traduz uma [ControlCapability] no comando nativo de cada sistema.
 *
 * ## Por que nao existe um comando unico
 * Desligar e uma das operacoes menos padronizadas que existem. O Windows usa
 * `shutdown.exe` com sintaxe propria, o Linux usa `systemctl` (ou `shutdown`, em
 * sistemas sem systemd), e o macOS exige passar por AppleScript para nao precisar de
 * sudo. Suspender e bloquear divergem ainda mais.
 *
 * Esta classe e o lugar onde essa bagunca fica contida - o resto do agente e do app
 * so conhece [ControlCapability].
 *
 * ## Modo simulacao
 * Com `--dry-run`, os comandos sao registrados em vez de executados. E o que permite
 * demonstrar o app sem desligar o computador no meio da apresentacao.
 */
class PowerCommandExecutor(private val dryRun: Boolean) {

    data class Outcome(val success: Boolean, val message: String)

    fun execute(
        identity: SystemIdentity,
        capability: ControlCapability,
        graceSeconds: Int,
        force: Boolean,
    ): Outcome {
        val command = commandFor(identity, capability, graceSeconds, force)
            ?: return Outcome(
                false,
                "\"${capability.label}\" nao e suportado em ${identity.os}.",
            )

        if (dryRun) {
            val rendered = command.joinToString(" ")
            println("[simulacao] $rendered")
            return Outcome(true, "Simulado: $rendered")
        }

        return runCatching {
            ProcessBuilder(command).redirectErrorStream(true).start()
            Outcome(true, describe(capability, graceSeconds))
        }.getOrElse { error ->
            Outcome(false, "Falha ao executar: ${error.message}")
        }
    }

    private fun commandFor(
        identity: SystemIdentity,
        capability: ControlCapability,
        graceSeconds: Int,
        force: Boolean,
    ): List<String>? = when {
        identity.isWindows -> windowsCommand(capability, graceSeconds, force)
        identity.isMac -> macCommand(capability)
        identity.isLinux -> linuxCommand(capability, graceSeconds)
        else -> null
    }

    /**
     * `/t <segundos>` e o aviso previo; o Windows mostra um balao e permite cancelar
     * com `shutdown /a`. `/f` forca o fechamento de aplicativos que estejam segurando
     * o desligamento - util quando ha dialogo de "salvar alteracoes" esperando alguem.
     */
    private fun windowsCommand(
        capability: ControlCapability,
        graceSeconds: Int,
        force: Boolean,
    ): List<String>? = when (capability) {
        ControlCapability.POWER_OFF -> buildList {
            add("shutdown")
            add("/s")
            add("/t")
            add(graceSeconds.toString())
            if (force) add("/f")
            add("/c")
            add("Desligamento solicitado pelo DeviceSwitcher")
        }

        ControlCapability.REBOOT -> listOf("shutdown", "/r", "/t", graceSeconds.toString())

        // rundll32 e o caminho confiavel: "shutdown /h" hiberna, que nao e o mesmo.
        ControlCapability.SLEEP ->
            listOf("rundll32.exe", "powrprof.dll,SetSuspendState", "0,1,0")

        ControlCapability.LOCK -> listOf("rundll32.exe", "user32.dll,LockWorkStation")

        else -> null
    }

    private fun macCommand(capability: ControlCapability): List<String>? = when (capability) {
        // Via System Events o pedido passa pelo caminho normal do sistema e nao exige sudo.
        ControlCapability.POWER_OFF ->
            listOf("osascript", "-e", "tell application \"System Events\" to shut down")

        ControlCapability.REBOOT ->
            listOf("osascript", "-e", "tell application \"System Events\" to restart")

        ControlCapability.SLEEP ->
            listOf("osascript", "-e", "tell application \"System Events\" to sleep")

        ControlCapability.LOCK ->
            listOf("pmset", "displaysleepnow")

        else -> null
    }

    private fun linuxCommand(capability: ControlCapability, graceSeconds: Int): List<String>? =
        when (capability) {
            ControlCapability.POWER_OFF ->
                if (graceSeconds > 0) {
                    listOf("shutdown", "-h", "+${(graceSeconds + SECONDS_PER_MINUTE - 1) / SECONDS_PER_MINUTE}")
                } else {
                    listOf("systemctl", "poweroff")
                }

            ControlCapability.REBOOT -> listOf("systemctl", "reboot")
            ControlCapability.SLEEP -> listOf("systemctl", "suspend")
            ControlCapability.LOCK -> listOf("loginctl", "lock-session")
            else -> null
        }

    private fun describe(capability: ControlCapability, graceSeconds: Int): String =
        when (capability) {
            ControlCapability.POWER_OFF ->
                if (graceSeconds > 0) {
                    "Desligamento agendado para daqui a ${graceSeconds}s."
                } else {
                    "Desligando agora."
                }

            ControlCapability.REBOOT -> "Reiniciando."
            ControlCapability.SLEEP -> "Entrando em suspensao."
            ControlCapability.LOCK -> "Sessao bloqueada."
            else -> "Comando executado."
        }

    private companion object {
        /** `shutdown -h` no Linux conta em minutos, nao em segundos. */
        const val SECONDS_PER_MINUTE = 60
    }
}
