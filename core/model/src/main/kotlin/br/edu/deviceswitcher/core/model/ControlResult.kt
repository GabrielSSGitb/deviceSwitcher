package br.edu.deviceswitcher.core.model

sealed interface ControlResult {
    data class Accepted(
        val controllerId: String,
        val message: String,
    ) : ControlResult

    data class Unsupported(
        val reason: String,
    ) : ControlResult

    data class Rejected(
        val controllerId: String,
        val reason: String,
    ) : ControlResult

    data class Failed(
        val controllerId: String,
        val reason: String,
        val cause: Throwable? = null,
    ) : ControlResult

    data class PairingRequired(
        val controllerId: String,
        val instructions: String,
    ) : ControlResult
}
