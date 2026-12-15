package com.android.wave.fm

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import com.android.wave.data.Band
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import qcom.fmradio.FmReceiver
import qcom.fmradio.FmRxEvCallbacksAdaptor

/**
 * The FM receiver chip, through the device's qcom.fmradio library. Every command runs on one
 * thread, in order; events from the chip update [state].
 */
class FmTuner(private val context: Context) {
    enum class Power { OFF, STARTING, ON }

    data class State(
        val power: Power = Power.OFF,
        /** Tuned frequency in kHz, 0 before the first tune */
        val frequency: Int = 0,
        /** RDS program service name, as sent right now */
        val ps: String = "",
        val radioText: String = "",
        val pty: Int = 0,
        val stereo: Boolean = false,
        val rds: Boolean = false,
        val seeking: Boolean = false,
    )

    class UnavailableException(message: String, cause: Throwable? = null) :
        Exception(message, cause)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /**
     * Commands run here, one at a time. The thread has a Looper: the library makes
     * Handlers (PhoneStateListener) when the receiver is created and enabled.
     */
    private val thread = HandlerThread("FmTuner").apply { start() }
    val dispatcher: CoroutineDispatcher = Handler(thread.looper).asCoroutineDispatcher()

    private var receiver: FmReceiver? = null
    private var internalAntenna = false

    @Volatile
    private var pendingEnable: CompletableDeferred<Unit>? = null

    @Volatile
    private var pendingDisable: CompletableDeferred<Unit>? = null

    @Volatile
    private var pendingSlimbus: CompletableDeferred<Unit>? = null

    @Volatile
    private var pendingSearch: CompletableDeferred<Int>? = null

    /** Called with each frequency the chip tunes to */
    @Volatile
    var onTuned: ((Int) -> Unit)? = null

    val isOn get() = _state.value.power == Power.ON

    /** Whether the phone has an FM antenna of its own (else the headset wire is the antenna) */
    val hasInternalAntenna get() = internalAntenna

    /**
     * Load the library and create the receiver. Throws [UnavailableException] on phones
     * without the qcom FM stack or when the app may not use it.
     */
    suspend fun open() = withContext(dispatcher) {
        if (receiver != null) return@withContext
        try {
            if (!libraryLoaded) {
                System.loadLibrary(JNI_LIBRARY)
                libraryLoaded = true
            }
            receiver = FmReceiver(DEVICE_PATH, Callbacks())
            Log.d(TAG, "receiver created")
        } catch (e: Throwable) {
            Log.e(TAG, "FM is not available", e)
            throw UnavailableException(e.message ?: e.javaClass.simpleName, e)
        }
    }

    /** Connect or disconnect the chip's audio port; needed around audio route changes */
    suspend fun setSlimbus(enabled: Boolean) = withContext(dispatcher) {
        val receiver = receiver ?: return@withContext
        val event = CompletableDeferred<Unit>().also { pendingSlimbus = it }
        runCatching { receiver.EnableSlimbus(if (enabled) 1 else 0) }
            .onFailure { Log.w(TAG, "EnableSlimbus", it) }
        withTimeoutOrNull(FW_TIMEOUT_MS) { event.await() }
        pendingSlimbus = null
    }

    /**
     * Power the chip on for [band] and tune to [frequency]. Returns false when it fails.
     */
    suspend fun enable(band: Band, frequency: Int, stereo: Boolean, alternativeFrequency: Boolean) =
        withContext(dispatcher) {
            val receiver = receiver ?: return@withContext false
            if (_state.value.power == Power.ON) return@withContext true
            _state.update { it.copy(power = Power.STARTING) }

            val event = CompletableDeferred<Unit>().also { pendingEnable = it }
            val started = runCatching { receiver.enable(band.toConfig(), context) }
                .onFailure { Log.e(TAG, "enable failed", it) }
                .getOrDefault(false)
            Log.d(TAG, "enable(${band.name}) returned $started")
            var enabled = started && withTimeoutOrNull(RADIO_TIMEOUT_MS) { event.await() } != null
            pendingEnable = null
            if (!enabled) {
                // The chip may already be on (an earlier start whose event came late), or
                // still starting: the library's state tells
                enabled = withTimeoutOrNull(RADIO_TIMEOUT_MS) {
                    while (true) {
                        when (runCatching { receiver.getFMState() }.getOrNull()) {
                            FmReceiver.FMState_Rx_Turned_On -> return@withTimeoutOrNull true
                            FmReceiver.subPwrLevel_FMRx_Starting -> delay(100)
                            else -> return@withTimeoutOrNull false
                        }
                    }
                    @Suppress("UNREACHABLE_CODE")
                    false
                } == true
                if (enabled) Log.w(TAG, "the receiver was already on, going on")
            }
            Log.d(TAG, "power on: $enabled, state ${runCatching { receiver.getFMState() }.getOrNull()}")
            if (!enabled) {
                _state.update { it.copy(power = Power.OFF) }
                return@withContext false
            }

            runCatching {
                receiver.setRawRdsGrpMask()
                receiver.setPowerMode(FmReceiver.FM_RX_NORMAL_POWER_MODE)
                receiver.registerRdsGroupProcessing(
                    FmReceiver.FM_RX_RDS_GRP_RT_EBL or
                            FmReceiver.FM_RX_RDS_GRP_PS_EBL or
                            FmReceiver.FM_RX_RDS_GRP_AF_EBL or
                            FmReceiver.FM_RX_RDS_GRP_PS_SIMPLE_EBL or
                            FmReceiver.FM_RX_RDS_GRP_ECC_EBL or
                            FmReceiver.FM_RX_RDS_GRP_PTYN_EBL or
                            FmReceiver.FM_RX_RDS_GRP_RT_PLUS_EBL
                )
                receiver.enableAFjump(alternativeFrequency)
                internalAntenna = receiver.getInternalAntenna()
                receiver.setInternalAntenna(internalAntenna)
                receiver.setStereoMode(stereo)
            }.onFailure { Log.w(TAG, "setup after enable", it) }

            _state.update { it.copy(power = Power.ON) }
            tuneNow(band.snap(frequency))
            true
        }

    /** Power the chip off */
    suspend fun disable() = withContext(dispatcher) {
        val receiver = receiver ?: return@withContext
        val chipState = runCatching { receiver.getFMState() }.getOrNull()
        if (_state.value.power == Power.OFF && chipState == FmReceiver.FMState_Turned_Off) {
            return@withContext
        }
        if (_state.value.seeking) {
            runCatching { receiver.cancelSearch() }
            delay(200)
        }
        val event = CompletableDeferred<Unit>().also { pendingDisable = it }
        val stopping = runCatching { receiver.disable(context) }.getOrDefault(false)
        if (stopping && runCatching { receiver.getFMState() }.getOrNull() ==
            FmReceiver.subPwrLevel_FMTurning_Off
        ) {
            withTimeoutOrNull(RADIO_TIMEOUT_MS) { event.await() }
        }
        pendingDisable = null
        this@FmTuner.receiver = null // a fresh receiver for the next start, like FM2
        _state.value = State(frequency = _state.value.frequency)
    }

    suspend fun tune(frequency: Int) = withContext(dispatcher) { tuneNow(frequency) }

    private fun tuneNow(frequency: Int) {
        val receiver = receiver ?: return
        if (!isOn) return
        _state.update { it.copy(frequency = frequency, ps = "", radioText = "", pty = 0, rds = false) }
        runCatching { receiver.setStation(frequency) }
    }

    /**
     * Seek to the next station [up] or down. Returns the frequency it stopped on, or null.
     */
    suspend fun seek(up: Boolean, timeoutMs: Long = SEEK_TIMEOUT_MS): Int? =
        withContext(dispatcher) {
            val receiver = receiver ?: return@withContext null
            if (!isOn) return@withContext null
            val event = CompletableDeferred<Int>().also { pendingSearch = it }
            _state.update { it.copy(seeking = true) }
            var frequency: Int? = null
            try {
                val sent = runCatching {
                    receiver.searchStations(
                        FmReceiver.FM_RX_SRCH_MODE_SEEK,
                        FmReceiver.FM_RX_DWELL_PERIOD_1S,
                        if (up) FmReceiver.FM_RX_SEARCHDIR_UP else FmReceiver.FM_RX_SEARCHDIR_DOWN,
                    )
                }.getOrDefault(false)
                if (sent) frequency = withTimeoutOrNull(timeoutMs) { event.await() }
            } finally {
                // Timed out or cancelled: stop the chip searching
                if (!event.isCompleted) runCatching { receiver.cancelSearch() }
                pendingSearch = null
                _state.update { it.copy(seeking = false) }
            }
            frequency
        }

    /** Stop a seek in progress */
    suspend fun cancelSeek() = withContext(dispatcher) {
        if (_state.value.seeking) runCatching { receiver?.cancelSearch() }
        pendingSearch?.complete(_state.value.frequency)
    }

    suspend fun setMuted(muted: Boolean) = withContext(dispatcher) {
        runCatching {
            receiver?.setMuteMode(if (muted) FmReceiver.FM_RX_MUTE else FmReceiver.FM_RX_UNMUTE)
        }
    }

    suspend fun setStereo(stereo: Boolean) = withContext(dispatcher) {
        runCatching { receiver?.setStereoMode(stereo) }
    }

    suspend fun setAlternativeFrequency(enabled: Boolean) = withContext(dispatcher) {
        runCatching { receiver?.enableAFjump(enabled) }
    }

    /** Signal strength as the chip reports it, or null */
    suspend fun rssi(): Int? = withContext(dispatcher) {
        if (!isOn || _state.value.seeking) return@withContext null
        runCatching { receiver?.getRssi() }.getOrNull()
    }

    private fun clean(text: String?) = text.orEmpty()
        .replace(Regex("""[\u0000-\u001F]"""), " ")
        .trim()
        .replace(Regex("""\s+"""), " ")

    /**
     * Chip events; they arrive on the library's thread.
     * Method names must match the library's, so R8 keeps them (see proguard-rules.pro).
     */
    private inner class Callbacks : FmRxEvCallbacksAdaptor() {
        override fun FmRxEvEnableReceiver() {
            Log.d(TAG, "event: enabled")
            pendingEnable?.complete(Unit)
        }

        override fun FmRxEvDisableReceiver() {
            pendingDisable?.complete(Unit)
            _state.update { State(frequency = it.frequency) }
        }

        override fun FmRxEvRadioReset() {
            Log.w(TAG, "radio reset")
            _state.update { State(frequency = it.frequency) }
        }

        override fun FmRxEvRadioTuneStatus(freq: Int) {
            _state.update {
                when (it.frequency == freq) {
                    true -> it
                    false -> it.copy(frequency = freq, ps = "", radioText = "", pty = 0, rds = false)
                }
            }
            onTuned?.invoke(freq)
        }

        override fun FmRxEvSearchComplete(freq: Int) {
            _state.update { it.copy(frequency = freq, ps = "", radioText = "", pty = 0, rds = false) }
            pendingSearch?.complete(freq)
            onTuned?.invoke(freq)
        }

        override fun FmRxEvSearchCancelled() {
            pendingSearch?.complete(_state.value.frequency)
        }

        override fun FmRxEvRdsLockStatus(rdsAvail: Boolean) {
            _state.update { it.copy(rds = rdsAvail) }
        }

        override fun FmRxEvStereoStatus(stereo: Boolean) {
            _state.update { it.copy(stereo = stereo) }
        }

        override fun FmRxEvRdsPsInfo() {
            val data = runCatching { receiver?.getPSInfo() }.getOrNull() ?: return
            val ps = clean(data.getPrgmServices())
            val pty = runCatching { data.getPrgmType() }.getOrDefault(0)
            _state.update { it.copy(ps = ps.ifEmpty { it.ps }, pty = pty, rds = true) }
        }

        override fun FmRxEvRdsRtInfo() {
            val data = runCatching { receiver?.getRTInfo() }.getOrNull() ?: return
            val text = clean(data.getRadioText())
            if (text.isNotEmpty()) _state.update { it.copy(radioText = text, rds = true) }
        }

        override fun FmRxEvEnableSlimbus(status: Int) {
            pendingSlimbus?.complete(Unit)
        }
    }

    private companion object {
        const val TAG = "WaveTuner"
        const val JNI_LIBRARY = "qcomfm_jni"
        const val DEVICE_PATH = "/dev/radio0"
        const val RADIO_TIMEOUT_MS = 5_000L
        const val FW_TIMEOUT_MS = 300L
        const val SEEK_TIMEOUT_MS = 15_000L

        @Volatile
        var libraryLoaded = false
    }
}
