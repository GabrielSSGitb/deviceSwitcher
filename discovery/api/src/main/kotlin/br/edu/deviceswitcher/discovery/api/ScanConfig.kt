package br.edu.deviceswitcher.discovery.api

/**
 * Parametros de uma varredura. Vem das preferencias do usuario, nao de constantes
 * espalhadas pelos scanners - assim a tela de ajustes realmente muda o comportamento.
 *
 * @param durationMillis quanto tempo cada scanner fica no ar.
 * @param radiusMeters raio de interesse. Aplica-se so a Bluetooth/BLE, onde ha RSSI;
 *   dispositivos de rede nao tem distancia fisica medivel e nunca sao cortados por aqui.
 * @param pathLossExponent expoente do modelo de propagacao usado para converter RSSI em
 *   metros. Ajustavel porque uma sala de aula de alvenaria atenua diferente de um
 *   escritorio aberto.
 * @param probePorts se deve sondar portas TCP. Desligar deixa a varredura mais discreta
 *   e mais rapida, ao custo de perder a identificacao de SO e os endpoints de controle.
 * @param portConnectTimeoutMillis timeout por porta. Valores altos acham mais; valores
 *   baixos terminam antes. 300 ms cobre bem uma LAN domestica.
 * @param maxHostsToSweep teto de hosts na varredura ARP/ICMP. Protege contra /16 e redes
 *   corporativas grandes, onde percorrer tudo seria lento e invasivo.
 * @param parallelism quantos hosts sondados ao mesmo tempo.
 */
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
