package com.lnreader.kit.runtime

import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.Charset
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Crypto and encoding helpers exposed to the JS runtime.
 */
class CryptoBridge {
    fun encodeBase64(input: String): String =
        input.toByteArray(Charsets.UTF_8).toByteString().base64()

    fun decodeBase64(input: String): String {
        val decoded = input.decodeBase64() ?: return ""
        return decoded.utf8()
    }

    fun encodeLatin1Base64(input: String): String =
        input.toByteArray(Charsets.ISO_8859_1).toByteString().base64()

    fun decodeBase64ToByteList(input: String): String {
        val bytes = input.decodeBase64()?.toByteArray() ?: ByteArray(0)
        return bytes.joinToString(prefix = "[", postfix = "]") { (it.toInt() and 0xff).toString() }
    }

    fun decodeBase64WithEncoding(input: String, encoding: String?): String {
        val decoded = input.decodeBase64()?.toByteArray() ?: return ""
        return decodeBytes(decoded, encoding)
    }

    fun decodeBytes(bytes: ByteArray, encoding: String?): String {
        val charset = try {
            if (encoding.isNullOrBlank()) Charsets.UTF_8 else Charset.forName(encoding)
        } catch (_: Exception) {
            Charsets.UTF_8
        }
        return String(bytes, charset)
    }

    fun encodeBytes(input: String): ByteArray = input.toByteArray(Charsets.UTF_8)

    fun urlEncode(input: String): String = URLEncoder.encode(input, "UTF-8").replace("+", "%20")

    fun urlDecode(input: String): String = URLDecoder.decode(input, "UTF-8")

    fun aesGcmDecrypt(cipherBytes: ByteArray, keyBytes: ByteArray, ivBytes: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val keySpec = SecretKeySpec(keyBytes, "AES")
        val gcmSpec = GCMParameterSpec(128, ivBytes)
        cipher.init(Cipher.DECRYPT_MODE, keySpec, gcmSpec)
        return cipher.doFinal(cipherBytes)
    }

    fun aesGcmEncrypt(plainBytes: ByteArray, keyBytes: ByteArray, ivBytes: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val keySpec = SecretKeySpec(keyBytes, "AES")
        val gcmSpec = GCMParameterSpec(128, ivBytes)
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, gcmSpec)
        return cipher.doFinal(plainBytes)
    }

    fun aesGcmDecryptBase64(cipherB64: String, keyB64: String, ivB64: String): String {
        val cipherBytes = cipherB64.decodeBase64()?.toByteArray() ?: ByteArray(0)
        val keyBytes = keyB64.decodeBase64()?.toByteArray() ?: ByteArray(0)
        val ivBytes = ivB64.decodeBase64()?.toByteArray() ?: ByteArray(0)
        return aesGcmDecrypt(cipherBytes, keyBytes, ivBytes).toByteString().base64()
    }

    fun aesGcmEncryptBase64(plainB64: String, keyB64: String, ivB64: String): String {
        val plainBytes = plainB64.decodeBase64()?.toByteArray() ?: ByteArray(0)
        val keyBytes = keyB64.decodeBase64()?.toByteArray() ?: ByteArray(0)
        val ivBytes = ivB64.decodeBase64()?.toByteArray() ?: ByteArray(0)
        return aesGcmEncrypt(plainBytes, keyBytes, ivBytes).toByteString().base64()
    }
}
