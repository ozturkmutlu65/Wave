package com.android.wave.ui

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.provider.MediaStore
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.android.wave.R
import com.android.wave.fm.FmRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private data class Recording(
    val uri: Uri,
    val title: String,
    val date: Long,
    val durationMs: Long,
    val size: Long,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var recordings by remember { mutableStateOf<List<Recording>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf<Uri?>(null) }
    var paused by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var deleting by remember { mutableStateOf<Recording?>(null) }
    val player = remember { mutableStateOf<MediaPlayer?>(null) }

    fun stopPlayback() {
        player.value?.release()
        player.value = null
        playing = null
        paused = false
        progress = 0f
    }

    fun play(recording: Recording) {
        if (playing == recording.uri) {
            player.value?.let {
                if (it.isPlaying) it.pause() else it.start()
                paused = !it.isPlaying
            }
            return
        }
        stopPlayback()
        runCatching {
            MediaPlayer().apply {
                setDataSource(context, recording.uri)
                setOnCompletionListener { stopPlayback() }
                prepare()
                start()
            }
        }.onSuccess {
            player.value = it
            playing = recording.uri
        }
    }

    DisposableEffect(Unit) { onDispose { stopPlayback() } }

    LaunchedEffect(reload) {
        recordings = withContext(Dispatchers.IO) { load(context) }
    }

    LaunchedEffect(playing) {
        while (playing != null) {
            player.value?.let {
                if (it.duration > 0) progress = it.currentPosition / it.duration.toFloat()
            }
            delay(250)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.recordings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        val list = recordings
        when {
            list == null -> Unit
            list.isEmpty() -> Text(
                text = stringResource(R.string.recordings_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(padding)
                    .padding(24.dp),
            )

            else -> LazyColumn(
                contentPadding = PaddingValues(
                    top = padding.calculateTopPadding(),
                    bottom = padding.calculateBottomPadding() + 16.dp,
                ),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(list, key = { it.uri.toString() }) { recording ->
                    val current = playing == recording.uri
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable { play(recording) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FilledTonalIconButton(onClick = { play(recording) }) {
                                Icon(
                                    if (current && !paused) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    null,
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = recording.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = listOf(
                                        DateUtils.formatDateTime(
                                            context, recording.date,
                                            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME,
                                        ),
                                        DateUtils.formatElapsedTime(recording.durationMs / 1000),
                                        Formatter.formatShortFileSize(context, recording.size),
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { share(context, recording.uri) }) {
                                Icon(Icons.Default.Share, stringResource(R.string.share))
                            }
                            IconButton(onClick = { deleting = recording }) {
                                Icon(Icons.Default.Delete, stringResource(R.string.remove))
                            }
                        }
                        if (current) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    deleting?.let { recording ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_recording)) },
            text = { Text(recording.title) },
            confirmButton = {
                TextButton(onClick = {
                    if (playing == recording.uri) stopPlayback()
                    runCatching { context.contentResolver.delete(recording.uri, null, null) }
                    deleting = null
                    reload++
                }) { Text(stringResource(R.string.remove)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

private fun load(context: Context): List<Recording> {
    val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    val projection = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.DISPLAY_NAME,
        MediaStore.Audio.Media.DATE_ADDED,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.SIZE,
    )
    val result = mutableListOf<Recording>()
    runCatching {
        context.contentResolver.query(
            collection, projection,
            "${MediaStore.Audio.Media.RELATIVE_PATH} = ?", arrayOf(FmRecorder.RELATIVE_PATH),
            "${MediaStore.Audio.Media.DATE_ADDED} DESC",
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                result += Recording(
                    uri = ContentUris.withAppendedId(collection, id),
                    title = cursor.getString(1).orEmpty().removeSuffix(".m4a"),
                    date = cursor.getLong(2) * 1000,
                    durationMs = cursor.getLong(3),
                    size = cursor.getLong(4),
                )
            }
        }
    }
    return result
}

private fun share(context: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_SEND)
        .setType("audio/mp4")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, null))
}
