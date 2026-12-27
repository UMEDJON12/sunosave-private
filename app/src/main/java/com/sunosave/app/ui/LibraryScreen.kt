package com.sunosave.app.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.sunosave.app.AudioFormat
import com.sunosave.app.R
import com.sunosave.app.SortMode
import com.sunosave.app.SunoViewModel
import com.sunosave.app.TrackEntity
import java.io.File

@Composable
fun LibraryScreen(viewModel: SunoViewModel) {
    val context = LocalContext.current
    val tracks by viewModel.visibleTracks.collectState()
    val player by viewModel.playerState.collectState()
    var sortExpanded by remember { mutableStateOf(false) }
    var lyricsTrack by remember { mutableStateOf<TrackEntity?>(null) }
    var deleteTrack by remember { mutableStateOf<TrackEntity?>(null) }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = viewModel.libraryQuery,
            onValueChange = viewModel::updateQuery,
            label = { Text(stringResource(R.string.library_search_hint)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (viewModel.libraryQuery.isNotEmpty()) {
                    IconButton(onClick = { viewModel.updateQuery("") }) {
                        Icon(
                            Icons.Default.Clear,
                            contentDescription = stringResource(R.string.cd_search_clear),
                        )
                    }
                }
            },
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.library_count, tracks.size),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Box {
                TextButton(onClick = { sortExpanded = true }) {
                    Icon(
                        Icons.Default.Sort,
                        contentDescription = stringResource(R.string.cd_sort),
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(
                            when (viewModel.sortMode) {
                                SortMode.DATE -> R.string.library_sort_date
                                SortMode.TITLE -> R.string.library_sort_title
                            },
                        ),
                    )
                }
                DropdownMenu(
                    expanded = sortExpanded,
                    onDismissRequest = { sortExpanded = false },
                ) {
                    SortMenuItem(
                        label = stringResource(R.string.library_sort_date),
                        selected = viewModel.sortMode == SortMode.DATE,
                        onClick = {
                            viewModel.changeSortMode(SortMode.DATE)
                            sortExpanded = false
                        },
                    )
                    SortMenuItem(
                        label = stringResource(R.string.library_sort_title),
                        selected = viewModel.sortMode == SortMode.TITLE,
                        onClick = {
                            viewModel.changeSortMode(SortMode.TITLE)
                            sortExpanded = false
                        },
                    )
                }
            }
        }
        Box(Modifier.weight(1f)) {
            if (tracks.isEmpty() && viewModel.libraryQuery.isBlank()) {
                EmptyState(
                    title = stringResource(R.string.library_empty_title),
                    message = stringResource(R.string.library_empty_message),
                    modifier = Modifier.align(Alignment.Center),
                )
            } else if (tracks.isEmpty()) {
                EmptyState(
                    title = stringResource(R.string.library_no_results),
                    message = stringResource(R.string.library_no_results_message),
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp, top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(tracks, key = { it.id }) { track ->
                        val index = tracks.indexOf(track)
                        TrackCard(
                            track = track,
                            playing = player.current?.id == track.id,
                            onPlay = { viewModel.play(tracks, index) },
                            onShare = { shareTrack(context, track) },
                            onLyrics = { lyricsTrack = track },
                            onDelete = { deleteTrack = track },
                        )
                    }
                }
            }
        }
    }

    lyricsTrack?.let { track ->
        LyricsDialog(track = track, onDismiss = { lyricsTrack = null }, onCopy = { viewModel.shareText(track.lyrics) })
    }
    deleteTrack?.let { track ->
        DeleteDialog(
            track = track,
            onDismiss = { deleteTrack = null },
            onDeleteFile = {
                viewModel.deleteTrack(track, true)
                deleteTrack = null
            },
            onRemoveOnly = {
                viewModel.deleteTrack(track, false)
                deleteTrack = null
            },
        )
    }
}

@Composable
private fun SortMenuItem(label: String, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        onClick = onClick,
        trailingIcon = {
            if (selected) Icon(Icons.Default.Check, contentDescription = null)
        },
    )
}

@Composable
private fun TrackCard(
    track: TrackEntity,
    playing: Boolean,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onLyrics: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val cardColor = if (playing) MaterialTheme.colorScheme.primaryContainer
    else MaterialTheme.colorScheme.surface
    val contentColor = if (playing) MaterialTheme.colorScheme.onPrimaryContainer
    else MaterialTheme.colorScheme.onSurface
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = stringResource(R.string.cd_play_track),
                role = Role.Button,
                onClick = onPlay,
            ),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = cardColor, contentColor = contentColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 14.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CoverImage(
                    model = track.coverPath?.let { File(it) },
                    description = stringResource(R.string.cd_cover, track.title),
                    modifier = Modifier.size(78.dp),
                    shape = MaterialTheme.shapes.medium,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = contentColor.copy(alpha = 0.74f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = listOf(
                            formatLabel(track),
                            trackSourceLabel(track),
                            formatDuration(track.durationMs),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.78f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = listOf(
                            formatDate(context, track.savedAt),
                            formatBytes(context, track.sizeBytes),
                            stringResource(if (track.lyrics.isNotBlank()) R.string.library_has_lyrics else R.string.library_no_lyrics),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.68f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                IconButton(onClick = onLyrics) {
                    Icon(
                        Icons.Default.List,
                        contentDescription = stringResource(R.string.cd_lyrics, track.title),
                    )
                }
                IconButton(onClick = onShare) {
                    Icon(
                        Icons.Default.Share,
                        contentDescription = stringResource(R.string.cd_share),
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = stringResource(R.string.cd_delete, track.title),
                    )
                }
            }
        }
    }
}

@Composable
private fun formatLabel(track: TrackEntity): String = stringResource(
    if (track.trackFormat == AudioFormat.WAV) R.string.home_format_wav else R.string.home_format_mp3,
)

@Composable
private fun LyricsDialog(
    track: TrackEntity,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.lyrics_title)) },
        text = {
            Column {
                Text(
                    track.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                val body = if (track.lyrics.isNotBlank()) {
                    track.lyrics
                } else {
                    stringResource(R.string.lyrics_empty)
                }
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onCopy,
                enabled = track.lyrics.isNotBlank(),
            ) {
                Text(stringResource(R.string.lyrics_copy))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}

@Composable
private fun DeleteDialog(
    track: TrackEntity,
    onDismiss: () -> Unit,
    onDeleteFile: () -> Unit,
    onRemoveOnly: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
        ) {
            Column(Modifier.padding(24.dp)) {
                Text(
                    stringResource(R.string.delete_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.delete_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    track.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = onDeleteFile,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.delete_file))
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onRemoveOnly,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.delete_list))
                }
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    }
}

private fun shareTrack(context: Context, track: TrackEntity) {
    val uri = Uri.parse(track.audioUri)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = track.mimeType.ifBlank { "audio/mpeg" }
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri(context.getString(R.string.library_share), uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(
            Intent.createChooser(send, context.getString(R.string.library_share)),
        )
    }.onFailure {
        Toast.makeText(context, R.string.library_play_failed, Toast.LENGTH_SHORT).show()
    }
}
