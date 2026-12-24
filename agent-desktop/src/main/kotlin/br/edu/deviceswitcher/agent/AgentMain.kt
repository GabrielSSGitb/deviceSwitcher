package br.edu.deviceswitcher.agent

import br.edu.deviceswitcher.core.model.protocol.AgentProtocol
import kotlin.system.exitProcess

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
        requirePairing = options.requirePairing,
    )
    val beacon = DiscoveryResponder(
        identity = identity,
        store = store,
        commandPort = options.commandPort,
        discoveryPort = options.discoveryPort,
        requirePairing = options.requirePairing,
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
    identity.gateway?.let { println("  Gateway ....... $it") }
    if (identity.ipv4Addresses.isNotEmpty()) {
        println("  IPs ........... ${identity.ipv4Addresses.joinToString(", ")}")
    }
    println("  Comandos em ... http://${identity.localAddress}:${options.commandPort}")
    println("  Descoberta em . UDP ${options.discoveryPort}")
    if (options.dryRun) {
        println("  MODO SIMULACAO  os comandos serao registrados, nao executados.")
    }
    println("-".repeat(BANNER_WIDTH))

    if (options.requirePairing) {
        val paired = store.pairedDevices()
        if (paired.isEmpty()) {
            println("  Nenhum celular pareado ainda.")
        } else {
            println("  Celulares pareados:")
            paired.forEach { println("    - ${it.deviceName} (${it.deviceId.take(ID_PREVIEW)}...)") }
        }
        println()
        println("  MODO SEGURO - exige pareamento.")
        println("  CODIGO DE PAREAMENTO:  ${store.currentPairingCode()}")
        println()
        println("  Digite esse codigo no app para autorizar este computador.")
        println("  Ele vale por ${PairingStore.CODE_LIFETIME_MINUTES} minutos e muda a cada uso.")
    } else {
        println("  MODO ABERTO - qualquer aparelho na rede local pode enviar comandos,")
        println("  sem pareamento. Use --require-pairing para exigir codigo + assinatura.")
    }
    println("=".repeat(BANNER_WIDTH))
}

private const val BANNER_WIDTH = 64
private const val ID_PREVIEW = 8

data class AgentOptions(
    val commandPort: Int = AgentProtocol.DEFAULT_COMMAND_PORT,
    val discoveryPort: Int = AgentProtocol.DEFAULT_DISCOVERY_PORT,
    val reset: Boolean = false,
    val dryRun: Boolean = false,
    // Modo aberto por padrao: o app desliga sem parear. --require-pairing liga o fluxo
    // seguro (codigo de 6 digitos + assinatura HMAC em cada comando).
    val requirePairing: Boolean = false,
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
                    arg == "--require-pairing" -> options.copy(requirePairing = true)
                    else -> options
                }
            }
            return options
        }
    }
}
