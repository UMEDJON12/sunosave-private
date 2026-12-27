package com.sunosave.app.ui

import android.Manifest
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sunosave.app.AppSettings
import com.sunosave.app.AudioFormat
import com.sunosave.app.DownloadPhase
import com.sunosave.app.ErrorCode
import com.sunosave.app.R
import com.sunosave.app.SunoPreview
import com.sunosave.app.SunoViewModel
import com.sunosave.app.media.DownloadUiState
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun HomeScreen(
    viewModel: SunoViewModel,
    settings: AppSettings,
    onOpenAccount: (Boolean) -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val context = LocalContext.current
    val downloadState by viewModel.downloadState.collectState()
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    val preview = viewModel.preview
    val format = viewModel.selectedFormat
    val storagePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) viewModel.startDownload()
        else Toast.makeText(context, R.string.toast_storage_permission, Toast.LENGTH_SHORT).show()
    }
    val startDownload = {
        if (Build.VERSION.SDK_INT <= 28 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            viewModel.startDownload()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            HeroHeader()
        }
        item {
            InfoCard {
                Column(Modifier.padding(16.dp)) {
                    OutlinedTextField(
                        value = viewModel.urlText,
                        onValueChange = viewModel::setUrl,
                        label = { Text(stringResource(R.string.home_url_label)) },
                        placeholder = { Text(stringResource(R.string.home_url_placeholder)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { viewModel.loadPreview() }),
                        shape = MaterialTheme.shapes.medium,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = {
                                val text = clipboard?.primaryClip?.getItemAt(0)
                                    ?.coerceToText(context)?.toString()
                                viewModel.pasteFromClipboard(text)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Default.ContentPaste, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.action_paste))
                        }
                        Button(
                            onClick = viewModel::loadPreview,
                            enabled = !viewModel.previewLoading,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.action_show_track))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.home_url_invalid_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (viewModel.previewLoading) {
            item {
                InfoCard {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(22.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(16.dp))
                        Text(
                            stringResource(R.string.home_loading),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }
            }
        }

        val previewError = viewModel.previewError
        if (previewError != null) {
            item {
                ErrorCard(
                    code = previewError,
                    onRetry = { viewModel.retry() },
                    onAccount = if (previewError == ErrorCode.LOGIN_REQUIRED) {
                        { onOpenAccount(true) }
                    } else {
                        null
                    },
                )
            }
        }

        if (preview != null) {
            item {
                PreviewCard(
                    preview = preview,
                    format = format,
                    onFormatChange = viewModel::selectFormat,
                    onDownload = startDownload,
                )
            }
        }

        val currentDownload = downloadState
        if (currentDownload !is DownloadUiState.Idle && preview != null) {
            item {
                when (currentDownload) {
                    is DownloadUiState.Running -> DownloadProgressCard(
                        state = currentDownload,
                        onCancel = viewModel::cancelDownload,
                    )
                    is DownloadUiState.Completed -> DownloadCompletedCard(
                        state = currentDownload,
                        onOpenLibrary = onOpenLibrary,
                    )
                    is DownloadUiState.Failed -> ErrorCard(
                        code = currentDownload.code,
                        onRetry = startDownload,
                        onAccount = if (currentDownload.code == ErrorCode.LOGIN_REQUIRED) {
                            { onOpenAccount(true) }
                        } else {
                            null
                        },
                    )
                    is DownloadUiState.Cancelled -> Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.home_download_cancelled),
                            modifier = Modifier.padding(18.dp),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                    DownloadUiState.Idle -> Unit
                }
            }
        }

        if (preview != null) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.settings_local_only),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroHeader() {
    val start = MaterialTheme.colorScheme.primary
    val end = MaterialTheme.colorScheme.secondary
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(154.dp)
            .clip(RoundedCornerShape(30.dp))
            .background(Brush.linearGradient(listOf(start, end)))
            .padding(22.dp),
    ) {
        Column(Modifier.align(Alignment.CenterStart)) {
            Text(
                text = stringResource(R.string.home_hero_title),
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.home_hero_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.88f),
            )
        }
        Icon(
            imageVector = Icons.Default.MusicNote,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.18f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(112.dp),
        )
    }
}

@Composable
private fun PreviewCard(
    preview: SunoPreview,
    format: AudioFormat,
    onFormatChange: (AudioFormat) -> Unit,
    onDownload: () -> Unit,
) {
    InfoCard {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CoverImage(
                    model = preview.coverUrl,
                    description = stringResource(R.string.home_cover_desc, preview.title),
                    modifier = Modifier.size(108.dp),
                    shape = RoundedCornerShape(20.dp),
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = preview.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = preview.artist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetaPill(
                            icon = Icons.Default.MusicNote,
                            text = formatDuration(preview.durationMs),
                        )
                        MetaPill(
                            icon = if (preview.hasLyrics) Icons.Default.CheckCircle else Icons.Default.Close,
                            text = stringResource(
                                if (preview.hasLyrics) R.string.home_lyrics_available else R.string.home_lyrics_missing,
                            ),
                        )
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = stringResource(R.string.home_format_label),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = format == AudioFormat.MP3,
                    onClick = { onFormatChange(AudioFormat.MP3) },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.home_format_mp3))
                        Text(
                            stringResource(R.string.home_format_mp3_desc),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                SegmentedButton(
                    selected = format == AudioFormat.WAV,
                    onClick = { onFormatChange(AudioFormat.WAV) },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.home_format_wav))
                        Text(
                            stringResource(R.string.home_format_wav_desc),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.home_source),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = previewSourceLabel(preview, format),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onDownload,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
            ) {
                Icon(Icons.Default.Download, contentDescription = null)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.home_download))
            }
        }
    }
}

@Composable
private fun MetaPill(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(5.dp))
            Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
private fun DownloadProgressCard(
    state: DownloadUiState.Running,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val percent = state.percent
    val phaseText = when (state.phase) {
        DownloadPhase.PREPARING -> stringResource(R.string.home_preparing)
        DownloadPhase.DOWNLOADING -> if (percent >= 0) {
            stringResource(R.string.home_download_progress, percent)
        } else {
            stringResource(R.string.home_downloading)
        }
        DownloadPhase.DECRYPTING -> if (percent >= 0) {
            stringResource(R.string.home_decrypting_progress, percent)
        } else {
            stringResource(R.string.home_decrypting)
        }
        DownloadPhase.CONVERTING -> if (percent >= 0) {
            stringResource(R.string.home_converting_progress, percent)
        } else {
            stringResource(R.string.home_converting)
        }
        DownloadPhase.SAVING -> stringResource(R.string.home_saving)
    }
    var lastBucket by remember { mutableStateOf(-1) }
    var lastPhase by remember { mutableStateOf<DownloadPhase?>(null) }
    LaunchedEffect(state.phase, percent) {
        if (lastPhase != state.phase) {
            lastPhase = state.phase
            view.announceForAccessibility(phaseText)
            lastBucket = if (percent >= 0) percent / 25 else -1
        } else if (percent >= 0) {
            val bucket = percent / 25
            if (bucket > lastBucket) {
                lastBucket = bucket
                val progress = context.getString(
                    when (state.phase) {
                        DownloadPhase.CONVERTING -> R.string.home_converting_progress
                        DownloadPhase.DECRYPTING -> R.string.home_decrypting_progress
                        else -> R.string.home_download_progress
                    },
                    percent,
                )
                view.announceForAccessibility(progress)
            }
        }
    }
    InfoCard {
        Column(Modifier.padding(18.dp)) {
            Text(
                text = phaseText,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            Spacer(Modifier.height(12.dp))
            if (percent in 0..100) {
                LinearProgressIndicator(
                    progress = { percent / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(14.dp))
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(Icons.Default.Close, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.action_cancel_download))
            }
        }
    }
}

@Composable
private fun DownloadCompletedCard(
    state: DownloadUiState.Completed,
    onOpenLibrary: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CheckCircle, contentDescription = null)
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.home_download_complete),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = state.folderName,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (state.textFallback) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.toast_txt_fallback),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(12.dp))
            Button(onClick = onOpenLibrary) {
                Text(stringResource(R.string.action_open_library))
            }
        }
    }
}
