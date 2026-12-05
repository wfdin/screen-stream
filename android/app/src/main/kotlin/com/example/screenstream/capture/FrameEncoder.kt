package com.example.screenstream.capture

import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.Image
import android.os.SystemClock
import android.util.Log
import java.io.ByteArrayOutputStream

/** RGBA ImageReader frame -> JPEG. Bitmap dan buffer dipakai ulang untuk menekan GC. */
class FrameEncoder {
    private var fullBitmap: Bitmap? = null
    private var targetBitmap: Bitmap? = null
    private var canvas: Canvas? = null
    private val out = ByteArrayOutputStream(64 * 1024)

    fun encode(image: Image, quality: Int): ByteArray? {
        val plane = image.planes[0]
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        if (pixelStride <= 0) return null

        // rowStride biasanya > width * pixelStride (padding di kanan).
        val planeWidth = rowStride / pixelStride
        val width = image.width
        val height = image.height
        if (planeWidth < width || width <= 0 || height <= 0) return null

        val startedAt = SystemClock.elapsedRealtime()

        val full = ensureFullBitmap(planeWidth, height)
        val target = ensureTargetBitmap(width, height)
        val drawCanvas = canvas ?: Canvas(target).also { canvas = it }

        val buffer = plane.buffer
        buffer.position(0)
        full.copyPixelsFromBuffer(buffer)

        // crop padding: gambar penuh di-draw ke bitmap seukuran width x height.
        drawCanvas.drawBitmap(full, 0f, 0f, null)

        out.reset()
        val ok = target.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(30, 90), out)
        if (!ok) return null

        val jpeg = out.toByteArray()
        Log.d(
            TAG,
            "encoded ${jpeg.size} bytes in ${SystemClock.elapsedRealtime() - startedAt}ms " +
                "(${width}x${height}, q=$quality)",
        )
        return jpeg
    }

    private fun ensureFullBitmap(width: Int, height: Int): Bitmap {
        val current = fullBitmap
        if (current != null && current.width == width && current.height == height && !current.isRecycled) {
            return current
        }
        current?.takeIf { !it.isRecycled }?.recycle()
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            fullBitmap = it
            canvas = null // canvas mengacu ke target bitmap, bukan full bitmap.
        }
    }

    private fun ensureTargetBitmap(width: Int, height: Int): Bitmap {
        val current = targetBitmap
        if (current != null && current.width == width && current.height == height && !current.isRecycled) {
            return current
        }
        current?.takeIf { !it.isRecycled }?.recycle()
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            targetBitmap = it
            canvas = null
        }
    }

    fun release() {
        fullBitmap?.takeIf { !it.isRecycled }?.recycle()
        targetBitmap?.takeIf { !it.isRecycled }?.recycle()
        fullBitmap = null
        targetBitmap = null
        canvas = null
        out.reset()
    }

    private companion object {
        const val TAG = "ScreenStream"
    }
}
