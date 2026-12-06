package com.example.screenstream.core

import android.os.Bundle

/** Konfigurasi streaming. Dikirim Flutter -> Kotlin lewat Bundle pada intent service. */
data class StreamConfig(
    val port: Int = 8080,
    /** Sisi terpanjang setelah scale. <= 0 berarti resolusi native. */
    val maxLongSide: Int = 1280,
    val fps: Int = 15,
    val jpegQuality: Int = 65,
    val accessCodeEnabled: Boolean = true,
    val accessCode: String = "482913",
    val continueAfterTaskRemoved: Boolean = false,
    /** Audio internal (Android 10+); default aktif, bisa dimatikan di UI. */
    val audioEnabled: Boolean = true,
) {
    fun toBundle(): Bundle = Bundle().apply {
        putInt("port", port)
        putInt("maxLongSide", maxLongSide)
        putInt("fps", fps)
        putInt("jpegQuality", jpegQuality)
        putBoolean("accessCodeEnabled", accessCodeEnabled)
        putString("accessCode", accessCode)
        putBoolean("continueAfterTaskRemoved", continueAfterTaskRemoved)
        putBoolean("audioEnabled", audioEnabled)
    }

    companion object {
        fun fromBundle(bundle: Bundle?): StreamConfig {
            if (bundle == null) return StreamConfig()
            return StreamConfig(
                port = bundle.getInt("port", 8080),
                maxLongSide = bundle.getInt("maxLongSide", 1280),
                fps = bundle.getInt("fps", 15),
                jpegQuality = bundle.getInt("jpegQuality", 65),
                accessCodeEnabled = bundle.getBoolean("accessCodeEnabled", true),
                accessCode = bundle.getString("accessCode") ?: "482913",
                continueAfterTaskRemoved = bundle.getBoolean("continueAfterTaskRemoved", false),
                audioEnabled = bundle.getBoolean("audioEnabled", true),
            )
        }
    }
}
