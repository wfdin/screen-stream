package com.example.screenstream.core

enum class StreamStatus(val value: String) {
    IDLE("idle"),
    REQUESTING("requesting"),
    STARTING("starting"),
    STREAMING("streaming"),
    STOPPING("stopping"),
    ERROR("error"),
    ;

    companion object {
        fun from(value: String?): StreamStatus =
            entries.firstOrNull { it.value == value } ?: IDLE
    }
}

/** State yang dikonsumsi UI (EventChannel/getState di M3). */
data class StreamState(
    val status: StreamStatus = StreamStatus.IDLE,
    val urls: List<String> = emptyList(),
    val port: Int = 8080,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Int = 0,
    val clients: Int = 0,
    val startedAtMs: Long? = null,
    val error: String? = null,
    val audioEnabled: Boolean = false,
    val audioClients: Int = 0,
) {
    fun toMap(): Map<String, Any?> = mapOf(
        "status" to status.value,
        "urls" to urls,
        "port" to port,
        "width" to width,
        "height" to height,
        "fps" to fps,
        "clients" to clients,
        "startedAtMs" to startedAtMs,
        "error" to error,
        "audioEnabled" to audioEnabled,
        "audioClients" to audioClients,
    )
}
