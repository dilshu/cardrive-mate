package org.mdchub.cardrivemate.feature.navigation

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import kotlinx.coroutines.delay
import org.mdchub.cardrivemate.MainActivity
import org.mdchub.cardrivemate.core.transport.BridgePacket
import org.mdchub.cardrivemate.data.preferences.PreferredNavApp
import org.mdchub.cardrivemate.feature.calls.CarDriveNotificationListener
import java.util.Locale

object CarNavLauncher {

    suspend fun launch(
        context: Context,
        destination: BridgePacket.NavDestination,
        preferredNavApp: PreferredNavApp
    ): Boolean {
        wakeScreenBriefly(context)

        // Exit active Google Maps route before launching new/rerouted destination
        // so Maps doesn't block with "Cancel navigation? Yes/No" countdown.
        if (preferredNavApp == PreferredNavApp.GOOGLE_MAPS &&
            CarDriveNotificationListener.hasActiveMapsNavigation()
        ) {
            if (CarDriveNotificationListener.tryExitGoogleMapsNavigation()) {
                delay(700L)
            }
        }

        val primaryIntent = buildIntent(destination, preferredNavApp)
        val launchedPrimary = runCatching {
            context.startActivity(primaryIntent)
        }.isSuccess

        if (launchedPrimary) {
            val coordsText = if (destination.hasCoordinates()) {
                String.format(Locale.US, " (%.4f, %.4f)", destination.latitude, destination.longitude)
            } else {
                ""
            }
            val tollTag = if (destination.avoidTolls) " [No Tolls]" else ""
            NavRuntimeHub.update {
                it.copy(
                    lastDestinationLabel = destination.label,
                    lastLatitude = destination.latitude,
                    lastLongitude = destination.longitude,
                    lastAvoidTolls = destination.avoidTolls,
                    lastUpdatedEpochMs = System.currentTimeMillis(),
                    lastStatusText = "Opened ${preferredNavApp.label}: ${destination.label}$coordsText$tollTag"
                )
            }
            return true
        }

        // Generic geo: fallback if preferred app isn't installed
        val fallbackUri = if (destination.hasCoordinates()) {
            val encodedLabel = Uri.encode(destination.label)
            Uri.parse("geo:${destination.latitude},${destination.longitude}?q=${destination.latitude},${destination.longitude}($encodedLabel)")
        } else {
            Uri.parse("geo:0,0?q=${Uri.encode(destination.label)}")
        }
        val fallbackIntent = Intent(Intent.ACTION_VIEW, fallbackUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val launchedFallback = runCatching {
            context.startActivity(fallbackIntent)
        }.isSuccess

        NavRuntimeHub.update {
            it.copy(
                lastDestinationLabel = destination.label,
                lastLatitude = destination.latitude,
                lastLongitude = destination.longitude,
                lastUpdatedEpochMs = System.currentTimeMillis(),
                lastStatusText = if (launchedFallback) {
                    "Opened fallback map: ${destination.label}"
                } else {
                    "No compatible navigation app found for ${destination.label}"
                }
            )
        }
        return launchedFallback
    }

    suspend fun stopNavigation(context: Context): Boolean {
        val exitedMaps = CarDriveNotificationListener.tryExitGoogleMapsNavigation()
        if (exitedMaps) {
            // Wait for Maps to tear down navigation before bringing CarDrive forward, preventing PiP window
            delay(600L)
        }
        val bringAppForward = Intent(context, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        runCatching { context.startActivity(bringAppForward) }

        NavRuntimeHub.update {
            it.copy(
                lastStatusText = if (exitedMaps) {
                    "Exited Google Maps navigation (from Hand Phone)"
                } else {
                    "Enable Notification Access on ZmBIZI Z2 to exit Maps completely"
                }
            )
        }
        return exitedMaps
    }

    fun buildUriString(
        destination: BridgePacket.NavDestination,
        preferredNavApp: PreferredNavApp,
        encodeQuery: (String) -> String = { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
    ): String {
        val hasCoords = destination.hasCoordinates()
        val lat = destination.latitude
        val lng = destination.longitude
        val encodedLabel = encodeQuery(destination.label.ifBlank { "Destination" })

        return when (preferredNavApp) {
            PreferredNavApp.GOOGLE_MAPS -> {
                val avoidNavParam = if (destination.avoidTolls) "&avoid=t" else ""
                if (hasCoords) {
                    if (destination.autoStart) {
                        "google.navigation:q=$lat,$lng&mode=d$avoidNavParam"
                    } else {
                        val avoidDirParam = if (destination.avoidTolls) "&avoid=tolls" else ""
                        "https://www.google.com/maps/dir/?api=1&destination=$lat,$lng&travelmode=driving$avoidDirParam"
                    }
                } else {
                    "google.navigation:q=$encodedLabel&mode=d$avoidNavParam"
                }
            }
            PreferredNavApp.TWOGIS -> {
                if (hasCoords) {
                    "dgis://2gis.ru/routeSearch/rsType/car/to/$lng,$lat"
                } else {
                    "geo:0,0?q=$encodedLabel"
                }
            }
            PreferredNavApp.WAZE -> {
                if (hasCoords) {
                    "https://waze.com/ul?ll=$lat,$lng&navigate=yes"
                } else {
                    "https://waze.com/ul?q=$encodedLabel&navigate=yes"
                }
            }
        }
    }

    private fun buildIntent(
        destination: BridgePacket.NavDestination,
        preferredNavApp: PreferredNavApp
    ): Intent {
        val uriString = buildUriString(destination, preferredNavApp) { Uri.encode(it) }
        return Intent(Intent.ACTION_VIEW, Uri.parse(uriString)).apply {
            setPackage(preferredNavApp.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("WakelockTimeout")
    private fun wakeScreenBriefly(context: Context) {
        runCatching {
            val pm = context.getSystemService(PowerManager::class.java) ?: return
            val wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "CarDriveMate:NavWakeLock"
            )
            wl.acquire(3_000L)
        }
    }

    private fun BridgePacket.NavDestination.hasCoordinates(): Boolean =
        !(latitude == 0.0 && longitude == 0.0)
}
