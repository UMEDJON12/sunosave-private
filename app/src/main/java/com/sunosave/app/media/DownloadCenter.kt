package com.sunosave.app.media

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.sunosave.app.DownloadPhase
import com.sunosave.app.toErrorCode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object DownloadCenter {
    private val _state = MutableStateFlow<DownloadUiState>(DownloadUiState.Idle)
    val state: StateFlow<DownloadUiState> = _state.asStateFlow()

    @Volatile
    var cancelBeforeStart: Boolean = false
        internal set

    @Volatile
    private var activeService: DownloadService? = null

    fun start(context: Context, request: DownloadRequest) {
        if (_state.value is DownloadUiState.Running) return
        cancelBeforeStart = false
        _state.value = DownloadUiState.Running(DownloadPhase.PREPARING, -1, request.title)
        val intent = Intent(context, DownloadService::class.java)
            .setAction(DownloadService.ACTION_START)
            .putExtra(DownloadService.EXTRA_REQUEST, request.toJson())
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (error: Throwable) {
            _state.value = DownloadUiState.Failed(error.toErrorCode(), request.title)
        }
    }

    fun cancel() {
        val service = activeService
        if (service != null) service.cancelDownload() else cancelBeforeStart = true
    }

    fun clearFinished() {
        if (_state.value !is DownloadUiState.Running) _state.value = DownloadUiState.Idle
    }

    internal fun attach(service: DownloadService) {
        activeService = service
    }

    internal fun detach(service: DownloadService) {
        if (activeService === service) activeService = null
    }

    internal fun publish(state: DownloadUiState) {
        _state.value = state
    }
}
