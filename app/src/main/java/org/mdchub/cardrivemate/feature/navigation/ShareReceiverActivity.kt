package org.mdchub.cardrivemate.feature.navigation

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.mdchub.cardrivemate.data.preferences.DevicePreferences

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
            val avoidTolls = DevicePreferences(applicationContext).settingsFlow.first().avoidTolls
            val outcome = NavHandoffDispatcher.resolveAndSend(sharedText, avoidTolls)
            val message = when {
                outcome == null -> "Could not read destination"
                outcome.sentImmediately -> "Sent to Car Phone: ${outcome.label}"
                else -> "Bridge offline — queued '${outcome.label}' for Car Phone"
            }
            Toast.makeText(
                this@ShareReceiverActivity,
                message,
                if (outcome?.sentImmediately == true) Toast.LENGTH_SHORT else Toast.LENGTH_LONG
            ).show()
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
