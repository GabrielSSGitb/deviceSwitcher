package br.edu.deviceswitcher.agent

import br.edu.deviceswitcher.core.model.ControlCapability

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

    /**
     * Executa o comando contra OUTRO PC Windows da rede (gateway).
     *
     * Usa o `shutdown /m \\host` nativo do Windows. So funciona se:
     *  - o alvo for Windows e estiver alcancavel (RPC nas portas 135/445 abertas);
     *  - o usuario que roda o agente tiver direitos de admin no alvo (mesmas credenciais).
     * Caso contrario o proprio shutdown devolve "Acesso negado" ou "Caminho de rede nao
     * encontrado" - e o agente repassa esse erro real, sem fingir sucesso.
     *
     * So e feito a partir de um agente Windows (o `shutdown /m` so existe la).
     */
    fun executeRemote(
        identity: SystemIdentity,
        target: String,
        capability: ControlCapability,
        graceSeconds: Int,
        force: Boolean,
    ): Outcome {
        if (!identity.isWindows) {
            return Outcome(false, "O gateway de desligamento remoto so funciona a partir de um PC Windows.")
        }
        val command = windowsRemoteCommand(target, capability, graceSeconds, force)
            ?: return Outcome(false, "\"${capability.label}\" nao pode ser enviado remotamente.")

        if (dryRun) {
            val rendered = command.joinToString(" ")
            println("[simulacao] $rendered")
            return Outcome(true, "Simulado: $rendered")
        }

        return runCatching {
            val process = ProcessBuilder(command).redirectErrorStream(true).start()
            val saida = process.inputStream.bufferedReader().readText().trim()
            process.waitFor()
            if (process.exitValue() == 0) {
                Outcome(true, "Comando enviado para $target.")
            } else {
                // Mensagem crua do shutdown.exe - normalmente "Acesso negado (5)" etc.
                Outcome(false, saida.ifBlank { "O Windows recusou o comando remoto (codigo ${process.exitValue()})." })
            }
        }.getOrElse { error ->
            Outcome(false, "Falha ao chamar shutdown: ${error.message}")
        }
    }

    /**
     * Desliga/reinicia um Android pela depuracao sem fio (ADB).
     *
     * E o unico caminho real para desligar um celular pela rede. Exige que o alvo tenha
     * **Depuracao sem fio** ligada e ja **autorizada** com este PC - a primeira conexao
     * pede confirmacao na tela do proprio Android. `adb reboot -p` desliga; `reboot`
     * reinicia. Nenhum dos dois precisa de root em aparelho de varejo.
     *
     * iPhone nao tem equivalente: a Apple nao expoe nada. Por isso so ha caminho Android.
     */
    fun executeAndroidReboot(target: String, capability: ControlCapability): Outcome {
        val adb = findAdb()
            ?: return Outcome(false, "adb nao encontrado neste PC. Instale o platform-tools do Android SDK.")
        val serial = "$target:$ADB_WIFI_PORT"

        val rebootArgs = when (capability) {
            ControlCapability.POWER_OFF -> listOf("-s", serial, "shell", "reboot", "-p")
            ControlCapability.REBOOT -> listOf("-s", serial, "reboot")
            else -> return Outcome(false, "Pelo ADB so da para desligar ou reiniciar.")
        }

        if (dryRun) {
            println("[simulacao] adb connect $serial && adb ${rebootArgs.joinToString(" ")}")
            return Outcome(true, "Simulado: adb ${rebootArgs.joinToString(" ")}")
        }

        return runCatching {
            // 1. Conecta (idempotente se ja conectado).
            runAdb(adb, listOf("connect", serial))
            // 2. Dispara o reboot/power-off.
            val result = runAdb(adb, rebootArgs)
            if (result.contains("error", ignoreCase = true) ||
                result.contains("unauthorized", ignoreCase = true) ||
                result.contains("failed", ignoreCase = true)
            ) {
                Outcome(
                    false,
                    "ADB recusou: ${result.trim().ifBlank { "o alvo nao esta pareado/autorizado" }}. " +
                        "Ligue a Depuracao sem fio no Android e autorize este PC.",
                )
            } else {
                Outcome(true, "Comando ADB enviado para $target.")
            }
        }.getOrElse { error ->
            Outcome(false, "Falha ao chamar adb: ${error.message}")
        }
    }

    private fun runAdb(adb: String, args: List<String>): String {
        val process = ProcessBuilder(listOf(adb) + args).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        process.waitFor(ADB_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
        return output
    }

    /** Procura o adb no SDK (variaveis de ambiente) e, por fim, no PATH. */
    private fun findAdb(): String? {
        val exe = if (System.getProperty("os.name").orEmpty().contains("windows", true)) "adb.exe" else "adb"
        val sdkRoots = listOfNotNull(
            System.getenv("ANDROID_HOME"),
            System.getenv("ANDROID_SDK_ROOT"),
            System.getenv("LOCALAPPDATA")?.let { "$it\\Android\\Sdk" },
            System.getProperty("user.home")?.let { "$it/Android/Sdk" },
        )
        sdkRoots.map { java.io.File(it, "platform-tools/$exe") }
            .firstOrNull { it.exists() }
            ?.let { return it.absolutePath }
        // Fallback: confia no PATH.
        return exe.removeSuffix(".exe")
    }

    private fun windowsRemoteCommand(
        target: String,
        capability: ControlCapability,
        graceSeconds: Int,
        force: Boolean,
    ): List<String>? = when (capability) {
        ControlCapability.POWER_OFF -> buildList {
            add("shutdown"); add("/s"); add("/m"); add("\\\\$target")
            add("/t"); add(graceSeconds.toString())
            if (force) add("/f")
            add("/c"); add("Desligamento remoto pelo DeviceSwitcher")
        }

        ControlCapability.REBOOT -> buildList {
            add("shutdown"); add("/r"); add("/m"); add("\\\\$target")
            add("/t"); add(graceSeconds.toString())
            if (force) add("/f")
        }

        // Suspender e bloquear nao existem no shutdown /m - sao locais.
        else -> null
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

        ControlCapability.SLEEP ->
            listOf("rundll32.exe", "powrprof.dll,SetSuspendState", "0,1,0")

        ControlCapability.LOCK -> listOf("rundll32.exe", "user32.dll,LockWorkStation")

        else -> null
    }

    private fun macCommand(capability: ControlCapability): List<String>? = when (capability) {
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
        const val SECONDS_PER_MINUTE = 60
        const val ADB_WIFI_PORT = 5555
        const val ADB_TIMEOUT_SECONDS = 8L
    }
}
