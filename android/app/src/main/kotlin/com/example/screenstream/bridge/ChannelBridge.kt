package com.example.screenstream.bridge

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import com.example.screenstream.core.StreamConfig
import com.example.screenstream.core.StreamStatus
import com.example.screenstream.service.ScreenStreamService
import com.example.screenstream.service.StreamingStateHolder
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Jembatan Dart <-> Kotlin: kontrol (MethodChannel) + state (EventChannel). */
class ChannelBridge(
    private val activity: Activity,
    private val channel: MethodChannel,
) : MethodChannel.MethodCallHandler, EventChannel.StreamHandler {

    private var pendingStartResult: MethodChannel.Result? = null
    private var pendingConfig: StreamConfig = StreamConfig()
    private val eventScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var eventJob: Job? = null

    override fun onListen(arguments: Any?, events: EventChannel.EventSink) {
        eventJob?.cancel()
        eventJob = eventScope.launch {
            StreamingStateHolder.state.collect { state -> events.success(state.toMap()) }
        }
    }

    override fun onCancel(arguments: Any?) {
        eventJob?.cancel()
        eventJob = null
    }

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "ping" -> result.success(
                mapOf(
                    "ok" to true,
                    "message" to "pong",
                    "platform" to "android",
                    "timestampMs" to System.currentTimeMillis(),
                ),
            )

            "startStreaming" -> startStreaming(call.arguments, result)

            "stopStreaming" -> {
                sendToService(ScreenStreamService.ACTION_STOP, null)
                result.success(true)
            }

            "getState" -> result.success(StreamingStateHolder.get().toMap())

            "updateConfig" -> {
                sendToService(ScreenStreamService.ACTION_UPDATE_CONFIG, parseConfig(call.arguments))
                result.success(true)
            }

            "isIgnoringBatteryOptimizations" -> {
                val power = activity.getSystemService(PowerManager::class.java)
                val ignoring = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    power.isIgnoringBatteryOptimizations(activity.packageName)
                } else {
                    true
                }
                result.success(ignoring)
            }

            "requestIgnoreBatteryOptimizations" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    val intent = Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:${activity.packageName}"),
                    )
                    activity.startActivity(intent)
                }
                result.success(true)
            }

            else -> result.notImplemented()
        }
    }

    private fun startStreaming(arguments: Any?, result: MethodChannel.Result) {
        val state = StreamingStateHolder.get().status
        if (pendingStartResult != null || state == StreamStatus.REQUESTING ||
            state == StreamStatus.STARTING || state == StreamStatus.STREAMING
        ) {
            result.success(mapOf("ok" to false, "error" to "already_streaming"))
            return
        }

        pendingConfig = parseConfig(arguments)

        pendingStartResult = result
        StreamingStateHolder.update { it.copy(status = StreamStatus.REQUESTING, error = null) }

        val manager = activity.getSystemService(MediaProjectionManager::class.java)
        val consentIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // API 34+: batasi dialog ke layar penuh ("Entire screen").
            manager.createScreenCaptureIntent(
                MediaProjectionConfig.createConfigForDefaultDisplay(),
            )
        } else {
            manager.createScreenCaptureIntent()
        }
        activity.startActivityForResult(consentIntent, REQUEST_SCREEN_CAPTURE)
    }

    /** Dipanggil MainActivity.onActivityResult setelah dialog consent selesai. */
    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != REQUEST_SCREEN_CAPTURE) return
        val result = pendingStartResult ?: return
        pendingStartResult = null

        if (resultCode != Activity.RESULT_OK || data == null) {
            StreamingStateHolder.update { it.copy(status = StreamStatus.IDLE, error = null) }
            result.success(mapOf("ok" to false, "error" to "consent_denied"))
            return
        }

        val context: Context = activity.applicationContext
        val intent = Intent(context, ScreenStreamService::class.java).apply {
            action = ScreenStreamService.ACTION_START
            putExtra(ScreenStreamService.EXTRA_RESULT_CODE, resultCode)
            putExtra(ScreenStreamService.EXTRA_RESULT_DATA, data)
            putExtra(ScreenStreamService.EXTRA_CONFIG, pendingConfig.toBundle())
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            StreamingStateHolder.update { it.copy(status = StreamStatus.STARTING) }
            result.success(mapOf("ok" to true))
        } catch (e: Exception) {
            Log.e(TAG, "gagal start service", e)
            StreamingStateHolder.update {
                it.copy(status = StreamStatus.ERROR, error = "service_start_failed: ${e.message}")
            }
            result.success(mapOf("ok" to false, "error" to "service_start_failed"))
        }
    }

    private fun parseConfig(arguments: Any?): StreamConfig {
        @Suppress("UNCHECKED_CAST")
        val args = arguments as? Map<*, *> ?: emptyMap<Any?, Any?>()
        fun intAt(key: String, fallback: Int): Int = (args[key] as? Number)?.toInt() ?: fallback
        fun boolAt(key: String, fallback: Boolean): Boolean = args[key] as? Boolean ?: fallback
        return StreamConfig(
            port = intAt("port", 8080),
            maxLongSide = intAt("maxLongSide", 1280),
            fps = intAt("fps", 15),
            jpegQuality = intAt("jpegQuality", 65),
            accessCodeEnabled = boolAt("accessCodeEnabled", true),
            accessCode = args["accessCode"] as? String ?: "482913",
            continueAfterTaskRemoved = boolAt("continueAfterTaskRemoved", false),
            audioEnabled = boolAt("audioEnabled", false),
        )
    }

    private fun sendToService(action: String, config: StreamConfig?) {
        val intent = Intent(activity.applicationContext, ScreenStreamService::class.java).apply {
            this.action = action
            if (config != null) putExtra(ScreenStreamService.EXTRA_CONFIG, config.toBundle())
        }
        try {
            activity.applicationContext.startService(intent)
        } catch (e: Exception) {
            Log.w(TAG, "gagal mengirim $action", e)
        }
    }

    companion object {
        const val CONTROL_CHANNEL = "com.example.screenstream/control"
        const val EVENTS_CHANNEL = "com.example.screenstream/events"
        const val REQUEST_SCREEN_CAPTURE = 2027

        private const val TAG = "ScreenStream"

        fun register(engine: FlutterEngine, activity: Activity): ChannelBridge {
            val channel = MethodChannel(engine.dartExecutor.binaryMessenger, CONTROL_CHANNEL)
            val bridge = ChannelBridge(activity, channel)
            channel.setMethodCallHandler(bridge)
            val events = EventChannel(engine.dartExecutor.binaryMessenger, EVENTS_CHANNEL)
            events.setStreamHandler(bridge)
            return bridge
        }
    }
}
