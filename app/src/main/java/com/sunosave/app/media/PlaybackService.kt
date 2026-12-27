package com.sunosave.app.media

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.sunosave.app.MainActivity
import com.sunosave.app.R
import com.sunosave.app.localizedBaseContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class PlaybackService : MediaSessionService() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(localizedBaseContext(newBase))
    }

    private var player: ExoPlayer? = null
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var ticker: Job? = null
    private var queue: List<PlayerTrack> = emptyList()

    override fun onCreate() {
        super.onCreate()
        NotificationChannels.ensure(this)
        configureNotification()
        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()
        val exoPlayer = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player = exoPlayer
        val pendingIntent = PendingIntent.getActivity(
            this,
            11,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        session = MediaSession.Builder(this, exoPlayer)
            .setSessionActivity(pendingIntent)
            .build()
        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = publish()
            override fun onPlaybackStateChanged(playbackState: Int) = publish()
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = publish()
            override fun onPlayerError(error: PlaybackException) {
                PlayerCenter.markError()
            }
        })
        ticker = scope.launch {
            while (isActive) {
                publish()
                delay(500)
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun configureNotification() {
        val provider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(NotificationChannels.PLAYBACK)
            .setChannelName(R.string.channel_playback)
            .setNotificationId(101)
            .build()
        setMediaNotificationProvider(provider)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SET_QUEUE -> setQueue(intent)
            ACTION_TOGGLE -> toggle()
            ACTION_PLAY -> player?.play()
            ACTION_PAUSE -> player?.pause()
            ACTION_NEXT -> player?.seekToNextMediaItem()
            ACTION_PREVIOUS -> previous()
            ACTION_SEEK -> intent.getLongExtra(EXTRA_SEEK_MS, 0L).let { player?.seekTo(it) }
            ACTION_STOP -> stopPlayback()
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun setQueue(intent: Intent) {
        val raw = intent.getStringExtra(EXTRA_QUEUE) ?: return
        val index = intent.getIntExtra(EXTRA_INDEX, 0)
        val parsed = runCatching {
            val array = JSONArray(raw)
            buildList {
                for (position in 0 until array.length()) {
                    array.optJSONObject(position)?.let { add(PlayerTrack.fromJson(it)) }
                }
            }
        }.getOrNull().orEmpty()
        val exoPlayer = player ?: return
        if (parsed.isEmpty()) return
        queue = parsed
        val mediaItems = parsed.map { track ->
            val artwork = track.coverPath?.let { File(it) }?.takeIf { it.isFile }
            MediaItem.Builder()
                .setMediaId(track.id.toString())
                .setUri(Uri.parse(track.audioUri))
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(track.title)
                        .setArtist(track.artist)
                        .setArtworkUri(artwork?.let { Uri.fromFile(it) })
                        .setIsPlayable(true)
                        .build(),
                )
                .build()
        }
        exoPlayer.setMediaItems(mediaItems, index.coerceIn(mediaItems.indices), 0L)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        publish()
    }

    private fun toggle() {
        val exoPlayer = player ?: return
        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
    }

    private fun previous() {
        val exoPlayer = player ?: return
        if (exoPlayer.currentPosition > 3_000L) {
            exoPlayer.seekTo(0L)
        } else {
            exoPlayer.seekToPreviousMediaItem()
        }
    }

    private fun publish() {
        val exoPlayer = player ?: return
        if (queue.isEmpty()) return
        val currentIndex = exoPlayer.currentMediaItemIndex
        val currentTrack = queue.getOrNull(currentIndex)
        val position = exoPlayer.currentPosition.coerceAtLeast(0L)
        val duration = exoPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L }
            ?: currentTrack?.durationMs ?: 0L
        PlayerCenter.publish(
            PlayerUiState(
                queue = queue,
                index = currentIndex,
                isPlaying = exoPlayer.isPlaying,
                positionMs = position,
                durationMs = duration,
                error = PlayerCenter.state.value.error,
            ),
        )
    }

    private fun stopPlayback() {
        player?.stop()
        stopSelf()
    }

    override fun onDestroy() {
        ticker?.cancel()
        scope.cancel()
        session?.release()
        session = null
        player?.release()
        player = null
        PlayerCenter.publish(PlayerUiState())
        super.onDestroy()
    }

    companion object {
        const val ACTION_SET_QUEUE = "com.sunosave.app.action.SET_QUEUE"
        const val ACTION_TOGGLE = "com.sunosave.app.action.TOGGLE"
        const val ACTION_PLAY = "com.sunosave.app.action.PLAY"
        const val ACTION_PAUSE = "com.sunosave.app.action.PAUSE"
        const val ACTION_NEXT = "com.sunosave.app.action.NEXT"
        const val ACTION_PREVIOUS = "com.sunosave.app.action.PREVIOUS"
        const val ACTION_SEEK = "com.sunosave.app.action.SEEK"
        const val ACTION_STOP = "com.sunosave.app.action.STOP"
        const val EXTRA_QUEUE = "queue"
        const val EXTRA_INDEX = "index"
        const val EXTRA_SEEK_MS = "seek_ms"
    }
}
