package com.sunosave.app.extract

import java.net.URI
import java.util.Locale

object SunoLinks {
    private val uuid = Regex(
        "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}",
    )
    private val token = Regex(
        """(?i)(?:https?://)?(?:www\.)?suno\.com/[^\s<>"']+""",
    )
    private val trailing = charArrayOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '"', '\'', '»')

    fun findFirst(text: String): String? =
        token.findAll(text)
            .map { it.value.trimEnd(*trailing) }
            .firstNotNullOfOrNull(::normalize)

    fun normalize(input: String): String? {
        val trimmed = input.trim().trimEnd(*trailing)
        if (trimmed.isEmpty()) return null
        val withScheme = when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("http://", ignoreCase = true) ->
                "https://" + trimmed.substring("http://".length)
            trimmed.startsWith("suno.com/", ignoreCase = true) ||
                trimmed.startsWith("www.suno.com/", ignoreCase = true) -> "https://$trimmed"
            else -> return null
        }
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() != "https") return null
        if (uri.userInfo != null) return null
        if (uri.port != -1 && uri.port != 443) return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (host != "suno.com" && !host.endsWith(".suno.com")) return null
        val path = uri.path.orEmpty().trimEnd('/')
        if (path.isEmpty()) return null
        if (extractClipIdFromPath(path) == null && !path.startsWith("/s/")) return null
        if (path.startsWith("/s/") && path.length <= 3) return null
        return buildString {
            append("https://suno.com")
            append(path)
            uri.rawQuery?.let { append('?').append(it) }
        }
    }

    fun extractClipId(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        return extractClipIdFromPath(uri.path.orEmpty())
    }

    private fun extractClipIdFromPath(path: String): String? =
        uuid.find(path)?.value

    fun isShortLink(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return uri.path.orEmpty().startsWith("/s/") && extractClipIdFromPath(uri.path.orEmpty()) == null
    }

    fun pageUrlForClip(id: String): String = "https://suno.com/song/$id"
}
