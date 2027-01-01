package com.triread.app.data.source.novalpie

import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertEquals
import org.junit.Test

class NovalpieCryptoTest {
    @Test
    fun signatureMatchesPythonReferenceVector() {
        assertEquals("x76fb31XTxfCM7TAM6qFqha3XXS=", NovalpieCrypto.signatureFor("1700000000", "abcd1234"))
        assertEquals("o+6mQaTOiKpA0SBYIVjHAF6T+fq=", NovalpieCrypto.signatureFor("1893456000", "Z9y8X7w6"))
    }

    @Test
    fun aesGcmDecryptMatchesServerFormat() {
        val rawKey = ByteArray(32) { (it * 7 + 3).toByte() }
        val sessionKeyB64 = Base64.getEncoder().encodeToString(rawKey)
        val aesKey = MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(sessionKeyB64))
        val iv = ByteArray(12) { (it + 1).toByte() }
        val plain = "韩轻正文：测试段落一二三。<p>Hello</p>"
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(128, iv))
        val out = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val content = out.copyOfRange(0, out.size - 16)
        val tag = out.copyOfRange(out.size - 16, out.size)

        val decrypted = NovalpieCrypto.decryptChapter(
            sessionKeyB64,
            Base64.getEncoder().encodeToString(content),
            Base64.getEncoder().encodeToString(iv),
            Base64.getEncoder().encodeToString(tag),
        )
        assertEquals(plain, decrypted)
    }
}
