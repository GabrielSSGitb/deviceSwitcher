package br.edu.deviceswitcher.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import br.edu.deviceswitcher.discovery.api.ScanConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Le e grava as preferencias de varredura.
 *
 * O [ScanConfig] montado aqui e o mesmo objeto que chega a cada scanner, entao mexer
 * no raio ou no tempo na tela de ajustes muda o comportamento de verdade - nao existe
 * constante escondida dentro de scanner nenhum.
 */
class ScanSettingsRepository(
    private val dataStore: DataStore<Preferences>,
) {

    val scanConfig: Flow<ScanConfig> = dataStore.data.map { preferences ->
        ScanConfig(
            durationMillis = preferences[DURATION] ?: ScanConfig.DEFAULT_DURATION_MILLIS,
            radiusMeters = preferences[RADIUS] ?: ScanConfig.DEFAULT_RADIUS_METERS,
            pathLossExponent = preferences[PATH_LOSS] ?: ScanConfig.DEFAULT_PATH_LOSS_EXPONENT,
            probePorts = preferences[PROBE_PORTS] ?: true,
            portConnectTimeoutMillis = preferences[PORT_TIMEOUT]
                ?: ScanConfig.DEFAULT_PORT_TIMEOUT_MILLIS,
            maxHostsToSweep = preferences[MAX_HOSTS] ?: ScanConfig.DEFAULT_MAX_HOSTS,
            parallelism = preferences[PARALLELISM] ?: ScanConfig.DEFAULT_PARALLELISM,
            enabledScannerIds = preferences[ENABLED_SCANNERS],
        )
    }

    suspend fun setDuration(millis: Long) = edit { it[DURATION] = millis }

    suspend fun setRadius(meters: Double) = edit {
        it[RADIUS] = meters.coerceIn(ScanConfig.MIN_RADIUS_METERS, ScanConfig.MAX_RADIUS_METERS)
    }

    suspend fun setPathLossExponent(exponent: Double) = edit {
        it[PATH_LOSS] = exponent.coerceIn(MIN_PATH_LOSS, MAX_PATH_LOSS)
    }

    suspend fun setProbePorts(enabled: Boolean) = edit { it[PROBE_PORTS] = enabled }

    suspend fun setPortTimeout(millis: Int) = edit {
        it[PORT_TIMEOUT] = millis.coerceIn(MIN_PORT_TIMEOUT, MAX_PORT_TIMEOUT)
    }

    suspend fun setMaxHosts(hosts: Int) = edit {
        it[MAX_HOSTS] = hosts.coerceIn(MIN_HOSTS, MAX_HOSTS_ALLOWED)
    }

    suspend fun setScannerEnabled(scannerId: String, enabled: Boolean, allScannerIds: Set<String>) =
        edit { preferences ->
            val current = preferences[ENABLED_SCANNERS] ?: allScannerIds
            preferences[ENABLED_SCANNERS] =
                if (enabled) current + scannerId else current - scannerId
        }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        dataStore.edit(block)
    }

    private companion object {
        val DURATION = longPreferencesKey("scan/duration_millis")
        val RADIUS = doublePreferencesKey("scan/radius_meters")
        val PATH_LOSS = doublePreferencesKey("scan/path_loss_exponent")
        val PROBE_PORTS = booleanPreferencesKey("scan/probe_ports")
        val PORT_TIMEOUT = intPreferencesKey("scan/port_timeout_millis")
        val MAX_HOSTS = intPreferencesKey("scan/max_hosts")
        val PARALLELISM = intPreferencesKey("scan/parallelism")
        val ENABLED_SCANNERS = stringSetPreferencesKey("scan/enabled_scanners")

        const val MIN_PATH_LOSS = 2.0
        const val MAX_PATH_LOSS = 4.0
        const val MIN_PORT_TIMEOUT = 100
        const val MAX_PORT_TIMEOUT = 1_500
        const val MIN_HOSTS = 16
        const val MAX_HOSTS_ALLOWED = 1_024
    }
}
