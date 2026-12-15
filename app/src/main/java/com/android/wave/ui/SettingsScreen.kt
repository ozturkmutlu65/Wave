package com.android.wave.ui

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.wave.R
import com.android.wave.Wave
import com.android.wave.data.Band
import com.android.wave.data.Settings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val settings = Wave.settings
    val values by settings.values.collectAsStateWithLifecycle()
    var bandDialog by remember { mutableStateOf(false) }
    var themeDialog by remember { mutableStateOf(false) }
    var clearDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 16.dp,
            ),
        ) {
            item { Header(R.string.settings_radio) }
            item {
                Item(
                    title = stringResource(R.string.settings_band),
                    summary = stringResource(bandTitle(values.band)),
                    onClick = { bandDialog = true },
                )
            }
            item {
                SwitchItem(
                    title = stringResource(R.string.settings_stereo),
                    summary = stringResource(R.string.settings_stereo_summary),
                    checked = values.stereo,
                    onChange = settings::setStereo,
                )
            }
            item {
                SwitchItem(
                    title = stringResource(R.string.settings_af),
                    summary = stringResource(R.string.settings_af_summary),
                    checked = values.alternativeFrequency,
                    onChange = settings::setAlternativeFrequency,
                )
            }
            item {
                SwitchItem(
                    title = stringResource(R.string.settings_logos),
                    summary = stringResource(R.string.settings_logos_summary),
                    checked = values.autoLogos,
                    onChange = settings::setAutoLogos,
                )
            }
            item {
                Item(
                    title = stringResource(R.string.settings_clear_stations),
                    summary = stringResource(R.string.settings_clear_stations_summary),
                    onClick = { clearDialog = true },
                )
            }

            item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
            item { Header(R.string.settings_look) }
            item {
                Item(
                    title = stringResource(R.string.settings_theme),
                    summary = stringResource(themeTitle(values.themeMode)),
                    onClick = { themeDialog = true },
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                item {
                    SwitchItem(
                        title = stringResource(R.string.settings_dynamic_color),
                        summary = stringResource(R.string.settings_dynamic_color_summary),
                        checked = values.dynamicColor,
                        onChange = settings::setDynamicColor,
                    )
                }
            }
            item {
                SwitchItem(
                    title = stringResource(R.string.settings_pure_black),
                    summary = stringResource(R.string.settings_pure_black_summary),
                    checked = values.pureBlack,
                    onChange = settings::setPureBlack,
                )
            }

            item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
            item {
                val version = runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName
                }.getOrNull().orEmpty()
                Item(
                    title = stringResource(R.string.app_name),
                    summary = stringResource(R.string.settings_version, version),
                    onClick = null,
                )
            }
        }
    }

    if (bandDialog) {
        ChoiceDialog(
            title = stringResource(R.string.settings_band),
            options = Band.entries.map { it to stringResource(bandTitle(it)) },
            selected = values.band,
            onSelect = {
                settings.setBand(it)
                bandDialog = false
            },
            onDismiss = { bandDialog = false },
        )
    }

    if (themeDialog) {
        ChoiceDialog(
            title = stringResource(R.string.settings_theme),
            options = Settings.ThemeMode.entries.map { it to stringResource(themeTitle(it)) },
            selected = values.themeMode,
            onSelect = {
                settings.setThemeMode(it)
                themeDialog = false
            },
            onDismiss = { themeDialog = false },
        )
    }

    if (clearDialog) {
        AlertDialog(
            onDismissRequest = { clearDialog = false },
            title = { Text(stringResource(R.string.settings_clear_stations)) },
            text = { Text(stringResource(R.string.settings_clear_stations_summary)) },
            confirmButton = {
                TextButton(onClick = {
                    Wave.stations.clearScanned()
                    clearDialog = false
                }) { Text(stringResource(R.string.remove)) }
            },
            dismissButton = {
                TextButton(onClick = { clearDialog = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@StringRes
private fun bandTitle(band: Band) = when (band) {
    Band.EUROPE -> R.string.band_europe
    Band.US -> R.string.band_us
    Band.JAPAN -> R.string.band_japan
}

@StringRes
private fun themeTitle(mode: Settings.ThemeMode) = when (mode) {
    Settings.ThemeMode.SYSTEM -> R.string.theme_system
    Settings.ThemeMode.DARK -> R.string.theme_dark
    Settings.ThemeMode.LIGHT -> R.string.theme_light
}

@Composable
private fun Header(@StringRes title: Int) {
    Text(
        text = stringResource(title),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}

@Composable
private fun Item(title: String, summary: String, onClick: (() -> Unit)?) {
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            summary,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SwitchItem(title: String, summary: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(16.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (value, label) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(value) }
                            .padding(vertical = 4.dp),
                    ) {
                        RadioButton(selected = value == selected, onClick = { onSelect(value) })
                        Spacer(Modifier.width(8.dp))
                        Text(label)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
