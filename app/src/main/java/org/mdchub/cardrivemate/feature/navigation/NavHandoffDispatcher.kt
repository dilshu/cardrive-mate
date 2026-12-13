package org.mdchub.cardrivemate.feature.navigation

import org.mdchub.cardrivemate.core.transport.BridgeConnectionState
import org.mdchub.cardrivemate.core.transport.BridgePacket
import org.mdchub.cardrivemate.core.transport.BridgeRuntimeHub
import java.util.Locale

data class NavDispatchOutcome(
    val sentImmediately: Boolean,
    val label: String
)

object NavHandoffDispatcher {

    suspend fun resolveAndSend(
        rawInput: String,
        avoidTolls: Boolean
    ): NavDispatchOutcome? {
        val resolved = MapLinkResolver.resolve(rawInput) ?: return null
        val packet = BridgePacket.NavDestination(
            latitude = resolved.latitude ?: 0.0,
            longitude = resolved.longitude ?: 0.0,
            label = resolved.label,
            autoStart = true,
            avoidTolls = avoidTolls
        )
        return dispatchPacket(packet)
    }

    fun rerouteActiveDestination(avoidTolls: Boolean): Boolean {
        val current = NavRuntimeHub.state.value
        if (current.lastDestinationLabel.isBlank()) return false
        val packet = BridgePacket.NavDestination(
            latitude = current.lastLatitude,
            longitude = current.lastLongitude,
            label = current.lastDestinationLabel,
            autoStart = true,
            avoidTolls = avoidTolls
        )
        return dispatchPacket(packet).sentImmediately
    }

    fun sendStopNavigation(): Boolean {
        val connected =
            BridgeRuntimeHub.status.value.connectionState == BridgeConnectionState.CONNECTED
        if (!connected) return false
        val sent = BridgeRuntimeHub.sendPacket(BridgePacket.NavControl(action = "STOP"))
        if (sent) {
            NavRuntimeHub.update {
                it.copy(lastStatusText = "Sent Stop Navigation to ZmBIZI Z2")
            }
        }
        return sent
    }

    private fun dispatchPacket(packet: BridgePacket.NavDestination): NavDispatchOutcome {
        val connected =
            BridgeRuntimeHub.status.value.connectionState == BridgeConnectionState.CONNECTED
        val sent = if (connected) BridgeRuntimeHub.sendPacket(packet) else false

        val coordsTag = if (!(packet.latitude == 0.0 && packet.longitude == 0.0)) {
            String.format(Locale.US, " (%.4f, %.4f)", packet.latitude, packet.longitude)
        } else {
            " (Search)"
        }
        val tollTag = if (packet.avoidTolls) " [No Tolls]" else ""

        NavRuntimeHub.update {
            it.copy(
                lastDestinationLabel = packet.label,
                lastLatitude = packet.latitude,
                lastLongitude = packet.longitude,
                lastAvoidTolls = packet.avoidTolls,
                lastUpdatedEpochMs = System.currentTimeMillis(),
                lastStatusText = if (sent) {
                    "Sent: ${packet.label}$coordsTag$tollTag"
                } else {
                    "Queued (connect Bridge): ${packet.label}$coordsTag$tollTag"
                },
                pendingPacket = if (sent) null else packet
            )
        }
        return NavDispatchOutcome(sentImmediately = sent, label = packet.label)
    }
}
