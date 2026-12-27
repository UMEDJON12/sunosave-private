package com.sunosave.app.extract

import android.content.Context
import android.webkit.CookieManager
import com.sunosave.app.AudioFormat
import com.sunosave.app.AudioSource
import com.sunosave.app.ErrorCode
import com.sunosave.app.SourceKind
import com.sunosave.app.SunoException
import com.sunosave.app.SunoPreview
import com.sunosave.app.WebExtraction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
private const val REFERER = "https://suno.com/"
private const val STUDIO_HOST = "studio-api.prod.suno.com"
private const val STUDIO_ALT_HOST = "studio-api-prod.suno.com"

class SunoExtractor(context: Context) {
    private val appContext = context.applicationContext
    private val http = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private data class HttpText(val code: Int, val contentType: String, val body: String, val finalUrl: String)

    private data class ParsedSources(
        val wav: List<AudioSource> = emptyList(),
        val mp3: List<AudioSource> = emptyList(),
        val streams: List<AudioSource> = emptyList(),
    ) {
        fun merged(other: ParsedSources) = ParsedSources(
            wav = (wav + other.wav).distinctBy { it.url },
            mp3 = (mp3 + other.mp3).distinctBy { it.url },
            streams = (streams + other.streams).distinctBy { it.url },
        )
    }

    private data class PageData(
        val finalUrl: String,
        val title: String,
        val artist: String,
        val coverUrl: String?,
        val lyrics: String,
        val durationMs: Long,
        val sources: ParsedSources,
        val clipId: String?,
        val isLoginPage: Boolean,
        val looksUnavailable: Boolean,
    )

    fun hasSession(): Boolean {
        val cookies = listOf(
            CookieManager.getInstance().getCookie("https://suno.com"),
            CookieManager.getInstance().getCookie("https://$STUDIO_HOST"),
        ).filterNotNull().joinToString(";")
        if (cookies.isBlank()) return false
        return cookies.split(';').any { part ->
            val name = part.substringBefore('=').trim().lowercase(Locale.ROOT)
            name.contains("session") || name.contains("token") || name.contains("auth") ||
                name.startsWith("__secure-") || name.startsWith("__host-")
        }
    }

    private fun cookieHeader(): String? {
        val manager = CookieManager.getInstance()
        val values = LinkedHashSet<String>()
        listOf("https://suno.com", "https://$STUDIO_HOST", "https://$STUDIO_ALT_HOST").forEach { origin ->
            manager.getCookie(origin)?.split(';')?.forEach { item ->
                val trimmed = item.trim()
                if (trimmed.isNotEmpty()) values += trimmed
            }
        }
        return values.takeIf { it.isNotEmpty() }?.joinToString("; ")
    }

    private fun pageUrl(raw: String): HttpUrl? {
        val url = raw.toHttpUrlOrNull() ?: return null
        if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        val host = url.host.lowercase(Locale.ROOT)
        if (host != "suno.com" && !host.endsWith(".suno.com")) return null
        return url
    }

    private fun mediaUrl(raw: String): HttpUrl? {
        val url = raw.toHttpUrlOrNull() ?: return null
        if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        val host = url.host.lowercase(Locale.ROOT)
        val allowed = host.endsWith(".suno.ai") || host.endsWith(".suno.com") ||
            host == "suno.com" || host == "cloudfront.net" || host.endsWith(".cloudfront.net") ||
            host == "amazonaws.com" || host.endsWith(".amazonaws.com")
        return url.takeIf { allowed }
    }

    private fun requestHeaders(builder: Request.Builder, accept: String) {
        builder.header("User-Agent", MOBILE_UA)
            .header("Referer", REFERER)
            .header("Accept", accept)
            .header("Accept-Language", "en-US,en;q=0.9")
        cookieHeader()?.let { builder.header("Cookie", it) }
    }

    private fun getText(url: String, accept: String, maxBytes: Long): HttpText {
        var target = pageUrl(url) ?: throw SunoException(ErrorCode.INVALID_LINK)
        var attempts = 0
        while (true) {
            if (++attempts > 6) throw SunoException(ErrorCode.SUNO_CHANGED)
            val request = Request.Builder().url(target)
            requestHeaders(request, accept)
            val response = try {
                http.newCall(request.build()).execute()
            } catch (error: IOException) {
                throw SunoException(ErrorCode.NETWORK, cause = error)
            }
            try {
                if (response.isRedirect) {
                    val location = response.header("Location") ?: throw SunoException(ErrorCode.SUNO_CHANGED)
                    target = target.resolve(location)?.toString()?.let(::pageUrl) ?: throw SunoException(ErrorCode.SUNO_CHANGED)
                    continue
                }
                val body = response.body ?: throw SunoException(ErrorCode.SUNO_CHANGED)
                val bytes = body.byteStream().use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(16_384)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > maxBytes) throw SunoException(ErrorCode.SUNO_CHANGED)
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                return HttpText(
                    code = response.code,
                    contentType = response.header("Content-Type").orEmpty(),
                    body = bytes.toString(Charsets.UTF_8),
                    finalUrl = target.toString(),
                )
            } catch (error: IOException) {
                throw SunoException(ErrorCode.NETWORK, cause = error)
            } finally {
                response.close()
            }
        }
    }

    private fun resolveShort(shortUrl: String): HttpText {
        val result = getText(shortUrl, "text/html,application/xhtml+xml", 4L * 1024 * 1024)
        if (result.code !in 200..299) {
            if (result.code == 401 || result.code == 403) throw SunoException(ErrorCode.LOGIN_REQUIRED)
            if (result.code == 404) throw SunoException(ErrorCode.TRACK_UNAVAILABLE)
            throw SunoException(ErrorCode.SUNO_CHANGED)
        }
        return result
    }

    suspend fun extract(link: String): SunoPreview = withContext(Dispatchers.IO) {
        val normalized = SunoLinks.normalize(link) ?: throw SunoException(ErrorCode.INVALID_LINK)
        var clipId = SunoLinks.extractClipId(normalized)
        var pageUrl = normalized
        if (clipId == null) {
            if (!SunoLinks.isShortLink(normalized)) throw SunoException(ErrorCode.INVALID_LINK)
            val shortResult = resolveShort(normalized)
            clipId = SunoLinks.extractClipId(shortResult.finalUrl)
            if (clipId == null) {
                // A short link may resolve with client-side routing; try the canonical URL in the HTML.
                val canonical = runCatching {
                    Jsoup.parse(shortResult.body, shortResult.finalUrl)
                        .selectFirst("link[rel=canonical]")?.absUrl("href")
                }.getOrNull()
                clipId = canonical?.let(SunoLinks::extractClipId)
                if (clipId == null) {
                    val body = shortResult.body
                    val uuidRegex = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
                    clipId = uuidRegex.find(body)?.value
                }
            }
            if (clipId == null) throw SunoException(ErrorCode.WEBVIEW_REQUIRED)
            pageUrl = SunoLinks.pageUrlForClip(clipId)
        }
        loadPreview(clipId, pageUrl)
    }

    private fun loadPreview(clipId: String, pageUrl: String): SunoPreview {
        val signedIn = hasSession()
        var apiPreview: SunoPreview? = null
        var apiStatus = 0
        var networkError: IOException? = null
        for (host in listOf(STUDIO_HOST, STUDIO_ALT_HOST)) {
            val result = try {
                getText("https://$host/api/clip/$clipId", "application/json", 2L * 1024 * 1024)
            } catch (error: SunoException) {
                if (error.code == ErrorCode.NETWORK) {
                    networkError = error.cause as? IOException
                    continue
                }
                throw error
            }
            apiStatus = result.code
            if (result.code == 200) {
                apiPreview = parseClipJson(result.body, pageUrl)
                break
            }
            if (result.code in listOf(401, 403)) break
            if (result.code in listOf(404, 410)) continue
            if (result.code == 429 || result.code >= 500) {
                throw SunoException(ErrorCode.NETWORK)
            }
        }

        var page: PageData? = null
        var pageCode = 0
        var pageNetworkError: IOException? = null
        try {
            val result = getText(pageUrl, "text/html,application/xhtml+xml", 4L * 1024 * 1024)
            pageCode = result.code
            if (result.code in 200..299) {
                page = parsePage(result.body, result.finalUrl)
            }
        } catch (error: SunoException) {
            if (error.code == ErrorCode.NETWORK) pageNetworkError = error.cause as? IOException
        }

        if (apiPreview != null) {
            val merged = page?.let { merge(apiPreview, it) } ?: apiPreview
            if (merged.originalWav.isNotEmpty() || merged.originalMp3.isNotEmpty() || merged.streams.isNotEmpty()) {
                return merged
            }
            if (!signedIn) throw SunoException(ErrorCode.LOGIN_REQUIRED)
            throw SunoException(ErrorCode.WEBVIEW_REQUIRED)
        }

        if (page != null) {
            if (page.sources.wav.isNotEmpty() || page.sources.mp3.isNotEmpty() || page.sources.streams.isNotEmpty()) {
                val artist = page.artist.ifBlank { "Suno" }
                return SunoPreview(
                    clipId = page.clipId ?: clipId,
                    pageUrl = page.finalUrl.ifBlank { pageUrl },
                    title = page.title.ifBlank { "Suno track" },
                    artist = artist,
                    handle = null,
                    coverUrl = page.coverUrl,
                    durationMs = page.durationMs,
                    lyrics = page.lyrics,
                    isPrivate = false,
                    status = "complete",
                    originalWav = page.sources.wav,
                    originalMp3 = page.sources.mp3,
                    streams = page.sources.streams,
                )
            }
        }

        if (pageCode in listOf(401, 403) || page?.isLoginPage == true || apiStatus in listOf(401, 403)) {
            throw SunoException(ErrorCode.LOGIN_REQUIRED)
        }
        if (pageCode == 404 || pageCode == 410 || page?.looksUnavailable == true) {
            throw SunoException(ErrorCode.TRACK_UNAVAILABLE)
        }
        if (networkError != null || pageNetworkError != null) throw SunoException(ErrorCode.NETWORK)
        if (page != null || apiStatus == 404) {
            throw SunoException(if (signedIn) ErrorCode.WEBVIEW_REQUIRED else ErrorCode.LOGIN_REQUIRED)
        }
        throw SunoException(ErrorCode.WEBVIEW_REQUIRED)
    }

    private fun parseClipJson(json: String, pageUrl: String): SunoPreview {
        val root = try {
            JSONObject(json)
        } catch (error: Exception) {
            throw SunoException(ErrorCode.SUNO_CHANGED, cause = error)
        }
        if (root.optBoolean("is_trashed", false)) throw SunoException(ErrorCode.TRACK_UNAVAILABLE)
        val status = root.optString("status").lowercase(Locale.ROOT)
        if (status.isNotBlank() && status != "complete") {
            if (status in setOf("error", "failed", "cancelled", "deleted")) {
                throw SunoException(ErrorCode.TRACK_UNAVAILABLE)
            }
            throw SunoException(ErrorCode.TRACK_NOT_READY)
        }
        val metadata = root.optJSONObject("metadata")
        val title = root.optString("title").trim().ifBlank { "Suno track" }
        val artist = root.optString("display_name").trim()
            .ifBlank { root.optString("handle").trim() }
            .ifBlank { "Suno" }
        val cover = root.optString("image_large_url").trim()
            .ifBlank { root.optString("image_url").trim() }
            .takeIf { it.isNotBlank() }
        val duration = metadata?.optDouble("duration", 0.0)?.takeIf { it > 0.0 }
            ?: root.optDouble("duration", 0.0).takeIf { it > 0.0 }
            ?: 0.0
        val prompt = metadata?.optString("prompt").orEmpty()
        val explicitLyrics = root.optString("lyrics").trim()
        val promptLyrics = prompt.trim().takeIf { looksLikeLyrics(it) }.orEmpty()
        val lyrics = explicitLyrics.ifBlank { promptLyrics }

        val sources = parseJsonSources(root)
        return SunoPreview(
            clipId = root.optString("id").ifBlank { SunoLinks.extractClipId(pageUrl).orEmpty() },
            pageUrl = pageUrl,
            title = title,
            artist = artist,
            handle = root.optString("handle").ifBlank { null },
            coverUrl = cover,
            durationMs = (duration * 1000.0).toLong(),
            lyrics = lyrics,
            isPrivate = !root.optBoolean("is_public", true),
            status = status,
            originalWav = sources.wav,
            originalMp3 = sources.mp3,
            streams = sources.streams,
        )
    }

    private fun parseJsonSources(root: JSONObject): ParsedSources {
        val wav = ArrayList<AudioSource>()
        val mp3 = ArrayList<AudioSource>()
        val streams = ArrayList<AudioSource>()
        fun add(rawUrl: String, contentType: String?, videoOnly: Boolean = false) {
            val clean = rawUrl.trim()
            if (clean.isBlank() || clean.contains("/api/forbidden", ignoreCase = true)) return
            val url = mediaUrl(clean)?.toString() ?: return
            val kind = if (videoOnly) SourceKind.MP4_VIDEO else classify(contentType, clean)
            val source = AudioSource(url, kind, contentType)
            when (kind) {
                SourceKind.WAV -> wav += source
                SourceKind.MP3 -> mp3 += source
                else -> streams += source
            }
        }
        val audioUrl = root.optString("audio_url")
        if (audioUrl.isNotBlank()) add(audioUrl, null)
        val media = root.optJSONArray("media_urls")
        if (media != null) {
            for (index in 0 until media.length()) {
                val item = media.optJSONObject(index) ?: continue
                val url = item.optString("url")
                val type = item.optString("content_type").takeIf { it.isNotBlank() }
                add(url, type)
            }
        }
        val video = root.optString("video_url")
        if (video.isNotBlank()) add(video, "video/mp4", videoOnly = true)
        return ParsedSources(
            wav = wav.distinctBy { it.url },
            mp3 = mp3.distinctBy { it.url },
            streams = streams.distinctBy { it.url },
        )
    }

    private fun parsePage(html: String, baseUrl: String): PageData {
        val document = Jsoup.parse(html, baseUrl)
        val canonical = document.selectFirst("link[rel=canonical]")?.absUrl("href")
        val ogTitle = document.selectFirst("meta[property=og:title]")?.attr("content").orEmpty().trim()
        val documentTitle = document.title().substringBefore(" | Suno").trim()
        val titlePart = ogTitle.ifBlank { documentTitle }
        val title = titlePart.substringBefore(" by ").trim()
        val artist = extractArtist(document, titlePart)
        val cover = document.selectFirst("meta[property=og:image]")?.attr("content")?.trim()
            ?.takeIf { it.isNotBlank() }
        val lyrics = extractLyrics(document)
        val duration = Regex("""\"duration\"\s*:\s*([0-9]+(?:\.[0-9]+)?)""")
            .find(html)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.let { (it * 1000.0).toLong() } ?: 0L
        val sources = parseHtmlSources(html)
        val url = pageUrl(baseUrl)?.toString().orEmpty()
        val lower = html.lowercase(Locale.ROOT)
        val loginPage = url.contains("/sign-in") || url.contains("/login") ||
            (title.isBlank() && lyrics.isBlank() && sources.streams.isEmpty() &&
                (lower.contains("sign in to continue") || lower.contains("sign in to view") ||
                    lower.contains("log in to continue")))
        val unavailable = lower.contains("this song is not available") ||
            lower.contains("song not found") || lower.contains("track not found") ||
            (title.isBlank() && lyrics.isBlank() && sources.streams.isEmpty() &&
                lower.contains("not found"))
        return PageData(
            finalUrl = url,
            title = title,
            artist = artist,
            coverUrl = cover,
            lyrics = lyrics,
            durationMs = duration,
            sources = sources,
            clipId = canonical?.let(SunoLinks::extractClipId),
            isLoginPage = loginPage,
            looksUnavailable = unavailable,
        )
    }

    private fun extractArtist(document: Document, titlePart: String): String {
        val description = document.selectFirst("meta[name=description]")?.attr("content").orEmpty()
        val fromDescription = Regex("""\bby\s+(.+?)\s+\(@""").find(description)?.groupValues?.getOrNull(1)?.trim()
        if (!fromDescription.isNullOrBlank()) return fromDescription
        val fromTitle = titlePart.substringAfter(" by ", "").trim()
        return fromTitle
    }

    private fun extractLyrics(document: Document): String {
        val region = document.selectFirst("div[role=region][aria-label=Lyrics]")
        if (region != null) {
            val lines = region.select("p").map { it.text().trim() }.filter { it.isNotEmpty() }
            if (lines.isNotEmpty()) return lines.joinToString("\n\n")
        }
        val fallback = document.select("p.type-xlarge.font-semibold.text-foreground-primary")
            .map { it.text().trim() }.filter { it.isNotEmpty() }
        return fallback.joinToString("\n\n")
    }

    private fun parseHtmlSources(html: String): ParsedSources {
        val cleaned = html.replace("\\/", "/")
        val wav = ArrayList<AudioSource>()
        val mp3 = ArrayList<AudioSource>()
        val streams = ArrayList<AudioSource>()
        val pattern = Regex(
            """https?://[^"'\s<>\\]+?\.(?:mp3|wav|m4a|mp4|webm)(?:\?[^"'\s<>\\]*)?""",
            RegexOption.IGNORE_CASE,
        )
        pattern.findAll(cleaned).forEach { match ->
            val raw = match.value
            if (raw.contains("/api/forbidden", ignoreCase = true)) return@forEach
            val url = mediaUrl(raw)?.toString() ?: return@forEach
            val kind = classify(null, raw)
            val source = AudioSource(url, kind)
            when (kind) {
                SourceKind.WAV -> wav += source
                SourceKind.MP3 -> mp3 += source
                else -> streams += source
            }
        }
        return ParsedSources(
            wav = wav.distinctBy { it.url },
            mp3 = mp3.distinctBy { it.url },
            streams = streams.distinctBy { it.url },
        )
    }

    private fun merge(api: SunoPreview, page: PageData): SunoPreview {
        val sources = ParsedSources(api.originalWav, api.originalMp3, api.streams)
            .merged(page.sources)
        return api.copy(
            pageUrl = page.finalUrl.ifBlank { api.pageUrl },
            title = api.title.ifBlank { page.title },
            artist = if (api.artist.isBlank() || api.artist == "Suno") page.artist.ifBlank { api.artist } else api.artist,
            coverUrl = api.coverUrl ?: page.coverUrl,
            durationMs = if (api.durationMs > 0) api.durationMs else page.durationMs,
            lyrics = if (page.lyrics.isNotBlank()) page.lyrics else api.lyrics,
            originalWav = sources.wav,
            originalMp3 = sources.mp3,
            streams = sources.streams,
        )
    }

    suspend fun extractWithWeb(web: WebExtraction): SunoPreview = withContext(Dispatchers.IO) {
        val normalized = SunoLinks.normalize(web.url) ?: throw SunoException(ErrorCode.INVALID_LINK)
        val clipId = SunoLinks.extractClipId(normalized)
        if (clipId != null) {
            val fromApi = runCatching { loadPreview(clipId, SunoLinks.pageUrlForClip(clipId)) }
            fromApi.getOrNull()?.let { preview ->
                if (preview.candidates(AudioFormat.MP3).isNotEmpty() || preview.candidates(AudioFormat.WAV).isNotEmpty()) {
                    return@withContext preview
                }
            }
        }
        val pageHtml = runCatching {
            val result = getText(normalized, "text/html,application/xhtml+xml", 4L * 1024 * 1024)
            if (result.code in 200..299) parsePage(result.body, result.finalUrl) else null
        }.getOrNull()
        val webSources = parseWebSources(web.audioUrls)
        val sources = (pageHtml?.sources ?: ParsedSources()).merged(webSources)
        val titlePart = web.title.substringBefore(" | Suno").trim()
        val title = titlePart.substringBefore(" by ").trim().ifBlank { pageHtml?.title.orEmpty() }.ifBlank { "Suno track" }
        val artist = web.artist.trim().ifBlank {
            titlePart.substringAfter(" by ", "").trim().ifBlank { pageHtml?.artist.orEmpty() }
        }.ifBlank { "Suno" }
        val lyrics = pageHtml?.lyrics?.ifBlank { web.lyrics } ?: web.lyrics
        val cover = web.image.trim().takeIf { it.isNotBlank() } ?: pageHtml?.coverUrl
        if (sources.wav.isEmpty() && sources.mp3.isEmpty() && sources.streams.isEmpty()) {
            val auth = hasSession()
            throw SunoException(if (auth) ErrorCode.WEBVIEW_REQUIRED else ErrorCode.LOGIN_REQUIRED)
        }
        SunoPreview(
            clipId = clipId ?: pageHtml?.clipId ?: "",
            pageUrl = normalized,
            title = title,
            artist = artist,
            handle = null,
            coverUrl = cover,
            durationMs = pageHtml?.durationMs ?: 0L,
            lyrics = lyrics,
            isPrivate = false,
            status = "complete",
            originalWav = sources.wav,
            originalMp3 = sources.mp3,
            streams = sources.streams,
        )
    }

    private fun parseWebSources(urls: List<String>): ParsedSources {
        val wav = ArrayList<AudioSource>()
        val mp3 = ArrayList<AudioSource>()
        val streams = ArrayList<AudioSource>()
        urls.forEach { raw ->
            if (raw.contains("/api/forbidden", ignoreCase = true)) return@forEach
            val url = mediaUrl(raw.trim())?.toString() ?: return@forEach
            val kind = classify(null, url)
            val source = AudioSource(url, kind)
            when (kind) {
                SourceKind.WAV -> wav += source
                SourceKind.MP3 -> mp3 += source
                else -> streams += source
            }
        }
        return ParsedSources(wav, mp3, streams)
    }

    private fun classify(contentType: String?, url: String): SourceKind {
        val ct = contentType.orEmpty().lowercase(Locale.ROOT)
        val path = url.substringBefore('?').lowercase(Locale.ROOT)
        return when {
            ct.contains("wav") || path.endsWith(".wav") -> SourceKind.WAV
            ct.contains("mpeg") || ct.contains("mp3") || path.endsWith(".mp3") -> SourceKind.MP3
            ct.contains("webm") || path.endsWith(".webm") -> SourceKind.WEBM
            ct.startsWith("video/") || path.endsWith(".mp4") -> SourceKind.MP4_VIDEO
            ct.contains("m4a") || ct.contains("mp4") || ct.contains("opus") ||
                path.endsWith(".m4a") -> SourceKind.M4A_OPUS
            else -> SourceKind.UNKNOWN
        }
    }

    private fun looksLikeLyrics(text: String): Boolean {
        if (text.length < 24) return false
        return text.contains('\n') || (text.contains('[') && text.contains(']'))
    }
}

