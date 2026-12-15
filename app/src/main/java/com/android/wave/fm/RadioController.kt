package com.android.wave.fm

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.android.wave.R
import com.android.wave.data.Logos
import com.android.wave.data.Settings
import com.android.wave.data.Settings.Output
import com.android.wave.data.Station
import com.android.wave.data.Stations
import com.android.wave.data.formatFrequency
import com.android.wave.service.FmService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/**
 * The radio: powers the tuner, routes its sound, records, and keeps the station list.
 * The UI, the service, the widget and the quick settings tile all drive this one object.
 */
class RadioController(
    private val context: Context,
    private val settings: Settings,
    private val stations: Stations,
    private val logos: Logos,
) {
    enum class Problem {
        /** No qcom FM stack, or the app may not use it */
        UNAVAILABLE,

        /** No wired headset to act as the antenna */
        NO_ANTENNA,

        /** The chip didn't power on */
        START_FAILED,
    }

    data class State(
        val power: FmTuner.Power = FmTuner.Power.OFF,
        val frequency: Int,
        /** Name to show: the user's, else what the station broadcasts */
        val name: String = "",
        val radioText: String = "",
        val logo: String? = null,
        val stereo: Boolean = false,
        val rds: Boolean = false,
        val seeking: Boolean = false,
        val scanning: Boolean = false,
        /** Found so far while scanning */
        val scanFound: Int = 0,
        val output: Output? = null,
        val outputs: Set<Output> = setOf(Output.SPEAKER),
        val bluetoothName: String? = null,
        val recordingSince: Long? = null,
        val problem: Problem? = null,
        val muted: Boolean = false,
    ) {
        val isOn get() = power == FmTuner.Power.ON
        val title get() = name.ifEmpty { "${formatFrequency(frequency)} MHz" }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val commands = Mutex()
    private val audioManager = context.getSystemService(AudioManager::class.java)

    val tuner = FmTuner(context)
    private val audio = FmAudio(context)
    private val recorder = FmRecorder(context)

    private val _state = MutableStateFlow(State(frequency = settings.current.frequency))
    val state: StateFlow<State> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<Int>(extraBufferCapacity = 8)

    /** String resources to show the user once */
    val messages: SharedFlow<Int> = _messages.asSharedFlow()

    /** RDS names heard per frequency, with how often: stations scroll text through PS */
    private val heardNames = mutableMapOf<Int, MutableMap<String, Int>>()
    private val foundLogos = mutableMapOf<Int, String>()
    private val logoLookups = mutableSetOf<String>()

    private var scanJob: Job? = null
    private var focusRequest: AudioFocusRequest? = null
    private var mutedForFocus = false

    init {
        tuner.onTuned = { frequency ->
            scope.launch { settings.setFrequency(frequency) }
        }

        audio.onCaptureError = {
            scope.launch { onCaptureFailed() }
        }

        // Tuner events into the radio state
        scope.launch {
            combine(tuner.state, stations.stations) { tuner, stations -> tuner to stations }
                .collect { (tuner, stations) -> onTunerState(tuner, stations) }
        }

        // Look up the logo of the station on air
        scope.launch {
            _state.map { it.frequency to it.name }
                .distinctUntilChanged()
                .collect { (frequency, name) -> lookUpLogo(frequency, name) }
        }

        updateOutputs()
        audioManager.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) =
                onDevicesChanged()

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) =
                onDevicesChanged()
        }, Handler(Looper.getMainLooper()))

        context.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, -1) == AudioManager.STREAM_MUSIC) {
                    audio.applyVolume()
                }
            }
        }, IntentFilter(VOLUME_CHANGED_ACTION), Context.RECEIVER_EXPORTED)
    }

    fun toggle() = if (_state.value.power == FmTuner.Power.OFF) powerOn() else powerOff()

    fun powerOn() {
        scope.launch {
            commands.withLock { start() }
        }
    }

    fun powerOff() {
        scanJob?.cancel()
        scope.launch {
            commands.withLock { stop() }
        }
    }

    fun tune(frequency: Int) {
        val band = settings.current.band
        val target = band.snap(frequency)
        _state.update { it.copy(frequency = target) }
        settings.setFrequency(target)
        scope.launch {
            if (tuner.isOn) tuner.tune(target)
        }
    }

    /** One band step up or down */
    fun step(up: Boolean) {
        val band = settings.current.band
        val current = _state.value.frequency
        val next = when {
            up && current >= band.upperKHz -> band.lowerKHz
            !up && current <= band.lowerKHz -> band.upperKHz
            up -> current + band.stepKHz
            else -> current - band.stepKHz
        }
        tune(next)
    }

    fun seek(up: Boolean) {
        if (!tuner.isOn || _state.value.seeking || _state.value.scanning) return
        scope.launch { tuner.seek(up) }
    }

    /** Next or previous saved station; seek when there are none */
    fun skip(up: Boolean) {
        val saved = stations.stations.value.let { list ->
            list.filter { it.favorite }.ifEmpty { list }
        }.map { it.frequency }
        if (saved.isEmpty()) {
            seek(up)
            return
        }
        val current = _state.value.frequency
        val target = when (up) {
            true -> saved.firstOrNull { it > current } ?: saved.first()
            false -> saved.lastOrNull { it < current } ?: saved.last()
        }
        if (_state.value.power == FmTuner.Power.OFF) {
            settings.setFrequency(target)
            _state.update { it.copy(frequency = target) }
        } else {
            tune(target)
        }
    }

    /** Find every station on the band; the old scanned list is replaced */
    fun scan() {
        if (_state.value.scanning) return
        scanJob = scope.launch {
            commands.withLock {
                if (!tuner.isOn && !start()) return@withLock
                scanStations()
            }
        }
    }

    fun cancelScan() {
        scanJob?.cancel()
    }

    fun setOutput(output: Output) {
        settings.setOutput(output)
        if (output == Output.BLUETOOTH && !hasRecordPermission()) {
            _messages.tryEmit(R.string.message_permission_needed)
            return
        }
        scope.launch {
            commands.withLock {
                if (!tuner.isOn) return@withLock
                if (!audio.start(output, tuner)) {
                    _messages.tryEmit(R.string.message_output_unavailable)
                }
                _state.update { it.copy(output = audio.output) }
            }
        }
    }

    fun toggleRecording() {
        val since = _state.value.recordingSince
        if (since != null) {
            stopRecording(save = true)
            return
        }
        if (!tuner.isOn) return
        if (!hasRecordPermission()) {
            _messages.tryEmit(R.string.message_permission_needed)
            return
        }
        try {
            val state = _state.value
            val title = listOf(formatFrequency(state.frequency), state.name)
                .filter { it.isNotEmpty() }
                .joinToString(" ")
            recorder.start("Wave $title")
            audio.addPcmListener(recorder)
            _state.update { it.copy(recordingSince = recorder.startedAt) }
        } catch (e: Exception) {
            Log.e(TAG, "record", e)
            _messages.tryEmit(R.string.message_record_failed)
        }
    }

    fun toggleFavorite() {
        val state = _state.value
        stations.toggleFavorite(state.frequency, bestHeardName(state.frequency))
        foundLogos[state.frequency]?.let { stations.setLogo(state.frequency, it) }
    }

    fun rename(frequency: Int, name: String) {
        stations.rename(frequency, name, bestHeardName(frequency))
    }

    fun clearProblem() = _state.update { it.copy(problem = null) }

    private fun hasRecordPermission() =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED

    /** Power on with the saved settings. Returns whether it worked. */
    private suspend fun start(): Boolean {
        if (tuner.isOn) return true
        val values = settings.current
        _state.update { it.copy(power = FmTuner.Power.STARTING, problem = null) }

        try {
            tuner.open()
        } catch (e: FmTuner.UnavailableException) {
            _state.update { it.copy(power = FmTuner.Power.OFF, problem = Problem.UNAVAILABLE) }
            return false
        }

        if (!audio.hasWiredHeadset() && !knownInternalAntenna) {
            _state.update { it.copy(power = FmTuner.Power.OFF, problem = Problem.NO_ANTENNA) }
            return false
        }

        if (!requestFocus()) {
            _state.update { it.copy(power = FmTuner.Power.OFF) }
            return false
        }
        FmService.start(context)

        val output = chooseOutput(values.output)
        // Like FM2: the loopback is set up before the chip powers on
        if (output != Output.BLUETOOTH) audio.start(output, tuner)
        val enabled = tuner.enable(
            values.band, values.frequency, values.stereo, values.alternativeFrequency,
        )
        if (!enabled) {
            audio.stop()
            abandonFocus()
            _state.update { it.copy(power = FmTuner.Power.OFF, problem = Problem.START_FAILED) }
            return false
        }
        knownInternalAntenna = tuner.hasInternalAntenna
        if (output == Output.BLUETOOTH && !audio.start(output, tuner)) {
            audio.start(chooseOutput(Output.HEADPHONES), tuner)
        }
        _state.update { it.copy(output = audio.output) }
        return true
    }

    private suspend fun stop() {
        if (_state.value.recordingSince != null) stopRecording(save = true)
        audio.stop()
        tuner.disable()
        abandonFocus()
        mutedForFocus = false
        _state.update { it.copy(output = null, muted = false) }
    }

    private fun chooseOutput(wanted: Output): Output = when {
        wanted == Output.BLUETOOTH && hasRecordPermission() && audio.available(wanted) -> wanted
        wanted == Output.SPEAKER -> Output.SPEAKER
        audio.hasWiredHeadset() -> Output.HEADPHONES
        else -> Output.SPEAKER
    }

    private suspend fun scanStations() {
        val band = settings.current.band
        val start = _state.value.frequency
        val found = linkedMapOf<Int, String>()
        _state.update { it.copy(scanning = true, scanFound = 0) }
        try {
            tuner.setMuted(true)
            tuner.tune(band.lowerKHz)
            var last = band.lowerKHz - 1
            for (i in 0 until MAX_SCAN_STATIONS) {
                val frequency = tuner.seek(up = true) ?: break
                if (frequency <= last) break // wrapped around
                last = frequency
                val name = withTimeoutOrNull(PS_WAIT_MS) {
                    tuner.state.first { it.frequency == frequency && it.ps.isNotEmpty() }.ps
                }.orEmpty()
                found[frequency] = name
                _state.update { it.copy(scanFound = found.size) }
            }
            stations.replaceScanned(found)
            _messages.tryEmit(
                if (found.isEmpty()) R.string.message_scan_none else R.string.message_scan_done
            )
            if (settings.current.autoLogos) fetchLogos(stations.stations.value)
        } finally {
            withContext(NonCancellable) {
                tuner.cancelSeek()
                val target = found.keys.firstOrNull()?.takeIf { start !in found } ?: start
                tuner.tune(target)
                tuner.setMuted(mutedForFocus)
                _state.update { it.copy(scanning = false) }
            }
        }
    }

    private fun stopRecording(save: Boolean) {
        audio.removePcmListener(recorder)
        val uri: Uri? = recorder.stop()
        _state.update { it.copy(recordingSince = null) }
        if (save) {
            _messages.tryEmit(if (uri != null) R.string.message_recorded else R.string.message_record_failed)
        }
    }

    private fun onCaptureFailed() {
        if (_state.value.recordingSince != null) {
            stopRecording(save = false)
            _messages.tryEmit(R.string.message_record_failed)
        }
        if (audio.output == Output.BLUETOOTH) {
            _messages.tryEmit(R.string.message_bluetooth_failed)
            scope.launch {
                commands.withLock {
                    if (tuner.isOn) audio.start(chooseOutput(Output.HEADPHONES), tuner)
                    _state.update { it.copy(output = audio.output) }
                }
            }
        }
    }

    private fun onTunerState(tuner: FmTuner.State, saved: List<Station>) {
        // Learn the station's name: the PS text it sends most often
        if (tuner.ps.isNotEmpty() && tuner.frequency > 0 && !_state.value.scanning) {
            val names = heardNames.getOrPut(tuner.frequency) { mutableMapOf() }
            names[tuner.ps] = (names[tuner.ps] ?: 0) + 1
            bestHeardName(tuner.frequency).takeIf { it.isNotEmpty() }?.let {
                stations.setRdsName(tuner.frequency, it)
            }
        }

        val frequency = tuner.frequency.takeIf { it > 0 } ?: _state.value.frequency
        val station = saved.firstOrNull { it.frequency == frequency }
        val name = station?.name?.ifBlank { null }
            ?: bestHeardName(frequency).ifEmpty { null }
            ?: station?.rdsName
            ?: tuner.ps
        _state.update {
            it.copy(
                power = when {
                    // The controller decides when it's starting
                    it.power == FmTuner.Power.STARTING && tuner.power == FmTuner.Power.OFF ->
                        FmTuner.Power.STARTING
                    else -> tuner.power
                },
                frequency = frequency,
                name = name,
                radioText = tuner.radioText.takeIf { text -> text != name }.orEmpty(),
                logo = station?.logo ?: foundLogos[frequency],
                stereo = tuner.stereo,
                rds = tuner.rds,
                seeking = tuner.seeking,
            )
        }
        // Turned off by the chip itself (reset): clean up the rest
        if (tuner.power == FmTuner.Power.OFF && _state.value.output != null && !commands.isLocked) {
            scope.launch { commands.withLock { stop() } }
        }
    }

    private fun bestHeardName(frequency: Int): String {
        val names = heardNames[frequency] ?: return ""
        val best = names.maxByOrNull { it.value } ?: return ""
        return when {
            names.size == 1 || best.value >= 2 -> best.key
            else -> ""
        }
    }

    private suspend fun lookUpLogo(frequency: Int, name: String) {
        if (!settings.current.autoLogos || name.isBlank()) return
        val station = stations.get(frequency)
        if (station?.logo != null || foundLogos.containsKey(frequency)) return
        val key = "$frequency/$name"
        if (!logoLookups.add(key)) return
        val url = logos.find(name, country()) ?: return
        foundLogos[frequency] = url
        if (station != null) stations.setLogo(frequency, url)
        if (_state.value.frequency == frequency) _state.update { it.copy(logo = url) }
    }

    private fun fetchLogos(list: List<Station>) {
        scope.launch {
            list.filter { it.logo == null && it.displayName.isNotBlank() }.forEach { station ->
                logos.find(station.displayName, country())?.let { url ->
                    foundLogos[station.frequency] = url
                    stations.setLogo(station.frequency, url)
                }
            }
        }
    }

    /** Find logos again, e.g. after the setting is turned on */
    fun refreshLogos() {
        logoLookups.clear()
        fetchLogos(stations.stations.value)
        val state = _state.value
        scope.launch { lookUpLogo(state.frequency, state.name) }
    }

    private fun country(): String = Locale.getDefault().country.ifEmpty { "TR" }

    private fun onDevicesChanged() {
        updateOutputs()
        val state = _state.value
        if (!state.isOn) return
        scope.launch {
            commands.withLock {
                if (!tuner.isOn) return@withLock
                // The headset wire is the antenna
                if (!audio.hasWiredHeadset() && !tuner.hasInternalAntenna) {
                    stop()
                    _state.update { it.copy(problem = Problem.NO_ANTENNA) }
                    return@withLock
                }
                val wanted = settings.current.output
                val current = audio.output
                val target = when {
                    current == null -> return@withLock
                    !audio.available(current) -> chooseOutput(Output.HEADPHONES)
                    // A Bluetooth device came back and the user wants Bluetooth
                    wanted == Output.BLUETOOTH && current != wanted && audio.available(wanted) &&
                            hasRecordPermission() -> wanted
                    else -> return@withLock
                }
                audio.start(target, tuner)
                _state.update { it.copy(output = audio.output) }
            }
        }
    }

    private fun updateOutputs() {
        val outputs = Output.entries.filter { audio.available(it) }.toSet()
        _state.update {
            it.copy(outputs = outputs, bluetoothName = audio.bluetoothDevice()?.productName?.toString())
        }
    }

    private fun requestFocus(): Boolean {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener({ change -> onFocusChange(change) }, Handler(Looper.getMainLooper()))
            .build()
        focusRequest = request
        return audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> powerOff()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> setFocusMuted(true)
            AudioManager.AUDIOFOCUS_GAIN -> setFocusMuted(false)
        }
    }

    private fun setFocusMuted(muted: Boolean) {
        mutedForFocus = muted
        _state.update { it.copy(muted = muted) }
        scope.launch { tuner.setMuted(muted) }
    }

    /** Apply a changed setting to the running radio */
    fun onSettingsChanged(old: Settings.Values, new: Settings.Values) {
        if (!tuner.isOn) return
        scope.launch {
            if (old.stereo != new.stereo) tuner.setStereo(new.stereo)
            if (old.alternativeFrequency != new.alternativeFrequency) {
                tuner.setAlternativeFrequency(new.alternativeFrequency)
            }
            if (old.band != new.band) {
                // A new band needs a restart
                commands.withLock {
                    stop()
                    start()
                }
            }
        }
    }

    private var knownInternalAntenna: Boolean
        get() = context.getSharedPreferences(STATE_PREFERENCES, Context.MODE_PRIVATE)
            .getBoolean(KEY_INTERNAL_ANTENNA, false)
        set(value) {
            context.getSharedPreferences(STATE_PREFERENCES, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_INTERNAL_ANTENNA, value).apply()
        }

    private companion object {
        const val TAG = "WaveRadio"
        const val MAX_SCAN_STATIONS = 60
        const val PS_WAIT_MS = 2_500L
        const val STATE_PREFERENCES = "state"
        const val KEY_INTERNAL_ANTENNA = "internal_antenna"

        /** AudioManager.VOLUME_CHANGED_ACTION and its extra (hidden, but stable) */
        const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"
        const val EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
    }
}
