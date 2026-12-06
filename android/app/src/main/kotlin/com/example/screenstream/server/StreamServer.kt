package com.example.screenstream.server

import android.content.Context
import android.util.Log
import com.example.screenstream.capture.AudioBroadcaster
import com.example.screenstream.capture.FrameBroadcaster
import com.example.screenstream.core.StreamConfig
import com.example.screenstream.core.StreamState
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.header
import io.ktor.server.response.header
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.send
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest

/** HTTP server (Ktor CIO) yang menyajikan viewer dan MJPEG ke client di LAN. */
class StreamServer(private val context: Context) {
    private var engine: EmbeddedServer<*, *>? = null

    @Volatile
    var port: Int = 0
        private set

    /** Mencoba port preferensi, lalu port berikutnya jika bentrok. */
    @Synchronized
    fun start(
        config: StreamConfig,
        broadcaster: FrameBroadcaster,
        audioBroadcaster: AudioBroadcaster,
        stateProvider: () -> StreamState,
    ): Int {
        stop()
        val preferred = config.port.coerceIn(1024, 65535)
        for (attempt in 0..MAX_PORT_RETRIES) {
            val candidate = if (preferred + attempt <= 65535) {
                preferred + attempt
            } else {
                1024 + attempt
            }
            val candidateEngine = embeddedServer(CIO, host = HOST, port = candidate) {
                install(WebSockets)
                configureRouting(broadcaster, audioBroadcaster, stateProvider, config)
            }
            try {
                candidateEngine.start(wait = false)
                engine = candidateEngine
                port = candidate
                Log.d(TAG, "server listening on $HOST:$candidate")
                return candidate
            } catch (e: Exception) {
                Log.w(TAG, "port $candidate gagal: ${e.message}")
                try {
                    candidateEngine.stop(0, 0)
                } catch (ignored: Exception) {
                    // abort saat startup
                }
            }
        }
        throw IOException("tidak ada port bebas sekitar $preferred")
    }

    @Synchronized
    fun stop() {
        val current = engine ?: return
        engine = null
        current.stop(GRACE_MS, TIMEOUT_MS)
        Log.d(TAG, "server stopped")
    }

    private fun authorized(call: ApplicationCall, config: StreamConfig): Boolean {
        if (!config.accessCodeEnabled) return true
        val expected = config.accessCode.toByteArray(Charsets.UTF_8)
        val provided = (call.request.queryParameters["t"] ?: cookieToken(call))
            ?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
        // Perbandingan constant-time agar tidak bocor lewat timing.
        return MessageDigest.isEqual(expected, provided)
    }

    private fun cookieToken(call: ApplicationCall): String? {
        val header = call.request.header(HttpHeaders.Cookie) ?: return null
        return header.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("$COOKIE_NAME=") }
            ?.removePrefix("$COOKIE_NAME=")
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
    }

    private suspend fun deny(call: ApplicationCall) {
        call.response.header(HttpHeaders.CacheControl, "no-store")
        call.respondText("401 Unauthorized", status = HttpStatusCode.Unauthorized)
    }

    private fun Application.configureRouting(
        broadcaster: FrameBroadcaster,
        audioBroadcaster: AudioBroadcaster,
        stateProvider: () -> StreamState,
        config: StreamConfig,
    ) {
        val viewerHtml by lazy {
            context.assets.open("viewer/index.html").bufferedReader().use { it.readText() }
        }
        val boundary = "frame"

        routing {
            get("/") {
                if (!authorized(call, config)) {
                    deny(call)
                    return@get
                }
                val queryToken = call.request.queryParameters["t"]
                if (config.accessCodeEnabled && queryToken == config.accessCode) {
                    val encoded = queryToken?.let { URLEncoder.encode(it, "UTF-8") } ?: ""
                    call.response.header(
                        HttpHeaders.SetCookie,
                        "$COOKIE_NAME=$encoded; Path=/; HttpOnly; SameSite=Lax; Max-Age=86400",
                    )
                }
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respondText(viewerHtml, ContentType.Text.Html)
            }

            get("/snapshot.jpg") {
                if (!authorized(call, config)) {
                    deny(call)
                    return@get
                }
                val jpeg = broadcaster.latest
                if (jpeg == null) {
                    call.respondText(
                        "Frame belum tersedia",
                        status = HttpStatusCode.ServiceUnavailable,
                    )
                    return@get
                }
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respondBytes(jpeg, ContentType.Image.JPEG)
            }

            get("/api/status") {
                if (!authorized(call, config)) {
                    deny(call)
                    return@get
                }
                val state = stateProvider()
                val json = buildString {
                    append('{')
                    append("\"status\":\"").append(state.status.value).append("\",")
                    append("\"width\":").append(state.width).append(',')
                    append("\"height\":").append(state.height).append(',')
                    append("\"fps\":").append(state.fps).append(',')
                    append("\"clients\":").append(broadcaster.clientCount.get()).append(',')
                    append("\"uptimeMs\":").append(
                        state.startedAtMs?.let { System.currentTimeMillis() - it } ?: 0,
                    ).append(',')
                    append("\"audioEnabled\":").append(state.audioEnabled).append(',')
                    append("\"audioClients\":").append(audioBroadcaster.clientCount.get())
                    append('}')
                }
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respondText(json, ContentType.Application.Json)
            }

            get("/stream.mjpeg") {
                if (!authorized(call, config)) {
                    deny(call)
                    return@get
                }
                val clients = broadcaster.clientCount.incrementAndGet()
                if (clients > MAX_CLIENTS) {
                    broadcaster.clientCount.decrementAndGet()
                    call.respondText(
                        "Terlalu banyak client",
                        status = HttpStatusCode.ServiceUnavailable,
                    )
                    return@get
                }

                Log.d(TAG, "client terhubung ($clients/${MAX_CLIENTS})")
                try {
                    call.response.header(HttpHeaders.CacheControl, "no-store")
                    val type = ContentType("multipart", "x-mixed-replace")
                        .withParameter("boundary", boundary)
                    call.respondBytesWriter(contentType = type) {
                        var nextFrame: ByteArray? = broadcaster.latest
                        while (currentCoroutineContext().isActive) {
                            val frame = nextFrame ?: broadcaster.frames.first()
                            nextFrame = null

                            try {
                                withTimeout(WRITE_TIMEOUT_MS) {
                                    writeFully(
                                        ("--$boundary\r\n" +
                                            "Content-Type: image/jpeg\r\n" +
                                            "Content-Length: ${frame.size}\r\n\r\n").toByteArray(),
                                    )
                                    writeFully(frame)
                                    writeFully("\r\n".toByteArray())
                                    flush()
                                }
                            } catch (e: TimeoutCancellationException) {
                                Log.w(TAG, "client terlalu lambat, koneksi diputus")
                                return@respondBytesWriter
                            }

                            // Tunggu frame berbeda; jika tidak ada, kirim ulang frame ini
                            // setelah 1 detik agar koneksi tetap hidup (keepalive MJPEG).
                            nextFrame = withTimeoutOrNull(KEEPALIVE_SEND_MS) {
                                broadcaster.frames.first { it !== frame }
                            } ?: frame
                        }
                    }
                } finally {
                    broadcaster.clientCount.decrementAndGet()
                    Log.d(TAG, "client terputus")
                }
            }

            webSocket("/audio") {
                if (!authorized(call, config)) {
                    close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "401 Unauthorized"))
                    return@webSocket
                }
                val clients = audioBroadcaster.clientCount.incrementAndGet()
                if (clients > MAX_AUDIO_CLIENTS) {
                    audioBroadcaster.clientCount.decrementAndGet()
                    close(CloseReason(CloseReason.Codes.TRY_AGAIN_LATER, "Too many clients"))
                    return@webSocket
                }

                Log.d(TAG, "audio client terhubung ($clients/${MAX_AUDIO_CLIENTS})")
                try {
                    send(
                        Frame.Text(
                            """{"sampleRate":24000,"channels":1,"bits":16}""",
                        ),
                    )
                    audioBroadcaster.frames.collect { pcm ->
                        send(Frame.Binary(true, pcm))
                    }
                } finally {
                    audioBroadcaster.clientCount.decrementAndGet()
                    Log.d(TAG, "audio client terputus")
                }
            }
        }
    }

    private companion object {
        const val TAG = "ScreenStream"
        const val HOST = "0.0.0.0"
        const val MAX_CLIENTS = 5
        const val MAX_AUDIO_CLIENTS = 5
        const val MAX_PORT_RETRIES = 10
        const val GRACE_MS = 500L
        const val TIMEOUT_MS = 2_000L
        const val KEEPALIVE_SEND_MS = 1_000L
        const val WRITE_TIMEOUT_MS = 3_000L
        const val COOKIE_NAME = "stream_token"
    }
}
