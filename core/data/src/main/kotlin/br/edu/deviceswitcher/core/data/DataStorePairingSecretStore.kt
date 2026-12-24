package br.edu.deviceswitcher.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import br.edu.deviceswitcher.control.api.PairingSecretStore
import kotlinx.coroutines.flow.first

class DataStorePairingSecretStore(
    private val dataStore: DataStore<Preferences>,
) : PairingSecretStore {
    override suspend fun secretFor(endpointKey: String): String? =
        dataStore.data.first()[keyFor(endpointKey)]

    override suspend fun saveSecret(endpointKey: String, secret: String) {
        dataStore.edit { it[keyFor(endpointKey)] = secret }
    }

    override suspend fun forget(endpointKey: String) {
        dataStore.edit { it.remove(keyFor(endpointKey)) }
    }

    override suspend fun pairedKeys(): Set<String> =
        dataStore.data.first().asMap().keys
            .map { it.name }
            .filter { it.startsWith(PREFIX) }
            .mapTo(mutableSetOf()) { it.removePrefix(PREFIX) }

    private fun keyFor(endpointKey: String) = stringPreferencesKey(PREFIX + endpointKey)

    private companion object {
        const val PREFIX = "pairing/"
    }
}
