package org.mdchub.cardrivemate.feature.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.mdchub.cardrivemate.core.transport.BridgePacket

data class NavUiState(
    val lastDestinationLabel: String = "",
    val lastLatitude: Double = 0.0,
    val lastLongitude: Double = 0.0,
    val lastAvoidTolls: Boolean = false,
    val lastUpdatedEpochMs: Long = 0L,
    val lastStatusText: String = "No destination sent/received yet",
    val pendingPacket: BridgePacket.NavDestination? = null
)

object NavRuntimeHub {
    private val _state = MutableStateFlow(NavUiState())
    val state: StateFlow<NavUiState> = _state.asStateFlow()

    fun update(transform: (NavUiState) -> NavUiState) {
        _state.update(transform)
    }
}
