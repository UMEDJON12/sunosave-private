package com.sunosave.app.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class Id3WriterTest {
    @Test
    fun writesId3HeaderTextFramesAndCover() {
        val directory = Files.createTempDirectory("sunosave-id3").toFile()
        try {
            val source = File(directory, "source.mp3")
            val bytes = ByteArray(64) { it.toByte() }
            source.writeBytes(bytes)
            val cover = File(directory, "cover.jpg")
            cover.writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2, 3))
            val output = File(directory, "tagged.mp3")

            Id3Writer.writeWithTags(source, output, "Room", "antic", cover)

            val tagged = output.readBytes()
            assertTrue(tagged.size > bytes.size)
            assertEquals("ID3", String(tagged, 0, 3, Charsets.ISO_8859_1))
            assertEquals(3, tagged[3].toInt())
            val size = (tagged[6].toInt() shl 21) or (tagged[7].toInt() shl 14) or
                (tagged[8].toInt() shl 7) or tagged[9].toInt()
            assertEquals(tagged.size - 10 - bytes.size, size)
            val payload = String(tagged, 10, tagged.size - 10 - bytes.size, Charsets.ISO_8859_1)
            assertTrue(payload.contains("TIT2"))
            assertTrue(payload.contains("TPE1"))
            assertTrue(payload.contains("APIC"))
            assertTrue(payload.contains("image/jpeg"))
            assertArrayEquals(bytes, tagged.copyOfRange(tagged.size - bytes.size, tagged.size))
        } finally {
            directory.deleteRecursively()
        }
    }
}
