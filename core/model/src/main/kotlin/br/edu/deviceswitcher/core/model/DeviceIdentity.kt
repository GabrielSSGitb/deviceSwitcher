package br.edu.deviceswitcher.core.model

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

    val summary: String
        get() = buildString {
            append(osFamily.label)
            osVersion?.let { append(' ').append(it) }
            model?.let { append(" · ").append(it) }
        }
}
