package br.edu.deviceswitcher.agent

import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.protocol.AgentBeacon

/**
 * Monta o [AgentBeacon] que descreve esta maquina.
 *
 * Fica num lugar so porque dois pontos precisam do mesmo retrato: o
 * [DiscoveryResponder] (resposta ao broadcast UDP) e o [AgentServer] (endpoint
 * `/v1/status`, consultado pelo app via HTTP quando a porta do agente e encontrada na
 * varredura). Duplicar isso faria os dois divergirem.
 */
object BeaconFactory {

    fun build(
        identity: SystemIdentity,
        commandPort: Int,
        requirePairing: Boolean,
        alreadyPaired: Boolean,
    ): AgentBeacon = AgentBeacon(
        agentId = identity.hostname,
        hostname = identity.hostname,
        os = identity.os,
        osVersion = identity.osVersion,
        architecture = identity.architecture,
        model = identity.model,
        manufacturer = identity.manufacturer,
        macAddress = identity.macAddress,
        commandPort = commandPort,
        capabilities = supportedCapabilities(identity).map { it.name },
        alreadyPaired = alreadyPaired,
        requiresPairing = requirePairing,
        ipv4Addresses = identity.ipv4Addresses,
        gateway = identity.gateway,
        dnsServers = identity.dnsServers,
        // So um agente Windows sabe desligar outros Windows (shutdown /m).
        canGateway = identity.isWindows,
    )

    /**
     * Declara so o que este sistema realmente faz. Anunciar uma capacidade que depois
     * falha e pior que nao anunciar: o app mostraria um botao que nao funciona.
     */
    private fun supportedCapabilities(identity: SystemIdentity): List<ControlCapability> = buildList {
        add(ControlCapability.POWER_OFF)
        add(ControlCapability.REBOOT)
        add(ControlCapability.SLEEP)
        // No macOS "bloquear" so apaga a tela; no Windows e Linux bloqueia a sessao.
        if (!identity.isMac) add(ControlCapability.LOCK)
    }
}
