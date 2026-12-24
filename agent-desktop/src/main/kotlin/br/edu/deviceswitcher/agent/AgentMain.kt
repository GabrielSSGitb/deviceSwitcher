package br.edu.deviceswitcher.agent

import br.edu.deviceswitcher.core.model.protocol.AgentProtocol
import kotlin.system.exitProcess

/**
 * Agente companheiro do DeviceSwitcher.
 *
 * Roda no computador que se quer controlar - Windows, macOS ou Linux - e e o unico
 * motivo pelo qual "desligar o PC pelo celular" sai do campo da promessa vaga.
 *
 * ## Por que um agente
 * Nenhum dos tres sistemas aceita um comando de desligamento vindo da rede sem
 * configuracao previa do dono da maquina. Isso nao e uma falha: um sistema que
 * aceitasse "desligue-se" de qualquer vizinho de rede seria indefensavel. O agente e a
 * autorizacao explicita - instalada pelo dono, pareada com um codigo que so aparece no
 * terminal da propria maquina, e desinstalavel a qualquer momento.
 *
 * ## Como rodar
 * ```
 * ./gradlew :agent-desktop:fatJar
 * java -jar agent-desktop/build/libs/device-switcher-agent.jar
 * ```
 *
 * Argumentos opcionais:
 * - `--port=48915`      porta HTTP de comandos
 * - `--discovery=48916` porta UDP que responde ao broadcast de descoberta
 * - `--reset`           apaga todos os pareamentos e sai
 * - `--dry-run`         registra os comandos no log em vez de executa-los (util na
 *                       apresentacao do trabalho: mostra o fluxo sem desligar o notebook)
 */
fun main(args: Array<String>) {
    val options = AgentOptions.parse(args)

    val store = PairingStore()
    if (options.reset) {
        store.clear()
        println("Todos os pareamentos foram apagados.")
        exitProcess(0)
    }

    val identity = SystemIdentity.detect()
    val executor = PowerCommandExecutor(dryRun = options.dryRun)
    val server = AgentServer(
        identity = identity,
        store = store,
        executor = executor,
        commandPort = options.commandPort,
    )
    val beacon = DiscoveryResponder(
        identity = identity,
        store = store,
        commandPort = options.commandPort,
        discoveryPort = options.discoveryPort,
    )

    printBanner(identity, options, store)

    server.start()
    beacon.start()

    Runtime.getRuntime().addShutdownHook(
        Thread {
            println("\nEncerrando o agente...")
            server.stop()
            beacon.stop()
        },
    )

    // O processo fica vivo pelos servidores; a thread principal so espera.
    Thread.currentThread().join()
}

private fun printBanner(identity: SystemIdentity, options: AgentOptions, store: PairingStore) {
    println("=".repeat(BANNER_WIDTH))
    println("  DeviceSwitcher - agente companheiro v${AgentProtocol.VERSION}")
    println("=".repeat(BANNER_WIDTH))
    println("  Maquina ....... ${identity.hostname}")
    println("  Sistema ....... ${identity.os} ${identity.osVersion} (${identity.architecture})")
    identity.model?.let { println("  Modelo ........ $it") }
    identity.macAddress?.let { println("  MAC ........... $it") }
    println("  Comandos em ... http://${identity.localAddress}:${options.commandPort}")
    println("  Descoberta em . UDP ${options.discoveryPort}")
    if (options.dryRun) {
        println("  MODO SIMULACAO  os comandos serao registrados, nao executados.")
    }
    println("-".repeat(BANNER_WIDTH))

    val paired = store.pairedDevices()
    if (paired.isEmpty()) {
        println("  Nenhum celular pareado ainda.")
    } else {
        println("  Celulares pareados:")
        paired.forEach { println("    - ${it.deviceName} (${it.deviceId.take(ID_PREVIEW)}...)") }
    }

    println()
    println("  CODIGO DE PAREAMENTO:  ${store.currentPairingCode()}")
    println()
    println("  Digite esse codigo no app para autorizar este computador.")
    println("  Ele vale por ${PairingStore.CODE_LIFETIME_MINUTES} minutos e muda a cada uso.")
    println("=".repeat(BANNER_WIDTH))
}

private const val BANNER_WIDTH = 64
private const val ID_PREVIEW = 8

/** Argumentos de linha de comando. */
data class AgentOptions(
    val commandPort: Int = AgentProtocol.DEFAULT_COMMAND_PORT,
    val discoveryPort: Int = AgentProtocol.DEFAULT_DISCOVERY_PORT,
    val reset: Boolean = false,
    val dryRun: Boolean = false,
) {
    companion object {
        fun parse(args: Array<String>): AgentOptions {
            var options = AgentOptions()
            args.forEach { arg ->
                options = when {
                    arg.startsWith("--port=") ->
                        options.copy(commandPort = arg.substringAfter('=').toIntOrNull() ?: options.commandPort)

                    arg.startsWith("--discovery=") ->
                        options.copy(
                            discoveryPort = arg.substringAfter('=').toIntOrNull() ?: options.discoveryPort,
                        )

                    arg == "--reset" -> options.copy(reset = true)
                    arg == "--dry-run" -> options.copy(dryRun = true)
                    else -> options
                }
            }
            return options
        }
    }
}
