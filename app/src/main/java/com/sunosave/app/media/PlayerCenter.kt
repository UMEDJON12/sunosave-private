package com.sunosave.app.media

import android.content.Context
import android.content.Intent
import com.sunosave.app.TrackEntity
import org.json.JSONArray
import org.json.JSONObject

data class PlayerTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val audioUri: String,
    val coverPath: String?,
    val durationMs: Long,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("artist", artist)
        put("audioUri", audioUri)
        put("coverPath", coverPath ?: JSONObject.NULL)
        put("durationMs", durationMs)
    }

    companion object {
        fun fromJson(root: JSONObject): PlayerTrack = PlayerTrack(
            id = root.optLong("id", -1L),
            title = root.optString("title"),
            artist = root.optString("artist"),
            audioUri = root.optString("audioUri"),
            coverPath = root.optString("coverPath").takeIf { it.isNotBlank() && it != "null" },
            durationMs = root.optLong("durationMs", 0L),
        )

        fun fromEntity(track: TrackEntity) = PlayerTrack(
            id = track.id,
            title = track.title,
            artist = track.artist,
            audioUri = track.audioUri,
            coverPath = track.coverPath,
            durationMs = track.durationMs,
        )
    }
}

data class PlayerUiState(
    val queue: List<PlayerTrack> = emptyList(),
    val index: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val error: Boolean = false,
) {
    val current: PlayerTrack? get() = queue.getOrNull(index)
}

object PlayerCenter {
    private val _state = kotlinx.coroutines.flow.MutableStateFlow(PlayerUiState())
    val state: kotlinx.coroutines.flow.StateFlow<PlayerUiState> = _state

    fun startQueue(context: Context, tracks: List<TrackEntity>, index: Int) {
        if (tracks.isEmpty() || index !in tracks.indices) return
        val queue = tracks.map { PlayerTrack.fromEntity(it) }
        _state.value = PlayerUiState(
            queue = queue,
            index = index,
            isPlaying = true,
            durationMs = tracks[index].durationMs,
            positionMs = 0L,
            error = false,
        )
        val array = JSONArray()
        queue.forEach { array.put(it.toJson()) }
        val intent = Intent(context, PlaybackService::class.java)
            .setAction(PlaybackService.ACTION_SET_QUEUE)
            .putExtra(PlaybackService.EXTRA_QUEUE, array.toString())
            .putExtra(PlaybackService.EXTRA_INDEX, index)
        runCatching { context.startService(intent) }
    }

    fun toggle(context: Context) {
        val state = _state.value
        _state.value = state.copy(isPlaying = !state.isPlaying, error = false)
        send(context, PlaybackService.ACTION_TOGGLE)
    }

    fun play(context: Context) {
        _state.value = _state.value.copy(isPlaying = true, error = false)
        send(context, PlaybackService.ACTION_PLAY)
    }

    fun pause(context: Context) {
        _state.value = _state.value.copy(isPlaying = false)
        send(context, PlaybackService.ACTION_PAUSE)
    }

    fun next(context: Context) = send(context, PlaybackService.ACTION_NEXT)
    fun previous(context: Context) = send(context, PlaybackService.ACTION_PREVIOUS)
    fun stop(context: Context) = send(context, PlaybackService.ACTION_STOP)

    fun seekTo(context: Context, positionMs: Long) {
        val state = _state.value
        val clamped = positionMs.coerceIn(0L, state.durationMs.coerceAtLeast(0L))
        _state.value = state.copy(positionMs = clamped)
        val intent = Intent(context, PlaybackService::class.java)
            .setAction(PlaybackService.ACTION_SEEK)
            .putExtra(PlaybackService.EXTRA_SEEK_MS, clamped)
        runCatching { context.startService(intent) }
    }

    private fun send(context: Context, action: String) {
        val intent = Intent(context, PlaybackService::class.java).setAction(action)
        runCatching { context.startService(intent) }
    }

    internal fun publish(state: PlayerUiState) {
        _state.value = state
    }

    internal fun markError() {
        _state.value = _state.value.copy(isPlaying = false, error = true)
    }
}
