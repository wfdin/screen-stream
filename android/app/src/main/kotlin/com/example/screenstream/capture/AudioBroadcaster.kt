package com.example.screenstream.capture

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.atomic.AtomicInteger

/** PCM 16-bit mono 24 kHz yang dibagikan ke client WebSocket. */
class AudioBroadcaster {
    private val flow = MutableSharedFlow<ByteArray>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    val frames: SharedFlow<ByteArray> = flow.asSharedFlow()
    val clientCount = AtomicInteger(0)

    fun emit(pcm: ByteArray) {
        flow.tryEmit(pcm)
    }
}
