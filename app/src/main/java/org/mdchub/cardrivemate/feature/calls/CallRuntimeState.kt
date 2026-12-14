package org.mdchub.cardrivemate.feature.calls

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.mdchub.cardrivemate.core.transport.BridgePacket

data class CallUiState(
    val activeCall: BridgePacket.CallEvent? = null,
    val lastStatusText: String = "No recent calls mirrored"
)

object CallRuntimeHub {
    private val _state = MutableStateFlow(CallUiState())
    val state: StateFlow<CallUiState> = _state.asStateFlow()

    fun update(transform: (CallUiState) -> CallUiState) {
        _state.update(transform)
    }
}
