package br.edu.deviceswitcher.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first

/**
 * Guarda informacao que o usuario forneceu a mao sobre um dispositivo.
 *
 * Hoje isso e basicamente o endereco MAC. O Android 10+ bloqueia a descoberta de MAC de
 * vizinhos, e sem MAC nao existe Wake-on-LAN - entao a alternativa honesta e deixar a
 * pessoa digitar o endereco que ela ve nas configuracoes do proprio computador.
 */
interface DeviceOverridesStore {

    suspend fun macAddresses(): Map<String, String>

    suspend fun setMacAddress(deviceId: String, macAddress: String?)
}

class DataStoreDeviceOverridesStore(
    private val dataStore: DataStore<Preferences>,
) : DeviceOverridesStore {

    override suspend fun macAddresses(): Map<String, String> {
        val preferences = dataStore.data.first()
        return preferences.asMap()
            .mapNotNull { (key, value) ->
                if (!key.name.startsWith(MAC_PREFIX)) return@mapNotNull null
                val deviceId = key.name.removePrefix(MAC_PREFIX)
                val mac = value as? String ?: return@mapNotNull null
                deviceId to mac
            }
            .toMap()
    }

    override suspend fun setMacAddress(deviceId: String, macAddress: String?) {
        val key = stringPreferencesKey(MAC_PREFIX + deviceId)
        dataStore.edit { preferences ->
            val normalized = macAddress?.let(::normalizeMac)
            if (normalized == null) preferences.remove(key) else preferences[key] = normalized
        }
    }

    private companion object {
        const val MAC_PREFIX = "mac_override/"

        /** Aceita "a4-83-e7-11-22-33", "a483e7112233" e devolve sempre "A4:83:E7:11:22:33". */
        fun normalizeMac(raw: String): String? {
            val hex = raw.filter { it.isLetterOrDigit() }.uppercase()
            if (hex.length != 12 || hex.any { it !in "0123456789ABCDEF" }) return null
            return hex.chunked(2).joinToString(":")
        }
    }
}
