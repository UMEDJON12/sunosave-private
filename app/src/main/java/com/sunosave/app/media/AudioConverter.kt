package com.sunosave.app.media

import android.content.Context
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import com.sunosave.app.AudioFormat
import com.sunosave.app.ErrorCode
import com.sunosave.app.SunoException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Local conversion through FFmpegKit's audio build.
 * MP3 uses LAME at 320 kbps; WAV is 16-bit PCM at 48 kHz.
 */
class AudioConverter(context: Context) {
    private val appContext = context.applicationContext
    private val cancelled = AtomicBoolean(false)
    private val sessionId = AtomicLong(-1)

    fun cancel() {
        cancelled.set(true)
        val id = sessionId.get()
        if (id > 0) runCatching { FFmpegKit.cancel(id) } else runCatching { FFmpegKit.cancel() }
    }

    suspend fun convert(
        input: File,
        output: File,
        format: AudioFormat,
        durationMs: Long,
        onProgress: (Int) -> Unit,
    ) {
        if (cancelled.get()) throw CancellationException("Cancelled")
        val args = when (format) {
            AudioFormat.MP3 -> arrayOf(
                "-y", "-hide_banner", "-loglevel", "error", "-nostdin",
                "-i", input.absolutePath,
                "-vn", "-map", "0:a:0",
                "-c:a", "libmp3lame", "-b:a", "320k", "-ar", "44100",
                "-id3v2_version", "0", "-write_id3v1", "0",
                output.absolutePath,
            )
            AudioFormat.WAV -> arrayOf(
                "-y", "-hide_banner", "-loglevel", "error", "-nostdin",
                "-i", input.absolutePath,
                "-vn", "-map", "0:a:0",
                "-c:a", "pcm_s16le", "-ar", "48000",
                output.absolutePath,
            )
        }
        suspendCancellableCoroutine<Unit> { continuation ->
            val completed = AtomicBoolean(false)
            val session = FFmpegKit.executeWithArgumentsAsync(
                args,
                { session ->
                    if (completed.compareAndSet(false, true) && continuation.isActive) {
                        val code = session.returnCode
                        if (cancelled.get() || ReturnCode.isCancel(code)) {
                            continuation.resumeWithException(CancellationException("Cancelled"))
                        } else if (ReturnCode.isSuccess(code) && output.isFile && output.length() > 0L) {
                            continuation.resume(Unit)
                        } else {
                            continuation.resumeWithException(SunoException(ErrorCode.CONVERSION))
                        }
                    }
                },
                null,
                { statistics ->
                    if (cancelled.get()) {
                        val id = sessionId.get()
                        if (id > 0) runCatching { FFmpegKit.cancel(id) }
                    } else if (durationMs > 0) {
                        val percent = ((statistics.time / durationMs.toDouble()) * 100.0)
                            .toInt().coerceIn(0, 99)
                        onProgress(percent)
                    }
                },
            )
            sessionId.set(session.sessionId)
            continuation.invokeOnCancellation {
                cancelled.set(true)
                runCatching { FFmpegKit.cancel(session.sessionId) }
            }
            if (cancelled.get()) runCatching { FFmpegKit.cancel(session.sessionId) }
        }
    }

    companion object {
        fun nativeAvailable(): Boolean = runCatching {
            Class.forName("com.arthenica.ffmpegkit.FFmpegKit")
        }.isSuccess
    }
}
