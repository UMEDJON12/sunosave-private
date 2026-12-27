package com.sunosave.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.rememberCoroutineScope
import com.sunosave.app.R
import com.sunosave.app.SunoViewModel
import com.sunosave.app.media.PlayerCenter
import com.sunosave.app.media.PlayerTrack
import com.sunosave.app.media.PlayerUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun PlayerScreen(viewModel: SunoViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by viewModel.playerState.collectState()
    val allTracks by viewModel.allTracks.collectState()
    val current = state.current
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    var drag by remember { mutableStateOf<Float?>(null) }
    var seekJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(current?.id) {
        drag = null
        seekJob?.cancel()
        seekJob = null
    }
    if (current == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val lyrics = allTracks.firstOrNull { it.id == current.id }?.lyrics.orEmpty()
    val durationMs = state.durationMs.coerceAtLeast(0L)
    val maxSeconds = (durationMs / 1000f).coerceAtLeast(1f)
    val shownMs = ((drag?.times(1000f))?.toLong() ?: state.positionMs)
        .coerceIn(0L, if (durationMs > 0L) durationMs else Long.MAX_VALUE)

    Scaffold(
        topBar = {
            SunoTopBar(
                title = stringResource(R.string.player_title),
                onBack = onBack,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (showLyrics) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp),
                ) {
                    if (lyrics.isBlank()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                stringResource(R.string.player_no_lyrics),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        Text(
                            text = lyrics,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(18.dp),
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(292.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CoverImage(
                        model = current.coverPath?.let { File(it) },
                        description = stringResource(R.string.cd_cover, current.title),
                        modifier = Modifier.size(270.dp),
                        shape = MaterialTheme.shapes.extraLarge,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !showLyrics,
                    onClick = { showLyrics = false },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.player_cover))
                }
                SegmentedButton(
                    selected = showLyrics,
                    onClick = { showLyrics = true },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.player_lyrics))
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = current.title,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = current.artist.ifBlank { stringResource(R.string.player_unknown_artist) },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = stringResource(
                    R.string.player_position,
                    formatDuration(shownMs),
                    formatDuration(durationMs),
                ),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val sliderLabel = stringResource(R.string.cd_slider)
            Slider(
                value = (drag ?: (state.positionMs / 1000f)).coerceIn(0f, maxSeconds),
                onValueChange = { value ->
                    drag = value
                    seekJob?.cancel()
                    seekJob = scope.launch {
                        delay(150)
                        PlayerCenter.seekTo(context, (value * 1000f).toLong())
                    }
                },
                onValueChangeFinished = {
                    drag?.let { PlayerCenter.seekTo(context, (it * 1000f).toLong()) }
                    seekJob?.cancel()
                    seekJob = null
                    drag = null
                },
                enabled = durationMs > 0L,
                valueRange = 0f..maxSeconds,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = sliderLabel },
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { PlayerCenter.previous(context) },
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(
                        Icons.Default.SkipPrevious,
                        contentDescription = stringResource(R.string.action_previous),
                        modifier = Modifier.size(34.dp),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(74.dp),
                ) {
                    IconButton(
                        onClick = { PlayerCenter.toggle(context) },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Icon(
                            if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = stringResource(
                                if (state.isPlaying) R.string.action_pause else R.string.action_play,
                            ),
                            modifier = Modifier.size(40.dp),
                        )
                    }
                }
                Spacer(Modifier.width(14.dp))
                IconButton(
                    onClick = { PlayerCenter.next(context) },
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(
                        Icons.Default.SkipNext,
                        contentDescription = stringResource(R.string.action_next),
                        modifier = Modifier.size(34.dp),
                    )
                }
            }
            if (state.error) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.player_error),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (showLyrics && lyrics.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                TextButton(onClick = { viewModel.shareText(lyrics) }) {
                    Text(stringResource(R.string.lyrics_copy))
                }
            }
            Spacer(Modifier.height(22.dp))
        }
    }
}

@Composable
fun MiniPlayer(state: PlayerUiState, onOpen: () -> Unit) {
    val context = LocalContext.current
    val current = state.current ?: return
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = stringResource(R.string.cd_player),
                role = Role.Button,
                onClick = onOpen,
            ),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 3.dp,
        shadowElevation = 4.dp,
        shape = MaterialTheme.shapes.large,
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverImage(
                model = current.coverPath?.let { File(it) },
                description = stringResource(R.string.cd_cover, current.title),
                modifier = Modifier.size(48.dp),
                shape = MaterialTheme.shapes.small,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = current.title.ifBlank { stringResource(R.string.player_mini_unknown) },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = current.artist.ifBlank { stringResource(R.string.player_unknown_artist) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = { PlayerCenter.previous(context) },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    Icons.Default.SkipPrevious,
                    contentDescription = stringResource(R.string.action_previous),
                )
            }
            IconButton(
                onClick = { PlayerCenter.toggle(context) },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = stringResource(
                        if (state.isPlaying) R.string.action_pause else R.string.action_play,
                    ),
                )
            }
            IconButton(
                onClick = { PlayerCenter.next(context) },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    Icons.Default.SkipNext,
                    contentDescription = stringResource(R.string.action_next),
                )
            }
        }
    }
}
