package com.sunosave.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

object CoverLoader {
    private const val MAX_IMAGE_BYTES = 8L * 1024 * 1024
    private val memory = object : LruCache<String, Bitmap>(16 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun cached(key: String): Bitmap? = memory.get(key)

    suspend fun load(context: Context, model: Any): Bitmap? = withContext(Dispatchers.IO) {
        val key = when (model) {
            is File -> model.absolutePath
            is String -> model
            else -> model.toString()
        }
        memory.get(key)?.let { return@withContext it }
        val bytes = when (model) {
            is File -> if (model.isFile) runCatching { model.readBytes() }.getOrNull() else null
            is String -> loadRemote(context, model)
            else -> null
        } ?: return@withContext null
        val bitmap = runCatching { decodeSampled(bytes) }.getOrNull() ?: return@withContext null
        memory.put(key, bitmap)
        bitmap
    }

    private fun loadRemote(context: Context, raw: String): ByteArray? {
        var url = trusted(raw) ?: return null
        var redirects = 0
        while (redirects++ < 4) {
            val request = Request.Builder().url(url)
                .header("User-Agent", USER_AGENT)
                .header("Referer", "https://suno.com/")
                .header("Accept", "image/*")
                .header("Accept-Encoding", "identity")
            cookieHeader()?.let { request.header("Cookie", it) }
            val response = try {
                client.newCall(request.build()).execute()
            } catch (_: IOException) {
                return null
            }
            response.use {
                if (it.isRedirect) {
                    val location = it.header("Location") ?: return null
                    url = url.resolve(location)?.toString()?.let(::trusted) ?: return null
                    return@use
                }
                if (it.code !in 200..206) return null
                val body = it.body ?: return null
                if (body.contentLength() > MAX_IMAGE_BYTES) return null
                val contentType = it.header("Content-Type").orEmpty()
                if (contentType.startsWith("text/", ignoreCase = true)) return null
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(16_384)
                var total = 0L
                try {
                    body.byteStream().use { input ->
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > MAX_IMAGE_BYTES) return null
                            output.write(buffer, 0, count)
                        }
                    }
                } catch (_: IOException) {
                    return null
                }
                return if (output.size() > 0) output.toByteArray() else null
            }
        }
        return null
    }

    private fun decodeSampled(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    private fun trusted(raw: String): HttpUrl? {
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
        listOf("https://suno.com", "https://cdn2.suno.ai").forEach { origin ->
            manager.getCookie(origin)?.split(';')?.forEach { item ->
                val trimmed = item.trim()
                if (trimmed.isNotEmpty()) values += trimmed
            }
        }
        return values.takeIf { it.isNotEmpty() }?.joinToString("; ")
    }

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
}
