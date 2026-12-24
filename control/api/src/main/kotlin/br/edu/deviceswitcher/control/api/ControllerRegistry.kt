package br.edu.deviceswitcher.control.api

import br.edu.deviceswitcher.core.model.ControlCapability
import br.edu.deviceswitcher.core.model.ControlCommand
import br.edu.deviceswitcher.core.model.ControlEndpoint
import br.edu.deviceswitcher.core.model.ControlResult
import br.edu.deviceswitcher.core.model.DiscoveredDevice

/**
 * Escolhe qual [DeviceController] usar e executa o comando.
 *
 * Um aparelho pode ter varios caminhos para a mesma acao: uma TV LG com o agente
 * instalado num PC conectado via HDMI-CEC teria agente e webOS disputando o
 * "desligar". A ordem de preferencia e: endpoint que **ja esta pareado** primeiro,
 * depois o de controlador mais confiavel.
 */
class ControllerRegistry(controllers: List<DeviceController>) {

    private val byId: Map<String, DeviceController> = controllers.associateBy { it.id }

    val all: List<DeviceController> = controllers

    fun controllerFor(endpoint: ControlEndpoint): DeviceController? = byId[endpoint.controllerId]

    /**
     * Capacidades que o app realmente consegue executar neste aparelho - o cruzamento
     * entre o que os endpoints anunciam e os controladores que estao registrados.
     *
     * Sem este cruzamento a UI mostraria um botao "Desligar" para uma TV cujo protocolo
     * o app nao implementa.
     */
    fun supportedCapabilities(device: DiscoveredDevice): Set<ControlCapability> =
        device.endpoints
            .filter { byId.containsKey(it.controllerId) }
            .flatMapTo(mutableSetOf()) { it.capabilities }

    suspend fun execute(device: DiscoveredDevice, command: ControlCommand): ControlResult {
        val candidates = device.endpointsFor(command.capability)
            .filter { byId.containsKey(it.controllerId) }

        if (candidates.isEmpty()) {
            return ControlResult.Unsupported(
                "Nenhum protocolo conhecido deste app consegue executar " +
                    "\"${command.capability.label}\" em ${device.displayName}.",
            )
        }

        val ordered = candidates.sortedWith(
            compareBy<ControlEndpoint> { it.requiresPairing }
                .thenBy { PREFERENCE.indexOf(it.controllerId).takeIf { i -> i >= 0 } ?: PREFERENCE.size },
        )

        var lastFailure: ControlResult? = null
        for (endpoint in ordered) {
            val controller = byId.getValue(endpoint.controllerId)
            if (endpoint.requiresPairing && !controller.isPaired(endpoint)) {
                lastFailure = ControlResult.PairingRequired(
                    controllerId = controller.id,
                    instructions = "Pareie com ${device.displayName} usando ${controller.displayName} " +
                        "antes de enviar comandos.",
                )
                continue
            }
            when (val result = controller.execute(endpoint, command)) {
                is ControlResult.Accepted -> return result
                else -> lastFailure = result
            }
        }
        return lastFailure ?: ControlResult.Unsupported("Nenhum endpoint respondeu.")
    }

    private companion object {
        /** Mais exato e mais direto primeiro. */
        val PREFERENCE = listOf("companion-agent", "roku-ecp", "webos-ssap", "samsung-tizen", "wake-on-lan")
    }
}
