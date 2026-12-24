package br.edu.deviceswitcher.control.api

import br.edu.deviceswitcher.core.model.ControlCommand
import br.edu.deviceswitcher.core.model.ControlEndpoint
import br.edu.deviceswitcher.core.model.ControlResult

interface DeviceController {
    val id: String

    val displayName: String

    fun describe(command: ControlCommand): String

    suspend fun execute(endpoint: ControlEndpoint, command: ControlCommand): ControlResult

    suspend fun pair(endpoint: ControlEndpoint, secret: String?): PairingResult =
        PairingResult.NotRequired

    suspend fun isPaired(endpoint: ControlEndpoint): Boolean = true
}

sealed interface PairingResult {
    data object NotRequired : PairingResult

    data class Success(val message: String) : PairingResult

    data class AwaitingUserConfirmation(val instructions: String) : PairingResult

    data class Failed(val reason: String, val cause: Throwable? = null) : PairingResult
}
