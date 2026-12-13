package org.mdchub.cardrivemate.feature.navigation

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.mdchub.cardrivemate.core.transport.BridgeConnectionState
import org.mdchub.cardrivemate.core.transport.BridgePacket
import org.mdchub.cardrivemate.core.transport.BridgeRuntimeHub

/**
 * Receives shared destinations from Google Maps, WhatsApp, or browser on Honor X7
 * via Android's Share Sheet and pushes turn-by-turn navigation to ZmBIZI Z2.
 */
class ShareReceiverActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val sharedText = extractSharedText(intent)
        if (sharedText.isNullOrBlank()) {
            Toast.makeText(this, "No map link or location found", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        lifecycleScope.launch {
            val resolved = MapLinkResolver.resolve(sharedText)
            if (resolved == null) {
                Toast.makeText(
                    this@ShareReceiverActivity,
                    "Could not read destination",
                    Toast.LENGTH_SHORT
                ).show()
                finish()
                return@launch
            }

            val packet = BridgePacket.NavDestination(
                latitude = resolved.latitude ?: 0.0,
                longitude = resolved.longitude ?: 0.0,
                label = resolved.label,
                autoStart = true
            )

            val isConnected =
                BridgeRuntimeHub.status.value.connectionState == BridgeConnectionState.CONNECTED
            val sent = if (isConnected) BridgeRuntimeHub.sendPacket(packet) else false

            if (sent) {
                NavRuntimeHub.update {
                    it.copy(
                        lastDestinationLabel = packet.label,
                        lastLatitude = packet.latitude,
                        lastLongitude = packet.longitude,
                        lastUpdatedEpochMs = System.currentTimeMillis(),
                        lastStatusText = "Sent to Car Phone: ${packet.label}",
                        pendingPacket = null
                    )
                }
                Toast.makeText(
                    this@ShareReceiverActivity,
                    "Sent to Car Phone: ${packet.label}",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                NavRuntimeHub.update {
                    it.copy(
                        lastDestinationLabel = packet.label,
                        lastLatitude = packet.latitude,
                        lastLongitude = packet.longitude,
                        lastUpdatedEpochMs = System.currentTimeMillis(),
                        lastStatusText = "Queued (waiting for Bridge): ${packet.label}",
                        pendingPacket = packet
                    )
                }
                Toast.makeText(
                    this@ShareReceiverActivity,
                    "Bridge offline — queued '${packet.label}' for Car Phone",
                    Toast.LENGTH_LONG
                ).show()
            }
            finish()
        }
    }

    private fun extractSharedText(intent: Intent?): String? {
        if (intent == null) return null
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        val data = intent.dataString?.trim().orEmpty()
        return listOf(subject, text, data)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("\n")
            .takeIf { it.isNotBlank() }
    }
}
