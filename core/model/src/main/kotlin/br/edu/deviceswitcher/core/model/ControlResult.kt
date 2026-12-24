package br.edu.deviceswitcher.core.model

/** Desfecho de um [ControlCommand]. */
sealed interface ControlResult {

    /** O destino aceitou o comando. */
    data class Accepted(
        val controllerId: String,
        val message: String,
    ) : ControlResult

    /** Nenhum controlador registrado sabe falar com este dispositivo. */
    data class Unsupported(
        val reason: String,
    ) : ControlResult

    /** O destino existe e fala o protocolo, mas recusou (sem pareamento, sem permissao). */
    data class Rejected(
        val controllerId: String,
        val reason: String,
    ) : ControlResult

    /** Falha de transporte: timeout, host inalcancavel, TLS, etc. */
    data class Failed(
        val controllerId: String,
        val reason: String,
        val cause: Throwable? = null,
    ) : ControlResult

    /**
     * O protocolo exige um pareamento previo que ainda nao foi feito.
     * A UI usa isso para abrir o fluxo de pareamento em vez de mostrar erro.
     */
    data class PairingRequired(
        val controllerId: String,
        val instructions: String,
    ) : ControlResult
}
