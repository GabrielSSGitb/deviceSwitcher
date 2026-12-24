package br.edu.deviceswitcher.agent

import java.io.File
import java.security.SecureRandom
import java.util.Properties
import kotlin.math.abs

/**
 * Guarda quais celulares podem mandar comandos para esta maquina.
 *
 * ## Modelo de confianca
 * O codigo de pareamento e impresso **no terminal da propria maquina**. Quem nao esta
 * fisicamente ali, ou logado nela, nao tem como ler. Essa e a prova de autorizacao:
 * nao ha senha a decorar nem conta na nuvem - ter acesso ao computador e o que
 * autoriza.
 *
 * Depois do pareamento, cada celular fica com um segredo de 256 bits proprio. Revogar
 * o acesso de um aparelho nao afeta os outros.
 *
 * O arquivo fica em `~/.deviceswitcher/agent.properties`, com permissao de leitura
 * so para o dono em sistemas POSIX.
 */
class PairingStore(
    private val file: File = defaultFile(),
) {

    data class PairedDevice(val deviceId: String, val deviceName: String, val secret: String)

    private val properties = Properties()
    private var pairingCode: String = generateCode()
    private var codeIssuedAtMillis: Long = System.currentTimeMillis()

    init {
        load()
    }

    fun currentPairingCode(): String {
        if (isCodeExpired()) rotateCode()
        return pairingCode
    }

    fun pairedDevices(): List<PairedDevice> =
        properties.stringPropertyNames()
            .filter { it.startsWith(DEVICE_PREFIX) }
            .mapNotNull { key ->
                val deviceId = key.removePrefix(DEVICE_PREFIX)
                val value = properties.getProperty(key) ?: return@mapNotNull null
                val separator = value.indexOf('|')
                if (separator <= 0) return@mapNotNull null
                PairedDevice(
                    deviceId = deviceId,
                    deviceName = value.substring(0, separator),
                    secret = value.substring(separator + 1),
                )
            }

    fun secretFor(deviceId: String): String? =
        properties.getProperty(DEVICE_PREFIX + deviceId)?.substringAfter('|')

    /**
     * @return o segredo recem-criado, ou null se o codigo estiver errado ou vencido.
     *   O codigo e trocado apos cada pareamento bem-sucedido, para nao ficar valido
     *   indefinidamente numa tela de terminal aberta.
     */
    fun pair(deviceId: String, deviceName: String, code: String): String? {
        if (isCodeExpired()) {
            rotateCode()
            return null
        }
        if (!constantTimeEquals(code.trim(), pairingCode)) return null

        val secret = generateSecret()
        properties.setProperty(DEVICE_PREFIX + deviceId, "$deviceName|$secret")
        persist()
        rotateCode()
        return secret
    }

    fun revoke(deviceId: String) {
        properties.remove(DEVICE_PREFIX + deviceId)
        persist()
    }

    fun clear() {
        properties.clear()
        persist()
    }

    // ------------------------------------------------------------------ interno

    private fun isCodeExpired(): Boolean =
        System.currentTimeMillis() - codeIssuedAtMillis > CODE_LIFETIME_MINUTES * MILLIS_PER_MINUTE

    private fun rotateCode() {
        pairingCode = generateCode()
        codeIssuedAtMillis = System.currentTimeMillis()
        println("\n  NOVO CODIGO DE PAREAMENTO: $pairingCode\n")
    }

    private fun load() {
        if (!file.exists()) return
        runCatching { file.inputStream().use(properties::load) }
            .onFailure { println("Nao foi possivel ler ${file.path}: ${it.message}") }
    }

    private fun persist() {
        runCatching {
            file.parentFile?.mkdirs()
            file.outputStream().use { properties.store(it, "DeviceSwitcher - pareamentos") }
            restrictPermissions()
        }.onFailure { println("Nao foi possivel gravar ${file.path}: ${it.message}") }
    }

    /** Em POSIX, 600. No Windows a ACL padrao do perfil do usuario ja isola o arquivo. */
    private fun restrictPermissions() {
        runCatching {
            file.setReadable(false, false)
            file.setWritable(false, false)
            file.setReadable(true, true)
            file.setWritable(true, true)
        }
    }

    /**
     * Comparacao em tempo constante: evita que o tempo de resposta revele quantos
     * digitos do codigo ja estao certos.
     */
    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (index in a.indices) diff = diff or (a[index].code xor b[index].code)
        return diff == 0
    }

    companion object {
        /** Depois disso o codigo impresso no terminal deixa de valer e um novo e gerado. */
        const val CODE_LIFETIME_MINUTES = 15L

        private const val DEVICE_PREFIX = "device."
        private const val CODE_DIGITS = 6
        private const val CODE_BOUND = 1_000_000
        private const val SECRET_BYTES = 32
        private const val MILLIS_PER_MINUTE = 60_000L

        private val random = SecureRandom()

        private fun defaultFile(): File =
            File(System.getProperty("user.home"), ".deviceswitcher/agent.properties")

        private fun generateCode(): String =
            abs(random.nextInt()).mod(CODE_BOUND).toString().padStart(CODE_DIGITS, '0')

        private fun generateSecret(): String {
            val bytes = ByteArray(SECRET_BYTES)
            random.nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}
