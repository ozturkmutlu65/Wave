package com.android.wave

import android.app.Application
import android.content.ComponentName
import android.service.quicksettings.TileService
import com.android.wave.data.Logos
import com.android.wave.data.Settings
import com.android.wave.data.Stations
import com.android.wave.fm.RadioController
import com.android.wave.service.WaveTileService
import com.android.wave.widget.WaveWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class WaveApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Wave.init(this)
    }
}

/**
 * App-wide objects.
 */
object Wave {
    lateinit var settings: Settings
        private set
    lateinit var stations: Stations
        private set
    lateinit var radio: RadioController
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun init(app: Application) {
        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
        settings = Settings(app)
        stations = Stations(app)
        radio = RadioController(app, settings, stations, Logos(app, client))

        // Settings that change the running radio
        scope.launch {
            var old = settings.current
            settings.values.collect { new ->
                radio.onSettingsChanged(old, new)
                if (new.autoLogos && !old.autoLogos) radio.refreshLogos()
                old = new
            }
        }

        // Widget and quick settings tile follow the radio
        scope.launch {
            combine(radio.state, stations.stations) { state, stations ->
                val favorite = stations.any { it.frequency == state.frequency && it.favorite }
                state to favorite
            }.distinctUntilChanged().collectLatest { (state, favorite) ->
                WaveWidget.update(app, state, favorite)
            }
        }
        scope.launch {
            radio.state.map { it.power }.distinctUntilChanged().collect {
                runCatching {
                    TileService.requestListeningState(
                        app, ComponentName(app, WaveTileService::class.java),
                    )
                }
            }
        }
    }
}
