package br.edu.deviceswitcher.discovery.api

data class ScanConfig(
    val durationMillis: Long = DEFAULT_DURATION_MILLIS,
    val radiusMeters: Double = DEFAULT_RADIUS_METERS,
    val pathLossExponent: Double = DEFAULT_PATH_LOSS_EXPONENT,
    val probePorts: Boolean = true,
    val portConnectTimeoutMillis: Int = DEFAULT_PORT_TIMEOUT_MILLIS,
    val maxHostsToSweep: Int = DEFAULT_MAX_HOSTS,
    val parallelism: Int = DEFAULT_PARALLELISM,
    val enabledScannerIds: Set<String>? = null,
) {
    fun isScannerEnabled(scannerId: String): Boolean =
        enabledScannerIds == null || scannerId in enabledScannerIds

    companion object {
        const val DEFAULT_DURATION_MILLIS = 12_000L
        const val DEFAULT_RADIUS_METERS = 15.0
        const val DEFAULT_PATH_LOSS_EXPONENT = 2.7
        const val DEFAULT_PORT_TIMEOUT_MILLIS = 300
        const val DEFAULT_MAX_HOSTS = 254
        const val DEFAULT_PARALLELISM = 32

        val MIN_RADIUS_METERS = 1.0
        val MAX_RADIUS_METERS = 50.0
    }
}
