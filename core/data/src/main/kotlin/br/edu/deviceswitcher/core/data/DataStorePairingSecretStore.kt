package br.edu.deviceswitcher.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import br.edu.deviceswitcher.control.api.PairingSecretStore
import kotlinx.coroutines.flow.first

/**
 * Persiste as credenciais de pareamento em DataStore.
 *
 * ## Sobre a escolha de armazenamento
 * Estes valores - segredo HMAC do agente, client-key da TV - permitem desligar
 * aparelhos. O armazenamento interno do app ja e isolado dos outros apps pelo sandbox
 * do Android, o que cobre o cenario realista deste projeto.
 *
 * Para producao o passo seguinte seria envolver com `EncryptedFile` ou uma chave do
 * Android Keystore, protegendo tambem o caso de backup extraido ou aparelho com root.
 * Fica registrado aqui como decisao consciente, nao como esquecimento.
 */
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
