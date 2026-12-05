package com.example.screenstream.service

import com.example.screenstream.core.StreamState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Singleton state dalam proses. UI menyinkron lewat getState()/EventChannel. */
object StreamingStateHolder {
    private val _state = MutableStateFlow(StreamState())
    val state: StateFlow<StreamState> = _state.asStateFlow()

    fun get(): StreamState = _state.value

    fun update(transform: (StreamState) -> StreamState) {
        _state.update(transform)
    }
}
