package br.edu.deviceswitcher.control.api

/**
 * Guarda as credenciais de pareamento (segredo HMAC do agente, client-key do webOS,
 * token do Samsung).
 *
 * E uma interface e nao uma classe concreta porque os controladores vivem em
 * `:control:protocols`, que nao deve saber se a persistencia e DataStore, arquivo ou
 * memoria. A implementacao real mora em `:core:data`; os testes usam uma em memoria.
 */
interface PairingSecretStore {

    /** @param endpointKey identificador estavel do par (controlador + host). */
    suspend fun secretFor(endpointKey: String): String?

    suspend fun saveSecret(endpointKey: String, secret: String)

    suspend fun forget(endpointKey: String)

    suspend fun pairedKeys(): Set<String>

    companion object {
        /** Monta a chave canonica. Nao usa a porta: a TV pode trocar de porta e seguir pareada. */
        fun keyOf(controllerId: String, host: String): String = "$controllerId@$host"
    }
}

/** Implementacao em memoria, util em teste e como fallback se a persistencia falhar. */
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
