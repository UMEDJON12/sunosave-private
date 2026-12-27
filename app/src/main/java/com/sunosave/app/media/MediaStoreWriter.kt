package com.sunosave.app.media

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.sunosave.app.AudioFormat
import com.sunosave.app.ErrorCode
import com.sunosave.app.SaveFolder
import com.sunosave.app.SunoException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import kotlin.coroutines.resume

class MediaStoreWriter(private val context: Context) {
    private val resolver = context.contentResolver

    data class PublishedAudio(
        val uri: Uri,
        val displayName: String,
        val sizeBytes: Long,
        val folderName: String,
    )

    data class PublishedText(
        val uri: Uri?,
        val displayName: String,
        val fallbackToDownloads: Boolean,
    )

    suspend fun publishAudio(
        source: File,
        baseName: String,
        format: AudioFormat,
        folder: SaveFolder,
        checkActive: () -> Unit,
    ): PublishedAudio {
        val mime = if (format == AudioFormat.MP3) "audio/mpeg" else "audio/wav"
        val extension = if (format == AudioFormat.MP3) "mp3" else "wav"
        val relative = if (folder == SaveFolder.MUSIC) "Music/SunoSave" else "Download/SunoSave"
        val fileName = "$baseName.$extension"
        if (Build.VERSION.SDK_INT >= 29) {
            val collection = if (folder == SaveFolder.MUSIC) {
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: throw SunoException(ErrorCode.STORAGE)
            var success = false
            try {
                resolver.openOutputStream(uri, "w")?.use { output ->
                    source.inputStream().use { input ->
                        val buffer = ByteArray(65_536)
                        while (true) {
                            checkActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                } ?: throw SunoException(ErrorCode.STORAGE)
                checkActive()
                val ready = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                if (resolver.update(uri, ready, null, null) <= 0) throw SunoException(ErrorCode.STORAGE)
                success = true
                val name = queryName(uri) ?: fileName
                return PublishedAudio(uri, name, source.length(), relative)
            } catch (error: Throwable) {
                if (!success) runCatching { resolver.delete(uri, null, null) }
                throw if (error is SunoException) error else SunoException(
                    if (error is SecurityException) ErrorCode.STORAGE else ErrorCode.STORAGE,
                    cause = error,
                )
            }
        }

        requireLegacyPermission()
        val directory = File(
            Environment.getExternalStorageDirectory(),
            if (folder == SaveFolder.MUSIC) "Music/SunoSave" else "Download/SunoSave",
        )
        if (!directory.isDirectory && !directory.mkdirs()) throw SunoException(ErrorCode.STORAGE)
        val target = uniqueFile(directory, baseName, extension)
        try {
            FileOutputStream(target).use { output ->
                source.inputStream().use { input ->
                    val buffer = ByteArray(65_536)
                    while (true) {
                        checkActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                }
            }
            val uri = scanAudio(target, mime) ?: throw SunoException(ErrorCode.STORAGE)
            return PublishedAudio(uri, target.name, target.length(), relative)
        } catch (error: Throwable) {
            target.delete()
            throw if (error is SunoException) error else SunoException(ErrorCode.STORAGE, cause = error)
        }
    }

    suspend fun publishText(
        baseName: String,
        text: String,
        folder: SaveFolder,
    ): PublishedText? {
        if (text.isBlank()) return null
        val fileName = "$baseName.txt"
        if (Build.VERSION.SDK_INT >= 29) {
            if (folder == SaveFolder.MUSIC) {
                val adjacent = runCatching {
                    insertText(
                        MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                        "Music/SunoSave",
                        fileName,
                        text,
                    )
                }.getOrNull()
                if (adjacent != null) return PublishedText(adjacent.first, adjacent.second, false)
            }
            val downloads = runCatching {
                insertText(
                    MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                    "Download/SunoSave",
                    fileName,
                    text,
                )
            }.getOrNull() ?: return null
            return PublishedText(downloads.first, downloads.second, folder == SaveFolder.MUSIC)
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) return null
        val directory = File(
            Environment.getExternalStorageDirectory(),
            if (folder == SaveFolder.MUSIC) "Music/SunoSave" else "Download/SunoSave",
        )
        if (!directory.isDirectory && !directory.mkdirs()) return null
        val target = uniqueFile(directory, baseName, "txt")
        return runCatching {
            target.writeText(text, Charsets.UTF_8)
            PublishedText(Uri.fromFile(target), target.name, false)
        }.getOrNull()
    }

    private fun insertText(collection: Uri, relative: String, fileName: String, text: String): Pair<Uri, String> {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw SunoException(ErrorCode.STORAGE)
        var success = false
        try {
            resolver.openOutputStream(uri, "w")?.use { stream ->
                OutputStreamWriter(stream, Charsets.UTF_8).use { it.write(text) }
            } ?: throw SunoException(ErrorCode.STORAGE)
            val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            if (resolver.update(uri, ready, null, null) <= 0) throw SunoException(ErrorCode.STORAGE)
            success = true
            return uri to (queryName(uri) ?: fileName)
        } catch (error: Throwable) {
            if (!success) runCatching { resolver.delete(uri, null, null) }
            throw error
        }
    }

    private fun queryName(uri: Uri): String? = runCatching {
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun requireLegacyPermission() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw SunoException(ErrorCode.STORAGE_PERMISSION)
        }
        if (Environment.getExternalStorageState() != Environment.MEDIA_MOUNTED) {
            throw SunoException(ErrorCode.STORAGE)
        }
    }

    private fun uniqueFile(directory: File, baseName: String, extension: String): File {
        var candidate = File(directory, "$baseName.$extension")
        var index = 1
        while (candidate.exists() && index < 1000) {
            candidate = File(directory, "$baseName (${index++}).$extension")
        }
        return candidate
    }

    private suspend fun scanAudio(file: File, mime: String): Uri? =
        withTimeoutOrNull(12_000) {
            suspendCancellableCoroutine { continuation ->
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(file.absolutePath),
                    arrayOf(mime),
                ) { _, uri ->
                    if (continuation.isActive) continuation.resume(uri)
                }
            }
        }
}
