package org.mdchub.cardrivemate.core.transport

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicReference

data class BridgeStatus(
    val isServiceRunning: Boolean = false,
    val connectionState: BridgeConnectionState = BridgeConnectionState.IDLE,
    val activeTransport: TransportType? = null,
    val peerDeviceName: String = "",
    val peerEndpoint: String = "",
    val localIps: List<String> = emptyList(),
    val detectedGatewayIp: String? = null,
    val rttMs: Long? = null,
    val clockOffsetMs: Long? = null,
    val lastTestPingRttMs: Long? = null,
    val txPackets: Long = 0L,
    val rxPackets: Long = 0L,
    val statusMessage: String = "Bridge stopped"
)

object BridgeRuntimeHub {
    private val _status = MutableStateFlow(BridgeStatus())
    val status: StateFlow<BridgeStatus> = _status.asStateFlow()

    private val _incomingPackets = MutableSharedFlow<BridgePacket>(extraBufferCapacity = 64)
    val incomingPackets: SharedFlow<BridgePacket> = _incomingPackets.asSharedFlow()

    private val activeSessionRef = AtomicReference<StreamTransportSession?>(null)

    internal fun setActiveSession(session: StreamTransportSession?) {
        activeSessionRef.set(session)
    }

    internal fun updateStatus(transform: (BridgeStatus) -> BridgeStatus) {
        _status.update(transform)
    }

    internal suspend fun emitIncoming(packet: BridgePacket) {
        _incomingPackets.emit(packet)
    }

    fun sendPacket(packet: BridgePacket): Boolean {
        val session = activeSessionRef.get() ?: return false
        val sent = session.send(packet)
        if (sent) {
            _status.update { it.copy(txPackets = it.txPackets + 1) }
        }
        return sent
    }
}
