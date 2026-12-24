package br.edu.deviceswitcher.core.model.protocol

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object HmacSigner {
    private const val ALGORITHM = "HmacSHA256"

    fun sign(secret: String, payload: String): String {
        val mac = Mac.getInstance(ALGORITHM)
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), ALGORITHM))
        return mac.doFinal(payload.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
    }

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
