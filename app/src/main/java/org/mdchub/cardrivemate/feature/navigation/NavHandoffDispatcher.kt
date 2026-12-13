package org.mdchub.cardrivemate.feature.navigation

import org.mdchub.cardrivemate.core.transport.BridgeConnectionState
import org.mdchub.cardrivemate.core.transport.BridgePacket
import org.mdchub.cardrivemate.core.transport.BridgeRuntimeHub

data class NavDispatchOutcome(
    val sentImmediately: Boolean,
    val label: String
)

object NavHandoffDispatcher {

    suspend fun resolveAndSend(rawInput: String): NavDispatchOutcome? {
        val resolved = MapLinkResolver.resolve(rawInput) ?: return null
        val packet = BridgePacket.NavDestination(
            latitude = resolved.latitude ?: 0.0,
            longitude = resolved.longitude ?: 0.0,
            label = resolved.label,
            autoStart = true
        )
        val connected =
            BridgeRuntimeHub.status.value.connectionState == BridgeConnectionState.CONNECTED
        val sent = if (connected) BridgeRuntimeHub.sendPacket(packet) else false

        NavRuntimeHub.update {
            it.copy(
                lastDestinationLabel = packet.label,
                lastLatitude = packet.latitude,
                lastLongitude = packet.longitude,
                lastUpdatedEpochMs = System.currentTimeMillis(),
                lastStatusText = if (sent) {
                    "Sent to Car Phone: ${packet.label}"
                } else {
                    "Queued (connect Bridge to send): ${packet.label}"
                },
                pendingPacket = if (sent) null else packet
            )
        }
        return NavDispatchOutcome(sentImmediately = sent, label = packet.label)
    }
}
