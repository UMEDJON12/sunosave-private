package com.sunosave.app.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MangoDecryptorTest {
    private val glt = "suno-guest-test-token"
    private val clipId = "62cd2904-a9ad-41fc-8097-c85cebe08586"
    private val wrappedKey = "AQIDBAUGBwgJCgsMBt9w/Q0DJTyFSKrWX6yqJ3jTdZrbpcCU10+8edokkhc="
    private val wrappedIv = "DAsKCQgHBgUEAwIBXFOePBvQDVqSdHN3J973KEAYggUnLfs9kcF4pt7y2Ek="
    private val keyHex = "00112233445566778899aabbccddeeff"
    private val ivHex = "ffeeddccbbaa99887766554433221100"
    private val plainHex = "53756e6f53617665204d616e676f2064656372797074696f6e2074657374207061796c6f61642030313233343536373839"
    private val cipherHex = "215457564bc33b182eae934c5c957b5108c0453eea6fe716434b3fca3ae3dc1e8a3ddf200bf02b7f6df234296dadba5fa1"

    @Test
    fun unwrapsWrappedKeyAndCounter() {
        val rights = MangoDecryptor.unwrapRights(wrappedKey, wrappedIv, glt, clipId)
        assertArrayEquals(hex(keyHex), rights.key)
        assertArrayEquals(hex(ivHex), rights.iv)
    }

    @Test
    fun decryptsAesCtrStream() {
        val directory = Files.createTempDirectory("sunosave-mango").toFile()
        try {
            val input = File(directory, "encrypted.bin")
            val output = File(directory, "decrypted.bin")
            input.writeBytes(hex(cipherHex))
            var progress = -1
            MangoDecryptor.decryptFile(input, output, hex(keyHex), hex(ivHex), {}, { progress = it })
            assertArrayEquals(hex(plainHex), output.readBytes())
            assertEquals(100, progress)
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun hex(value: String): ByteArray =
        value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
