package com.snefee.tally.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

// Live status of the VPN engine, published by the service and observed by the UI.
// The "session" numbers cover the same window as the reference numbers (the time
// since the comparison started), so they can be compared with each other.
data class EngineStatus(
    val running: Boolean = false,
    val wifiUp: Boolean = false,
    val wifiInterface: String? = null,
    val sessionUploadBytes: Long = 0L,
    val sessionDownloadBytes: Long = 0L,
    val referenceUploadBytes: Long? = null,
    val referenceDownloadBytes: Long? = null,
    val activeConnections: Long = 0L,
    val blockState: BlockState = BlockState.NONE,
    // The IP versions the running tunnel carries.
    val ipv4: Boolean = true,
    val ipv6: Boolean = false,
)

// The service and the activity live in the same process, so a plain singleton is enough.
object EngineState {
    private val _status = MutableStateFlow(EngineStatus())
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    fun update(transform: (EngineStatus) -> EngineStatus) {
        _status.update(transform)
    }
}
