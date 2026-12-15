package com.android.wave.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.wave.R
import com.android.wave.Wave
import com.android.wave.ui.theme.WaveTheme
import com.android.wave.ui.theme.isDark
import android.widget.Toast

class MainActivity : ComponentActivity() {
    /** Runs once the record permission is granted */
    private var afterPermission: (() -> Unit)? = null

    private val recordPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val action = afterPermission
            afterPermission = null
            when (granted) {
                true -> action?.invoke()
                false -> Toast.makeText(this, R.string.message_permission_needed, Toast.LENGTH_LONG)
                    .show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        if (savedInstanceState == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }

        setContent {
            val settings by Wave.settings.values.collectAsStateWithLifecycle()
            val dark = settings.isDark()

            LaunchedEffect(dark) {
                val style = when (dark) {
                    true -> SystemBarStyle.dark(Color.TRANSPARENT)
                    false -> SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }

            WaveTheme(settings) {
                var screen by rememberSaveable { mutableStateOf(Screen.RADIO) }
                BackHandler(enabled = screen != Screen.RADIO) { screen = Screen.RADIO }
                AnimatedContent(targetState = screen, label = "screen") { target ->
                    when (target) {
                        Screen.RADIO -> RadioScreen(
                            withRecordPermission = ::withRecordPermission,
                            onOpenRecordings = { screen = Screen.RECORDINGS },
                            onOpenSettings = { screen = Screen.SETTINGS },
                        )
                        Screen.RECORDINGS -> RecordingsScreen(onBack = { screen = Screen.RADIO })
                        Screen.SETTINGS -> SettingsScreen(onBack = { screen = Screen.RADIO })
                    }
                }
            }
        }
    }

    /** Bluetooth and recording read the FM tuner input, which needs the record permission */
    private fun withRecordPermission(action: () -> Unit) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            action()
            return
        }
        afterPermission = action
        recordPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    private enum class Screen { RADIO, RECORDINGS, SETTINGS }
}
