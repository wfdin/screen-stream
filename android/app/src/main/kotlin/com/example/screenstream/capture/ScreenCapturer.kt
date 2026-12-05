package com.example.screenstream.capture

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.util.Size
import android.view.Display
import android.view.WindowManager
import com.example.screenstream.core.StreamConfig
import kotlin.math.max
import kotlin.math.roundToInt

/** MediaProjection -> VirtualDisplay -> ImageReader -> FrameEncoder -> FrameBroadcaster. */
class ScreenCapturer(
    private val context: Context,
    private val handler: Handler,
) {
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var encoder: FrameEncoder? = null
    private var broadcaster: FrameBroadcaster? = null
    private var config: StreamConfig = StreamConfig()
    private var currentSize: Size = Size(0, 0)
    private var onSizeChanged: (Size) -> Unit = {}
    private var displayManager: DisplayManager? = null
    private var displayListener: DisplayManager.DisplayListener? = null
    private var lastFrameAt = 0L
    private var minIntervalMs = 1000L / 15
    private var running = false

    private val imageListener = ImageReader.OnImageAvailableListener { reader ->
        val image = reader.acquireLatestImage() ?: return@OnImageAvailableListener
        try {
            val now = SystemClock.elapsedRealtime()
            if (now - lastFrameAt < minIntervalMs) return@OnImageAvailableListener

            // Tanpa client, frame pertama tetap di-encode sebagai snapshot awal,
            // setelah itu encoder dijeda untuk menghemat CPU/baterai.
            val b = broadcaster
            if (b != null && b.clientCount.get() == 0 && b.latest != null) {
                return@OnImageAvailableListener
            }
            val jpeg = encoder?.encode(image, config.jpegQuality)
            if (jpeg != null && b != null) {
                lastFrameAt = now
                b.emit(jpeg)
            }
        } finally {
            image.close()
        }
    }

    private val keepAlive = object : Runnable {
        override fun run() {
            val b = broadcaster
            val last = b?.latest
            if (running && last != null && b != null) {
                b.emit(last)
                Log.d(TAG, "keepalive: re-emit ${last.size} bytes")
            }
            if (running) handler.postDelayed(this, KEEPALIVE_MS)
        }
    }

    /** Semua callback berjalan di [handler] (HandlerThread), bukan main thread. */
    @Synchronized
    fun start(
        projection: MediaProjection,
        config: StreamConfig,
        broadcaster: FrameBroadcaster,
        onSizeChanged: (Size) -> Unit = {},
    ): Size {
        stop()
        this.config = config
        this.broadcaster = broadcaster
        this.onSizeChanged = onSizeChanged
        this.encoder = FrameEncoder()
        this.minIntervalMs = 1000L / config.fps.coerceIn(5, 30)
        this.lastFrameAt = 0L

        val size = targetSize(config)
        currentSize = size
        val dpi = densityDpi()
        val reader = newReader(size)
        imageReader = reader

        virtualDisplay = projection.createVirtualDisplay(
            "screenstream",
            size.width,
            size.height,
            dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler,
        )

        displayManager = context.getSystemService(DisplayManager::class.java)
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == Display.DEFAULT_DISPLAY) handleRotation()
            }
        }
        displayListener = listener
        displayManager?.registerDisplayListener(listener, handler)

        running = true
        handler.postDelayed(keepAlive, KEEPALIVE_MS)
        Log.d(TAG, "capturer started ${size.width}x${size.height} @${config.fps}fps")
        return size
    }

    /** Perubahan yang bisa diterapkan tanpa restart stream: fps & kualitas. */
    @Synchronized
    fun updateConfig(config: StreamConfig) {
        this.config = this.config.copy(
            fps = config.fps,
            jpegQuality = config.jpegQuality,
        )
        this.minIntervalMs = 1000L / config.fps.coerceIn(5, 30)
    }

    @Synchronized
    fun stop() {
        running = false
        handler.removeCallbacks(keepAlive)
        displayListener?.let { displayManager?.unregisterDisplayListener(it) }
        displayListener = null
        displayManager = null
        imageReader?.setOnImageAvailableListener(null, handler)
        imageReader?.close()
        imageReader = null
        virtualDisplay?.release()
        virtualDisplay = null
        encoder?.release()
        encoder = null
        broadcaster?.clear()
        broadcaster = null
        onSizeChanged = {}
        Log.d(TAG, "capturer stopped")
    }

    /** Rotasi: reader baru + VirtualDisplay.resize, reader lama ditutup. */
    private fun handleRotation() {
        val display = virtualDisplay ?: return
        val newSize = targetSize(config)
        if (newSize.width == currentSize.width && newSize.height == currentSize.height) return

        val dpi = densityDpi()
        val newReader = newReader(newSize)
        display.setSurface(newReader.surface)
        display.resize(newSize.width, newSize.height, dpi)

        val old = imageReader
        old?.setOnImageAvailableListener(null, handler)
        old?.close()
        imageReader = newReader
        currentSize = newSize
        onSizeChanged(newSize)
        Log.d(TAG, "rotasi: ${newSize.width}x${newSize.height}")
    }

    private fun newReader(size: Size): ImageReader =
        ImageReader.newInstance(size.width, size.height, PixelFormat.RGBA_8888, 2).also {
            it.setOnImageAvailableListener(imageListener, handler)
        }

    private fun densityDpi(): Int = context.resources.configuration.densityDpi

    private fun targetSize(config: StreamConfig): Size {
        val wm = context.getSystemService(WindowManager::class.java)
        val raw: Size = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            Size(bounds.width(), bounds.height())
        } else {
            @Suppress("DEPRECATION")
            val metrics = DisplayMetrics().also { wm.defaultDisplay.getRealMetrics(it) }
            Size(metrics.widthPixels, metrics.heightPixels)
        }

        val longSide = max(raw.width, raw.height)
        val scale = if (config.maxLongSide > 0 && longSide > config.maxLongSide) {
            config.maxLongSide.toFloat() / longSide.toFloat()
        } else {
            1f
        }

        fun even(value: Int): Int = max(2, (value * scale).roundToInt() / 2 * 2)
        return Size(even(raw.width), even(raw.height))
    }

    private companion object {
        const val TAG = "ScreenStream"
        const val KEEPALIVE_MS = 1_000L
    }
}
