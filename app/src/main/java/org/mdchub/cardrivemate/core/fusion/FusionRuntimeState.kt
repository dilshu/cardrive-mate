package org.mdchub.cardrivemate.core.fusion

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class FusionUiState(
    val isSamplingActive: Boolean = false,
    val result: FusionResult = FusionResult(),
    val mockBridgeStatus: String = "Inactive",
    val localFixesSent: Long = 0L,
    val remoteFixesReceived: Long = 0L
)

object FusionRuntimeHub {
    private val _state = MutableStateFlow(FusionUiState())
    val state: StateFlow<FusionUiState> = _state.asStateFlow()

    internal fun update(transform: (FusionUiState) -> FusionUiState) {
        _state.update(transform)
    }
}
