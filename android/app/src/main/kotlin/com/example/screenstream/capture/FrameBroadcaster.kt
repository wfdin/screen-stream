package com.example.screenstream.capture

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.channels.BufferOverflow
import java.util.concurrent.atomic.AtomicInteger

/** Frame terbari dibagikan ke semua client; client lambat tidak menahan yang lain. */
class FrameBroadcaster {
    private val flow = MutableSharedFlow<ByteArray>(
        replay = 1,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    val frames: SharedFlow<ByteArray> = flow.asSharedFlow()

    @Volatile
    var latest: ByteArray? = null
        private set

    val clientCount = AtomicInteger(0)

    fun emit(jpeg: ByteArray) {
        latest = jpeg
        flow.tryEmit(jpeg)
    }

    fun clear() {
        latest = null
    }
}
