package com.sunosave.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sunosave.app.AppSettings
import com.sunosave.app.ErrorCode
import com.sunosave.app.R
import com.sunosave.app.SunoViewModel
import com.sunosave.app.messageRes
import com.sunosave.app.updates.UpdateInfo
import com.sunosave.app.updates.UpdateStage
import com.sunosave.app.updates.UpdateState
import com.sunosave.app.updates.Updates

@Composable
fun UpdatesScreen(
    viewModel: SunoViewModel,
    settings: AppSettings,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val state by Updates.state.collectState()
    val lifecycleOwner = LocalLifecycleOwner.current
    var canInstall by remember {
        mutableStateOf(context.packageManager.canRequestPackageInstalls())
    }
    var lastBucket by remember { mutableStateOf(-1) }
    var lastStageKey by remember { mutableStateOf<Any?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canInstall = context.packageManager.canRequestPackageInstalls()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        Updates.initialize(context)
        if (Updates.due(context)) Updates.checkAsync(context, manual = false)
    }
    LaunchedEffect(state) {
        val current = state
        val downloading = current as? UpdateState.Downloading
        if (downloading != null && downloading.percent >= 0) {
            val bucket = downloading.percent / 25
            if (bucket > lastBucket) {
                lastBucket = bucket
                view.announceForAccessibility(
                    context.getString(R.string.notif_update_percent, downloading.percent),
                )
            }
        } else {
            lastBucket = -1
        }
        val announcementKey: Any? = when (current) {
            is UpdateState.Checking -> "checking"
            is UpdateState.UpToDate -> "up-to-date"
            is UpdateState.Available -> "available-${current.info.versionName}"
            is UpdateState.Downloading -> "stage-${current.stage}"
            is UpdateState.Installing -> "installing"
            is UpdateState.Installed -> "installed"
            is UpdateState.Failed -> "failed-${current.code}"
            UpdateState.Idle -> null
        }
        if (announcementKey != null && announcementKey != lastStageKey) {
            lastStageKey = announcementKey
            val text = when (current) {
                is UpdateState.Checking -> context.getString(R.string.updates_checking)
                is UpdateState.UpToDate -> context.getString(R.string.updates_up_to_date)
                is UpdateState.Available -> context.getString(R.string.updates_available, current.info.versionName)
                is UpdateState.Downloading -> when (current.stage) {
                    UpdateStage.PREPARING -> context.getString(R.string.updates_preparing)
                    UpdateStage.DOWNLOADING -> context.getString(R.string.notif_update_downloading, current.info.versionName)
                    UpdateStage.VERIFYING -> context.getString(R.string.updates_verifying)
                    UpdateStage.WAITING -> context.getString(R.string.updates_installing)
                }
                is UpdateState.Installing -> context.getString(R.string.updates_installing)
                is UpdateState.Installed -> context.getString(R.string.updates_installed)
                is UpdateState.Failed -> context.getString(current.code.messageRes())
                UpdateState.Idle -> ""
            }
            if (text.isNotEmpty()) view.announceForAccessibility(text)
        }
    }

    Scaffold(
        topBar = {
            SunoTopBar(
                title = stringResource(R.string.updates_title),
                onBack = onBack,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            InfoCard {
                Row(
                    modifier = Modifier.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(56.dp),
                    ) {
                        Icon(
                            Icons.Default.SystemUpdate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(13.dp),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = stringResource(R.string.updates_current, com.sunosave.app.BuildConfig.VERSION_NAME),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Button(
                onClick = { Updates.checkAsync(context, manual = true) },
                enabled = state !is UpdateState.Checking &&
                    state !is UpdateState.Downloading &&
                    state !is UpdateState.Installing,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.updates_check))
            }

            UpdateStateCard(
                state = state,
                settings = settings,
                canInstall = canInstall,
                onAllowInstall = {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${context.packageName}"),
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }.onFailure {
                        Toast.makeText(context, R.string.toast_install_permission, Toast.LENGTH_SHORT).show()
                    }
                },
                onDownload = { Updates.download(context) },
                onRetry = {
                    val current = state
                    if (current is UpdateState.Failed) {
                        if (current.code == ErrorCode.UPDATE_CHECK) {
                            Updates.checkAsync(context, manual = true)
                        } else {
                            Updates.retryDownload(context)
                        }
                    }
                },
                onCancel = { Updates.cancelDownload() },
            )

            Text(
                text = stringResource(R.string.updates_auto_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Text(
                text = stringResource(R.string.updates_verification_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun UpdateStateCard(
    state: UpdateState,
    settings: AppSettings,
    canInstall: Boolean,
    onAllowInstall: () -> Unit,
    onDownload: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
) {
    when (state) {
        UpdateState.Idle -> Unit
        is UpdateState.Checking -> InfoCard {
            Row(
                modifier = Modifier.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(14.dp))
                Text(
                    stringResource(R.string.updates_checking),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        is UpdateState.UpToDate -> InfoCard {
            Row(
                modifier = Modifier.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(R.string.updates_up_to_date),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        is UpdateState.Available -> AvailableUpdateCard(
            info = state.info,
            settings = settings,
            canInstall = canInstall,
            onAllowInstall = onAllowInstall,
            onDownload = onDownload,
        )
        is UpdateState.Downloading -> InfoCard {
            Column(Modifier.padding(18.dp)) {
                val label = when (state.stage) {
                    UpdateStage.PREPARING -> stringResource(R.string.updates_preparing)
                    UpdateStage.DOWNLOADING -> if (state.percent >= 0) {
                        stringResource(R.string.updates_downloading, state.percent)
                    } else {
                        stringResource(R.string.notif_update_downloading, state.info.versionName)
                    }
                    UpdateStage.VERIFYING -> stringResource(R.string.updates_verifying)
                    UpdateStage.WAITING -> stringResource(R.string.updates_installing)
                }
                Text(
                    label,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                Spacer(Modifier.height(12.dp))
                if (state.percent in 0..100) {
                    LinearProgressIndicator(
                        progress = { state.percent / 100f },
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
                    Text(stringResource(R.string.updates_cancel))
                }
            }
        }
        is UpdateState.Installing -> InfoCard {
            Row(
                modifier = Modifier.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(14.dp))
                Text(stringResource(R.string.updates_installing), style = MaterialTheme.typography.bodyLarge)
            }
        }
        is UpdateState.Failed -> {
            if (state.code == ErrorCode.UPDATE_PERMISSION && !canInstall) {
                InfoCard {
                    Column(Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                stringResource(R.string.updates_install_permission_message),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = onAllowInstall,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.updates_allow))
                        }
                    }
                }
            } else {
                ErrorCard(code = state.code, onRetry = onRetry)
            }
        }
        is UpdateState.Installed -> InfoCard {
            Row(
                modifier = Modifier.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.updates_installed), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun AvailableUpdateCard(
    info: UpdateInfo,
    settings: AppSettings,
    canInstall: Boolean,
    onAllowInstall: () -> Unit,
    onDownload: () -> Unit,
) {
    InfoCard {
        Column(Modifier.padding(18.dp)) {
            Text(
                stringResource(R.string.updates_available, info.versionName),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.updates_notes),
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                info.notes(settings.language),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            if (canInstall) {
                Button(
                    onClick = onDownload,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                ) {
                    Icon(Icons.Default.Download, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.updates_download))
                }
            } else {
                Text(
                    stringResource(R.string.updates_install_permission_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onAllowInstall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.updates_allow))
                }
            }
        }
    }
}
