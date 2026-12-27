package com.sunosave.app.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.sunosave.app.AppLanguage
import com.sunosave.app.AppSettings
import com.sunosave.app.AudioFormat
import com.sunosave.app.BuildConfig
import com.sunosave.app.R
import com.sunosave.app.SaveFolder
import com.sunosave.app.SunoViewModel
import com.sunosave.app.ThemeMode

@Composable
fun SettingsScreen(
    viewModel: SunoViewModel,
    settings: AppSettings,
    onOpenAccount: () -> Unit,
    onOpenUpdates: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 8.dp,
            bottom = 28.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            SectionTitle(stringResource(R.string.settings_appearance))
            InfoCard {
                Column(Modifier.padding(18.dp)) {
                    Text(
                        stringResource(R.string.settings_theme),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.settings_theme_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.selectableGroup()) {
                        RadioOption(
                            label = stringResource(R.string.settings_theme_system),
                            selected = settings.theme == ThemeMode.SYSTEM,
                            onClick = { viewModel.setTheme(ThemeMode.SYSTEM) },
                        )
                        RadioOption(
                            label = stringResource(R.string.settings_theme_light),
                            selected = settings.theme == ThemeMode.LIGHT,
                            onClick = { viewModel.setTheme(ThemeMode.LIGHT) },
                        )
                        RadioOption(
                            label = stringResource(R.string.settings_theme_dark),
                            selected = settings.theme == ThemeMode.DARK,
                            onClick = { viewModel.setTheme(ThemeMode.DARK) },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(14.dp))
                    Text(
                        stringResource(R.string.settings_language),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.selectableGroup()) {
                        RadioOption(
                            label = stringResource(R.string.settings_language_system),
                            selected = settings.language == AppLanguage.SYSTEM,
                            onClick = { viewModel.setLanguage(AppLanguage.SYSTEM) },
                        )
                        RadioOption(
                            label = stringResource(R.string.settings_language_ru),
                            selected = settings.language == AppLanguage.RU,
                            onClick = { viewModel.setLanguage(AppLanguage.RU) },
                        )
                        RadioOption(
                            label = stringResource(R.string.settings_language_tg),
                            selected = settings.language == AppLanguage.TG,
                            onClick = { viewModel.setLanguage(AppLanguage.TG) },
                        )
                        RadioOption(
                            label = stringResource(R.string.settings_language_en),
                            selected = settings.language == AppLanguage.EN,
                            onClick = { viewModel.setLanguage(AppLanguage.EN) },
                        )
                    }
                }
            }
        }

        item {
            SectionTitle(stringResource(R.string.settings_downloads))
            InfoCard {
                Column(Modifier.padding(18.dp)) {
                    Text(
                        stringResource(R.string.settings_default_format),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.settings_format_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.selectableGroup()) {
                        RadioOption(
                            label = stringResource(R.string.settings_format_mp3),
                            selected = settings.defaultFormat == AudioFormat.MP3,
                            onClick = { viewModel.setDefaultFormat(AudioFormat.MP3) },
                        )
                        RadioOption(
                            label = stringResource(R.string.settings_format_wav),
                            selected = settings.defaultFormat == AudioFormat.WAV,
                            onClick = { viewModel.setDefaultFormat(AudioFormat.WAV) },
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(
                                value = settings.saveTxt,
                                role = Role.Switch,
                                onValueChange = viewModel::setSaveTxt,
                            )
                            .heightIn(min = 56.dp)
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.settings_save_txt),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                stringResource(R.string.settings_save_txt_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Switch(checked = settings.saveTxt, onCheckedChange = null)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.settings_txt_next_to),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(14.dp))
                    Text(
                        stringResource(R.string.settings_folder),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.settings_folder_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.selectableGroup()) {
                        RadioOption(
                            label = stringResource(R.string.settings_folder_music),
                            selected = settings.folder == SaveFolder.MUSIC,
                            onClick = { viewModel.setFolder(SaveFolder.MUSIC) },
                        )
                        RadioOption(
                            label = stringResource(R.string.settings_folder_download),
                            selected = settings.folder == SaveFolder.DOWNLOAD,
                            onClick = { viewModel.setFolder(SaveFolder.DOWNLOAD) },
                        )
                    }
                }
            }
        }

        item {
            SettingsLinkCard(
                icon = Icons.Default.AccountCircle,
                title = stringResource(R.string.settings_account),
                summary = stringResource(
                    if (viewModel.signedIn) R.string.settings_account_signed_in
                    else R.string.settings_account_signed_out,
                ),
                onClickLabel = stringResource(R.string.cd_open_account),
                onClick = onOpenAccount,
            )
        }
        item {
            SettingsLinkCard(
                icon = Icons.Default.SystemUpdate,
                title = stringResource(R.string.settings_updates),
                summary = stringResource(R.string.settings_updates_desc),
                onClickLabel = stringResource(R.string.cd_open_updates),
                onClick = onOpenUpdates,
            )
        }
        item {
            InfoCard {
                Row(
                    modifier = Modifier.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(34.dp),
                    )
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(
                            stringResource(R.string.settings_about),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            stringResource(R.string.settings_about_desc, BuildConfig.VERSION_NAME),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.Info,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(R.string.settings_local_only),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
    )
}

@Composable
private fun RadioOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun SettingsLinkCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    summary: String,
    onClickLabel: String,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = onClickLabel,
                role = Role.Button,
                onClick = onClick,
            ),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(30.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null)
        }
    }
}
