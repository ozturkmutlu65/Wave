package com.android.wave.fm

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Records FM sound to an AAC (.m4a) file in the shared Recordings (or Music) folder.
 * PCM comes from [FmAudio]'s capture, encoding runs on the capture thread.
 */
class FmRecorder(private val context: Context) : FmAudio.PcmListener {
    private var uri: Uri? = null
    private var descriptor: ParcelFileDescriptor? = null
    private var codec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var track = -1
    private var samples = 0L
    private val info = MediaCodec.BufferInfo()

    @Volatile
    var isRecording = false
        private set

    /** When the recording started, for the timer */
    var startedAt = 0L
        private set

    /**
     * Create the file and the encoder. Feed it by adding this as a PCM listener.
     */
    @Synchronized
    fun start(title: String) {
        check(!isRecording)
        val resolver = context.contentResolver
        val time = SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.ROOT).format(Date())
        val name = "${safe(title)} $time.m4a"
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.TITLE, "$title $time")
            put(MediaStore.Audio.Media.ARTIST, "Wave")
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            put(MediaStore.Audio.Media.RELATIVE_PATH, RELATIVE_PATH)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: error("MediaStore insert failed")
        try {
            val descriptor = resolver.openFileDescriptor(uri, "rw") ?: error("open failed")
            val format = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC, FmAudio.SAMPLE_RATE, FmAudio.CHANNELS,
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
            }
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
            this.uri = uri
            this.descriptor = descriptor
            this.codec = codec
            muxer = MediaMuxer(descriptor.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            track = -1
            samples = 0
            startedAt = System.currentTimeMillis()
            isRecording = true
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            release()
            throw e
        }
    }

    @Synchronized
    override fun onPcm(buffer: ByteArray, size: Int) {
        if (!isRecording) return
        val codec = codec ?: return
        try {
            var offset = 0
            while (offset < size) {
                val index = codec.dequeueInputBuffer(10_000)
                if (index < 0) {
                    drain(false)
                    continue
                }
                val input = codec.getInputBuffer(index) ?: continue
                val count = minOf(input.remaining(), size - offset)
                input.clear()
                input.put(buffer, offset, count)
                codec.queueInputBuffer(index, 0, count, presentationTimeUs(), 0)
                samples += count / BYTES_PER_FRAME
                offset += count
                drain(false)
            }
        } catch (e: Exception) {
            Log.e(TAG, "encode", e)
        }
    }

    /**
     * Finish the file. Returns its uri, or null when nothing was recorded.
     */
    @Synchronized
    fun stop(): Uri? {
        if (!isRecording) return null
        isRecording = false
        val uri = uri
        var ok = false
        try {
            val codec = codec!!
            val index = codec.dequeueInputBuffer(100_000)
            if (index >= 0) {
                codec.queueInputBuffer(
                    index, 0, 0, presentationTimeUs(), MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                )
            }
            drain(true)
            ok = track >= 0
            if (ok) muxer?.stop()
        } catch (e: Exception) {
            Log.e(TAG, "stop", e)
            ok = false
        }
        release()

        val resolver = context.contentResolver
        if (uri == null) return null
        return when (ok) {
            true -> {
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) },
                    null, null,
                )
                uri
            }

            false -> {
                resolver.delete(uri, null, null)
                null
            }
        }
    }

    private fun drain(endOfStream: Boolean) {
        val codec = codec ?: return
        val muxer = muxer ?: return
        while (true) {
            val index = codec.dequeueOutputBuffer(info, if (endOfStream) 10_000 else 0)
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                }

                index == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) return

                index >= 0 -> {
                    val output = codec.getOutputBuffer(index)
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (output != null && info.size > 0 && !config && track >= 0) {
                        output.position(info.offset)
                        output.limit(info.offset + info.size)
                        muxer.writeSampleData(track, output, info)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    private fun presentationTimeUs() = samples * 1_000_000L / FmAudio.SAMPLE_RATE

    private fun release() {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { muxer?.release() }
        runCatching { descriptor?.close() }
        codec = null
        muxer = null
        descriptor = null
        uri = null
    }

    private fun safe(title: String) = title.replace(Regex("""[\\/:*?"<>|]"""), " ").trim()

    companion object {
        private const val TAG = "WaveRecorder"
        private const val BIT_RATE = 160_000
        private const val BYTES_PER_FRAME = 2 * FmAudio.CHANNELS

        /** Where recordings go, relative to the shared storage */
        val RELATIVE_PATH: String = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                "${Environment.DIRECTORY_RECORDINGS}/Wave/"
            else -> "${Environment.DIRECTORY_MUSIC}/Wave/"
        }
    }
}
