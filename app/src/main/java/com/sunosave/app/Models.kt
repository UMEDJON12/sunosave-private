package com.sunosave.app

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.io.IOException

enum class TrackSource { ORIGINAL_WAV, EXPORTED_WAV, ORIGINAL_MP3, CONVERTED_MP3 }
enum class SortMode { DATE, TITLE }
enum class DownloadPhase { PREPARING, DOWNLOADING, DECRYPTING, CONVERTING, SAVING }

data class AudioSource(
    val url: String,
    val kind: SourceKind,
    val contentType: String? = null,
)

enum class SourceKind { MP3, WAV, M4A_OPUS, WEBM, MP4_VIDEO, UNKNOWN }

data class SunoPreview(
    val clipId: String,
    val pageUrl: String,
    val title: String,
    val artist: String,
    val handle: String?,
    val coverUrl: String?,
    val durationMs: Long,
    val lyrics: String,
    val isPrivate: Boolean,
    val status: String,
    val originalWav: List<AudioSource> = emptyList(),
    val originalMp3: List<AudioSource> = emptyList(),
    val streams: List<AudioSource> = emptyList(),
) {
    val hasLyrics: Boolean get() = lyrics.isNotBlank()
    val hasOriginalWav: Boolean get() = originalWav.isNotEmpty()
    val hasOriginalMp3: Boolean get() = originalMp3.isNotEmpty()

    fun candidates(format: AudioFormat): List<AudioSource> = when (format) {
        AudioFormat.MP3 -> (originalMp3 + streams + originalWav).distinctBy { it.url }
        AudioFormat.WAV -> (originalWav + streams + originalMp3).distinctBy { it.url }
    }
}

data class WebExtraction(
    val url: String,
    val title: String,
    val image: String,
    val lyrics: String,
    val artist: String,
    val audioUrls: List<String>,
)

@Entity(
    tableName = "tracks",
    indices = [Index(value = ["sunoId"]), Index(value = ["savedAt"])],
)
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) var id: Long = 0,
    val sunoId: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val format: String,
    val source: String,
    val mimeType: String,
    val sizeBytes: Long,
    val savedAt: Long,
    val audioUri: String,
    val txtUri: String? = null,
    val coverPath: String? = null,
    val lyrics: String = "",
    val displayName: String,
) {
    val audioFormatName: String get() = format
    val trackSource: TrackSource
        get() = runCatching { TrackSource.valueOf(source) }.getOrDefault(TrackSource.CONVERTED_MP3)
    val trackFormat: AudioFormat
        get() = runCatching { AudioFormat.valueOf(format) }.getOrDefault(AudioFormat.MP3)
}

enum class ErrorCode {
    INVALID_LINK,
    NETWORK,
    LOGIN_REQUIRED,
    TRACK_UNAVAILABLE,
    TRACK_NOT_READY,
    SUNO_CHANGED,
    WEBVIEW_REQUIRED,
    STORAGE,
    STORAGE_PERMISSION,
    MEMORY,
    CANCELLED,
    CONVERSION,
    DECRYPTION,
    UNKNOWN,
    FILE_MISSING,
    WEBVIEW,
    DOWNLOAD_FAILED,
    UPDATE_CHECK,
    UPDATE_DOWNLOAD,
    UPDATE_VERIFY,
    UPDATE_PERMISSION,
    UPDATE_INSTALL,
}

class SunoException(
    val code: ErrorCode,
    message: String? = null,
    cause: Throwable? = null,
) : Exception(message ?: code.name, cause)

fun Throwable.toErrorCode(): ErrorCode = when (this) {
    is SunoException -> code
    is OutOfMemoryError -> ErrorCode.MEMORY
    is SecurityException -> ErrorCode.STORAGE
    is IOException -> ErrorCode.NETWORK
    else -> ErrorCode.UNKNOWN
}
