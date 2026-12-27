package com.sunosave.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.sunosave.app.AppSettings
import com.sunosave.app.R
import com.sunosave.app.SunoViewModel
import com.sunosave.app.localizedContext

private const val TAB_HOME = "home"
private const val TAB_LIBRARY = "library"
private const val TAB_SETTINGS = "settings"

@Composable
fun SunoSaveRoot(
    viewModel: SunoViewModel,
    sharedText: String?,
    onSharedConsumed: () -> Unit,
) {
    val baseContext = LocalContext.current
    val settings by viewModel.settings.collectState()
    val local = remember(settings.language, baseContext) {
        localizedContext(baseContext, settings.language)
    }
    CompositionLocalProvider(
        LocalContext provides local,
        LocalConfiguration provides local.resources.configuration,
    ) {
        SunoSaveTheme(settings.theme) {
            SunoAppContent(
                viewModel = viewModel,
                settings = settings,
                sharedText = sharedText,
                onSharedConsumed = onSharedConsumed,
            )
        }
    }
}

@Composable
private fun SunoAppContent(
    viewModel: SunoViewModel,
    settings: AppSettings,
    sharedText: String?,
    onSharedConsumed: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val player by viewModel.playerState.collectState()
    var tab by rememberSaveable { mutableStateOf(TAB_HOME) }
    var overlay by rememberSaveable { mutableStateOf<String?>(null) }
    var lastPlaying by remember { mutableStateOf<Boolean?>(null) }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LaunchedEffect(sharedText) {
        if (sharedText != null) {
            tab = TAB_HOME
            overlay = null
            viewModel.onShareText(sharedText)
            onSharedConsumed()
        }
    }
    LaunchedEffect(viewModel.message) {
        val message = viewModel.message
        if (message != null) {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            viewModel.clearMessage()
        }
    }
    LaunchedEffect(player.current?.id, player.isPlaying) {
        val current = player.current
        if (current == null) {
            lastPlaying = null
        } else {
            val wasPlaying = lastPlaying
            if (wasPlaying == null) {
                if (player.isPlaying) {
                    view.announceForAccessibility(context.getString(R.string.player_state_playing))
                }
            } else if (wasPlaying != player.isPlaying) {
                view.announceForAccessibility(
                    context.getString(
                        if (player.isPlaying) R.string.player_state_playing else R.string.player_state_paused,
                    ),
                )
            }
            lastPlaying = player.isPlaying
        }
    }

    BackHandler(enabled = overlay != null) { overlay = null }
    BackHandler(enabled = overlay == null && tab != TAB_HOME) { tab = TAB_HOME }

    if (overlay != null) {
        when (overlay) {
            "account", "account-login" -> AccountScreen(
                viewModel = viewModel,
                startSignIn = overlay == "account-login",
                onBack = { overlay = null },
            )
            "updates" -> UpdatesScreen(
                viewModel = viewModel,
                settings = settings,
                onBack = { overlay = null },
            )
            "player" -> PlayerScreen(
                viewModel = viewModel,
                onBack = { overlay = null },
            )
        }
    } else {
        val title = when (tab) {
            TAB_LIBRARY -> stringResource(R.string.library_title)
            TAB_SETTINGS -> stringResource(R.string.settings_title)
            else -> stringResource(R.string.app_name)
        }
        Scaffold(
            topBar = {
                SunoTopBar(
                    title = title,
                    actions = {
                        if (tab == TAB_HOME) {
                            IconButton(onClick = { overlay = "account" }) {
                                Icon(
                                    Icons.Default.AccountCircle,
                                    contentDescription = stringResource(R.string.cd_open_account),
                                )
                            }
                        }
                    },
                )
            },
            bottomBar = {
                Column {
                    if (player.current != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            MiniPlayer(state = player, onOpen = { overlay = "player" })
                        }
                    }
                    NavigationBar {
                        NavigationBarItem(
                            selected = tab == TAB_HOME,
                            onClick = { tab = TAB_HOME },
                            icon = { Icon(Icons.Default.Download, contentDescription = null) },
                            label = { Text(stringResource(R.string.tab_home)) },
                        )
                        NavigationBarItem(
                            selected = tab == TAB_LIBRARY,
                            onClick = { tab = TAB_LIBRARY },
                            icon = { Icon(Icons.Default.LibraryMusic, contentDescription = null) },
                            label = { Text(stringResource(R.string.tab_library)) },
                        )
                        NavigationBarItem(
                            selected = tab == TAB_SETTINGS,
                            onClick = { tab = TAB_SETTINGS },
                            icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                            label = { Text(stringResource(R.string.tab_settings)) },
                        )
                    }
                }
            },
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                when (tab) {
                    TAB_LIBRARY -> LibraryScreen(viewModel)
                    TAB_SETTINGS -> SettingsScreen(
                        viewModel = viewModel,
                        settings = settings,
                        onOpenAccount = { overlay = "account" },
                        onOpenUpdates = { overlay = "updates" },
                    )
                    else -> HomeScreen(
                        viewModel = viewModel,
                        settings = settings,
                        onOpenAccount = { overlay = "account-login" },
                        onOpenLibrary = { tab = TAB_LIBRARY },
                    )
                }
            }
        }
    }

    val fallbackUrl = viewModel.webFallbackUrl
    if (fallbackUrl != null) {
        WebFallbackDialog(
            url = fallbackUrl,
            onResult = viewModel::completeWebFallback,
            onCancel = viewModel::cancelWebFallback,
        )
    }
}
