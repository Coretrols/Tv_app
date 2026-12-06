package com.localstream.tv.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MediaLibraryManager(private val appContext: Context) {

    private val scanner = StorageScanner()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _scanResult = MutableStateFlow(ScanResult())
    val scanResult: StateFlow<ScanResult> = _scanResult.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _statusEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val statusEvents: SharedFlow<String> = _statusEvents.asSharedFlow()

    private var scanJob: Job? = null

    fun ensureInternalFolder() {
        scope.launch {
            scanner.ensureInternalFolderAndNomedia()
        }
    }

    fun triggerScan(debounceMs: Long = 0L, eventMessage: String? = null) {
        scanJob?.cancel()
        scanJob = scope.launch {
            if (debounceMs > 0L) {
                delay(debounceMs)
            }
            _isScanning.value = true
            try {
                val result = scanner.scanAll(appContext)
                _scanResult.value = result
                if (!eventMessage.isNullOrBlank()) {
                    _statusEvents.tryEmit(eventMessage)
                }
            } finally {
                _isScanning.value = false
            }
        }
    }

    suspend fun scanNow(): ScanResult {
        _isScanning.value = true
        return try {
            val result = scanner.scanAll(appContext)
            _scanResult.value = result
            result
        } finally {
            _isScanning.value = false
        }
    }
}
