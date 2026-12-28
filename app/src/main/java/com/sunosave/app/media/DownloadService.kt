package com.sunosave.app.media

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.webkit.CookieManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.sunosave.app.AudioFormat
import com.sunosave.app.AudioSource
import com.sunosave.app.DownloadPhase
import com.sunosave.app.ErrorCode
import com.sunosave.app.MainActivity
import com.sunosave.app.R
import com.sunosave.app.SourceKind
import com.sunosave.app.SunoException
import com.sunosave.app.TrackEntity
import com.sunosave.app.TrackSource
import com.sunosave.app.data.SunoDatabase
import com.sunosave.app.extract.SunoLinks
import com.sunosave.app.localizedBaseContext
import com.sunosave.app.messageRes
import com.sunosave.app.toErrorCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private var job: Job? = null
    private lateinit var request: DownloadRequest
    private val cancelled = AtomicBoolean(false)

    @Volatile
    private var currentCall: Call? = null

    @Volatile
    private var converter: AudioConverter? = null

    @Volatile
    private var finished = false

    private val mediaWriter by lazy { MediaStoreWriter(this) }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(localizedBaseContext(newBase))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    fun cancelDownload() {
        cancelled.set(true)
        currentCall?.cancel()
        converter?.cancel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            cancelDownload()
            return START_NOT_STICKY
        }
        if (job?.isActive == true) return START_NOT_STICKY
        val raw = intent?.getStringExtra(EXTRA_REQUEST) ?: run {
            stopSelf()
            return START_NOT_STICKY
        }
        request = try {
            DownloadRequest.fromJson(raw)
        } catch (error: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        NotificationChannels.ensure(this)
        cancelled.set(false)
        finished = false
        DownloadCenter.attach(this)
        DownloadCenter.publish(DownloadUiState.Running(DownloadPhase.PREPARING, -1, request.title))
        val started = runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildProgressNotification(DownloadPhase.PREPARING, -1),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        }.isSuccess
        if (!started) {
            DownloadCenter.publish(DownloadUiState.Failed(ErrorCode.UNKNOWN, request.title))
            DownloadCenter.detach(this)
            stopSelf()
            return START_NOT_STICKY
        }
        if (DownloadCenter.cancelBeforeStart) cancelDownload()
        job = scope.launch { runDownload() }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        cancelDownload()
        stopSelf()
    }

    override fun onDestroy() {
        if (!finished && job?.isActive == true) {
            cancelDownload()
            if (::request.isInitialized) {
                DownloadCenter.publish(DownloadUiState.Cancelled(request.title))
            }
        }
        scope.cancel()
        DownloadCenter.detach(this)
        super.onDestroy()
    }

    private suspend fun runDownload() {
        val workDir = File(cacheDir, "sunosave-work-${UUID.randomUUID()}")
        var finalAudio: FinalAudio? = null
        var failure: ErrorCode? = null
        var published: Published? = null
        try {
            if (!workDir.isDirectory && !workDir.mkdirs()) throw SunoException(ErrorCode.STORAGE)
            finalAudio = prepareAudio(workDir)
            checkActive()
            val cover = downloadCover()
            if (finalAudio.format == AudioFormat.MP3 && finalAudio.source == TrackSource.CONVERTED_MP3) {
                val tagged = File(workDir, "tagged.mp3")
                Id3Writer.writeWithTags(finalAudio.file, tagged, request.title, request.artist, cover)
                finalAudio.file.delete()
                finalAudio = finalAudio.copy(file = tagged)
            }
            published = saveToLibrary(finalAudio, cover)
            checkActive()
        } catch (error: Throwable) {
            failure = when (error) {
                is SunoException -> error.code
                is OutOfMemoryError -> ErrorCode.MEMORY
                is CancellationException -> ErrorCode.CANCELLED
                else -> error.toErrorCode()
            }
        } finally {
            workDir.deleteRecursively()
            converter = null
            currentCall = null
        }
        val nowPublished = published
        if (nowPublished != null && failure == null) {
            DownloadCenter.publish(
                DownloadUiState.Completed(
                    trackId = nowPublished.trackId,
                    title = request.title,
                    folderName = nowPublished.folderName,
                    textFallback = nowPublished.textFallback,
                ),
            )
            postResultNotification(
                title = getString(R.string.notif_download_complete_title, request.title),
                text = getString(R.string.notif_download_complete_text, nowPublished.folderName),
                success = true,
            )
        } else if (cancelled.get() || failure == ErrorCode.CANCELLED) {
            DownloadCenter.publish(DownloadUiState.Cancelled(request.title))
        } else {
            val code = failure ?: ErrorCode.UNKNOWN
            DownloadCenter.publish(DownloadUiState.Failed(code, request.title))
            postResultNotification(
                title = getString(R.string.notif_download_failed_title),
                text = getString(R.string.notif_download_failed_text, request.title, getString(code.messageRes())),
                success = false,
            )
        }
        finished = true
        withContext(Dispatchers.Main) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private data class FinalAudio(
        val file: File,
        val source: TrackSource,
        val format: AudioFormat,
    )

    private data class Downloaded(val contentType: String)

    private data class PendingFinal(
        val file: File,
        val source: TrackSource,
        val format: AudioFormat,
    )

    private data class Published(
        val trackId: Long,
        val folderName: String,
        val textFallback: Boolean,
    )

    /** Rejects truncated/stub audio (a few KB, ~1 s) so the next candidate is tried. */
    private fun requireFullSize(file: File) {
        val minBytes = if (request.durationMs > 0) {
            maxOf(30_000L, request.durationMs / 1000 * 3_000L)
        } else {
            60_000L
        }
        if (file.length() < minBytes) throw SunoException(ErrorCode.TRACK_UNAVAILABLE)
    }

    private suspend fun prepareAudio(workDir: File): FinalAudio {
        val preview = request.previewLike()
        val candidates = preview.candidates(request.format)
        if (candidates.isEmpty()) throw SunoException(ErrorCode.SUNO_CHANGED)
        var lastError: SunoException? = null
        for ((index, candidate) in candidates.withIndex()) {
            checkActive()
            var sourceFile = File(workDir, "source-$index.bin")
            try {
                updateState(DownloadPhase.DOWNLOADING, -1)
                downloadMedia(candidate.url, sourceFile)
                checkActive()
                var kind = detectKind(sourceFile, candidate.url)
                if (kind == null && mayBeMangoCandidate(candidate)) {
                    val decrypted = decryptMangoAudio(sourceFile, workDir, index)
                    sourceFile = decrypted
                    kind = detectKind(sourceFile, candidate.url)
                }
                if (kind == null) throw SunoException(ErrorCode.TRACK_UNAVAILABLE)
                if (request.format == AudioFormat.MP3 && kind == SourceKind.MP3) {
                    requireFullSize(sourceFile)
                    return FinalAudio(sourceFile, TrackSource.ORIGINAL_MP3, AudioFormat.MP3)
                }
                if (request.format == AudioFormat.WAV && kind == SourceKind.WAV) {
                    requireFullSize(sourceFile)
                    return FinalAudio(sourceFile, TrackSource.ORIGINAL_WAV, AudioFormat.WAV)
                }
                updateState(DownloadPhase.CONVERTING, -1)
                val extension = if (request.format == AudioFormat.MP3) "mp3" else "wav"
                val converted = File(workDir, "converted-$index.$extension")
                val localConverter = AudioConverter(this)
                converter = localConverter
                localConverter.convert(
                    input = sourceFile,
                    output = converted,
                    format = request.format,
                    durationMs = request.durationMs,
                ) { percent ->
                    updateState(DownloadPhase.CONVERTING, if (request.durationMs > 0) percent else -1)
                }
                converter = null
                sourceFile.delete()
                if (!converted.isFile || converted.length() == 0L) throw SunoException(ErrorCode.CONVERSION)
                requireFullSize(converted)
                return if (request.format == AudioFormat.MP3) {
                    FinalAudio(converted, TrackSource.CONVERTED_MP3, AudioFormat.MP3)
                } else {
                    FinalAudio(converted, TrackSource.EXPORTED_WAV, AudioFormat.WAV)
                }
            } catch (error: Throwable) {
                if (error is OutOfMemoryError) throw error
                if (cancelled.get()) throw CancellationException("Cancelled")
                if (error is SunoException && error.code == ErrorCode.CANCELLED) throw error
                if (error is SunoException && error.code in setOf(
                        ErrorCode.STORAGE,
                        ErrorCode.STORAGE_PERMISSION,
                        ErrorCode.MEMORY,
                    )
                ) {
                    throw error
                }
                if (error is SunoException) {
                    lastError = error
                } else {
                    lastError = SunoException(ErrorCode.CONVERSION, cause = error)
                }
                sourceFile.delete()
            }
        }
        throw lastError ?: SunoException(ErrorCode.SUNO_CHANGED)
    }

    private suspend fun saveToLibrary(audio: FinalAudio, cover: File?): Published {
        updateState(DownloadPhase.SAVING, -1)
        checkActive()
        val baseName = safeBaseName()
        val publishedAudio = mediaWriter.publishAudio(
            source = audio.file,
            baseName = baseName,
            format = audio.format,
            folder = request.folder,
            checkActive = ::checkActive,
        )
        var txtUri: String? = null
        var textFallback = false
        if (request.saveTxt && request.lyrics.isNotBlank()) {
            val audioBase = publishedAudio.displayName.substringBeforeLast('.', publishedAudio.displayName)
            val txt = runCatching {
                mediaWriter.publishText(audioBase, request.lyrics, request.folder)
            }.getOrNull()
            txtUri = txt?.uri?.toString()
            textFallback = txt?.fallbackToDownloads == true
        }
        val mime = if (audio.format == AudioFormat.MP3) "audio/mpeg" else "audio/wav"
        val duration = if (request.durationMs > 0) request.durationMs else probeDuration(audio.file)
        val entity = TrackEntity(
            sunoId = request.clipId.ifBlank { request.pageUrl.ifBlank { baseName } },
            title = request.title.ifBlank { baseName },
            artist = request.artist.ifBlank { "Suno" },
            durationMs = duration,
            format = audio.format.name,
            source = audio.source.name,
            mimeType = mime,
            sizeBytes = publishedAudio.sizeBytes,
            savedAt = System.currentTimeMillis(),
            audioUri = publishedAudio.uri.toString(),
            txtUri = txtUri,
            coverPath = cover?.absolutePath,
            lyrics = request.lyrics,
            displayName = publishedAudio.displayName,
        )
        return try {
            val id = SunoDatabase.get(this).tracks().insert(entity)
            Published(id, publishedAudio.folderName, textFallback)
        } catch (error: Throwable) {
            runCatching { contentResolver.delete(Uri.parse(publishedAudio.uri.toString()), null, null) }
            throw SunoException(ErrorCode.STORAGE, cause = error)
        }
    }

    private suspend fun downloadMedia(rawUrl: String, target: File) {
        var url = mediaUrl(rawUrl) ?: throw SunoException(ErrorCode.TRACK_UNAVAILABLE)
        var redirectCount = 0
        while (true) {
            if (++redirectCount > 6) throw SunoException(ErrorCode.SUNO_CHANGED)
            checkActive()
            val builder = Request.Builder().url(url)
                .header("User-Agent", USER_AGENT)
                .header("Referer", "https://suno.com/")
                .header("Accept", "*/*")
                .header("Accept-Encoding", "identity")
            cookieHeader()?.let { builder.header("Cookie", it) }
            val call = http.newCall(builder.build())
            currentCall = call
            val response = try {
                call.execute()
            } catch (error: IOException) {
                currentCall = null
                if (cancelled.get()) throw CancellationException("Cancelled")
                throw SunoException(ErrorCode.NETWORK, cause = error)
            }
            try {
                if (response.isRedirect) {
                    val location = response.header("Location") ?: throw SunoException(ErrorCode.SUNO_CHANGED)
                    url = url.resolve(location)?.toString()?.let(::mediaUrl) ?: throw SunoException(ErrorCode.SUNO_CHANGED)
                    continue
                }
                if (response.code !in 200..206) {
                    if (cancelled.get()) throw CancellationException("Cancelled")
                    throw SunoException(
                        when (response.code) {
                            401, 403 -> if (hasSession()) ErrorCode.TRACK_UNAVAILABLE else ErrorCode.LOGIN_REQUIRED
                            404, 410 -> ErrorCode.TRACK_UNAVAILABLE
                            else -> ErrorCode.NETWORK
                        },
                    )
                }
                val body = response.body ?: throw SunoException(ErrorCode.TRACK_UNAVAILABLE)
                val contentType = response.header("Content-Type").orEmpty()
                if (contentType.startsWith("text/", ignoreCase = true) ||
                    contentType.contains("json", ignoreCase = true) ||
                    contentType.contains("xml", ignoreCase = true)
                ) {
                    throw SunoException(ErrorCode.TRACK_UNAVAILABLE)
                }
                val total = body.contentLength()
                if (total > MAX_MEDIA_BYTES) throw SunoException(ErrorCode.STORAGE)
                target.parentFile?.mkdirs()
                var written = 0L
                var lastPercent = -2
                target.outputStream().use { output ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(65_536)
                        while (true) {
                            checkActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            written += count
                            if (written > MAX_MEDIA_BYTES) throw SunoException(ErrorCode.STORAGE)
                            if (total > 0) {
                                val percent = ((written * 100) / total).toInt().coerceIn(0, 100)
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    updateState(DownloadPhase.DOWNLOADING, percent)
                                }
                            }
                        }
                    }
                }
                if (written == 0L) throw SunoException(ErrorCode.TRACK_UNAVAILABLE)
                return
            } catch (error: IOException) {
                if (cancelled.get()) throw CancellationException("Cancelled")
                throw SunoException(ErrorCode.NETWORK, cause = error)
            } finally {
                currentCall = null
                response.close()
            }
        }
    }

    private fun downloadCover(): File? {
        val raw = request.coverUrl ?: return null
        val url = mediaUrl(raw) ?: return null
        val safeId = request.clipId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80)
            .ifBlank { UUID.randomUUID().toString() }
        val target = File(File(filesDir, "covers").apply { mkdirs() }, "$safeId.img")
        if (target.isFile && target.length() in 1..MAX_COVER_BYTES) return target
        var current = url
        var redirects = 0
        while (redirects++ < 6) {
            if (cancelled.get()) return null
            val builder = Request.Builder().url(current)
                .header("User-Agent", USER_AGENT)
                .header("Referer", "https://suno.com/")
                .header("Accept", "image/*")
                .header("Accept-Encoding", "identity")
            cookieHeader()?.let { builder.header("Cookie", it) }
            val call = http.newCall(builder.build())
            currentCall = call
            try {
                call.execute().use { response ->
                    if (response.isRedirect) {
                        val location = response.header("Location") ?: return null
                        current = current.resolve(location)?.toString()?.let(::mediaUrl) ?: return null
                        return@use
                    }
                    if (response.code !in 200..206) return null
                    val body = response.body ?: return null
                    if (body.contentLength() > MAX_COVER_BYTES) return null
                    var written = 0L
                    target.outputStream().use { output ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(16_384)
                            while (true) {
                                if (cancelled.get()) throw CancellationException("Cancelled")
                                val count = input.read(buffer)
                                if (count < 0) break
                                written += count
                                if (written > MAX_COVER_BYTES) return null
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                    if (written == 0L) {
                        target.delete()
                        return null
                    }
                    return target
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                target.delete()
                return null
            } finally {
                currentCall = null
            }
        }
        return if (target.isFile && target.length() > 0L) target else null
    }

    private data class MangoRights(val key: String, val iv: String, val glt: String)

    private fun mayBeMangoCandidate(candidate: AudioSource): Boolean {
        val path = candidate.url.substringBefore('?').lowercase(Locale.ROOT)
        val contentType = candidate.contentType.orEmpty().lowercase(Locale.ROOT)
        return candidate.kind == SourceKind.M4A_OPUS ||
            path.endsWith(".m4a") ||
            contentType.contains("m4a") ||
            contentType.contains("opus")
    }

    private fun decryptMangoAudio(encrypted: File, workDir: File, index: Int): File {
        val clipId = request.clipId.ifBlank {
            SunoLinks.extractClipId(request.pageUrl).orEmpty()
        }
        if (clipId.isBlank()) throw SunoException(ErrorCode.DECRYPTION)
        updateState(DownloadPhase.DECRYPTING, -1)
        val rights = fetchMangoRights(clipId)
        val unwrapped = try {
            MangoDecryptor.unwrapRights(rights.key, rights.iv, rights.glt, clipId)
        } catch (error: Throwable) {
            if (error is OutOfMemoryError) throw error
            throw SunoException(ErrorCode.DECRYPTION, cause = error)
        }
        val output = File(workDir, "decrypted-$index.m4a")
        try {
            MangoDecryptor.decryptFile(
                input = encrypted,
                output = output,
                key = unwrapped.key,
                iv = unwrapped.iv,
                checkActive = ::checkActive,
            ) { percent ->
                updateState(DownloadPhase.DECRYPTING, percent.coerceAtMost(99))
            }
            if (!MangoDecryptor.isPlayableContainer(output)) {
                throw SunoException(ErrorCode.DECRYPTION)
            }
            updateState(DownloadPhase.DECRYPTING, 100)
            return output
        } catch (error: Throwable) {
            output.delete()
            if (error is OutOfMemoryError) throw error
            throw when (error) {
                is SunoException -> error
                is CancellationException -> error
                else -> SunoException(ErrorCode.DECRYPTION, cause = error)
            }
        }
    }

    private fun fetchMangoRights(clipId: String): MangoRights {
        val payload = JSONObject()
            .put(
                "content_params",
                JSONObject()
                    .put("content_id", clipId)
                    .put("content_type", "clip"),
            )
            .toString()
        val jsonType = "application/json".toMediaType()
        var networkError: IOException? = null
        for (host in listOf("studio-api.prod.suno.com", "studio-api-prod.suno.com")) {
            val request = Request.Builder()
                .url("https://$host/api/mango/rights")
                .header("User-Agent", USER_AGENT)
                .header("Referer", "https://suno.com/")
                .header("Origin", "https://suno.com")
                .header("Accept", "application/json")
                .post(payload.toRequestBody(jsonType))
                .build()
            val call = http.newCall(request)
            currentCall = call
            try {
                call.execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string().orEmpty()
                        val json = runCatching { JSONObject(body) }.getOrNull()
                        val key = json?.optString("key").orEmpty()
                        val iv = json?.optString("iv").orEmpty()
                        val glt = json?.optString("glt").orEmpty()
                        if (key.isNotBlank() && iv.isNotBlank() && glt.isNotBlank()) {
                            return MangoRights(key, iv, glt)
                        }
                    }
                }
            } catch (error: IOException) {
                if (cancelled.get()) throw CancellationException("Cancelled")
                networkError = error
            } finally {
                currentCall = null
            }
        }
        throw SunoException(if (networkError != null) ErrorCode.NETWORK else ErrorCode.DECRYPTION)
    }

    private fun detectKind(file: File, rawUrl: String): SourceKind? {
        if (file.length() <= 0L) return null
        val head = ByteArray(16)
        val read = file.inputStream().use { it.read(head) }
        if (read >= 5) {
            val text = String(head, 0, read, Charsets.ISO_8859_1).trimStart().lowercase(Locale.ROOT)
            if (text.startsWith("<!doc") || text.startsWith("<html") || text.startsWith("{")) return null
        }
        if (read >= 3 && head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte()) {
            return SourceKind.MP3
        }
        if (read >= 2 && head[0] == 0xFF.toByte() && (head[1].toInt() and 0xE0) == 0xE0) {
            return SourceKind.MP3
        }
        if (read >= 12 && head[0] == 'R'.code.toByte() && head[1] == 'I'.code.toByte() &&
            head[2] == 'F'.code.toByte() && head[3] == 'F'.code.toByte() &&
            head[8] == 'W'.code.toByte() && head[9] == 'A'.code.toByte() &&
            head[10] == 'V'.code.toByte() && head[11] == 'E'.code.toByte()
        ) {
            return SourceKind.WAV
        }
        if (read >= 12 && head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() &&
            head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte()
        ) {
            val path = rawUrl.substringBefore('?').lowercase(Locale.ROOT)
            return if (path.endsWith(".mp4")) SourceKind.MP4_VIDEO else SourceKind.M4A_OPUS
        }
        if (read >= 4 && head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() &&
            head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte()
        ) {
            return SourceKind.WEBM
        }
        if (read >= 4 && head[0] == 'O'.code.toByte() && head[1] == 'g'.code.toByte() &&
            head[2] == 'g'.code.toByte() && head[3] == 'S'.code.toByte()
        ) {
            return SourceKind.UNKNOWN
        }
        return null
    }

    private fun mediaUrl(raw: String): HttpUrl? {
        val url = raw.toHttpUrlOrNull() ?: return null
        if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        val host = url.host.lowercase(Locale.ROOT)
        return url.takeIf {
            host.endsWith(".suno.ai") || host.endsWith(".suno.com") ||
                host == "cloudfront.net" || host.endsWith(".cloudfront.net") ||
                host == "amazonaws.com" || host.endsWith(".amazonaws.com")
        }
    }

    private fun cookieHeader(): String? {
        val manager = CookieManager.getInstance()
        val values = LinkedHashSet<String>()
        listOf("https://suno.com", "https://studio-api.prod.suno.com").forEach { origin ->
            manager.getCookie(origin)?.split(';')?.forEach { item ->
                val trimmed = item.trim()
                if (trimmed.isNotEmpty()) values += trimmed
            }
        }
        return values.takeIf { it.isNotEmpty() }?.joinToString("; ")
    }

    private fun hasSession(): Boolean {
        val cookies = cookieHeader() ?: return false
        return cookies.split(';').any { part ->
            val name = part.substringBefore('=').trim().lowercase(Locale.ROOT)
            name.contains("session") || name.contains("token") || name.contains("auth") ||
                name.startsWith("__secure-") || name.startsWith("__host-")
        }
    }

    private fun safeBaseName(): String {
        val raw = buildString {
            append(request.title)
            if (request.artist.isNotBlank() && !request.artist.equals("Suno", ignoreCase = true)) {
                append(" - ").append(request.artist)
            }
        }
        val cleaned = raw.replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_")
            .replace(Regex("\\s+"), " ")
            .trim('.', ' ')
        return cleaned.take(110).ifBlank { "SunoSave" }
    }

    private fun probeDuration(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return runCatching {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        }.getOrDefault(0L).also { runCatching { retriever.release() } }
    }

    private fun checkActive() {
        if (cancelled.get() || DownloadCenter.cancelBeforeStart) throw CancellationException("Cancelled")
    }

    private fun updateState(phase: DownloadPhase, percent: Int) {
        if (cancelled.get()) return
        DownloadCenter.publish(DownloadUiState.Running(phase, percent.coerceIn(-1, 100), request.title))
        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildProgressNotification(phase, percent))
        }
    }

    private fun buildProgressNotification(phase: DownloadPhase, percent: Int): Notification {
        val heading = when (phase) {
            DownloadPhase.PREPARING -> getString(R.string.notif_preparing, request.title)
            DownloadPhase.DOWNLOADING -> getString(R.string.notif_downloading, request.title)
            DownloadPhase.DECRYPTING -> getString(R.string.notif_decrypting, request.title)
            DownloadPhase.CONVERTING -> getString(R.string.notif_converting, request.title)
            DownloadPhase.SAVING -> getString(R.string.notif_saving, request.title)
        }
        val detail = if (percent >= 0) getString(R.string.notif_update_percent, percent) else null
        val cancel = PendingIntent.getService(
            this,
            2,
            Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, NotificationChannels.DOWNLOAD)
            .setSmallIcon(R.drawable.ic_stat_suno)
            .setContentTitle(heading)
            .setContentText(detail)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setProgress(100, percent.coerceAtLeast(0), percent < 0)
            .addAction(R.drawable.ic_stat_cancel, getString(R.string.notif_cancel), cancel)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (detail != null) builder.setStyle(NotificationCompat.BigTextStyle().bigText(detail))
        return builder.build()
    }

    private fun postResultNotification(title: String, text: String, success: Boolean) {
        val manager = NotificationManagerCompat.from(this)
        if (!manager.areNotificationsEnabled()) return
        val open = PendingIntent.getActivity(
            this,
            3,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, NotificationChannels.RESULT)
            .setSmallIcon(R.drawable.ic_stat_suno)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(RESULT_ID, notification) }
    }

    companion object {
        const val ACTION_START = "com.sunosave.app.action.START_DOWNLOAD"
        const val ACTION_CANCEL = "com.sunosave.app.action.CANCEL_DOWNLOAD"
        const val EXTRA_REQUEST = "download_request"
        const val NOTIFICATION_ID = 41
        const val RESULT_ID = 42
        private const val MAX_MEDIA_BYTES = 512L * 1024 * 1024
        private const val MAX_COVER_BYTES = 6L * 1024 * 1024
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }
}
