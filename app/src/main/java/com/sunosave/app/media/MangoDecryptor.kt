package com.sunosave.app.media

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Suno's current "Mango" playback encryption.
 *
 * media_urls contains a CloudFront object whose bytes are AES-CTR encrypted. The
 * web player asks /api/mango/rights for a guest token (glt) plus key/iv values
 * wrapped with AES-256-GCM. The wrapping key is SHA-256(glt), the AAD is the clip
 * id, the nonce is the first 12 bytes and the tag is the last 16 bytes of each
 * wrapped value. Everything is unwrapped and decrypted locally on the device.
 */
object MangoDecryptor {
    data class Rights(val key: ByteArray, val iv: ByteArray)

    fun unwrapRights(
        wrappedKeyBase64: String,
        wrappedIvBase64: String,
        guestToken: String,
        clipId: String,
    ): Rights {
        val userKey = MessageDigest.getInstance("SHA-256")
            .digest(guestToken.toByteArray(Charsets.UTF_8))
        val key = unwrap(Base64.getDecoder().decode(wrappedKeyBase64), userKey, clipId)
        val iv = unwrap(Base64.getDecoder().decode(wrappedIvBase64), userKey, clipId)
        require(key.size == 16 || key.size == 32) { "Unsupported audio key length" }
        require(iv.size == 16) { "Unsupported audio counter length" }
        return Rights(key, iv)
    }

    fun decryptFile(
        input: File,
        output: File,
        key: ByteArray,
        iv: ByteArray,
        checkActive: () -> Unit,
        onProgress: (Int) -> Unit,
    ) {
        require(key.size == 16 || key.size == 32)
        require(iv.size == 16)
        output.parentFile?.mkdirs()
        if (output.exists()) output.delete()
        val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        }
        val total = input.length()
        var written = 0L
        var lastPercent = -1
        FileInputStream(input).use { encrypted ->
            CipherInputStream(encrypted, cipher).use { plain ->
                output.outputStream().use { out ->
                    val buffer = ByteArray(65_536)
                    while (true) {
                        checkActive()
                        val count = plain.read(buffer)
                        if (count < 0) break
                        out.write(buffer, 0, count)
                        written += count
                        if (total > 0) {
                            val percent = ((written * 100) / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent)
                            }
                        }
                    }
                    out.flush()
                }
            }
        }
        require(written == total) { "Decrypted length mismatch" }
    }

    fun isPlayableContainer(file: File): Boolean {
        if (!file.isFile || file.length() < 12) return false
        val head = ByteArray(12)
        val count = file.inputStream().use { it.read(head) }
        if (count < 12) return false
        if (head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() &&
            head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte()
        ) {
            return true
        }
        if (head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() &&
            head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte()
        ) {
            return true
        }
        return head[0] == 'O'.code.toByte() && head[1] == 'g'.code.toByte() &&
            head[2] == 'g'.code.toByte() && head[3] == 'S'.code.toByte()
    }

    private fun unwrap(wrapped: ByteArray, userKey: ByteArray, clipId: String): ByteArray {
        require(wrapped.size > 12 + 16) { "Wrapped key is too short" }
        val nonce = wrapped.copyOfRange(0, 12)
        val ciphertext = wrapped.copyOfRange(12, wrapped.size - 16)
        val tag = wrapped.copyOfRange(wrapped.size - 16, wrapped.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(userKey, "AES"), GCMParameterSpec(128, nonce))
            updateAAD(clipId.toByteArray(Charsets.UTF_8))
        }
        return cipher.doFinal(ciphertext + tag)
    }
}
