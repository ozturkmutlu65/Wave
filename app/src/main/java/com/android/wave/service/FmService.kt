package com.android.wave.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import android.util.Log
import com.android.wave.R
import com.android.wave.Wave
import com.android.wave.data.formatFrequency
import com.android.wave.fm.FmTuner
import com.android.wave.fm.LogoBitmaps
import com.android.wave.fm.RadioController
import com.android.wave.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Keeps the radio alive while it plays: foreground notification and media session
 * (lock screen, headset buttons, Bluetooth controls).
 */
class FmService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var session: MediaSession
    private val radio get() = Wave.radio
    private var foregroundType = 0
    private var wasActive = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()

        session = MediaSession(this, "Wave").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = radio.powerOn()
                override fun onPause() = radio.powerOff()
                override fun onStop() = radio.powerOff()
                override fun onSkipToNext() = radio.skip(up = true)
                override fun onSkipToPrevious() = radio.skip(up = false)
            })
            setSessionActivity(openAppIntent())
            isActive = true
        }

        goForeground(notification(radio.state.value, favorite = false))

        scope.launch {
            combine(radio.state, Wave.stations.stations) { state, stations ->
                state to stations.any { it.frequency == state.frequency && it.favorite }
            }.distinctUntilChanged().collectLatest { (state, favorite) ->
                if (state.power == FmTuner.Power.OFF) {
                    // Just created: the start that comes with it may still be on its way
                    if (!wasActive) delay(START_GRACE_MS)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@collectLatest
                }
                wasActive = true
                show(state, favorite)
                // The logo arrives later; show it when it does
                if (state.logo != null && LogoBitmaps.cached(state.logo) == null) {
                    LogoBitmaps.load(this@FmService, state.logo)?.let { show(state, favorite) }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> radio.toggle()
            ACTION_STOP -> radio.powerOff()
            ACTION_NEXT -> radio.skip(up = true)
            ACTION_PREVIOUS -> radio.skip(up = false)
            ACTION_RECORD -> radio.toggleRecording()
            ACTION_FAVORITE -> radio.toggleFavorite()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        session.isActive = false
        session.release()
        super.onDestroy()
    }

    private fun show(state: RadioController.State, favorite: Boolean) {
        updateSession(state)
        val notification = notification(state, favorite)
        // Capturing (Bluetooth, recording) needs the microphone type too
        val type = foregroundTypeFor()
        if (type != foregroundType) {
            goForeground(notification)
        } else {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun goForeground(notification: Notification) {
        val type = foregroundTypeFor()
        try {
            startForeground(NOTIFICATION_ID, notification, type)
            foregroundType = type
        } catch (e: Exception) {
            Log.w(TAG, "foreground with type $type", e)
            startForeground(
                NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
            foregroundType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        }
    }

    private fun foregroundTypeFor(): Int {
        val canCapture = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        return when (canCapture) {
            true -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            false -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        }
    }

    private fun updateSession(state: RadioController.State) {
        val logo = LogoBitmaps.cached(state.logo)
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, state.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle(state))
                .putString(MediaMetadata.METADATA_KEY_ALBUM, getString(R.string.app_name))
                .apply { if (logo != null) putBitmap(MediaMetadata.METADATA_KEY_ART, logo) }
                .build()
        )
        val playing = state.power == FmTuner.Power.ON && !state.muted
        session.setPlaybackState(
            PlaybackState.Builder()
                .setState(
                    when {
                        state.power == FmTuner.Power.STARTING -> PlaybackState.STATE_BUFFERING
                        playing -> PlaybackState.STATE_PLAYING
                        else -> PlaybackState.STATE_PAUSED
                    },
                    PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f,
                )
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                            PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
                            PlaybackState.ACTION_SKIP_TO_NEXT or
                            PlaybackState.ACTION_SKIP_TO_PREVIOUS
                )
                .build()
        )
    }

    private fun subtitle(state: RadioController.State): String = when {
        state.power == FmTuner.Power.STARTING -> getString(R.string.state_starting)
        state.recordingSince != null -> getString(R.string.state_recording)
        state.radioText.isNotEmpty() -> state.radioText
        state.name.isNotEmpty() -> "${formatFrequency(state.frequency)} MHz"
        else -> getString(R.string.app_name)
    }

    private fun notification(state: RadioController.State, favorite: Boolean): Notification {
        val recording = state.recordingSince != null
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(state.title)
            .setContentText(subtitle(state))
            .setLargeIcon(LogoBitmaps.cached(state.logo))
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setShowWhen(recording)
            .setUsesChronometer(recording)
            .apply { state.recordingSince?.let { setWhen(it) } }
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .addAction(action(R.drawable.ic_skip_previous, R.string.action_previous, ACTION_PREVIOUS))
            .addAction(action(R.drawable.ic_power, R.string.action_power_off, ACTION_STOP))
            .addAction(action(R.drawable.ic_skip_next, R.string.action_next, ACTION_NEXT))
            .addAction(
                action(
                    if (favorite) R.drawable.ic_star else R.drawable.ic_star_outline,
                    R.string.action_favorite, ACTION_FAVORITE,
                )
            )
            .addAction(
                action(
                    if (recording) R.drawable.ic_stop else R.drawable.ic_record,
                    if (recording) R.string.action_stop_recording else R.string.action_record,
                    ACTION_RECORD,
                )
            )
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun action(icon: Int, title: Int, action: String) = Notification.Action.Builder(
        Icon.createWithResource(this, icon),
        getString(title),
        PendingIntent.getService(
            this, action.hashCode(), Intent(this, FmService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        ),
    ).build()

    private fun openAppIntent() = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID, getString(R.string.notification_channel),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { setShowBadge(false) }
        )
    }

    companion object {
        private const val TAG = "WaveService"
        private const val CHANNEL_ID = "radio"
        private const val NOTIFICATION_ID = 1
        private const val START_GRACE_MS = 3_000L

        const val ACTION_TOGGLE = "com.android.wave.action.TOGGLE"
        const val ACTION_STOP = "com.android.wave.action.STOP"
        const val ACTION_NEXT = "com.android.wave.action.NEXT"
        const val ACTION_PREVIOUS = "com.android.wave.action.PREVIOUS"
        const val ACTION_RECORD = "com.android.wave.action.RECORD"
        const val ACTION_FAVORITE = "com.android.wave.action.FAVORITE"

        fun start(context: Context) {
            runCatching {
                context.startForegroundService(Intent(context, FmService::class.java))
            }.onFailure { Log.e(TAG, "start", it) }
        }
    }
}
