package br.edu.deviceswitcher.core.model.protocol

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Assinatura HMAC-SHA256 em hexadecimal minusculo.
 *
 * O mesmo algoritmo roda nos dois lados (app e agente). HMAC foi escolhido no lugar de
 * um simples "token no cabecalho" porque a assinatura cobre o corpo e o instante da
 * requisicao: um comando "desligar" capturado na rede nao pode ser reenviado depois,
 * nem alterado para "reiniciar".
 */
object HmacSigner {

    private const val ALGORITHM = "HmacSHA256"

    fun sign(secret: String, payload: String): String {
        val mac = Mac.getInstance(ALGORITHM)
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), ALGORITHM))
        return mac.doFinal(payload.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
    }

    /**
     * Comparacao em tempo constante.
     *
     * Um `==` comum sai no primeiro byte diferente, e essa diferenca de tempo, medida
     * muitas vezes, revela a assinatura esperada byte a byte. Aqui o laco sempre
     * percorre tudo.
     */
    fun verify(secret: String, payload: String, signature: String): Boolean {
        val expected = sign(secret, payload)
        if (expected.length != signature.length) return false
        var diff = 0
        for (index in expected.indices) {
            diff = diff or (expected[index].code xor signature[index].code)
        }
        return diff == 0
    }
}
