package br.edu.deviceswitcher.control.api

interface PairingSecretStore {
    suspend fun secretFor(endpointKey: String): String?

    suspend fun saveSecret(endpointKey: String, secret: String)

    suspend fun forget(endpointKey: String)

    suspend fun pairedKeys(): Set<String>

    companion object {
        fun keyOf(controllerId: String, host: String): String = "$controllerId@$host"
    }
}

class InMemoryPairingSecretStore : PairingSecretStore {
    private val secrets = mutableMapOf<String, String>()

    override suspend fun secretFor(endpointKey: String): String? = secrets[endpointKey]

    override suspend fun saveSecret(endpointKey: String, secret: String) {
        secrets[endpointKey] = secret
    }

    override suspend fun forget(endpointKey: String) {
        secrets.remove(endpointKey)
    }

    override suspend fun pairedKeys(): Set<String> = secrets.keys.toSet()
}
