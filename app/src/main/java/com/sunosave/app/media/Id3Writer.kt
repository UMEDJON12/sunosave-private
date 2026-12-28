package com.sunosave.app.media

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Writes ID3v2.3 title, artist and cover tags in front of a locally encoded MP3. */
object Id3Writer {
    fun writeWithTags(input: File, output: File, title: String, artist: String, cover: File?) {
        val frames = ByteArrayOutputStream()
        frames.write(textFrame("TIT2", title))
        frames.write(textFrame("TPE1", artist))
        frames.write(textFrame("TALB", "SunoSave"))
        if (cover != null && cover.isFile && cover.length() in 1..(6L * 1024 * 1024)) {
            val bytes = cover.readBytes()
            if (bytes.isNotEmpty()) frames.write(pictureFrame(bytes))
        }
        val frameBytes = frames.toByteArray()
        val header = byteArrayOf(
            'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(),
            3, 0, 0,
            synchsafe(frameBytes.size, 0),
            synchsafe(frameBytes.size, 1),
            synchsafe(frameBytes.size, 2),
            synchsafe(frameBytes.size, 3),
        )
        output.parentFile?.mkdirs()
        if (output.exists()) output.delete()
        FileOutputStream(output).use { out ->
            out.write(header)
            out.write(frameBytes)
            input.inputStream().use { source -> source.copyTo(out, 65_536) }
            out.flush()
        }
    }

    private fun textFrame(id: String, value: String): ByteArray {
        val text = value.ifBlank { "SunoSave" }
        val payload = ByteArrayOutputStream()
        payload.write(1) // UTF-16 with BOM
        payload.write(0xFF)
        payload.write(0xFE)
        payload.write(text.toByteArray(Charsets.UTF_16LE))
        return frame(id, payload.toByteArray())
    }

    private fun pictureFrame(image: ByteArray): ByteArray {
        val payload = ByteArrayOutputStream()
        payload.write(0) // ISO-8859-1 for the MIME and description
        payload.write("image/${imageMime(image)}".toByteArray(Charsets.ISO_8859_1))
        payload.write(0)
        payload.write(3) // front cover
        payload.write(0)
        payload.write(image)
        return frame("APIC", payload.toByteArray())
    }

    private fun imageMime(bytes: ByteArray): String = when {
        bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() -> "jpeg"
        bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() -> "png"
        bytes.size >= 12 && bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte() -> "webp"
        bytes.size >= 3 && bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() -> "gif"
        else -> "jpeg"
    }

    private fun frame(id: String, payload: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        output.write(id.toByteArray(Charsets.ISO_8859_1))
        output.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(payload.size).array())
        output.write(0)
        output.write(0)
        output.write(payload)
        return output.toByteArray()
    }

    private fun synchsafe(value: Int, shift: Int): Byte =
        (((value shr (21 - shift * 7)) and 0x7F) and 0xFF).toByte()
}
