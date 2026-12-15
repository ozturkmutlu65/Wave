package com.android.wave.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.wave.R
import com.android.wave.Wave
import com.android.wave.data.Settings.Output
import com.android.wave.data.Station
import com.android.wave.data.formatFrequency
import com.android.wave.fm.FmTuner
import com.android.wave.fm.RadioController
import com.android.wave.ui.components.FrequencyDial
import com.android.wave.ui.components.LogoSmall
import com.android.wave.ui.components.StationLogo
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadioScreen(
    withRecordPermission: (() -> Unit) -> Unit,
    onOpenRecordings: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val radio = Wave.radio
    val state by radio.state.collectAsStateWithLifecycle()
    val stations by Wave.stations.stations.collectAsStateWithLifecycle()
    val settings by Wave.settings.values.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var preview by remember { mutableStateOf<Int?>(null) }
    var tab by rememberSaveable { mutableStateOf(0) }
    var renaming by remember { mutableStateOf<Station?>(null) }

    LaunchedEffect(Unit) {
        radio.messages.collect { snackbar.showSnackbar(context.getString(it)) }
    }

    val current = stations.firstOrNull { it.frequency == state.frequency }
    val favorites = stations.filter { it.favorite }
    val list = if (tab == 0) favorites else stations

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = onOpenRecordings) {
                        Icon(Icons.Default.LibraryMusic, stringResource(R.string.recordings))
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, stringResource(R.string.settings))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 16.dp,
            ),
        ) {
            state.problem?.let { problem ->
                item(key = "problem") {
                    ProblemCard(problem, onDismiss = radio::clearProblem)
                }
            }

            item(key = "now") {
                NowPlaying(
                    state = state,
                    previewFrequency = preview,
                    favorite = current?.favorite == true,
                    onFavorite = radio::toggleFavorite,
                    onRename = {
                        renaming = current ?: Station(state.frequency, rdsName = state.name)
                    },
                )
            }

            item(key = "dial") {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    FrequencyDial(
                        frequency = state.frequency,
                        band = settings.band,
                        marks = stations.map { it.frequency },
                        onPreview = { preview = it },
                        onTune = radio::tune,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }

            item(key = "controls") {
                Controls(
                    state = state,
                    onToggle = radio::toggle,
                    onSeek = radio::seek,
                    onStep = radio::step,
                )
            }

            item(key = "extras") {
                Extras(
                    state = state,
                    selected = state.output ?: settings.output,
                    onOutput = { output ->
                        when (output) {
                            Output.BLUETOOTH -> withRecordPermission { radio.setOutput(output) }
                            else -> radio.setOutput(output)
                        }
                    },
                    onRecord = { withRecordPermission { radio.toggleRecording() } },
                )
            }

            item(key = "tabs") {
                Column {
                    PrimaryTabRow(selectedTabIndex = tab) {
                        Tab(
                            selected = tab == 0, onClick = { tab = 0 },
                            text = { Text(stringResource(R.string.tab_favorites, favorites.size)) },
                        )
                        Tab(
                            selected = tab == 1, onClick = { tab = 1 },
                            text = { Text(stringResource(R.string.tab_stations, stations.size)) },
                        )
                    }
                    ScanRow(state, onScan = radio::scan, onCancel = radio::cancelScan)
                }
            }

            if (list.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = stringResource(
                            if (tab == 0) R.string.empty_favorites else R.string.empty_stations
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }

            items(list, key = { "station/${it.frequency}" }) { station ->
                StationRow(
                    station = station,
                    playing = station.frequency == state.frequency && state.isOn,
                    onClick = {
                        radio.tune(station.frequency)
                        if (state.power == FmTuner.Power.OFF) radio.powerOn()
                    },
                    onFavorite = {
                        Wave.stations.toggleFavorite(station.frequency, station.rdsName)
                    },
                    onRename = { renaming = station },
                    onRemove = { Wave.stations.remove(station.frequency) },
                )
            }
        }
    }

    renaming?.let { station ->
        RenameDialog(
            station = station,
            onDismiss = { renaming = null },
            onConfirm = { name ->
                radio.rename(station.frequency, name)
                renaming = null
            },
        )
    }
}

@Composable
private fun ProblemCard(problem: RadioController.Problem, onDismiss: () -> Unit) {
    val (title, text) = when (problem) {
        RadioController.Problem.UNAVAILABLE ->
            R.string.problem_unavailable_title to R.string.problem_unavailable
        RadioController.Problem.NO_ANTENNA ->
            R.string.problem_antenna_title to R.string.problem_antenna
        RadioController.Problem.START_FAILED ->
            R.string.problem_start_title to R.string.problem_start
    }
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Default.Warning, null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
            }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NowPlaying(
    state: RadioController.State,
    previewFrequency: Int?,
    favorite: Boolean,
    onFavorite: () -> Unit,
    onRename: () -> Unit,
) {
    val on = state.isOn
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Box(contentAlignment = Alignment.BottomEnd) {
            StationLogo(
                name = state.name,
                frequency = state.frequency,
                logo = state.logo,
                size = 132.dp,
            )
            if (state.recordingSince != null) {
                Box(
                    Modifier
                        .padding(8.dp)
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFE53935))
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = formatFrequency(previewFrequency ?: state.frequency),
                fontSize = 64.sp,
                fontWeight = FontWeight.Light,
                color = when (on) {
                    true -> MaterialTheme.colorScheme.onSurface
                    false -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Text(
                text = "MHz",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp, bottom = 14.dp),
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = when {
                    state.power == FmTuner.Power.STARTING -> stringResource(R.string.state_starting)
                    state.seeking -> stringResource(R.string.state_seeking)
                    state.name.isNotEmpty() -> state.name
                    on -> stringResource(R.string.state_no_name)
                    else -> stringResource(R.string.tile_off)
                },
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clickable(onClick = onRename),
            )
            IconButton(onClick = onRename) {
                Icon(Icons.Default.Edit, stringResource(R.string.rename), Modifier.size(18.dp))
            }
            IconButton(onClick = onFavorite) {
                Icon(
                    if (favorite) Icons.Default.Star else Icons.Default.StarBorder,
                    stringResource(R.string.action_favorite),
                    tint = if (favorite) MaterialTheme.colorScheme.primary else LocalContentColorOrDefault(),
                )
            }
        }

        AnimatedVisibility(state.radioText.isNotEmpty()) {
            Text(
                text = state.radioText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.basicMarquee(),
            )
        }

        if (on) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Badge(stringResource(if (state.stereo) R.string.stereo else R.string.mono))
                if (state.rds) Badge("RDS")
                if (state.muted) Badge(stringResource(R.string.muted))
            }
        }
    }
}

@Composable
private fun LocalContentColorOrDefault() = MaterialTheme.colorScheme.onSurfaceVariant

@Composable
private fun Badge(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun Controls(
    state: RadioController.State,
    onToggle: () -> Unit,
    onSeek: (Boolean) -> Unit,
    onStep: (Boolean) -> Unit,
) {
    val on = state.isOn
    Row(
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        IconButton(onClick = { onSeek(false) }, enabled = on && !state.scanning) {
            Icon(Icons.Default.SkipPrevious, stringResource(R.string.seek_down), Modifier.size(32.dp))
        }
        FilledTonalIconButton(onClick = { onStep(false) }, enabled = !state.scanning) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.step_down))
        }

        val container by animateColorAsState(
            if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
            label = "power",
        )
        FilledIconButton(
            onClick = onToggle,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = container),
            modifier = Modifier.size(80.dp),
        ) {
            when (state.power) {
                FmTuner.Power.STARTING -> CircularProgressIndicator(
                    modifier = Modifier.size(32.dp),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    strokeWidth = 3.dp,
                )
                FmTuner.Power.ON -> Icon(
                    Icons.Default.Pause, stringResource(R.string.action_power_off),
                    Modifier.size(40.dp),
                )
                FmTuner.Power.OFF -> Icon(
                    Icons.Default.PlayArrow, stringResource(R.string.action_power_on),
                    Modifier.size(40.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }

        FilledTonalIconButton(onClick = { onStep(true) }, enabled = !state.scanning) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.step_up))
        }
        IconButton(onClick = { onSeek(true) }, enabled = on && !state.scanning) {
            Icon(Icons.Default.SkipNext, stringResource(R.string.seek_up), Modifier.size(32.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Extras(
    state: RadioController.State,
    selected: Output,
    onOutput: (Output) -> Unit,
    onRecord: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        val options = listOf(
            Triple(Output.HEADPHONES, Icons.Default.Headphones, R.string.output_headphones),
            Triple(Output.SPEAKER, Icons.Default.Speaker, R.string.output_speaker),
            Triple(Output.BLUETOOTH, Icons.Default.Bluetooth, R.string.output_bluetooth),
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (output, icon, label) ->
                SegmentedButton(
                    selected = selected == output,
                    onClick = { onOutput(output) },
                    enabled = output in state.outputs,
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                    icon = { Icon(icon, null, Modifier.size(18.dp)) },
                    label = {
                        Text(
                            text = when (output) {
                                Output.BLUETOOTH -> state.bluetoothName ?: stringResource(label)
                                else -> stringResource(label)
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        val since = state.recordingSince
        FilledTonalButton(
            onClick = onRecord,
            enabled = state.isOn || since != null,
        ) {
            Icon(
                if (since != null) Icons.Default.Stop else Icons.Default.FiberManualRecord,
                null,
                tint = Color(0xFFE53935),
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            when (since) {
                null -> Text(stringResource(R.string.action_record))
                else -> RecordingTimer(since)
            }
        }
    }
}

@Composable
private fun RecordingTimer(since: Long) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(since) {
        while (true) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }
    val seconds = ((now - since) / 1000).coerceAtLeast(0)
    Text(
        stringResource(
            R.string.recording_time,
            "%d:%02d".format(seconds / 60, seconds % 60),
        )
    )
}

@Composable
private fun ScanRow(state: RadioController.State, onScan: () -> Unit, onCancel: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Text(
            text = when (state.scanning) {
                true -> stringResource(R.string.scanning, state.scanFound)
                false -> stringResource(R.string.scan_hint)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        when (state.scanning) {
            true -> TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            false -> TextButton(onClick = onScan) {
                Icon(Icons.Default.Radar, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.scan))
            }
        }
    }
}

@Composable
private fun StationRow(
    station: Station,
    playing: Boolean,
    onClick: () -> Unit,
    onFavorite: () -> Unit,
    onRename: () -> Unit,
    onRemove: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(
                if (playing) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                else Color.Transparent
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        StationLogo(station.displayName, station.frequency, station.logo, LogoSmall)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = station.displayName.ifEmpty { "${formatFrequency(station.frequency)} MHz" },
                style = MaterialTheme.typography.titleMedium,
                color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (station.displayName.isNotEmpty()) {
                Text(
                    text = "${formatFrequency(station.frequency)} MHz",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = onFavorite) {
            Icon(
                if (station.favorite) Icons.Default.Star else Icons.Default.StarBorder,
                stringResource(R.string.action_favorite),
                tint = when (station.favorite) {
                    true -> MaterialTheme.colorScheme.primary
                    false -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Default.MoreVert, stringResource(R.string.more))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.rename)) },
                    leadingIcon = { Icon(Icons.Default.Edit, null) },
                    onClick = {
                        menu = false
                        onRename()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.remove)) },
                    leadingIcon = { Icon(Icons.Default.Delete, null) },
                    onClick = {
                        menu = false
                        onRemove()
                    },
                )
            }
        }
    }
}

@Composable
private fun RenameDialog(station: Station, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(station.name.ifEmpty { station.rdsName }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_title, formatFrequency(station.frequency))) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                placeholder = { Text(station.rdsName) },
                supportingText = { Text(stringResource(R.string.rename_hint)) },
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
