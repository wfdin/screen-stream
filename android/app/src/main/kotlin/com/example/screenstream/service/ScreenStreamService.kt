package com.example.screenstream.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log
import com.example.screenstream.capture.AudioBroadcaster
import com.example.screenstream.capture.AudioCapturer
import com.example.screenstream.capture.FrameBroadcaster
import com.example.screenstream.capture.ScreenCapturer
import com.example.screenstream.core.StreamConfig
import com.example.screenstream.net.NetworkMonitor
import com.example.screenstream.server.StreamServer
import com.example.screenstream.core.StreamStatus
import com.example.screenstream.util.NotificationHelper

/**
 * Foreground service yang memiliki seluruh resource streaming: MediaProjection,
 * VirtualDisplay, encoder, dan (M2+) server HTTP. Activity boleh hancur kapan saja.
 */
class ScreenStreamService : Service() {

    private lateinit var handlerThread: HandlerThread
    private lateinit var handler: Handler
    private val broadcaster = FrameBroadcaster()
    private val audioBroadcaster = AudioBroadcaster()
    private var audioCapturer: AudioCapturer? = null
    private var capturer: ScreenCapturer? = null
    private var server: StreamServer? = null
    private var networkMonitor: NetworkMonitor? = null
    private var projection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var config: StreamConfig = StreamConfig()
    private var audioActive = false
    private var stopping = false

    override fun onCreate() {
        super.onCreate()
        handlerThread = HandlerThread("screen-stream-capture").apply { start() }
        handler = Handler(handlerThread.looper)
        capturer = ScreenCapturer(this, handler)
        audioCapturer = AudioCapturer(this)
        server = StreamServer(this)
        networkMonitor = NetworkMonitor(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startStreaming(intent)
            ACTION_STOP -> stopStreaming("user_stop")
            ACTION_UPDATE_CONFIG -> updateConfig(intent)
        }
        // Token MediaProjection sekali pakai => restart otomatis tidak berguna.
        return START_NOT_STICKY
    }

    private fun startStreaming(intent: Intent) {
        val status = StreamingStateHolder.get().status
        // ChannelBridge sudah menandai STARTING sebelum startForegroundService(),
        // jadi STARTING bukan alasan untuk mengabaikan ACTION_START. Jika diabaikan,
        // startForeground() tidak pernah dipanggil dan Android akan membunuh proses.
        if (status == StreamStatus.STREAMING || status == StreamStatus.STOPPING) {
            Log.w(TAG, "start diabaikan, status=$status")
            return
        }

        config = StreamConfig.fromBundle(intent.getBundleExtra(EXTRA_CONFIG))
        stopping = false
        StreamingStateHolder.update {
            it.copy(status = StreamStatus.STARTING, port = config.port, error = null)
        }

        // WAJIB sebelum getMediaProjection() pada Android 14+.
        startForegroundCompat(NotificationHelper.build(this, "Menyiapkan…"))

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (resultCode != Activity.RESULT_OK || resultData == null) {
            fail("no_consent")
            return
        }

        val manager = getSystemService(MediaProjectionManager::class.java)
        projection = try {
            manager.getMediaProjection(resultCode, resultData)
        } catch (e: Exception) {
            fail("projection_failed: ${e.message}")
            return
        }

        // WAJIB didaftarkan sebelum createVirtualDisplay() pada Android 14+.
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                Log.d(TAG, "proyeksi dihentikan sistem/user")
                stopStreaming("projection_stopped")
            }
        }
        projectionCallback = callback
        projection?.registerCallback(callback, handler)
        acquireLocks()

        audioActive = if (config.audioEnabled) {
            val ok = audioCapturer!!.start(projection!!, audioBroadcaster)
            if (!ok) Log.w(TAG, "audio tidak aktif: ${audioCapturer!!.error}")
            ok
        } else {
            false
        }

        val size: android.util.Size
        val actualPort: Int
        try {
            size = capturer!!.start(projection!!, config, broadcaster) { newSize ->
                StreamingStateHolder.update {
                    it.copy(width = newSize.width, height = newSize.height)
                }
                updateNotification(notificationText())
            }
            actualPort = server!!.start(
                config,
                broadcaster,
                audioBroadcaster,
            ) { StreamingStateHolder.get() }
        } catch (e: Exception) {
            Log.e(TAG, "gagal mulai capture/server", e)
            fail("capture_or_server_failed: ${e.message}")
            return
        }

        val monitor = networkMonitor!!
        monitor.port = actualPort
        monitor.accessEnabled = config.accessCodeEnabled
        monitor.tokenQuery = config.accessCode
        monitor.start { urls -> onNetworkUrls(urls) }

        StreamingStateHolder.update {
            it.copy(
                status = StreamStatus.STREAMING,
                port = actualPort,
                urls = monitor.buildUrls(),
                width = size.width,
                height = size.height,
                fps = config.fps,
                startedAtMs = System.currentTimeMillis(),
                error = null,
                audioEnabled = audioActive,
                audioClients = audioBroadcaster.clientCount.get(),
            )
        }
        updateNotification(notificationText())
        Log.d(TAG, "streaming aktif di port $actualPort")
    }

    private fun onNetworkUrls(urls: List<String>) {
        StreamingStateHolder.update { it.copy(urls = urls) }
        updateNotification(notificationText())
    }

    private fun notificationText(): String {
        val state = StreamingStateHolder.get()
        val url = state.urls.firstOrNull() ?: return "Menunggu jaringan…"
        val clients = broadcaster.clientCount.get()
        return if (clients > 0) "$url · $clients client" else url
    }

    /** Port & resolusi tidak diubah di sini (perlu restart stream + consent baru). */
    private fun updateConfig(intent: Intent) {
        val incoming = StreamConfig.fromBundle(intent.getBundleExtra(EXTRA_CONFIG))
        val state = StreamingStateHolder.get()
        if (state.status != StreamStatus.STREAMING) return

        if (incoming.audioEnabled != config.audioEnabled) {
            if (incoming.audioEnabled) {
                val p = projection
                audioActive = if (p != null) {
                    audioCapturer?.start(p, audioBroadcaster) ?: false
                } else {
                    false
                }
            } else {
                audioCapturer?.stop()
                audioActive = false
            }
        }
        config = config.copy(
            fps = incoming.fps,
            jpegQuality = incoming.jpegQuality,
            accessCodeEnabled = incoming.accessCodeEnabled,
            accessCode = incoming.accessCode,
            continueAfterTaskRemoved = incoming.continueAfterTaskRemoved,
            audioEnabled = incoming.audioEnabled,
        )
        capturer?.updateConfig(config)
        networkMonitor?.let {
            it.accessEnabled = config.accessCodeEnabled
            it.tokenQuery = config.accessCode
            it.publish()
        }
        StreamingStateHolder.update {
            it.copy(
                fps = config.fps,
                urls = networkMonitor?.buildUrls() ?: it.urls,
                audioEnabled = audioActive,
            )
        }
        updateNotification(notificationText())
        Log.d(TAG, "config diubah: fps=${config.fps} q=${config.jpegQuality}")
    }

    private fun fail(reason: String) {
        Log.e(TAG, "gagal: $reason")
        StreamingStateHolder.update {
            it.copy(status = StreamStatus.ERROR, error = reason)
        }
        releaseResources()
        stopServerAndMonitor()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopStreaming(reason: String) {
        val current = StreamingStateHolder.get().status
        if (current == StreamStatus.IDLE || current == StreamStatus.STOPPING || stopping) return

        stopping = true
        StreamingStateHolder.update { it.copy(status = StreamStatus.STOPPING) }
        handler.post {
            releaseResources()
            stopServerAndMonitor()
            updateNotification("Dihentikan")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()

            val abnormal = reason == "projection_stopped" || reason.startsWith("error")
            StreamingStateHolder.update {
                if (abnormal) {
                    it.copy(status = StreamStatus.ERROR, error = reason)
                } else {
                    it.copy(
                        status = StreamStatus.IDLE,
                        error = null,
                        urls = emptyList(),
                        startedAtMs = null,
                        width = 0,
                        height = 0,
                        clients = 0,
                        audioEnabled = false,
                        audioClients = 0,
                    )
                }
            }
            stopping = false
        }
    }

    @Synchronized
    private fun acquireLocks() {
        if (wakeLock == null) {
            val power = getSystemService(PowerManager::class.java)
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "screenstream:capture")
                .apply {
                    setReferenceCounted(false)
                    acquire()
                }
        }
        if (wifiLock == null) {
            val wifi = applicationContext.getSystemService(WifiManager::class.java)
            wifiLock = wifi?.createWifiLock(
                WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                "screenstream:capture",
            )?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    @Synchronized
    private fun releaseLocks() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        wifiLock?.takeIf { it.isHeld }?.release()
        wifiLock = null
    }

    @Synchronized
    private fun releaseResources() {
        capturer?.stop()
        audioCapturer?.stop()
        audioActive = false
        val callback = projectionCallback
        val p = projection
        if (callback != null && p != null) {
            try {
                p.unregisterCallback(callback)
            } catch (e: Exception) {
                Log.w(TAG, "unregisterCallback gagal", e)
            }
        }
        try {
            p?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "projection.stop gagal", e)
        }
        projection = null
        projectionCallback = null
        releaseLocks()
        broadcaster.clear()
    }

    @Synchronized
    private fun stopServerAndMonitor() {
        networkMonitor?.stop()
        networkMonitor = null
        server?.stop()
        server = null
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
        } else {
            @Suppress("DEPRECATION")
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun updateNotification(text: String) {
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.notify(NOTIF_ID, NotificationHelper.build(this, text))
        } catch (e: Exception) {
            // Izin notifikasi bisa ditolak user; service tetap boleh berjalan.
            Log.w(TAG, "gagal memperbarui notifikasi", e)
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Manifest stopWithTask=false agar callback ini selalu dipanggil.
        if (!config.continueAfterTaskRemoved) stopStreaming("task_removed")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (StreamingStateHolder.get().status != StreamStatus.IDLE) {
            stopStreaming("destroy")
        }
        handler.post {
            releaseResources()
            stopServerAndMonitor()
            handlerThread.quitSafely()
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.example.screenstream.START"
        const val ACTION_STOP = "com.example.screenstream.STOP"
        const val ACTION_UPDATE_CONFIG = "com.example.screenstream.UPDATE_CONFIG"
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_RESULT_DATA = "resultData"
        const val EXTRA_CONFIG = "config"
        const val NOTIF_ID = 1001

        private const val TAG = "ScreenStream"
    }
}
