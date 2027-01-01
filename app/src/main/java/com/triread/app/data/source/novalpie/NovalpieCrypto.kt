package com.triread.app.data.source.novalpie

import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Novalpie（韩轻站 / Leger 后端）客户端签名与章节 AES-GCM 正文解密。纯 JVM API，可离线单元测试。 */
object NovalpieCrypto {
    const val BASE_URL = "https://novalpie.cc"
    const val USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/152.0.0.0 Safari/537.36"

    private const val SECRET = "X9f2m8Q5zL1p4R7t0Y3u6W2s5V8x1B4n7M0k3J6h9G2d5F8c1A4b7E0r3T6y9U2i"
    private const val STD_B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private const val CUSTOM_B64 = "M9N8B7V6C5X4Z3L2K1J0HGFDSAPOIUYTREWQmnbvcxzlkjhgfdsaqwertyuiop+/"

    fun md5Hex(input: String): String =
        MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    fun sha256Hex(input: String): String =
        MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    fun randomNonce(): String {
        val alphabet = "0123456789abcdefghijklmnopqrstuvwxyz"
        return (1..8).map { alphabet[kotlin.random.Random.nextInt(alphabet.length)] }.joinToString("")
    }

    /** 计算会话密钥请求所需的签名头（ts 为秒级时间戳字符串，nonce 为 8 位随机串）。 */
    fun signatureFor(ts: String, nonce: String, userAgent: String = USER_AGENT): String {
        val inner = md5Hex(userAgent + ts + nonce)
        val j = ts.toLong().toInt()
        val rotated = (j shl 3) or (j ushr 29)
        val shiftHex = Integer.toHexString(rotated)
        val sha = sha256Hex(inner + SECRET + shiftHex)
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(md5Hex(SECRET).toByteArray(Charsets.UTF_8), "HmacSHA1"))
        val raw = Base64.getEncoder().encodeToString(mac.doFinal(sha.toByteArray(Charsets.UTF_8)))
        val mapping = HashMap<Char, Char>(STD_B64.length)
        for (i in STD_B64.indices) mapping[STD_B64[i]] = CUSTOM_B64[i]
        return raw.map { ch -> mapping[ch] ?: ch }.joinToString("")
    }

    fun sessionKeyHeaders(ts: Long = System.currentTimeMillis() / 1000L, nonce: String = randomNonce()): Map<String, String> {
        val tsStr = ts.toString()
        return mapOf(
            "X-Client-Signature" to signatureFor(tsStr, nonce),
            "X-Client-Timestamp" to tsStr,
            "X-Client-Nonce" to nonce,
        )
    }

    /** 解密章节正文：key = SHA256(base64decode(sessionKey))，AES-256-GCM，ciphertext 尾部拼接 tag。 */
    fun decryptChapter(sessionKeyB64: String, contentB64: String, ivB64: String, tagB64: String): String {
        val key = MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(sessionKeyB64))
        val cipherText = Base64.getDecoder().decode(contentB64)
        val iv = Base64.getDecoder().decode(ivB64)
        val tag = Base64.getDecoder().decode(tagB64)
        val combined = cipherText + tag
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(combined), Charsets.UTF_8)
    }
}
