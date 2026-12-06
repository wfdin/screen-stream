package com.example.screenstream.capture

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.os.Build
import android.util.Log

/**
 * AudioPlaybackCapture (Android 10+): merekam audio yang diputar aplikasi lain
 * melalui MediaProjection consent yang sudah ada. Membutuhkan RECORD_AUDIO.
 */
class AudioCapturer(private val context: Context) {
    @Volatile
    var error: String? = null
        private set

    @Volatile
    private var running = false
    private var audioRecord: AudioRecord? = null
    private var thread: Thread? = null

    fun start(projection: MediaProjection, broadcaster: AudioBroadcaster): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            error = "unsupported_android"
            return false
        }
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            error = "permission_denied"
            return false
        }

        return try {
            val captureConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()

            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )

            val record = AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(maxOf(minBuffer, FRAME_BYTES * 4))
                .setAudioPlaybackCaptureConfig(captureConfig)
                .build()
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                error = "init_failed"
                record.release()
                return false
            }

            audioRecord = record
            record.startRecording()
            running = true
            thread = Thread({
                val buffer = ByteArray(FRAME_BYTES)
                while (running) {
                    val read = audioRecord?.read(buffer, 0, buffer.size) ?: break
                    if (read > 0) broadcaster.emit(buffer.copyOf(read))
                }
            }, "screen-stream-audio").apply { start() }

            error = null
            Log.d(TAG, "audio playback capture started @${SAMPLE_RATE}Hz mono")
            true
        } catch (e: Exception) {
            error = "${e.javaClass.simpleName}: ${e.message}"
            Log.e(TAG, "gagal mulai audio: $error")
            false
        }
    }

    @Synchronized
    fun stop() {
        running = false
        thread?.interrupt()
        thread = null
        try {
            audioRecord?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "audioRecord.stop gagal", e)
        }
        try {
            audioRecord?.release()
        } catch (e: Exception) {
            Log.w(TAG, "audioRecord.release gagal", e)
        }
        audioRecord = null
        Log.d(TAG, "audio capture stopped")
    }

    private companion object {
        const val TAG = "ScreenStream"
        const val SAMPLE_RATE = 24_000
        const val FRAME_MS = 20
        const val FRAME_BYTES = SAMPLE_RATE * FRAME_MS / 1_000 * 2
    }
}
