package br.edu.deviceswitcher.core.model

/**
 * Conclusao do motor de impressao digital sobre o que um dispositivo e.
 *
 * @param confidence 0.0 a 1.0. Abaixo de 0.4 a UI mostra o resultado como "provavel".
 * @param rationale explicacoes em linguagem natural de *por que* o app chegou a essa
 *   conclusao. Exibidas na tela de detalhe - sem isso o app vira caixa-preta.
 */
data class DeviceIdentity(
    val osFamily: OsFamily = OsFamily.UNKNOWN,
    val osVersion: String? = null,
    val kind: DeviceKind = DeviceKind.UNKNOWN,
    val manufacturer: String? = null,
    val model: String? = null,
    val confidence: Float = 0f,
    val rationale: List<String> = emptyList(),
) {
    val isConfident: Boolean get() = confidence >= 0.4f

    /** Texto curto para o subtitulo do card: "Windows 11 - Dell OptiPlex". */
    val summary: String
        get() = buildString {
            append(osFamily.label)
            osVersion?.let { append(' ').append(it) }
            model?.let { append(" · ").append(it) }
        }
}
