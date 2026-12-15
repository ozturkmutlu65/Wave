package com.android.wave.fm

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.util.Log
import com.android.wave.data.Settings.Output
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Where FM sound goes.
 *
 * Wired headphones and the speaker use the audio HAL's FM loopback (the chip's sound goes
 * straight to the output), like FM2. Bluetooth can't be reached that way, so the sound is
 * captured from the FM tuner input and played to the Bluetooth device. Recording uses the
 * same capture.
 */
class FmAudio(context: Context) {
    /** Called with 16-bit stereo PCM at [SAMPLE_RATE] */
    fun interface PcmListener {
        fun onPcm(buffer: ByteArray, size: Int)
    }

    private val audioManager = context.getSystemService(AudioManager::class.java)

    /** The output sound goes to now, or null when silent */
    @Volatile
    var output: Output? = null
        private set

    private var hardwareLoopback = false

    @Volatile
    private var sinkDevice: AudioDeviceInfo? = null

    private val listeners = CopyOnWriteArrayList<PcmListener>()
    private var capture: Capture? = null

    /** Called on the capture thread when capturing fails (no permission, busy input) */
    @Volatile
    var onCaptureError: ((Exception) -> Unit)? = null

    fun hasWiredHeadset() = outputs().any { it.type in WIRED_TYPES }

    fun bluetoothDevice(): AudioDeviceInfo? = outputs().firstOrNull { it.type in BLUETOOTH_TYPES }

    fun available(output: Output) = when (output) {
        Output.HEADPHONES -> hasWiredHeadset()
        Output.SPEAKER -> true
        Output.BLUETOOTH -> bluetoothDevice() != null
    }

    private fun outputs() = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)

    /** Output device types, for the log */
    fun describeOutputs() = outputs().joinToString { "${it.type}:${it.productName}" }

    /**
     * Start sound on [target], switching from the current output. Returns false when
     * [target] isn't connected.
     */
    suspend fun start(target: Output, tuner: FmTuner): Boolean {
        when (target) {
            Output.HEADPHONES, Output.SPEAKER -> {
                stopSink()
                when (hardwareLoopback) {
                    // Speaker ↔ headphones while playing: reroute the loopback
                    true -> if (output != target) {
                        tuner.setSlimbus(false)
                        setParameter("fm_routing", deviceType(target) or DEVICE_OUT_FM)
                        tuner.setSlimbus(true)
                    }

                    false -> {
                        // Left on when FM was killed: turn it off first
                        if (audioManager.getParameters("fm_status").contains("1")) {
                            setParameter(
                                "fm_routing",
                                AudioDeviceInfo.TYPE_WIRED_HEADPHONES or DEVICE_OUT_FM,
                            )
                        }
                        tuner.setSlimbus(true)
                        hardwareLoopback = true
                        output = target // the volume depends on the device
                        applyVolume()
                        setParameter("handle_fm", deviceType(target) or DEVICE_OUT_FM)
                    }
                }
            }

            Output.BLUETOOTH -> {
                val device = bluetoothDevice() ?: return false
                stopHardwareLoopback()
                sinkDevice = device
                updateCapture()
                tuner.setSlimbus(true)
            }
        }
        output = target
        return true
    }

    /** Silence FM sound; recording listeners keep their capture */
    fun stop() {
        stopHardwareLoopback()
        stopSink()
        output = null
    }

    /** Follow the media volume; the loopback doesn't do it by itself */
    fun applyVolume() {
        val output = output ?: return
        if (!hardwareLoopback) return
        val index = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val decibels = runCatching {
            audioManager.getStreamVolumeDb(AudioManager.STREAM_MUSIC, index, deviceType(output))
        }.getOrElse { return }
        val volume = Math.exp(decibels * 0.115129).toFloat() // dB to amplitude
        audioManager.setParameters("fm_volume=$volume")
    }

    fun addPcmListener(listener: PcmListener) {
        listeners += listener
        updateCapture()
    }

    fun removePcmListener(listener: PcmListener) {
        listeners -= listener
        updateCapture()
    }

    private fun stopHardwareLoopback() {
        if (!hardwareLoopback) return
        hardwareLoopback = false
        setParameter("handle_fm", deviceType(output ?: Output.HEADPHONES))
    }

    private fun stopSink() {
        if (sinkDevice == null) return
        sinkDevice = null
        updateCapture()
    }

    @Synchronized
    private fun updateCapture() {
        val needed = sinkDevice != null || listeners.isNotEmpty()
        when {
            needed && capture == null -> capture = Capture().also { it.start() }
            !needed && capture != null -> {
                capture?.finish()
                capture = null
            }
        }
    }

    private fun setParameter(key: String, value: Int) {
        Log.d(TAG, "$key=$value")
        audioManager.setParameters("$key=$value")
    }

    private fun deviceType(output: Output) = when (output) {
        Output.SPEAKER -> AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        else -> AudioDeviceInfo.TYPE_WIRED_HEADPHONES
    }

    /**
     * Reads the FM tuner input; plays it to [sinkDevice] and hands it to [listeners].
     */
    private inner class Capture : Thread("FmCapture") {
        @Volatile
        private var running = true

        fun finish() {
            running = false
            runCatching { join(1_000) }
        }

        override fun run() {
            val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_IN, ENCODING)
            val bufferSize = minBuffer.coerceAtLeast(4096) * 2
            val record = try {
                @Suppress("MissingPermission")
                AudioRecord(AUDIO_SOURCE_RADIO_TUNER, SAMPLE_RATE, CHANNEL_IN, ENCODING, bufferSize)
                    .also {
                        check(it.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord init" }
                        it.startRecording()
                    }
            } catch (e: Exception) {
                Log.e(TAG, "capture failed", e)
                onCaptureError?.invoke(e)
                return
            }

            var track: AudioTrack? = null
            var trackDevice: AudioDeviceInfo? = null
            val buffer = ByteArray(minBuffer.coerceAtLeast(4096))
            var skipped = 0
            try {
                while (running) {
                    val size = record.read(buffer, 0, buffer.size)
                    if (size <= 0) {
                        if (size < 0) sleep(20)
                        continue
                    }
                    // The first frames pop
                    if (skipped < FRAMES_TO_SKIP) {
                        skipped++
                        continue
                    }

                    val device = sinkDevice
                    if (device != trackDevice) {
                        track?.release()
                        track = device?.let { newTrack(bufferSize, it) }
                        trackDevice = device
                    }
                    track?.write(buffer, 0, size)

                    listeners.forEach { it.onPcm(buffer, size) }
                }
            } catch (e: Exception) {
                Log.e(TAG, "capture loop", e)
            } finally {
                runCatching { record.stop() }
                record.release()
                track?.let {
                    runCatching { it.stop() }
                    it.release()
                }
            }
        }

        private fun newTrack(bufferSize: Int, device: AudioDeviceInfo) = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(ENCODING)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .also {
                it.setPreferredDevice(device)
                it.play()
            }
    }

    companion object {
        private const val TAG = "WaveAudio"

        const val SAMPLE_RATE = 44_100
        const val CHANNELS = 2
        private const val CHANNEL_IN = AudioFormat.CHANNEL_IN_STEREO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
        private const val FRAMES_TO_SKIP = 3

        /** MediaRecorder.AudioSource.RADIO_TUNER (a system API) */
        private const val AUDIO_SOURCE_RADIO_TUNER = 1998

        /** AudioSystem.DEVICE_OUT_FM, or-ed into the device like FM2 does */
        private const val DEVICE_OUT_FM = 0x100000

        private val WIRED_TYPES = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
        )

        private val BLUETOOTH_TYPES = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
        )
    }
}
