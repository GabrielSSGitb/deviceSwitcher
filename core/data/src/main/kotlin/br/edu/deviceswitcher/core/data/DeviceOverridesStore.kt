package br.edu.deviceswitcher.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first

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

        fun normalizeMac(raw: String): String? {
            val hex = raw.filter { it.isLetterOrDigit() }.uppercase()
            if (hex.length != 12 || hex.any { it !in "0123456789ABCDEF" }) return null
            return hex.chunked(2).joinToString(":")
        }
    }
}
