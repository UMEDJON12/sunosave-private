package com.sunosave.app.media

import com.sunosave.app.AudioFormat
import com.sunosave.app.AudioSource
import com.sunosave.app.DownloadPhase
import com.sunosave.app.ErrorCode
import com.sunosave.app.SaveFolder
import com.sunosave.app.SourceKind
import com.sunosave.app.SunoPreview
import org.json.JSONArray
import org.json.JSONObject

data class DownloadRequest(
    val clipId: String,
    val pageUrl: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val lyrics: String,
    val coverUrl: String?,
    val format: AudioFormat,
    val saveTxt: Boolean,
    val folder: SaveFolder,
    val originalWav: List<AudioSource>,
    val originalMp3: List<AudioSource>,
    val streams: List<AudioSource>,
) {
    fun previewLike(): SunoPreview = SunoPreview(
        clipId = clipId,
        pageUrl = pageUrl,
        title = title,
        artist = artist,
        handle = null,
        coverUrl = coverUrl,
        durationMs = durationMs,
        lyrics = lyrics,
        isPrivate = false,
        status = "complete",
        originalWav = originalWav,
        originalMp3 = originalMp3,
        streams = streams,
    )

    fun toJson(): String = JSONObject().apply {
        put("clipId", clipId)
        put("pageUrl", pageUrl)
        put("title", title)
        put("artist", artist)
        put("durationMs", durationMs)
        put("lyrics", lyrics)
        put("coverUrl", coverUrl ?: JSONObject.NULL)
        put("format", format.name)
        put("saveTxt", saveTxt)
        put("folder", folder.name)
        put("originalWav", originalWav.toSourcesJson())
        put("originalMp3", originalMp3.toSourcesJson())
        put("streams", streams.toSourcesJson())
    }.toString()

    companion object {
        fun fromPreview(
            preview: SunoPreview,
            format: AudioFormat,
            saveTxt: Boolean,
            folder: SaveFolder,
        ): DownloadRequest = DownloadRequest(
            clipId = preview.clipId,
            pageUrl = preview.pageUrl,
            title = preview.title,
            artist = preview.artist,
            durationMs = preview.durationMs,
            lyrics = preview.lyrics,
            coverUrl = preview.coverUrl,
            format = format,
            saveTxt = saveTxt,
            folder = folder,
            originalWav = preview.originalWav,
            originalMp3 = preview.originalMp3,
            streams = preview.streams,
        )

        fun fromJson(json: String): DownloadRequest {
            val root = JSONObject(json)
            return DownloadRequest(
                clipId = root.getString("clipId"),
                pageUrl = root.optString("pageUrl"),
                title = root.getString("title"),
                artist = root.optString("artist"),
                durationMs = root.optLong("durationMs", 0L),
                lyrics = root.optString("lyrics"),
                coverUrl = root.optString("coverUrl").takeIf { it.isNotBlank() && it != "null" },
                format = AudioFormat.valueOf(root.getString("format")),
                saveTxt = root.optBoolean("saveTxt", true),
                folder = SaveFolder.valueOf(root.optString("folder", SaveFolder.MUSIC.name)),
                originalWav = root.optJSONArray("originalWav").toSources(),
                originalMp3 = root.optJSONArray("originalMp3").toSources(),
                streams = root.optJSONArray("streams").toSources(),
            )
        }

    }
}

sealed interface DownloadUiState {
    data object Idle : DownloadUiState
    data class Running(
        val phase: DownloadPhase,
        val percent: Int,
        val title: String,
    ) : DownloadUiState
    data class Completed(
        val trackId: Long,
        val title: String,
        val folderName: String,
        val textFallback: Boolean,
    ) : DownloadUiState
    data class Failed(
        val code: ErrorCode,
        val title: String,
    ) : DownloadUiState
    data class Cancelled(val title: String) : DownloadUiState
}

private fun List<AudioSource>.toSourcesJson(): JSONArray = JSONArray().also { array ->
    forEach { source ->
        array.put(JSONObject().apply {
            put("url", source.url)
            put("kind", source.kind.name)
            put("contentType", source.contentType ?: JSONObject.NULL)
        })
    }
}

private fun JSONArray?.toSources(): List<AudioSource> {
    if (this == null) return emptyList()
    return buildList {
        for (index in 0 until length()) {
            val item = optJSONObject(index) ?: continue
            val url = item.optString("url")
            if (url.isBlank()) continue
            add(
                AudioSource(
                    url = url,
                    kind = runCatching { SourceKind.valueOf(item.optString("kind")) }
                        .getOrDefault(SourceKind.UNKNOWN),
                    contentType = item.optString("contentType").takeIf { it.isNotBlank() && it != "null" },
                ),
            )
        }
    }
}
